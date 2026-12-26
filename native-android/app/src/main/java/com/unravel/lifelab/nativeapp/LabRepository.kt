package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction
import java.time.LocalDate
import java.util.UUID

internal val LAB_SPACE_ID: UUID = UUID.nameUUIDFromBytes("com.unravel.lifelab.test.native/lab".toByteArray())

internal data class LabExperimentView(
    val experiment: LabExperiment,
    val metricName: String,
    val metricSpec: MetricSpec,
    val conditionNames: Map<UUID, String>,
    val sessions: List<LabSession>,
    val summary: LabSummary,
    val finishedNoteId: Long?,
)

private class LabRollback(val outcome: FinishOutcome) : RuntimeException()

internal class LabRepository(private val db: LifeDatabase, val spaceId: UUID) {
    private val dao = db.labDao()
    private val metricDao = db.metricDao()

    private suspend fun versions() = metricDao.versions(spaceId).associateBy { it.id to it.version }

    private fun MetricVersion.def(): MetricDefinition {
        require(spaceId == this@LabRepository.spaceId)
        return definition()
    }

    private fun noteUuid(id: Long) = UUID(0L, id)

    suspend fun createMetric(name: String, unit: String?, minutes: Boolean) = db.withTransaction {
        val label = name.trim()
        require(label.isNotBlank()) { "Metric name is required" }
        require(supportedMetrics().none { it.name.equals(label, ignoreCase = true) }) { "Choose the existing metric" }
        val spec = if (minutes) MetricSpec.Minutes else MetricSpec.Numeric(unit?.trim()?.ifEmpty { null })
        MetricRepository(db, spaceId).saveDefinition(MetricDefinition(UUID.randomUUID(), spaceId, label, spec))
    }

    suspend fun supportedMetrics(): List<MetricDefinition> {
        val vs = versions()
        return metricDao.displays(spaceId).mapNotNull { d ->
            vs[d.id to d.version]?.def()
                ?.display(d.name, d.pinOrder, MetricIcon.valueOf(d.icon), MetricOverview.valueOf(d.overview))
                ?.archive(d.archived)
        }.filter { !it.archived && (it.spec is MetricSpec.Numeric || it.spec is MetricSpec.Minutes) }
            .sortedBy { it.name.lowercase() }
    }

    suspend fun experiments(): List<LabExperimentView> = db.withTransaction {
        val vs = versions()
        dao.experiments(spaceId).map { r -> buildView(r, vs) }
    }

    private suspend fun buildView(r: LabExperimentRow, vs: Map<Pair<UUID, Int>, MetricVersion>): LabExperimentView {
        val e = r.toDomain()
        val d = vs[e.metricId to e.metricVersion]?.def() ?: error("Metric version unavailable")
        val all = dao.sessions(spaceId, e.id).map { it.toDomain(vs) }
        val current = all.groupBy { it.id }.values.map { it.maxBy { s -> s.revision } }
            .sortedWith(compareBy<LabSession> { it.observedOn }.thenBy { it.id })
        return LabExperimentView(e, d.name, d.spec, r.names(), current, aggregate(e, all), r.noteId)
    }

    suspend fun createExperiment(
        question: String,
        design: LabDesign,
        conditionAName: String,
        conditionBName: String?,
        metricId: UUID,
        metricVersion: Int,
    ): LabExperiment = db.withTransaction {
        val title = question.trim()
        require(title.isNotEmpty()) { "Question is required" }
        val d = versions()[metricId to metricVersion]?.def() ?: error("Metric version unavailable")
        require(supportedMetrics().any { it.id == metricId && it.version == metricVersion }) { "Choose an active numeric or minutes metric" }
        val a = conditionAName.trim().ifEmpty { "A" }
        val b = if (design is LabDesign.Compare) conditionBName?.trim()?.ifEmpty { "B" } ?: "B" else null
        if (design is LabDesign.Compare) require(a != b) { "A and B names must differ" }
        val now = System.currentTimeMillis()
        val e = LabExperiment(UUID.randomUUID(), spaceId, title, design, metricId, metricVersion, LabStatus.Active, 0)
        check(dao.insertExperiment(e.toRow(a, b, now, now, null, null)) != -1L) { "Could not create experiment" }
        e
    }

