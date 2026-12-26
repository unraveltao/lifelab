package com.unravel.lifelab.nativeapp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal sealed class PersonalPage(val space: PersonalSpace, val title: String) {
    open val dirty: Boolean get() = false
    class Home(space: PersonalSpace) : PersonalPage(space, space.title)
    class Records(space: PersonalSpace, val section: RecordSection) : PersonalPage(space, section.title) {
        var query by mutableStateOf("")
        var filter by mutableStateOf<String?>(null)
        var lifecycle by mutableStateOf(LifecycleState.ACTIVE)
    }
    class Detail(space: PersonalSpace, val ref: RecordId.Domain, val lifecycle: String = LifecycleState.ACTIVE) :
        PersonalPage(space, ref.kind.personalLabel())
    class Edit(
        space: PersonalSpace, val kind: DomainRecordKind, val old: PersonalRecord? = null,
        val originalParent: PersonalRecord? = null,
    ) : PersonalPage(space, (if (old == null) "New " else "Edit ") + kind.personalLabel().lowercase()) {
        val id = old?.entry?.id ?: UUID.randomUUID()
        var parent by mutableStateOf(originalParent)
        val session = UUID.randomUUID()
        val initial = old?.let { EntryFields.from(it.entry) } ?: EntryFields()
        var fields by mutableStateOf(initial)
        override val dirty get() = fields != initial || parent != originalParent
        var repeat by mutableStateOf<PersonalPreview?>(null)
    }
    class Metrics(space: PersonalSpace) : PersonalPage(space, "My metrics")
    class Define(space: PersonalSpace, val old: MetricDefinition? = null) :
        PersonalPage(space, if (old == null) "New metric" else "Edit metric") {
        val id = old?.id ?: UUID.randomUUID()
        private val initial = old?.let { DefinitionFields.from(it) } ?: DefinitionFields()
        var fields by mutableStateOf(initial)
        override val dirty get() = fields != initial
        var pending by mutableStateOf<MetricDefinition?>(null)
    }
    class Read(space: PersonalSpace, val definition: MetricDefinition) : PersonalPage(space, "New reading") {
        val id = UUID.randomUUID()
        var fields by mutableStateOf(ReadingFields())
        override val dirty get() = fields != ReadingFields()
    }
    class Links(space: PersonalSpace, val origin: RecordId) : PersonalPage(space, "Related records")
    class Pick(space: PersonalSpace, val origin: RecordId, val type: PickType) : PersonalPage(space, type.title) {
        var query by mutableStateOf("")
        var selected by mutableStateOf(emptyMap<RecordId, ActivityRow>())
    }
    class Write(space: PersonalSpace, val origin: RecordId, task: Boolean) : PersonalPage(space, "Linked record") {
        val note = if (task) null else Note(title = "", body = "")
        val draft = note?.let { NoteDetailDraft(it) }
        val taskDraft = if (task) Task(title = "") else null
    }
    class Local(space: PersonalSpace, val target: RecordId) : PersonalPage(space, "Linked record")
    class File(space: PersonalSpace, val origin: RecordId, val file: RecordId.File, val edge: UUID) :
        PersonalPage(space, "Linked file")
    class Import(space: PersonalSpace) : PersonalPage(space, "Import")
}

internal enum class PickType(val title: String) { NOTES("Link a note"), TASKS("Link a task"), FILES("Link a local file") }

internal fun PersonalSpace.accepts(origin: RecordId) =
    origin == ref || origin is RecordId.Domain && origin.spaceId == id && origin.kind != DomainRecordKind.FINANCE_TRANSACTION

// Scope a grant to the operation's owner. Never pass this policy to a general workspace repository.
internal fun PersonalSpace.filePermission(origin: RecordId, approved: Set<RecordId.File>): PersonalPermission {
    require(accepts(origin))
    val files = approved.toSet()
    return { owner, target ->
        when {
            owner != id -> LinkAccess.DENIED
            target is RecordId.File && target !in files -> LinkAccess.DENIED
            target is RecordId.Space && target != ref -> LinkAccess.DENIED
            target is RecordId.Domain && !accepts(target) -> LinkAccess.DENIED
            else -> LinkAccess.LINKABLE
        }
    }
}

internal class PersonalState(val db: LifeDatabase) : ViewModel() {
    private val repositories = PersonalSpace.entries.associateWith { PersonalRepository(db, it) }
    fun repository(space: PersonalSpace) = repositories.getValue(space)

    private var stack by mutableStateOf(emptyList<PersonalPage>())
    val page get() = stack.lastOrNull()
    // A clean canonical editor can cross between personal and Finance details more than once.
    // Resume its owning stack when the corresponding personal branch is popped.
    private val returns = mutableMapOf<Int, FinancePage.Local>()
    val returnTo get() = returns.keys.maxOrNull()?.let { returns[it] }
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    private var grants by mutableStateOf(emptyMap<RecordId, Map<RecordId.File, UUID>>())
    fun files(origin: RecordId) = grants[origin].orEmpty()

    fun open(next: PersonalPage) {
        if (busy) return
        error = null
        stack = stack + next
    }

    fun follow(space: PersonalSpace, target: RecordId) {
        when (target) {
            is RecordId.Space -> if (target == space.ref) open(PersonalPage.Home(space))
            is RecordId.Domain -> if (space.accepts(target)) open(PersonalPage.Detail(space, target))
            is RecordId.Note, is RecordId.Task -> open(PersonalPage.Local(space, target))
            is RecordId.File -> error("File links require an approved origin")
        }
    }

    fun backlink(space: PersonalSpace, origin: RecordId, target: RecordId, finance: FinancePage.Local?) {
        if (busy) return
        if (finance != null) returns[stack.size] = finance
        else if ((page as? PersonalPage.Local)?.target != origin) open(PersonalPage.Local(space, origin))
        follow(space, target)
    }

