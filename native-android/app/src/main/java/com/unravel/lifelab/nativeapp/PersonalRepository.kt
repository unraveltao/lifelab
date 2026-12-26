package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction
import com.unravel.lifelab.nativeapp.ImportReview.Draft
import com.unravel.lifelab.nativeapp.ImportReview.Session
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Collections
import java.util.UUID

internal class PersonalRepository(
    private val db: LifeDatabase, val space: PersonalSpace,
    private val permission: PersonalPermission = { _, id ->
        if (id is RecordId.File) LinkAccess.DENIED else LinkAccess.LINKABLE
    },
) {
    private val dao = db.personalDao()
    val links = SharedRecordLinks(db, space.id, permission, space)
    val metrics = MetricRepository(db, space.id, permission)

    private fun allowed(ref: RecordId.Domain, write: Boolean = false) =
        ref.spaceId == space.id && space.allows(permission, ref, write)

    private fun checkWrite(ref: RecordId.Domain) {
        require(ref.spaceId == space.id) { "Wrong owner" }
        if (!allowed(ref, true)) throw SecurityException("Record unavailable")
    }

    private suspend fun current() = dao.current(space.id).associate { it.id to it.record() }

    fun observe(lifecycle: String = LifecycleState.ACTIVE): Flow<List<PersonalRecord>> =
        db.invalidationTracker.createFlow("personal_batches", "personal_revisions").map { snapshot(lifecycle) }

    fun updates(episodeId: UUID): Flow<List<PersonalRecord>> = observe().map { records ->
        records.filter { (it.entry.detail as? SymptomUpdate)?.episodeId == episodeId }
    }

    suspend fun snapshot(lifecycle: String = LifecycleState.ACTIVE): List<PersonalRecord> = db.withTransaction {
        val records = current()
        records.values.filter { row ->
            val parent = row.entry.detail.parent
            row.state.lifecycle == lifecycle && allowed(row.entry.ref) && (parent == null ||
                (allowed(parent) && records[parent.id]?.let { it.active && it.entry.ref == parent } == true))
        }
    }

    suspend fun create(
        entry: PersonalEntry, approved: Boolean, sessionId: UUID = UUID.randomUUID(), allowRepeat: Boolean = false,
    ): PersonalRecord? {
        if (!approved) return null
        return db.withTransaction {
            val session = Session(sessionId, space.id, space.name, ImportReview.Source.MANUAL, "manual")
            val preview = review(session, listOf(Draft("manual", PersonalDraft(entry))))
            val keys = setOf("manual")
            requireNotNull(commit(preview, keys, approved, if (allowRepeat) keys else emptySet()))
            checkNotNull(dao.current(space.id, entry.id)).record()
        }
    }

    suspend fun edit(entry: PersonalEntry, expectedRevision: Long): PersonalRecord =
        revise(entry.ref, expectedRevision) { old, _ ->
            require(old.active) { "Inactive record" }
            if (old.entry.detail.parent != entry.detail.parent) {
                require(entry.detail !is SymptomUpdate) { "An update must stay with its episode" }
                entry.detail.parent?.let { requireWritable(it) }
            }
            checkScales(listOf(entry))
            old.copy(entry = entry)
        }

    suspend fun change(ref: RecordId.Domain, expectedRevision: Long, action: LifecycleAction): PersonalRecord =
        revise(ref, expectedRevision) { old, now ->
            old.copy(state = requireNotNull(LifecycleLogic.apply(old.state, action, now)) { "Invalid lifecycle change" })
        }

    private suspend fun revise(
        ref: RecordId.Domain, expectedRevision: Long, change: suspend (PersonalRecord, Long) -> PersonalRecord,
    ): PersonalRecord = db.withTransaction {
        checkWrite(ref)
        val old = requireNotNull(dao.current(space.id, ref.id)).record()
        require(old.entry.ref == ref && old.revision == expectedRevision) { "Stale record" }
        old.entry.detail.parent?.let { requireWritable(it) }
        val now = System.currentTimeMillis()
        val next = change(old, now).copy(revision = Math.incrementExact(old.revision), changedAt = now)
        dao.append(next.stored())
        next
    }

    private suspend fun checkScales(entries: List<PersonalEntry>) {
        fun PersonalEntry.scale() = (detail as? EmotionObservation)?.intensity?.scale
        val scales = entries.mapNotNull { it.scale() }
        if (scales.isNotEmpty()) validateScales(scales + dao.scales(space.id).mapNotNull { it.record().entry.scale() })
    }

    private suspend fun requireWritable(target: RecordId) {
        if (links.title(target, write = true) == null) throw SecurityException("Link change unavailable")
    }

    suspend fun createLinkedNote(origin: RecordId, note: Note, approved: Boolean): RelatedRecord? =
        createLinked(origin, approved) {
            require(note.id == 0L && (note.title.isNotBlank() || note.body.isNotBlank()))
            RecordId.Note(db.noteDao().insert(note))
        }

    suspend fun createLinkedTask(
        origin: RecordId, task: Task, approved: Boolean, subtasks: List<Subtask> = emptyList(),
    ): RelatedRecord? {
        val children = subtasks.toList()
        return createLinked(origin, approved) {
            require(task.id == 0L && task.title.isNotBlank() && StatusLogic.isValid(task.status))
            require(TaskScheduleLogic.validate(task.plannedDate, task.plannedTime, task.deadlineDate, task.deadlineTime) == null)
            val id = db.taskDao().insert(task)
            children.forEachIndexed { index, child ->
                require(child.id == 0L && child.taskId == 0L && child.removedAt == null && child.title.isNotBlank())
                db.subtaskDao().insert(child.copy(taskId = id, position = index))
            }
            RecordId.Task(id)
        }
    }

    private suspend fun createLinked(
        origin: RecordId, approved: Boolean, insert: suspend () -> RecordId,
    ): RelatedRecord? {
        if (!approved) return null
        return db.withTransaction {
            require(origin == space.ref || origin is RecordId.Domain)
            requireWritable(origin)
            val target = insert()
            RelatedRecord(links.link(origin, target), target)
        }
    }

    private suspend fun journal(): PersonalJournal {
        val targets = dao.targets(space.id)
        val ids = targets.mapNotNullTo(hashSetOf()) { it.readingId }
        val measurements: Map<UUID, PersonalMeasurement> = if (ids.isEmpty()) emptyMap() else {
            val versions = db.metricDao().versions(space.id).associateBy { it.id to it.version }
            db.metricDao().allReadings(space.id).filter { it.id in ids }.associate { row ->
                val version = versions.getValue(row.definitionId to row.version).copy(name = row.name)
                row.id to PersonalMeasurement(version, row)
            }
        }
        return PersonalJournal(dao.batches(space.id), targets, dao.originals(space.id).associate { it.id to it.record().entry },
            measurements, dao.batchEdges(space.id))
    }

    suspend fun receipt(id: UUID): PersonalReceipt? = db.withTransaction {
        val journal = journal()
        val command = journal.receipts[id]?.command ?: return@withTransaction null
        if (command.items.any { !canRead(it.value) }) return@withTransaction null
        journal.receipt(id)
    }

    private fun canRead(value: PersonalItem): Boolean {
        val fact = value.fact
        if (!allowed(fact.ref) || value.parent?.let { !allowed(it) } == true) return false
        return fact !is PersonalMeasurement || allowed(space.domain(DomainRecordKind.METRIC_DEFINITION, fact.version.id))
    }

    suspend fun provenance(ref: RecordId.Domain): PersonalProvenance? = db.withTransaction {
        if (links.title(ref) == null) return@withTransaction null
        for (receipt in journal().receipts.values) {
            val item = receipt.command.items.singleOrNull { it.value.fact.ref == ref } ?: continue
            return@withTransaction PersonalProvenance(receipt.command.session, item.key, item.externalId)
        }
        null
    }

    suspend fun reviewTable(
        sessionId: UUID, namespace: String, table: ReviewTable, externalIdColumn: Int?,
        mapFact: (Map<String, String>) -> PersonalFact?,
    ): PersonalPreview = review(Session(sessionId, space.id, space.name, table.source, namespace, table.digest),
        table.personalDrafts(externalIdColumn, mapFact))

    suspend fun review(session: Session, drafts: List<Draft<PersonalDraft>>): PersonalPreview = db.withTransaction {
        val current = current()
        val journal = journal()
        val prior = journal.receipts[session.id]
        require(prior == null || (!prior.undone && prior.command.session == session)) { "Session conflict" }
        val history = journal.history(current).filterNot { it.command.session.id == session.id }
        val proposed = drafts.mapNotNullTo(hashSetOf()) { it.payload.fact?.ref?.id }
        val preview = space.importReview(current, proposed).review(session, drafts, history)
        val approved = prior?.command?.items.orEmpty().associateBy { it.key }
        val catalog = if (drafts.any { it.payload.fact is PersonalMeasurement }) metrics.snapshot() else null
        val definitions = catalog?.definitions.orEmpty().associateBy { it.id }
        val readings = catalog?.observations.orEmpty().associateBy { it.id }
        val fingerprints = readings.values.mapTo(hashSetOf()) { it.storedReading().fingerprint() }
        val candidates = preview.rows.mapNotNullTo(hashSetOf()) { it.value?.fact?.ref }
        val rows = preview.rows.map { row ->
            val item = row.value ?: return@map row
            val original = approved[row.key]
            val parent = item.parent
            val measurement = item.fact as? PersonalMeasurement
            when {
                !allowed(item.fact.ref, true) || (parent != null && !allowed(parent, true)) ||
                    (measurement != null && !allowed(space.domain(DomainRecordKind.METRIC_DEFINITION, measurement.version.id), true)) ||
                    item.links.any { links.title(it, write = true) == null } ->
                    row.copy(value = null, error = "Record unavailable")
                original != null && original.value == item && original.externalId == row.externalId ->
                    row.copy(possibleDuplicate = original.allowRepeat)
                parent != null && item.parentRevision == null && parent !in candidates ->
                    row.copy(value = null, error = "Missing or invalid dependency")
                measurement != null && measurement.reading.id in readings ->
                    row.copy(value = null, error = "Reading ID already used")
                measurement != null && definitions[measurement.version.id]?.let {
                    !it.archived && it.version == measurement.version.version && it.spec == measurement.version.definition().spec
                } != true -> row.copy(value = null, error = "Check the metric definition and version")
                measurement != null && measurement.reading.fingerprint() in fingerprints -> row.copy(possibleDuplicate = true)
                else -> row
            }
        }
        preview.copy(rows = Collections.unmodifiableList(rows))
    }

    suspend fun commit(
        preview: PersonalPreview, selected: Set<String>, approved: Boolean, allowRepeat: Set<String> = emptySet(),
    ): PersonalReceipt? {
        val keys = selected.toSet()
        val repeats = allowRepeat.toSet()
        if (!approved || keys.isEmpty()) return null
        return db.withTransaction {
            val current = current()
            val adapter = space.importReview(current)
            val command = requireNotNull(adapter.confirm(preview, keys, approved, repeats))
            val session = command.session
            val journal = journal()
            val plan = adapter.plan(command, journal.history(current, session.id)) { validateDependencies(it, current) }
            val values = command.items.map { it.value }
            for (value in values) {
                checkWrite(value.fact.ref)
                value.parent?.let { checkWrite(it) }
                value.links.forEach { requireWritable(it) }
            }
            if (plan is ImportReview.Replay) {
                validateDependencies(values, current)
                verifyOriginals(journal, command, current)
                return@withTransaction checkNotNull(journal.receipt(session.id))
            }
            check(plan is ImportReview.Ready)
            checkScales(values.mapNotNull { it.fact as? PersonalEntry })
            // Direct opt-in measurements also participate in duplicate checks, even without an import receipt.
            if (values.any { it.fact is PersonalMeasurement }) {
                val readings = db.metricDao().readings(space.id)
                val fingerprints = readings.mapTo(hashSetOf()) { it.fingerprint() }
                val ids = readings.mapTo(hashSetOf()) { it.id }
                for (item in command.items) {
                    val reading = (item.value.fact as? PersonalMeasurement)?.reading ?: continue
                    require(reading.id !in ids) { "Reading ID already used" }
                    require(item.allowRepeat || reading.fingerprint() !in fingerprints) { "Duplicate requires review" }
                }
            }
            val now = System.currentTimeMillis()
            dao.addBatch(PersonalBatch(session, command.items.size, now))
            // Insert all identities first, so a selected update can precede its episode in source order.
            for (item in command.items) {
                val measurement = item.value.fact as? PersonalMeasurement
                if (measurement != null) metrics.record(measurement.observation())
                dao.addTarget(PersonalTarget(space.id, item.id, session.id, item.key, session.namespace,
                    item.externalId, item.allowRepeat, measurement?.reading?.id, item.value.parentRevision))
            }
            for (item in command.items) {
                val fact = item.value.fact
                if (fact is PersonalEntry) {
                    val active = LifecycleSnapshot(LifecycleState.ACTIVE, 0, null, null)
                    dao.append(PersonalRecord(fact, 1, active, now, now).stored())
                }
            }
            for (value in values) for (target in value.links) {
                links.attach(value.fact.ref, target, UUID.randomUUID(), session.id, now)
            }
            val receipt = ImportReview.Receipt(command, command.items.associate { it.id to 1L })
            PersonalReceipt(session, receipt.revisions, now, null)
        }
    }

    private suspend fun verifyOriginals(
        journal: PersonalJournal, command: ImportReview.Commit<PersonalItem>, current: Map<UUID, PersonalRecord>,
    ) {
        for (item in command.items) {
            val ref = item.value.fact.ref
            requireWritable(ref)
            if (item.value.fact is PersonalEntry) require(current[item.id]?.revision == 1L) { "Record changed" }
            val originals = journal.originals[command.session.id to ref.orderKey].orEmpty()
            val live = db.financeDao().connected(space.id, ref.orderKey)
            require(originals.all { it.live == true } && originals.toSet() == live.toSet()) { "Links changed" }
            item.value.links.forEach { requireWritable(it) }
        }
    }

    suspend fun undo(expected: PersonalReceipt): PersonalReceipt = db.withTransaction {
        val journal = journal()
        val id = expected.session.id
        val stored = requireNotNull(journal.receipt(id))
        require(stored == expected && stored.undoneAt == null) { "Receipt changed" }
        val receipt = journal.receipts.getValue(id)
        val current = current()
        val versions = receipt.command.items.associate { item ->
            val row = current[item.id]
            item.id to ImportReview.Current(row?.revision ?: 1L, row?.active ?: (item.value.fact is PersonalMeasurement))
        }
        space.importReview(current).undo(receipt, versions) { removing ->
            require(current.values.none { it.entry.id !in removing && it.entry.detail.parent?.id in removing }) {
                "Another record depends on this batch"
            }
        }
        verifyOriginals(journal, receipt.command, current)
        for (item in receipt.command.items) {
            val ref = item.value.fact.ref
            for (edge in journal.originals[id to ref.orderKey].orEmpty()) {
                links.unlink(ref, parseRecordId(edge.secondKey), edge.id)
            }
        }
        // A single conditional tombstone removes the whole batch from both active projections.
        val now = System.currentTimeMillis()
        check(dao.reverse(space.id, id, now) == 1)
        stored.copy(undoneAt = now)
    }
}