    suspend fun saveReading(experimentId: UUID, draft: LabSessionDraft): SaveResult = db.withTransaction {
        val er = dao.latestExperiment(spaceId, experimentId)
            ?: return@withTransaction SaveResult.Rejected(LabError.NOT_FOUND)
        val e = er.toDomain()
        if (e.status != LabStatus.Active) return@withTransaction SaveResult.Rejected(LabError.ALREADY_FINISHED)
        val vs = versions()
        val d = vs[e.metricId to e.metricVersion]?.def()
            ?: return@withTransaction SaveResult.Rejected(LabError.METRIC_MISMATCH)
        val existing = try {
            dao.latestSession(spaceId, draft.id)?.toDomain(vs)
        } catch (_: Exception) {
            return@withTransaction SaveResult.Rejected(LabError.METRIC_MISMATCH)
        }
        val adapter = PreloadedSessionAdapter(existing)
        val result = saveSession(draft, e, d, adapter)
        if (result is SaveResult.Saved && result.written) {
            val pending = adapter.pending ?: return@withTransaction SaveResult.Rejected(LabError.FAILED)
            if (dao.insertSession(pending.toRow()) == -1L) {
                return@withTransaction SaveResult.Rejected(LabError.CONFLICT)
            }
            SaveResult.Saved(pending, true)
        } else result
    }

    suspend fun finishExperiment(
        experimentId: UUID,
        expectedRevision: Long,
        finishedOn: LocalDate,
        noteTitle: String,
        noteBody: String,
        requestId: UUID,
    ): FinishOutcome {
        return try {
            db.withTransaction {
                val row = dao.latestExperiment(spaceId, experimentId)
                    ?: return@withTransaction FinishOutcome.Rejected(LabError.NOT_FOUND)
                if (row.status == "FINISHED") {
                    val nid = row.noteId
                    if (nid != null && row.finishRequestId == requestId) {
                        return@withTransaction FinishOutcome.Committed(row.toDomain(), noteUuid(nid), true)
                    }
                    return@withTransaction FinishOutcome.Rejected(LabError.ALREADY_FINISHED)
                }
                val e = row.toDomain()
                val note = LabNoteIntent(noteTitle.trim(), noteBody.trim())
                val token = when (val r = finishIntent(
                    e, requestId, expectedRevision, finishedOn, note,
                    listOf(LabLinkRef(LabLinkKind.NOTE, requestId)),
                )) {
                    is FinishIntentResult.Rejected -> return@withTransaction FinishOutcome.Rejected(r.error)
                    is FinishIntentResult.Ready -> r.intent
                }
                val now = System.currentTimeMillis()
                val noteId = db.noteDao().insert(Note(title = token.note.title, body = token.note.body, updatedAt = now))
                if (noteId <= 0L) throw LabRollback(FinishOutcome.Rejected(LabError.FAILED))
                val nu = noteUuid(noteId)
                val intent = token.copy(links = listOf(LabLinkRef(LabLinkKind.NOTE, nu)))
                val staged = commitFinish(intent, PreloadedFinishAdapter(e, intent, nu))
                if (staged is FinishOutcome.Rejected) throw LabRollback(staged)
                val finished = e.copy(status = LabStatus.Finished(intent.finishedOn, nu), revision = intent.expectedRevision + 1)
                val fr = row.copy(
                    revision = finished.revision,
                    status = "FINISHED",
                    finishedOn = intent.finishedOn.toEpochDay(),
                    noteId = noteId,
                    finishRequestId = intent.requestId,
                    updatedAt = now,
                )
                if (dao.insertExperiment(fr) == -1L) throw LabRollback(FinishOutcome.Rejected(LabError.CONFLICT))
                FinishOutcome.Committed(finished, nu, false)
            }
        } catch (x: LabRollback) {
            x.outcome
        }
    }

