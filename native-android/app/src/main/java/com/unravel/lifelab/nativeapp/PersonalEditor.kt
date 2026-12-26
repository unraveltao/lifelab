package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.map

@Composable
internal fun PersonalEditor(state: PersonalState, page: PersonalPage.Edit) {
    val fields = page.fields
    val enabled = !state.busy
    val kind = page.kind
    val episode = kind == DomainRecordKind.SYMPTOM_EPISODE
    val update = kind == DomainRecordKind.SYMPTOM_UPDATE
    fun set(next: EntryFields) {
        page.fields = next
        state.error = null
    }
    PaperColumn {
        page.old?.let { FinanceCaption("Editing revision ${it.revision} · Created ${recordedTimestamp(it.createdAt)}") }
        if (update) page.parent?.let { FinanceCaption("Original episode · ${it.entry.title} · Revision ${it.revision}") }
        if (kind == DomainRecordKind.EMOTION_OBSERVATION || kind == DomainRecordKind.MEDICATION_LOG) {
            OptionalParent(state, page, if (kind == DomainRecordKind.EMOTION_OBSERVATION) DomainRecordKind.EVENT
                else DomainRecordKind.VISIT)
        }
        when (kind) {
            DomainRecordKind.SYMPTOM_EPISODE -> {
                PaperField("Symptom", fields.wording, enabled) { set(fields.copy(wording = it)) }
                FinanceHeading("Status")
                FinanceChoices(listOf<EpisodeStatus?>(null) + EpisodeStatus.entries, fields.status,
                    { it?.optionLabel() ?: "Unrecorded" }, enabled) { set(fields.copy(status = it)) }
                PaperField("Severity (optional)", fields.severity, enabled) { set(fields.copy(severity = it)) }
                PaperField("Body location (optional)", fields.location, enabled) { set(fields.copy(location = it)) }
            }
            DomainRecordKind.SYMPTOM_UPDATE ->
                PaperField("What changed?", fields.wording, enabled, 3) { set(fields.copy(wording = it)) }
            DomainRecordKind.VISIT -> {
                PaperField("Institution", fields.institution, enabled) { set(fields.copy(institution = it)) }
                PaperField("Clinician", fields.clinician, enabled) { set(fields.copy(clinician = it)) }
                PaperField("Visit note", fields.wording, enabled, 3) { set(fields.copy(wording = it)) }
            }
            DomainRecordKind.DOCUMENTED_CONDITION -> {
                PaperField("Original wording", fields.wording, enabled, 3) { set(fields.copy(wording = it)) }
                FinanceHeading("Attribution")
                FinanceChoices<ConditionSource?>(ConditionSource.entries, fields.attribution,
                    { requireNotNull(it).optionLabel() }, enabled) { set(fields.copy(attribution = it)) }
                PaperField(if (fields.attribution == ConditionSource.SELF_REPORTED) "Reference (optional)"
                    else "Document or clinician reference", fields.reference, enabled) { set(fields.copy(reference = it)) }
                PaperField("Uncertainty as recorded (optional)", fields.uncertainty, enabled, 2) {
                    set(fields.copy(uncertainty = it))
                }
            }
            DomainRecordKind.MEDICATION_LOG -> {
                PaperField("Medication name", fields.wording, enabled) { set(fields.copy(wording = it)) }
                PaperField("Recorded dose (optional)", fields.dose, enabled) { set(fields.copy(dose = it)) }
                PaperField("Recorded unit (optional)", fields.unit, enabled) { set(fields.copy(unit = it)) }
                FinanceHeading("Status")
                FinanceChoices(listOf<MedicationStatus?>(null) + MedicationStatus.entries, fields.medication,
                    { it?.optionLabel() ?: "Unrecorded" }, enabled) { set(fields.copy(medication = it)) }
            }
            DomainRecordKind.EVENT -> PaperField("Event title", fields.wording, enabled) { set(fields.copy(wording = it)) }
            DomainRecordKind.EMOTION_OBSERVATION -> EmotionFields(state, page, ::set)
            else -> error("Unsupported entry")
        }
        HorizontalDivider()
        ObservationEditor(if (episode) "Onset" else "Observation", fields.observed, enabled,
            required = update && (page.old == null || page.old.entry.observed != null)) { set(fields.copy(observed = it)) }
        if (episode) ObservationEditor("End", fields.end, enabled) { set(fields.copy(end = it)) }
        HorizontalDivider()
        PaperField("Context (optional)", fields.context, enabled, 3) { set(fields.copy(context = it)) }
        PaperField("Source", fields.source, enabled) { set(fields.copy(source = it)) }
        FinanceAction("Save", enabled) { state.save(page) }
    }
    page.repeat?.let { preview ->
        FinanceConfirm("Save another copy?", "A matching entry already exists. Save this as a separate record?",
            "Save another", { page.repeat = null }) { state.save(page, preview) }
    }
}

