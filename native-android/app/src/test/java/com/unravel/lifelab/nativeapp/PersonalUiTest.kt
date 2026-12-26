package com.unravel.lifelab.nativeapp

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

class PersonalUiTest {
    private val health = PersonalSpace.HEALTH
    private val mental = PersonalSpace.MENTAL
    private val active = LifecycleSnapshot(LifecycleState.ACTIVE, 0, null, null)
    private val invalid = IllegalArgumentException::class.java
    private val date = LocalDate.of(2024, 2, 29)
    private fun id(n: Long) = UUID(0, n)

    @Test fun originalWordingOptionalFieldsPrecisionAndIdsSurviveEditing() {
        val time = ObservedTime(date, "09:02:01.000", "UTC")
        val details = listOf(
            SymptomEpisode("  symptom\n", "", " left ", time, EpisodeStatus.UNKNOWN),
            SymptomUpdate(id(2), "  change "),
            Visit(" site ", " person ", " note "),
            DocumentedCondition(" verbatim? ", ConditionSource.DOCUMENT, "p. 3", " unclear "),
            MedicationLog(" name ", "0.00", "u", MedicationStatus.SKIPPED, id(3)),
            Event("  title "),
            EmotionObservation(EmotionLabels(listOf(EmotionLabel(id(4), "  Custom  "))), id(5),
                EmotionIntensity(BigDecimal("0.00"), EmotionScale(id(6), 3, "Other", BigDecimal.ZERO, BigDecimal.ONE))),
        )
        for (detail in details) {
            val entry = PersonalEntry(id(7), detail, " exact source ", time, " text\n")
            val fields = EntryFields.from(entry)
            assertEquals(entry, fields.entry(entry.id, detail.kind, detail.parent, entry))
            assertEquals("09:02:01.000", fields.observed.clock)
        }
        assertNull(ObservationFields().observed())
        assertEquals(ObservedTime(date), ObservationFields(day = date.toString()).observed())
        assertThrows(invalid) { ObservationFields(clock = "10:00").observed() }
        assertThrows(invalid) { ObservationFields("2023-02-29").observed() }
        assertThrows(invalid) { ObservationFields("2024-02-29", "11:63").observed() }
    }

    @Test fun updateRequiresItsEpisodeAndDateAndCannotBeMovedDuringEdit() {
        val kind = DomainRecordKind.SYMPTOM_UPDATE
        val episode = health.domain(DomainRecordKind.SYMPTOM_EPISODE, id(1))
        val fields = EntryFields(wording = "original")
        assertThrows(invalid) { fields.entry(id(2), kind, episode) }
        val dated = fields.copy(observed = ObservationFields(day = date.toString()))
        assertThrows(invalid) { dated.entry(id(2), kind, null) }
        val saved = dated.entry(id(2), kind, episode)
        assertEquals(episode, saved.detail.parent)
        assertThrows(invalid) { dated.entry(id(2), kind, episode.copy(id = id(3)), saved) }
        assertFalse(kind in health.createKinds())
        assertTrue(kind in RecordSection.SYMPTOMS.kinds(health))
    }

    @Test fun conditionRequiresExplicitAttributionAndMedicationDoesNotInferDose() {
        val fields = EntryFields(wording = " original? ")
        val kind = DomainRecordKind.DOCUMENTED_CONDITION
        assertThrows(invalid) { fields.entry(id(1), kind, null) }
        assertThrows(invalid) { fields.copy(attribution = ConditionSource.CLINICIAN).entry(id(1), kind, null) }
        assertEquals(DocumentedCondition(" original? ", ConditionSource.SELF_REPORTED),
            fields.copy(attribution = ConditionSource.SELF_REPORTED).entry(id(1), kind, null).detail)
        assertThrows(invalid) { fields.copy(unit = "mg").entry(id(1), DomainRecordKind.MEDICATION_LOG, null) }
        assertEquals(MedicationLog(" original? "), fields.entry(id(1), DomainRecordKind.MEDICATION_LOG, null).detail)
    }

    @Test fun checkInHasStableMultipleLabelsAndMissingIntensityIsDifferentFromZero() {
        val kind = DomainRecordKind.EMOTION_OBSERVATION
        val fields = EntryFields(custom = " mixed, text ").toggle(emotionOptions.first()).addCustom(emotionOptions)
        fun detail(f: EntryFields) = f.entry(id(1), kind, null).detail as EmotionObservation
        assertEquals(2, detail(fields).labels.values.size)
        assertEquals(" mixed, text ", fields.labels.last().name)
        assertEquals(fields.labels.last(), EntryFields(custom = " mixed, text ").addCustom(emptyList()).labels.single())
        assertNull(detail(fields.copy(intensity = "0")).intensity)
        assertThrows(invalid) { detail(fields.copy(useIntensity = true)) }
        assertThrows(invalid) { detail(fields.copy(useIntensity = true, intensity = "11")) }
        val explicit = detail(fields.copy(useIntensity = true, intensity = "0.0"))
        assertEquals(EmotionIntensity(BigDecimal("0.0"), personalIntensity), explicit.intensity)
        assertEquals(1, fields.toggle(emotionOptions.first()).labels.size)
        assertThrows(invalid) { detail(EntryFields()) }
    }