    fun back() {
        if (!busy) pop()
    }

    fun exit() {
        if (busy) return
        returns.clear()
        stack = emptyList()
        error = null
    }

    private fun pop(replace: PersonalPage? = null) {
        error = null
        stack = stack.dropLast(1) + listOfNotNull(replace)
        returns.remove(stack.size)
    }

    fun perform(failure: String, operation: suspend () -> Unit) {
        if (busy) return
        error = null
        busy = true
        viewModelScope.launch {
            try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                error = "This record or link is unavailable. Check access and try again."
            } catch (_: Exception) {
                error = failure
            } finally {
                busy = false
            }
        }
    }

    private fun <T : Any> validate(parse: () -> T): T? = try {
        parse()
    } catch (e: IllegalArgumentException) {
        error = e.message ?: "Check the fields."
        null
    }

    fun save(form: PersonalPage.Edit, repeated: PersonalPreview? = null) {
        if (page !== form || busy || repeated !== form.repeat) return
        val old = form.old
        val parent = form.parent
        val entry = validate { form.fields.entry(form.id, form.kind, parent?.entry?.ref, old?.entry) } ?: return
        val repo = repository(form.space)
        form.repeat = null
        perform("Could not save. The record or its parent may have changed. Reopen it to review the latest revision.") {
            val duplicate: PersonalPreview? = db.withTransaction {
                val parents = listOfNotNull(form.originalParent, parent).distinct()
                if (parents.isNotEmpty()) check(repo.snapshot().containsAll(parents))
                if (old != null) {
                    repo.edit(entry, old.revision)
                } else {
                    val preview = repeated ?: repo.review(
                        ImportReview.Session(form.session, form.space.id, form.space.name, ImportReview.Source.MANUAL, "manual"),
                        listOf(ImportReview.Draft("manual", PersonalDraft(entry))),
                    )
                    val row = preview.rows.single()
                    val item = checkNotNull(row.value)
                    check(item.fact == entry && item.parentRevision == parent?.revision)
                    if (row.possibleDuplicate && repeated == null) {
                        return@withTransaction preview
                    }
                    val keys = setOf(row.key)
                    checkNotNull(repo.commit(preview, keys, approved = true, allowRepeat = if (repeated != null) keys else emptySet()))
                }
                null
            }
            if (duplicate != null) form.repeat = duplicate
            else pop(if (old == null) PersonalPage.Detail(form.space, entry.ref) else null)
        }
    }

    fun change(row: PersonalRecord, action: LifecycleAction) {
        perform("Record changed or unavailable. Reopen it before trying again.") {
            repository(row.entry.detail.space).change(row.entry.ref, row.revision, action)
            pop()
        }
    }

    fun saveLinked(form: PersonalPage.Write, note: Note? = null, task: Task? = null, children: List<Subtask> = emptyList()) {
        if (page !== form) return
        if (note != null && note.title.isBlank() && note.body.isBlank()) {
            error = "Enter a title or note text."
            return
        }
        val repo = repository(form.space)
        perform("Could not save the link. Check the collection and the original record.") {
            val link = if (note != null) repo.createLinkedNote(form.origin, note, approved = true)
                else repo.createLinkedTask(form.origin, requireNotNull(task), approved = true, subtasks = children)
            checkNotNull(link)
            pop()
        }
    }

    fun link(picker: PersonalPage.Pick, rows: List<ActivityRow>) {
        if (page !== picker || rows.isEmpty()) return
        val origin = picker.origin
        perform("Selection changed or unavailable. Choose the record again.") {
            if (picker.type == PickType.FILES) {
                val row = rows.single()
                val target = row.target as RecordId.File
                val edge = db.withTransaction {
                    check(checkNotNull(row.file) == db.storedFileDao().getFile(target.id))
                    val policy = picker.space.filePermission(origin, setOf(target))
                    PersonalRepository(db, picker.space, policy).links.link(origin, target)
                }
                grants = grants + (origin to (files(origin) + (target to edge)))
            } else {
                db.linkSelection(picker.space, origin, picker.type, rows)
            }
            pop()
        }
    }

    fun unlink(space: PersonalSpace, origin: RecordId, link: RelatedRecord) {
        perform("The link changed or is no longer available.") {
            val target = link.target
            if (target is RecordId.File) {
                check(files(origin)[target] == link.linkId)
                val repo = PersonalRepository(db, space, space.filePermission(origin, setOf(target)))
                repo.links.unlink(origin, target, link.linkId)
                grants = grants + (origin to (files(origin) - target))
            } else repository(space).links.unlink(origin, target, link.linkId)
        }
    }

    fun define(form: PersonalPage.Define, nextPin: Int, confirmed: MetricDefinition? = null) {
        if (page !== form || busy || confirmed !== form.pending) return
        val old = form.old
        val definition = confirmed ?: validate {
            form.fields.definition(form.space, form.id, nextPin, old)
        } ?: return
        if (old != null && old.spec != definition.spec && confirmed == null) {
            form.pending = definition
            return
        }
        form.pending = null
        perform("Could not save this metric. Check for changes and review the definition.") {
            repository(form.space).metrics.saveDefinition(definition, expected = old)
            pop(if (old == null) PersonalPage.Detail(form.space,
                form.space.domain(DomainRecordKind.METRIC_DEFINITION, form.id)) else null)
        }
    }

    fun record(form: PersonalPage.Read) {
        if (page !== form || busy) return
        val row = validate { form.fields.observation(form.id, form.definition) } ?: return
        perform("Could not record. Check whether this metric was changed or archived.") {
            repository(form.space).metrics.record(row)
            pop()
        }
    }
}
