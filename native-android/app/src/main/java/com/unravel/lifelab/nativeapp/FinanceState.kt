package com.unravel.lifelab.nativeapp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.unravel.lifelab.nativeapp.FinanceLedger.Account
import com.unravel.lifelab.nativeapp.FinanceLedger.Entry
import com.unravel.lifelab.nativeapp.FinanceLedger.Kind
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Schema 8 has a single local space and no workspace table. Keep this namespace stable on upgrade.
internal object LocalWorkspace {
    val id: UUID = UUID.nameUUIDFromBytes("com.unravel.lifelab.test.native/local-workspace".toByteArray(Charsets.UTF_8))
}

internal sealed class FinancePage(val title: String, val root: Boolean = false) {
    data object Overview : FinancePage("Finance", true)
    data object Accounts : FinancePage("Accounts", true)
    data object Categories : FinancePage("Categories", true)
    data object Notes : FinancePage("Finance notes", true)
    data object Import : FinancePage("Import and export")
    class Transactions(accountId: UUID? = null) : FinancePage("Transactions", true) {
        var filter by mutableStateOf(PostingFilter(accountId = accountId))
    }
    data class Detail(val id: UUID) : FinancePage("Transaction")
    // Identity is per visit. A path can revisit the same original through a different link.
    class Local(val target: RecordId, val via: RelatedRecord? = null) : FinancePage("Linked record") {
        var opened = false
    }
    class MonthlyNote(val posting: FinanceRevision) : FinancePage("Monthly review") {
        val month: YearMonth = YearMonth.from(posting.entry.effectiveDate)
        val newFolder = NoteFolder(UUID.randomUUID().toString(), "Finance")
        var draft: NoteDetailDraft? = null
    }
    class Receipt(receipt: FinanceReceipt) : FinancePage("Receipt") {
        var result by mutableStateOf(receipt)
    }
    class Editor(val old: FinanceRevision?, account: Account?) :
        FinancePage(if (old == null) "Add transaction" else "Edit transaction") {
        val initial = old?.let { TransactionFields.from(it) } ?: TransactionFields.new(account)
        var fields by mutableStateOf(initial)
        val id = old?.entry?.id ?: UUID.randomUUID()
        val session = UUID.randomUUID()
        var review by mutableStateOf<PostingReview?>(null)
    }
    class Create(val target: CatalogTarget, val initialCurrency: String, val initialKind: Kind) :
        FinancePage(if (target == CatalogTarget.CATEGORY) "New category" else "New account") {
        val initial = CatalogFields(currency = initialCurrency, kind = initialKind)
        var fields by mutableStateOf(initial)
    }
}

internal enum class CatalogTarget { ACCOUNT, DESTINATION, CATEGORY }

internal data class CatalogFields(
    val currency: String,
    val kind: Kind,
    val name: String = "",
    val opening: String = "0",
    val date: String = LocalDate.now().toString(),
    val type: FinanceLedger.AccountType = FinanceLedger.AccountType.CASH,
    val icon: FinanceLedger.CategoryIcon = FinanceLedger.CategoryIcon.OTHER,
)

internal data class PostingReview(val entry: Entry, val duplicate: Boolean, val preview: FinancePreview?)

/** Retain the reviewed draft and its original revision across rotation, without a Bundle of user records. */
internal class FinanceState(val db: LifeDatabase) : ViewModel() {
    val repository = FinanceRepository(db, LocalWorkspace.id)
    val noteTasks = NoteTaskLinks(repository.links)
    val metrics by lazy { MetricRepository(db, LocalWorkspace.id) }
    private var stack by mutableStateOf(emptyList<FinancePage>())
    val page get() = stack.lastOrNull()
    val parent get() = stack.getOrNull(stack.lastIndex - 1)
    var month by mutableStateOf<YearMonth?>(null)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

    fun open(next: FinancePage) {
        if (busy) return
        error = null
        val previous = if (next is FinancePage.Receipt) {
            stack.indexOfLast { it is FinancePage.Receipt && it.result.session.id == next.result.session.id }
        } else stack.lastIndexOf(next)
        // Following a backlink must not pop past an editor or its suspended personal branch.
        stack = if (previous == -1 || previous < stack.indexOfLast { it is FinancePage.Local }) stack + next
            else stack.take(previous + 1)
    }

    fun followEditor(origin: RecordId, edge: RelatedRecord, fromCollection: Boolean) {
        if (busy) return
        require(origin.acceptsEditorLink(edge.target))
        if (fromCollection) open(FinancePage.Local(origin))
        open(FinancePage.Local(edge.target, RelatedRecord(edge.linkId, origin)))
    }

    fun back() {
        if (!busy) pop()
    }

    fun exit() {
        if (!busy) {
            stack = emptyList()
            error = null
        }
    }

    private fun pop() {
        error = null
        if (stack.isNotEmpty()) stack = stack.dropLast(1)
    }