    @Test fun searchAndOrderKeepCreationSeparateFromObservationAndUndated() {
        val early = PersonalEntry(id(1), Visit(note = "sample"), "manual", ObservedTime(date))
        val recent = PersonalEntry(id(2), SymptomEpisode("  wording ", bodyLocation = "left"),
            "manual", ObservedTime(date.plusDays(1), "09:00"))
        val undated = PersonalEntry(id(3), MedicationLog("Test"), "manual")
        val rows = listOf(PersonalRecord(undated, 1, active, 3000, 3000),
            PersonalRecord(early, 1, active, 2000, 2000), PersonalRecord(recent, 1, active, 1000, 1000))
            .map { it.activity() }.inTimelineOrder()
        assertEquals(listOf(recent.ref, early.ref, undated.ref), rows.map { it.target })
        assertEquals(ActivityGroup.UNDATED, rows.last().group)
        assertNull(rows.last().observed)
        assertTrue(rows.last().caption.contains("Created"))
        assertTrue(rows.first().matches("Symptom episode", "LEFT"))
        assertFalse(rows.first().matches("Visit", "left"))
        assertTrue(rows[1].matches(null, "sample"))
    }

    @Test fun pickerPreservesPathsListNamesAndTaskStatusAndRejectsOrphans() {
        val folders = listOf(NoteFolder("a", "Root"), NoteFolder("b", "Leaf", "a"),
            NoteFolder("c", "Leaf", "a"), NoteFolder("o", "Lost", "missing"))
        val notes = listOf(Note(1, "page", "body", folderId = "b"), Note(2, "other", "", folderId = "o"))
        val page = personalNotes(notes, folders).single()
        assertTrue(page.caption.contains("Root / Leaf [b]"))
        assertTrue(page.matches(null, "BODY"))
        val lists = listOf(TaskList("x", "List"), TaskList("y", "List"))
        val tasks = listOf(Task(1, "done", status = StatusLogic.DONE, listId = "x"),
            Task(2, "open", status = StatusLogic.REVIEW), Task(3, "lost", listId = "missing"))
        val picked = personalTasks(tasks, lists)
        assertEquals(listOf(RecordId.Task(2), RecordId.Task(1)), picked.map { it.target })
        assertEquals(StatusLogic.DONE, picked.last().taskStatus)
        assertTrue(picked.last().caption.contains("List [x]"))
        assertEquals(StatusLogic.REVIEW, tasks[1].status)
    }

    @Test fun manualMetricTypesRequireRecordedUnitsCategoriesDatesAndComponents() {
        fun definition(fields: DefinitionFields) = fields.definition(mental, id(1), 2)
        val fields = DefinitionFields(name = " Measure ")
        assertThrows(invalid) { definition(fields) }
        val number = definition(fields.copy(unitless = true))
        assertNull(number.pinOrder)
        val blank = ReadingFields(day = date.toString())
        assertThrows(invalid) { blank.observation(id(2), number) }
        assertThrows(invalid) { ReadingFields(first = "12").observation(id(2), number) }
        val zero = blank.copy(first = "0.00").observation(id(2), number)
        assertEquals("0.00 unitless", zero.recordedValue())
        val pair = definition(fields.copy(type = MetricType.PAIR, unit = "u", first = "A", second = "B", pin = true))
        assertEquals(2, pair.pinOrder)
        assertThrows(invalid) { blank.copy(first = "2").observation(id(2), pair) }
        assertEquals("A 2 u · B 4 u", blank.copy(first = "2", second = "4").observation(id(2), pair).recordedValue())
        val ordinal = definition(fields.copy(type = MetricType.ORDINAL, choices = "A\nB"))
        assertThrows(invalid) { blank.copy(first = "1").observation(id(2), ordinal) }
        assertEquals("B", blank.copy(first = "B").observation(id(2), ordinal).recordedValue())
        val duration = definition(fields.copy(type = MetricType.DURATION))
        assertThrows(invalid) { blank.copy(first = "-1").observation(id(2), duration) }
        assertEquals("0 min", blank.copy(first = "0").observation(id(2), duration).recordedValue())
        val text = definition(fields.copy(type = MetricType.TEXT))
        assertEquals(" raw\n", blank.copy(first = " raw\n").observation(id(2), text).recordedValue())
    }

    @Test fun sparseMarksUseElapsedDaysAndNeverCombineVersionsOrRankCategories() {
        val def = MetricDefinition(id(1), health.id, "M", MetricSpec.Numeric("u"))
        fun row(day: Long, value: String, definition: MetricDefinition = def) =
            ReadingFields(date.plusDays(day).toString(), "source", value).observation(id(day + 2), definition)
        val rows = listOf(row(0, "4"), row(1, "0"), row(4, "8"))
        val marks = historyMarks(rows)
        assertEquals(listOf(0f, .25f, 1f), marks.map { it.x })
        assertEquals(listOf(.5f, 1f, 0f), marks.map { it.y })
        val next = def.revise(MetricSpec.Ordinal(listOf("A", "B")))
        val recent = listOf(row(5, "A", next), row(7, "B", next))
        assertThrows(invalid) { historyMarks(rows + recent) }
        assertEquals(listOf(.5f, .5f), historyMarks(recent).map { it.y })
        assertTrue(MetricSnapshot(listOf(next), rows).latestFor(next).isEmpty())
        assertEquals(listOf(recent.last()), MetricSnapshot(listOf(next), rows + recent).latestFor(next))
        assertEquals("4 u", rows.first().recordedValue())
    }

    @Test fun fileApprovalIsExplicitAndSpaceScopedAndOpaque() {
        val file = RecordId.File("00:Mixed/Suffix")
        val files = mutableSetOf(file)
        val permission = health.filePermission(health.ref, files)
        files.clear()
        assertEquals(LinkAccess.LINKABLE, permission(health.id, file))
        assertEquals(LinkAccess.DENIED, permission(mental.id, file))
        assertEquals(LinkAccess.DENIED, permission(health.id, RecordId.File("00:mixed/suffix")))
        assertEquals(LinkAccess.DENIED, health.filePermission(health.ref, emptySet())(health.id, file))
        assertThrows(invalid) { health.filePermission(mental.ref, setOf(file)) }
    }
}
