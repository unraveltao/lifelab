package com.unravel.lifelab.nativeapp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

internal data class ActivityData(
    val sources: List<TimelineProjection.Source>,
    val coverageStart: LocalDate? = null,
)

internal class ActivitySourceRepository(
    private val db: LifeDatabase,
    private val finance: FinanceRepository,
    private val personal: PersonalState,
) {
    private data class PersonalBundle(
        val health: List<PersonalRecord>,
        val mental: List<PersonalRecord>,
        val healthMetrics: MetricSnapshot,
        val mentalMetrics: MetricSnapshot,
    )

    fun observe(includeArchived: Boolean): Flow<ActivityData> {
        val noteFlow = combine(db.noteDao().observeAll(), db.noteFolderDao().observeAll()) { list, folders ->
            val parents = CollectionLogic.eligibleFolders(folders).mapTo(hashSetOf()) { it.id }
            list.filter { note ->
                (note.lifecycle == LifecycleState.ACTIVE || includeArchived && note.lifecycle == LifecycleState.ARCHIVED) &&
                    (note.folderId == null || note.folderId in parents) &&
                    finance.links.access(RecordId.Note(note.id)).readable
            }.mapNotNull(::noteSource)
        }
        val taskFlow = combine(db.taskDao().observeAll(), db.taskListDao().observeAll()) { list, lists ->
            val parents = CollectionLogic.eligibleLists(lists).mapTo(hashSetOf()) { it.id }
            list.filter { task ->
                (task.lifecycle == LifecycleState.ACTIVE || includeArchived && task.lifecycle == LifecycleState.ARCHIVED) &&
                    (task.listId == null || task.listId in parents) &&
                    finance.links.access(RecordId.Task(task.id)).readable
            }.mapNotNull(::taskSource)
        }
        val fileFlow = db.storedFileDao().observeAll().map { list ->
            list.filter { finance.links.access(RecordId.File(it.id)).readable }.map(::fileSource)
        }
        val financeFlow = finance.observe().map { snapshot ->
            snapshot.posted.filter { finance.links.access(transactionRef(snapshot.spaceId, it.id)).readable }
                .map { financeSource(snapshot.spaceId, it) }
        }
        val healthFlow = personalRecordsFlow(PersonalSpace.HEALTH, includeArchived)
        val mentalFlow = personalRecordsFlow(PersonalSpace.MENTAL, includeArchived)
        val healthMetricsFlow = personal.repository(PersonalSpace.HEALTH).metrics.observe()
        val mentalMetricsFlow = personal.repository(PersonalSpace.MENTAL).metrics.observe()
        val personalFlow = combine(healthFlow, mentalFlow, healthMetricsFlow, mentalMetricsFlow) { h, m, hm, mm ->
            PersonalBundle(h, m, hm, mm)
        }
        return combine(noteFlow, taskFlow, fileFlow, financeFlow, personalFlow) { notes, tasks, files, money, bundle ->
            val sources = notes + tasks + files + money +
                bundle.health.mapNotNull { personalSource(PersonalSpace.HEALTH, it) } +
                bundle.mental.mapNotNull { personalSource(PersonalSpace.MENTAL, it) } +
                bundle.healthMetrics.visibleObservations().map { metricSource(PersonalSpace.HEALTH, it) } +
                bundle.mentalMetrics.visibleObservations().map { metricSource(PersonalSpace.MENTAL, it) }
            ActivityData(sources, coverageStart = null)
        }
    }

    private fun personalRecordsFlow(space: PersonalSpace, includeArchived: Boolean): Flow<List<PersonalRecord>> {
        val repository = personal.repository(space)
        val active = repository.observe(LifecycleState.ACTIVE)
        if (!includeArchived) return active
        return combine(active, repository.observe(LifecycleState.ARCHIVED)) { a, b -> a + b }
    }

    private fun lifecycle(raw: String): TimelineProjection.Lifecycle = when (raw) {
        LifecycleState.ACTIVE -> TimelineProjection.Lifecycle.ACTIVE
        LifecycleState.ARCHIVED -> TimelineProjection.Lifecycle.ARCHIVED
        else -> TimelineProjection.Lifecycle.TRASHED
    }

    private fun noteSource(note: Note): TimelineProjection.Source? {
        if (note.lifecycle == LifecycleState.TRASH) return null
        return TimelineProjection.Source(
            id = RecordId.Note(note.id),
            kind = TimelineProjection.Kind.NOTE,
            whenRecorded = TimelineProjection.Stamp.UnknownDate,
            provenance = "Note creation date unavailable",
            lifecycle = lifecycle(note.lifecycle),
        )
    }

    // Planned date is the canonical due when both planned and deadline exist; deadline is the fallback.
    private fun taskSource(task: Task): TimelineProjection.Source? {
        if (task.lifecycle == LifecycleState.TRASH) return null
        val done = task.status == StatusLogic.DONE
        val due = taskDue(task)
        val whenRecorded = TimelineProjection.Stamp.UnknownDate
        return TimelineProjection.Source(
            id = RecordId.Task(task.id),
            kind = TimelineProjection.Kind.TASK,
            whenRecorded = whenRecorded,
            provenance = due?.second ?: "tasks.status",
            lifecycle = lifecycle(task.lifecycle),
            taskState = if (done) TimelineProjection.TaskState.COMPLETED else TimelineProjection.TaskState.OPEN,
            due = due?.first,
            completed = null,
        )
    }

    private fun taskDue(task: Task): Pair<TimelineProjection.Stamp, String>? {
        task.plannedDate?.let { raw ->
            dueStamp(raw, task.plannedTime)?.let { return it to "tasks.plannedDate" }
        }
        task.deadlineDate?.let { raw ->
            dueStamp(raw, task.deadlineTime)?.let { return it to "tasks.deadlineDate" }
        }
        return null
    }

    private fun dueStamp(rawDate: String, rawTime: String?): TimelineProjection.Stamp? {
        val date = runCatching { LocalDate.parse(rawDate) }.getOrNull() ?: return null
        val time = rawTime?.trim()?.takeIf { it.isNotEmpty() }
        if (time == null) return TimelineProjection.Stamp.UnknownTime(date)
        return runCatching {
            TimelineProjection.fromObserved(ObservedTime(date, time, null))
        }.getOrElse { TimelineProjection.Stamp.UnknownTime(date) }
    }

    private fun fileSource(file: StoredFile): TimelineProjection.Source =
        TimelineProjection.Source(
            id = RecordId.File(file.id),
            kind = TimelineProjection.Kind.FILE,
            whenRecorded = TimelineProjection.Stamp.Timed(Instant.ofEpochMilli(file.importedAt)),
            provenance = "stored_files.importedAt",
        )

    private fun financeSource(spaceId: UUID, entry: FinanceLedger.Entry): TimelineProjection.Source =
        TimelineProjection.Source(
            id = RecordId.Domain(DomainRecordKind.FINANCE_TRANSACTION, spaceId, entry.id),
            kind = TimelineProjection.Kind.FINANCE,
            whenRecorded = TimelineProjection.Stamp.AllDay(entry.effectiveDate),
            provenance = "finance_revisions.effectiveDate",
            finance = entry,
        )

    private fun personalSource(space: PersonalSpace, record: PersonalRecord): TimelineProjection.Source? {
        val life = lifecycle(record.state.lifecycle)
        if (life == TimelineProjection.Lifecycle.TRASHED) return null
        return TimelineProjection.Source(
            id = record.entry.ref,
            kind = if (space == PersonalSpace.HEALTH) TimelineProjection.Kind.HEALTH else TimelineProjection.Kind.MENTAL,
            whenRecorded = TimelineProjection.fromObserved(record.entry.observed),
            provenance = record.entry.source,
            lifecycle = life,
        )
    }

    private fun MetricSnapshot.visibleObservations(): List<MetricObservation> {
        val activeDefinitions = definitions.filterNot { it.archived }.mapTo(hashSetOf()) { it.id }
        return observations.filter { it.definition.id in activeDefinitions }
    }

    private fun metricSource(space: PersonalSpace, observation: MetricObservation): TimelineProjection.Source =
        TimelineProjection.Source(
            id = RecordId.Domain(DomainRecordKind.METRIC_OBSERVATION, observation.definition.spaceId, observation.id),
            kind = if (space == PersonalSpace.HEALTH) TimelineProjection.Kind.HEALTH else TimelineProjection.Kind.MENTAL,
            whenRecorded = TimelineProjection.fromObserved(ObservedTime(observation.observedOn)),
            provenance = observation.source,
        )
}

@Composable
internal fun rememberActivityData(
    db: LifeDatabase,
    finance: FinanceRepository,
    personal: PersonalState,
    includeArchived: Boolean,
): ActivityData? {
    val flow = remember(db, finance, personal, includeArchived) {
        ActivitySourceRepository(db, finance, personal).observe(includeArchived)
    }
    return flow.collectAsStateWithLifecycle(initialValue = null).value
}