@Composable
private fun ObservationEditor(
    title: String, fields: ObservationFields, enabled: Boolean, required: Boolean = false,
    set: (ObservationFields) -> Unit,
) {
    FinanceHeading(title)
    PaperField(if (required) "Date · YYYY-MM-DD" else "Date · YYYY-MM-DD (optional)", fields.day, enabled) {
        set(fields.copy(day = it))
    }
    if (fields.day.isNotEmpty() || fields.clock.isNotEmpty() || fields.zone.isNotEmpty()) {
        PaperField("Time · HH:mm or HH:mm:ss (optional)", fields.clock, enabled) { set(fields.copy(clock = it)) }
        FinanceCaption("Seconds can include fractional digits. Leave the time blank for date only.")
        PaperField("Time zone or offset (optional)", fields.zone, enabled) { set(fields.copy(zone = it)) }
        if (!required) TextButton({ set(ObservationFields()) }, enabled = enabled) { Text("Clear date and time") }
    } else if (!required) FinanceCaption("Undated")
}

@Composable
private fun OptionalParent(state: PersonalState, page: PersonalPage.Edit, kind: DomainRecordKind) {
    var choosing by remember { mutableStateOf(false) }
    val label = kind.personalLabel()
    val parent = page.parent
    PersonalRow(parent?.entry?.title ?: "Link to ${if (kind == DomainRecordKind.EVENT) "an event" else "a visit"}",
        parent?.let { "$label · Revision ${it.revision}" } ?: "Optional", enabled = !state.busy) { choosing = true }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Related ${label.lowercase()}") },
        text = {
            FinanceRead(page, source = { state.repository(page.space).observe().map { rows ->
                rows.filter { it.entry.detail.kind == kind }.sortedByDescending { it.createdAt }
            } }) { rows ->
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (rows.isEmpty()) item { FinanceCaption("No active records available.") }
                    items(rows, key = { it.entry.id }) { row ->
                        PersonalRow(row.entry.title, row.activity().caption) {
                            page.parent = row
                            choosing = false
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ choosing = false }) { Text("Cancel") } },
        dismissButton = { if (parent != null) TextButton({ page.parent = null; choosing = false }) { Text("Remove link") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmotionFields(state: PersonalState, page: PersonalPage.Edit, set: (EntryFields) -> Unit) {
    val fields = page.fields
    val enabled = !state.busy
    FinanceHeading("Emotions")
    FinanceRead(page, source = { state.repository(page.space).observe().map { rows ->
        rows.flatMap { (it.entry.detail as? EmotionObservation)?.labels?.values.orEmpty() }
    } }) { previous ->
        val choices = emotionChoices(previous, fields.labels)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            choices.forEach { label ->
                key(label.id) {
                    val selected = fields.labels.any { it.id == label.id }
                    FilterChip(selected, { set(fields.toggle(label)) }, label = { Text(label.name) },
                        enabled = enabled, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
        }
        PaperField("Custom emotion", fields.custom, enabled) { set(fields.copy(custom = it)) }
        TextButton({
            try {
                set(fields.addCustom(choices))
            } catch (e: IllegalArgumentException) {
                state.error = e.message
            }
        }, enabled = enabled && fields.custom.isNotBlank()) { Text("Add label") }
    }
    PaperToggle("Record intensity", fields.useIntensity, enabled) { set(fields.copy(useIntensity = it)) }
    if (fields.useIntensity) {
        FinanceCaption(fields.scale.description())
        PaperField("Intensity", fields.intensity, enabled) { set(fields.copy(intensity = it)) }
    }
}

@Composable
internal fun EntryDetail(state: PersonalState, page: PersonalPage.Detail) {
    val repo = state.repository(page.space)
    FinanceRead(page, source = { repo.observe(page.lifecycle) }) { rows ->
        val row = rows.singleOrNull { it.entry.ref == page.ref }
        if (row == null) {
            Text("Record changed or unavailable. Go back to review the list.", Modifier.padding(16.dp))
            return@FinanceRead
        }
        val entry = row.entry
        val d = entry.detail
        val parent = rows.singleOrNull { it.entry.ref == d.parent }
        val children = rows.filter { it.entry.detail.parent == entry.ref }.map { it.activity() }.inTimelineOrder()
        PaperColumn {
            Text(entry.title, style = MaterialTheme.typography.headlineSmall)
            FinanceCaption(entry.observed?.let { (if (d is SymptomEpisode) "Onset " else "Observed ") + it.display() }
                ?: "Undated")
            FinanceCaption("Created ${recordedTimestamp(row.createdAt)} · Revision ${row.revision}")
            if (row.revision > 1) FinanceCaption("Changed ${recordedTimestamp(row.changedAt)}")
            if (row.active) {
                TextButton({ state.open(PersonalPage.Edit(page.space, d.kind, row, parent)) },
                    enabled = !state.busy && (d.parent == null || parent != null)) { Text("Edit record") }
            } else FinanceCaption(row.state.lifecycle.replaceFirstChar { it.uppercase() })
            HorizontalDivider()
            d.details().forEach { (key, value) -> DetailField(key, value) }
            entry.context?.let { DetailField("Context", it) }
            DetailField("Source", entry.source)
            if (row.active) {
                parent?.let { PersonalRow(it.entry.title, "Related ${it.entry.detail.kind.personalLabel().lowercase()}") {
                    state.follow(page.space, it.entry.ref)
                } }
                val child = when (d) {
                    is SymptomEpisode -> DomainRecordKind.SYMPTOM_UPDATE
                    is Visit -> DomainRecordKind.MEDICATION_LOG
                    is Event -> DomainRecordKind.EMOTION_OBSERVATION
                    else -> null
                }
                if (child != null) {
                    HorizontalDivider()
                    FinanceHeading(when (d) {
                        is SymptomEpisode -> "Updates"
                        is Visit -> "Medication logs"
                        else -> "Check-ins"
                    })
                    children.forEach { ActivityItem(state, page.space, it) }
                    OutlinedButton({ state.open(PersonalPage.Edit(page.space, child, originalParent = row)) },
                        enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Add ${child.personalLabel().lowercase()}")
                    }
                }
                RelatedSummary(state, page.space, entry.ref)
            }
            HorizontalDivider()
            RecordActions(state, row)
        }
    }
}

@Composable
internal fun DetailField(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun RecordActions(state: PersonalState, row: PersonalRecord) {
    var confirming by remember { mutableStateOf<Pair<PersonalRecord, LifecycleAction>?>(null) }
    val actions = when (row.state.lifecycle) {
        LifecycleState.ACTIVE -> listOf(LifecycleAction.ARCHIVE, LifecycleAction.TRASH)
        LifecycleState.ARCHIVED -> listOf(LifecycleAction.UNARCHIVE, LifecycleAction.TRASH)
        else -> listOf(LifecycleAction.RESTORE)
    }
    Row {
        actions.forEach { action ->
            TextButton({ confirming = row to action }, enabled = !state.busy) {
                Text(if (action == LifecycleAction.TRASH) "Move to Trash" else action.optionLabel())
            }
        }
    }
    confirming?.let { (expected, action) ->
        val label = if (action == LifecycleAction.TRASH) "Move to Trash" else action.optionLabel()
        val message = when (action) {
            LifecycleAction.TRASH, LifecycleAction.ARCHIVE ->
                "This hides the record and its dependent entries from active records. Linked notes, tasks and files stay in place."
            LifecycleAction.RESTORE -> "Return this record to ${expected.state.trashOrigin} records?"
            LifecycleAction.UNARCHIVE -> "Return this record to active records?"
        }
        FinanceConfirm("$label?", message, label, { confirming = null }) {
            confirming = null
            state.change(expected, action)
        }
    }
}
