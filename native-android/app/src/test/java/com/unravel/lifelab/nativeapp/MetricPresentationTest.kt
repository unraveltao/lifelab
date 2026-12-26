package com.unravel.lifelab.nativeapp

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class MetricPresentationTest {
    private val day = LocalDate.of(2024, 3, 1)
    private val space = PersonalSpace.MENTAL
    private val id = UUID(10L, 1L)
    private val base = MetricDefinition(id, space.id, "  My measurement  ", MetricSpec.Minutes,
        version = 2, pinOrder = 8, icon = MetricIcon.TIME)

    @Test fun identicalImportedAndSuggestedLabelsUseOneChipAndKeepSelectedIdentities() {
        val preset = emotionOptions.first { it.name == "Calm" }
        val imported = EmotionLabel(UUID(8, 7), "Calm")
        val other = EmotionLabel(UUID(8, 8), " Calm ")
        val previous = listOf(imported, other)
        val offered = emotionChoices(previous, emptyList())
        assertEquals(imported, offered.single { it.name == "Calm" })
        assertTrue(other in offered)
        val editing = emotionChoices(previous, listOf(preset))
        assertEquals(preset, editing.single { it.name == "Calm" })
        assertEquals(setOf(preset, imported), emotionChoices(previous, listOf(preset, imported))
            .filter { it.name == "Calm" }.toSet())
    }

    @Test fun windowsIncludeLeapDayExcludeFutureAndKeepAllTimeAvailable() {
        assertTrue(ReadingWindow.WEEK.includes(day.minusDays(1), day))
        assertTrue(ReadingWindow.WEEK.includes(day.minusDays(6), day))
        assertFalse(ReadingWindow.WEEK.includes(day.minusDays(7), day))
        assertFalse(ReadingWindow.MONTH.includes(day.plusDays(1), day))
        assertTrue(ReadingWindow.QUARTER.includes(day.minusDays(89), day))
        assertTrue(ReadingWindow.ALL.includes(day.plusYears(3), day))
    }

    @Test fun editingEverySupportedTypeRoundTripsItsScaleWithoutAdvancingTheVersion() {
        for (spec in listOf(MetricSpec.Numeric(null), MetricSpec.Numeric("kg"),
            MetricSpec.Text, MetricSpec.Minutes, MetricSpec.Pair("First", "Second", "u"),
            MetricSpec.Ordinal(listOf("轻", "Mixed words", "重")))) {
            val original = base.revise(spec)
            val same = DefinitionFields.from(original).definition(space, id, 14, original)
            assertEquals(spec, same.spec)
            assertEquals(original.version, same.version)
            assertEquals(8, same.pinOrder)
            assertEquals(MetricIcon.TIME, same.icon)
            assertEquals(base.name, same.name)
        }
    }

    @Test fun presentationDoesNotReinterpretHistoryOrImposeAnOrderWithinTheDay() {
        val changed = DefinitionFields.from(base).copy(icon = MetricIcon.ENERGY, name = "Focus", pin = false)
            .definition(space, id, 3, base)
        assertNull(changed.pinOrder)
        assertEquals(base.version, changed.version)
        assertEquals(MetricIcon.ENERGY, changed.icon)
        val samples = listOf(0L, 30L).map { n ->
            MetricObservation(UUID(23L, n), base, MetricValue.Minutes(n), day, "User")
        }
        val snapshot = MetricSnapshot(listOf(changed), samples)
        assertEquals("2 readings · 2024-03-01", snapshot.overviewText(changed))
        assertEquals("2 recorded · v2", snapshot.overviewText(changed.display("Focus", null, overview = MetricOverview.COUNT)))
        val next = DefinitionFields.from(changed).copy(type = MetricType.NUMBER, unit = "h")
            .definition(space, id, 8, changed)
        assertEquals(3, next.version)
        assertEquals("No readings for v3", snapshot.overviewText(next))
        assertEquals(MetricValue.Minutes(0), samples.first().value)
        assertEquals(base.name, samples.first().definition.name)
    }
}