    fun perform(failure: String, operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ArithmeticException) {
                error = "This change exceeds the supported balance or cash flow range."
            } catch (_: SecurityException) {
                error = "A linked record is unavailable. Check your selection."
            } catch (_: Exception) {
                error = failure
            } finally {
                busy = false
            }
        }
    }

    fun create(form: FinancePage.Create) {
        val data = form.fields
        val editor = parent as? FinancePage.Editor
        val id = UUID.randomUUID()
        if (data.name.isBlank()) {
            error = "Enter a name."
            return
        }
        if (form.target == CatalogTarget.CATEGORY) {
            perform("Could not save the category. Check the name and type.") {
                repository.addCategory(FinanceLedger.Category(id, repository.spaceId, data.name, data.kind, icon = data.icon))
                if (editor != null) editor.fields = editor.fields.changeKind(data.kind).copy(categoryId = id)
                pop()
            }
        } else {
            val opening = try {
                openingMinor(data.opening, data.currency)
            } catch (_: IllegalArgumentException) {
                error = "Enter a signed balance with up to ${FinanceLedger.scale(data.currency)} decimal places."
                return
            }
            val date = try {
                LocalDate.parse(data.date)
            } catch (_: java.time.DateTimeException) {
                error = "Enter a valid opening date in YYYY-MM-DD format."
                return
            }
            perform("Could not save the account. Check the opening date and balance.") {
                repository.addAccount(Account(id, repository.spaceId, data.name, data.currency, opening, date, accountType = data.type))
                if (editor != null) editor.fields = when (form.target) {
                    CatalogTarget.DESTINATION -> editor.fields.copy(destinationId = id)
                    else -> editor.fields.changeCurrency(data.currency).changeAccount(id)
                }
                pop()
            }
        }
    }

    fun saveMonthlyNote(page: FinancePage.MonthlyNote, note: Note, plannedFolder: NoteFolder?) {
        perform("Could not save the review. Check the folder and linked transaction.") {
            db.withTransaction {
                val entry = page.posting.entry
                check(db.financeDao().current(repository.spaceId, entry.id) == page.posting)
                if (plannedFolder != null && note.folderId == plannedFolder.id) {
                    val result = db.createNoteFolder(plannedFolder.name, null) { plannedFolder.id }
                    check(result is NoteFolderCreateResult.Created)
                }
                val id = db.noteDao().insert(note)
                repository.links.link(transactionRef(repository.spaceId, entry.id), RecordId.Note(id))
            }
            pop()
        }
    }

    fun review(editor: FinancePage.Editor) {
        val fields = editor.fields
        val draft = fields.draft(editor.id)
        val old = editor.old
        perform("Could not review this transaction. Check the fields and try again.") {
            if (old == null) {
                val details = FinanceDetails(fields.memo.ifEmpty { null }, fields.links.keys)
                val preview = repository.reviewManual(editor.session, draft, details)
                val row = preview.preview.rows.single()
                if (row.value == null) error = row.error ?: "Check the transaction fields."
                else editor.review = PostingReview(row.value, row.possibleDuplicate, preview)
            } else {
                val book = repository.snapshot()
                val result = withContext(Dispatchers.Default) {
                    if (book.current.none { it == old }) return@withContext null
                    // Use the import adapter for normalization only. Editing retains the original ID.
                    val session = ImportReview.Session(editor.session, book.spaceId, "FINANCE", ImportReview.Source.MANUAL, "manual")
                    val row = book.ledger.importReview().review(session, listOf(ImportReview.Draft("manual", draft))).rows.single()
                    val next = row.value
                    if (next == null) return@withContext row
                    book.project(remove = setOf(editor.id), add = listOf(next))
                    row.copy(possibleDuplicate = book.requiresRepeat(next, old.entry))
                }
                when {
                    result == null -> error = "Transaction changed. Reopen it before editing."
                    result.value == null -> error = result.error ?: "Check the transaction fields."
                    else -> editor.review = PostingReview(result.value, result.possibleDuplicate, null)
                }
            }
        }
    }

    fun confirm(editor: FinancePage.Editor, review: PostingReview, allowRepeat: Boolean) {
        if (busy || editor.review !== review || review.duplicate != allowRepeat) return
        editor.review = null
        perform("Could not save. Review again for changes, duplicates or unavailable links.") {
            val old = editor.old
            if (old == null) {
                val receipt = requireNotNull(repository.commitManual(requireNotNull(review.preview), approved = true, allowRepeat = allowRepeat))
                stack = stack.dropLast(1) + FinancePage.Receipt(receipt)
            } else {
                val memo = if (editor.fields.memo == old.memo.orEmpty()) old.memo else editor.fields.memo.ifEmpty { null }
                repository.edit(review.entry, memo, old.revision, allowRepeat)
                pop()
            }
        }
    }
}