    private fun LabExperimentRow.toDomain(): LabExperiment {
        val design = if (designKind == "COMPARE") {
            LabDesign.Compare(conditionAId, conditionBId ?: error("Missing B"))
        } else {
            LabDesign.Observe(conditionAId)
        }
        val st = if (status == "FINISHED") {
            LabStatus.Finished(LocalDate.ofEpochDay(finishedOn ?: error("Missing date")),  noteUuid(noteId ?: error("Missing note")))
        } else LabStatus.Active
        return LabExperiment(id, spaceId, question, design, metricId, metricVersion, st, revision)
    }

    private fun LabExperimentRow.names() = linkedMapOf<UUID, String>().apply {
        put(conditionAId, conditionAName)
        conditionBId?.let { put(it, conditionBName ?: "B") }
    }

    private fun LabExperiment.toRow(
        a: String,
        b: String?,
        created: Long,
        updated: Long,
        noteId: Long?,
        req: UUID?,
    ): LabExperimentRow {
        val fin = status as? LabStatus.Finished
        return LabExperimentRow(
            spaceId, id, revision, question,
            if (design is LabDesign.Compare) "COMPARE" else "OBSERVE",
            design.conditions.first(), a,
            (design as? LabDesign.Compare)?.conditionB, b,
            metricId, metricVersion,
            if (fin != null) "FINISHED" else "ACTIVE",
            fin?.finishedOn?.toEpochDay(), noteId, req, created, updated,
        )
    }

    private fun LabSessionRow.toDomain(vs: Map<Pair<UUID, Int>, MetricVersion>): LabSession {
        val d = vs[snapshotMetricId to snapshotVersion]?.def() ?: error("Session metric version unavailable")
        val value = valueText?.let { t ->
            when (val s = d.spec) {
                is MetricSpec.Numeric -> MetricValue.Numeric(t.toBigDecimal(), s.unit)
                MetricSpec.Minutes -> MetricValue.Minutes(t.toLong())
                else -> error("Unsupported Lab metric")
            }
        }
        val obs = if (observationId == null) {
            if (value != null) error("Observation id missing")
            null
        } else {
            if (value == null) error("Observation value missing")
            MetricObservation(observationId, d, value, observedOn, source)
        }
        return LabSession(id, experimentId, spaceId, observedOn, conditionId, source, notes, d, obs, revision)
    }

    private fun LabSession.toRow(): LabSessionRow {
        val vt = when (val v = observation?.value) {
            null -> null
            is MetricValue.Numeric -> v.number.toString()
            is MetricValue.Minutes -> v.count.toString()
            else -> error("Unsupported Lab value")
        }
        return LabSessionRow(
            spaceId, id, experimentId, revision, observedOn, conditionId, source, notes,
            snapshot.id, snapshot.version, observation?.id, vt,
        )
    }

    private class PreloadedSessionAdapter(private val existing: LabSession?) : LabSessionAdapter {
        var pending: LabSession? = null
        override fun read(spaceId: UUID, sessionId: UUID): LabSession? = existing
        override fun insert(session: LabSession): LabWrite { pending = session; return LabWrite.WRITTEN }
        override fun compareAndSet(session: LabSession, expectedRevision: Long): LabWrite { pending = session; return LabWrite.WRITTEN }
    }

    private class PreloadedFinishAdapter(
        private val e: LabExperiment,
        private val intent: LabFinishIntent,
        private val nu: UUID,
    ) : LabFinishAdapter {
        override fun commit(intent: LabFinishIntent): FinishOutcome {
            if (intent != this.intent) return FinishOutcome.Rejected(LabError.FAILED)
            if (e.status != LabStatus.Active) return FinishOutcome.Rejected(LabError.ALREADY_FINISHED)
            if (intent.expectedRevision != e.revision) return FinishOutcome.Rejected(LabError.STALE_REVISION)
            if (intent.note.title.isBlank() || intent.note.body.isBlank()) return FinishOutcome.Rejected(LabError.MISSING_NOTE)
            if (intent.links.isEmpty()) return FinishOutcome.Rejected(LabError.MISSING_LINKS)
            return FinishOutcome.Committed(
                e.copy(status = LabStatus.Finished(intent.finishedOn, nu), revision = intent.expectedRevision + 1),
                nu,
                false,
            )
        }
        override fun undoIntent(requestId: UUID) = false
    }
}
