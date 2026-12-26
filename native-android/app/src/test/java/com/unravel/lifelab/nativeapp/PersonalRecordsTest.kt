package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.ImportReview.Draft
import com.unravel.lifelab.nativeapp.ImportReview.Session
import com.unravel.lifelab.nativeapp.ImportReview.Source
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

class PersonalRecordsTest {
    private fun id(n: Long) = UUID(0, n)
    private val day = LocalDate.of(1969, 12, 31)
    private val observed = ObservedTime(day, "09:03:00.000", "UTC")
    private val health = PersonalSpace.HEALTH
    private val session = Session(id(1), health.id, health.name, Source.STRUCTURED, "fixture")
    private val active = LifecycleSnapshot(LifecycleState.ACTIVE, 0, null, null)
    private val episode = PersonalEntry(id(2), SymptomEpisode("mild headache"), "original")
    private val update = PersonalEntry(id(3), SymptomUpdate(episode.id, "eased afternoon"), "original")
    private val scale = EmotionScale(id(4), 2, "Custom", BigDecimal.ZERO, BigDecimal.TEN)
    private val invalid = IllegalArgumentException::class.java

    @Test fun allKindsRoundTripExactWordsTimesAndAbsentFields() {
        val details = listOf(
            SymptomEpisode("  label ", "mild", "left", ObservedTime(day, "14:00"), EpisodeStatus.RESOLVED),
            SymptomUpdate(episode.id, "  eased\n"),
            Visit("  Clinic  ", "A", "‘original’\n"),
            DocumentedCondition(" wording? ", ConditionSource.DOCUMENT, "page 1", "as recorded"),
            DocumentedCondition("self", ConditionSource.SELF_REPORTED),
            MedicationLog("Name", "0.50", "units", MedicationStatus.SKIPPED, id(6)),
            Event("  Event "),
            EmotionObservation(EmotionLabels(listOf(EmotionLabel(id(5), "custom")))),
        )
        for (detail in details) {
            val entry = PersonalEntry(id(10), detail, " exact source ", observed, "  context\n")
            val record = PersonalRecord(entry, 3, active, 100, 200)
            assertEquals(record, record.stored().record())
            assertEquals(-1L, record.stored().observedDay)
            assertEquals(entry.ref, parseRecordId(entry.ref.orderKey))
        }
        val undated = PersonalRecord(update, 1, active, 100, 100).stored()
        assertNull(undated.observedDay)
        assertNull(undated.record().entry.observed)
        assertThrows(invalid) { undated.copy(parentId = null).record() }
        assertThrows(IllegalStateException::class.java) { undated.copy(spaceId = PersonalSpace.MENTAL.id).record() }
    }

    @Test fun labelsAreFrozenAndScalesDistinguishMissingFromZero() {
        val list = mutableListOf(EmotionLabel(id(11), "custom, \"A\""), EmotionLabel(id(12), " B\n"))
        val labels = EmotionLabels(list)
        list.clear()
        val zero = EmotionIntensity(BigDecimal("0.00"), scale)
        val emotion = EmotionObservation(labels, id(8), zero)
        val entry = PersonalEntry(id(9), emotion, "manual", ObservedTime(day))
        val row = PersonalRecord(entry, 1, active, 100, 101).stored()
        assertEquals("0.00", row.intensity)
        assertEquals(entry, row.record().entry)
        assertEquals(2, labels.values.size)
        assertNotEquals(emotion, emotion.copy(intensity = null))
        assertThrows(invalid) { EmotionLabels(labels.values + labels.values) }
        assertThrows(invalid) { EmotionLabels(emptyList()) }
        assertThrows(invalid) { EmotionIntensity(BigDecimal("-1"), scale) }
        assertThrows(invalid) { validateScales(listOf(scale, scale.copy(maximum = BigDecimal.ONE))) }
        validateScales(listOf(scale, scale.copy(version = 3, maximum = BigDecimal.ONE)))
    }

    @Test fun invalidPrecisionMissingAttributionAndUnspecifiedUnitsCannotBecomeFacts() {
        assertThrows(invalid) { ObservedTime(day, "09") }
        assertThrows(invalid) { ObservedTime(day, "09:75") }
        assertThrows(invalid) { ObservedTime(day, "09:00", "No/SuchZone") }
        assertThrows(invalid) { DocumentedCondition("text", ConditionSource.CLINICIAN) }
        assertThrows(invalid) { MedicationLog("name", unit = "u") }
        assertThrows(invalid) { episode.copy(source = "  ") }
        val dimensionless = MetricDefinition(id(10), health.id, "Number", MetricSpec.Numeric(null))
        val reading = dimensionless.observe(id(11), 1, MetricValue.Numeric(BigDecimal("72"), null), day, "fixture")
        assertThrows(invalid) { PersonalMeasurement.from(requireNotNull(reading)) }
    }

    @Test fun explicitFileMappingPreservesStableSourceAndRequiresSelectionOfEpisode() {
        val text = "key,original\r\n001,mild headache\r\n002,eased afternoon\r\n003,72"
        val table = ReviewFiles.parse(text.toByteArray(), Source.CSV).single()
        val drafts = table.personalDrafts(0) { fields ->
            when (fields["key"]) {
                "001" -> episode.copy(source = fields.getValue("original"))
                "002" -> update.copy(source = fields.getValue("original"))
                else -> null
            }
        }
        val adapter = health.importReview(emptyMap(), setOf(episode.id, update.id))
        val preview = adapter.review(session.copy(source = table.source, fileHash = table.digest), drafts)
        assertEquals("001", preview.rows.first().externalId)
        assertNotNull(preview.rows.last().error)
        assertNull(adapter.confirm(preview, setOf("1", "2"), false))
        assertThrows(invalid) { adapter.confirm(preview, setOf("3"), true) }
        fun plan(keys: Set<String>) = adapter.plan(requireNotNull(adapter.confirm(preview, keys, true)), emptyList()) {
            validateDependencies(it, emptyMap())
        }
        assertThrows(invalid) { plan(setOf("2")) }
        assertTrue(plan(setOf("1", "2")) is ImportReview.Ready)
    }

    @Test fun existingParentMustStillMatchTypeOwnerAndDisplayedRevision() {
        val record = PersonalRecord(episode, 2, active, 100, 101)
        val current = mapOf(episode.id to record)
        val links = mutableSetOf<RecordId>(RecordId.Note(1))
        val drafts = listOf(Draft("update", PersonalDraft(update, links)))
        val preview = health.importReview(current).review(session, drafts)
        links.clear()
        val selected = listOf(requireNotNull(preview.rows.single().value))
        assertEquals(setOf(RecordId.Note(1)), selected.single().links)
        validateDependencies(selected, current)
        assertThrows(invalid) { validateDependencies(selected, mapOf(episode.id to record.copy(revision = 3))) }
        val visit = record.copy(entry = episode.copy(detail = Visit(note = "visit")))
        assertThrows(invalid) { validateDependencies(selected, mapOf(episode.id to visit)) }
        assertNotNull(health.importReview(emptyMap()).review(session, drafts).rows.single().error)
        assertNotEquals(health.id, PersonalSpace.MENTAL.id)
        val event = episode.copy(detail = Event("event"))
        assertNotNull(health.importReview(current).review(session, listOf(Draft("event", PersonalDraft(event)))).rows.single().error)
    }
}
