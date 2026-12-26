package com.unravel.lifelab.nativeapp

import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomMetricsTest {
    private val id = UUID(0L, 1L)
    private val space = UUID(0L, 2L)
    private val observationId = UUID(0L, 3L)
    private val date = LocalDate.of(2026, 12, 26)
    private fun metric(spec: MetricSpec) = MetricDefinition(id, space, "Custom", spec)
    private fun MetricDefinition.record(value: MetricValue?, expected: Int = version) =
        observe(observationId, expected, value, date, "Manual")
    private fun invalid(block: () -> Unit) {
        assertThrows(IllegalArgumentException::class.java) { block() }
    }

    @Test fun missingIsNotZeroAndUnpinnedIsValid() {
        val metric = metric(MetricSpec.Numeric(null))
        assertFalse(metric.visibleOnOverview)
        assertNull(metric.record(null))
        val zero = MetricValue.Numeric(BigDecimal.ZERO, null)
        assertEquals(zero, metric.record(zero)!!.value)
    }

    @Test fun exactSignedDecimalAndProvenanceSurviveWithoutConversion() {
        val metric = metric(MetricSpec.Numeric("m"))
        val value = MetricValue.Numeric(BigDecimal("-9007199254740993.012300"), "m")
        val row = metric.record(value)!!
        assertEquals(value, row.value)
        assertEquals(observationId, row.id)
        assertEquals(id, row.definition.id)
        assertEquals(space, row.definition.spaceId)
        assertEquals(date, row.observedOn)
        assertEquals("Manual", row.source)
        invalid { metric.observe(observationId, 1, value, date, " ") }
    }

    @Test fun numericUnitIsExplicitAndNeverInferred() {
        val metric = metric(MetricSpec.Numeric("kg"))
        for (unit in listOf("g", "KG", null)) {
            invalid { metric.record(MetricValue.Numeric(BigDecimal.ONE, unit)) }
        }
        invalid { metric(MetricSpec.Numeric(null)).record(MetricValue.Numeric(BigDecimal.ONE, "kg")) }
        invalid { metric(MetricSpec.Numeric(" ")) }
    }

    @Test fun pairRequiresTwoNamedComponentsInOneUnit() {
        val metric = metric(MetricSpec.Pair("Systolic", "Diastolic", "mmHg"))
        val pair = MetricValue.Pair(BigDecimal("120"), BigDecimal("80"), "mmHg")
        assertEquals(pair, metric.record(pair)!!.value)
        invalid { metric.record(pair.copy(unit = "Pa")) }
        invalid { metric.record(MetricValue.Numeric(pair.first, pair.unit)) }
        invalid { metric(MetricSpec.Pair("Same", "Same", "mmHg")) }
        invalid { metric(MetricSpec.Pair("", "Second", "mmHg")) }
        invalid { metric(MetricSpec.Pair("First", "Second", "")) }
    }

    @Test fun durationIsWholeNonnegativeMinutes() {
        val metric = metric(MetricSpec.Minutes)
        for (count in listOf(0L, 440L)) {
            val value = MetricValue.Minutes(count)
            assertEquals(value, metric.record(value)!!.value)
        }
        invalid { metric.record(MetricValue.Minutes(-1)) }
        invalid { metric.record(MetricValue.Numeric(BigDecimal("1.5"), "min")) }
    }

    @Test fun textDoesNotBecomeAnInferredMeasurement() {
        val value = MetricValue.Text(" 72 · unknown unit ")
        val metric = metric(MetricSpec.Text)
        assertEquals(value, metric.record(value)!!.value)
        invalid { metric.record(MetricValue.Text("  ")) }
        invalid { metric(MetricSpec.Numeric(null)).record(value) }
        invalid { metric.record(MetricValue.Ordinal("Calm")) }
    }

    @Test fun ordinalUsesDeclaredLabelsAndDefensivelySnapshotsOptions() {
        val labels = mutableListOf("Low", "Medium", "High")
        val scale = MetricSpec.Ordinal(labels)
        val metric = metric(scale)
        labels.clear()
        assertEquals(listOf("Low", "Medium", "High"), scale.options)
        assertThrows(UnsupportedOperationException::class.java) {
            (scale.options as MutableList<String>).clear()
        }
        val value = MetricValue.Ordinal("Medium")
        assertEquals(value, metric.record(value)!!.value)
        invalid { metric.record(MetricValue.Ordinal("Unknown")) }
        invalid { metric.record(MetricValue.Numeric(BigDecimal.ONE, null)) }
    }

    @Test fun ordinalRejectsMissingOrAmbiguousScale() {
        for (labels in listOf(emptyList(), listOf("Low", " "), listOf("Low", "Low"))) {
            invalid { metric(MetricSpec.Ordinal(labels)) }
        }
    }

    @Test fun revisedUnitsAndTypesDoNotReinterpretHistoryOrAcceptStaleInput() {
        val metric = metric(MetricSpec.Numeric("kg"))
        val old = metric.record(MetricValue.Numeric(BigDecimal.ONE, "kg"))!!
        val grams = metric.revise(MetricSpec.Numeric("g"))
        val text = grams.revise(MetricSpec.Text)
        assertEquals(1, old.definition.version)
        assertEquals(MetricSpec.Numeric("kg"), old.definition.spec)
        assertEquals(2, grams.version)
        assertEquals(3, text.version)
        assertEquals(id, text.id)
        assertEquals(space, text.spaceId)
        invalid { grams.record(MetricValue.Numeric(BigDecimal.ONE, "g"), 1) }
        invalid { grams.record(old.value) }
        invalid { text.record(old.value) }
    }

    @Test fun changedOrdinalOrderCreatesVersionEvenWithSameLabels() {
        val metric = metric(MetricSpec.Ordinal(listOf("Low", "High")))
        val same = metric.revise(MetricSpec.Ordinal(listOf("Low", "High")))
        assertEquals(1, same.version)
        val revised = same.revise(MetricSpec.Ordinal(listOf("High", "Low")))
        assertEquals(2, revised.version)
        invalid { revised.record(MetricValue.Ordinal("High"), 1) }
    }

    @Test fun displayAndArchiveNeverRewriteMeasurementsOrPinByDefault() {
        val initial = metric(MetricSpec.Minutes)
        val row = initial.record(MetricValue.Minutes(440))!!
        val pinned = initial.display("Sleep", 0)
        assertTrue(pinned.visibleOnOverview)
        val hidden = pinned.archive(true)
        assertFalse(hidden.visibleOnOverview)
        invalid { hidden.record(MetricValue.Minutes(0)) }
        val restored = hidden.archive(false)
        assertTrue(restored.visibleOnOverview)
        val unpinned = restored.display("Rest", null)
        assertFalse(unpinned.visibleOnOverview)
        assertEquals(1, unpinned.version)
        assertNull(row.definition.pinOrder)
        assertFalse(row.definition.archived)
        assertEquals(MetricValue.Minutes(440), row.value)
    }

    @Test fun invalidMetadataAndVersionOverflowFailClosed() {
        invalid { MetricDefinition(id, space, " ", MetricSpec.Text) }
        invalid { MetricDefinition(id, space, "Data", MetricSpec.Text, version = 0) }
        invalid { metric(MetricSpec.Text).display("Data", -1) }
        val last = MetricDefinition(id, space, "Data", MetricSpec.Text, version = Int.MAX_VALUE)
        assertThrows(ArithmeticException::class.java) { last.revise(MetricSpec.Minutes) }
    }

    @Test fun competingRevisionsCannotSwapPairMeaningOrDefinitionIdentity() {
        val original = metric(MetricSpec.Text)
        val spec = MetricSpec.Pair("Left", "Right", "cm")
        val a = original.revise(spec)
        val b = original.revise(MetricSpec.Pair("Right", "Left", "cm"))
        val reviewed = a.record(MetricValue.Pair(BigDecimal.TEN, BigDecimal.ONE, "cm"))!!
        assertEquals(a.version, b.version)
        a.display("New title", 0).validateForCommit(reviewed)
        invalid { b.validateForCommit(reviewed) }
        invalid { a.archive(true).validateForCommit(reviewed) }
        invalid { MetricDefinition(space, id, "Other", spec, a.version).validateForCommit(reviewed) }
    }
}
