package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.ImportReview.Source
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PersonalFileMapperTest {
    private val health = PersonalSpace.HEALTH
    private val mental = PersonalSpace.MENTAL
    private fun parse(body: String, source: Source = Source.CSV) =
        ReviewFiles.parse(body.trimIndent().toByteArray(), source).single()

    private fun map(table: ReviewTable, owner: PersonalSpace = health, metrics: List<MetricDefinition> = emptyList()): PersonalFileReview {
        val rows = table.mappedPersonalRows(table.headers.map(PersonalColumn::match))
        return PersonalFileMapper(owner, table.source, ReviewDate.ISO, table.date1904, metrics).prepare(rows)
    }

    @Test fun updateResolvesItsOriginalEpisodeEvenOutOfOrderAndUnknownMeasurementStaysInvalid() {
        val result = map(parse("""
            Type,Source ID,Parent ID,Text,Context,Value
            SYMPTOM_UPDATE,a2,a1,Eased in the afternoon,,
            SYMPTOM_EPISODE,a1,,"Mild headache, after travel",原文,
            METRIC,a3,,,,72
        """))
        val event = result.drafts[1].payload.fact as PersonalEntry
        assertEquals("Mild headache, after travel", event.title)
        assertEquals("原文", event.context)
        assertNull(event.observed)
        val change = result.drafts.first().payload.fact as PersonalEntry
        assertEquals(event.id, (change.detail as SymptomUpdate).episodeId)
        assertNull(result.drafts[2].payload.fact)
        assertEquals(setOf("3"), result.problems.keys)
    }

    @Test fun multipleLabelsDoNotRequireIntensityAndClockPrecisionIsNotExpanded() {
        val result = map(parse("""
            Type,Labels,Date,Time,Context
            EMOTION_OBSERVATION,Calm|好奇,2026-12-01,14:02,"  preserve  "
            EMOTION_OBSERVATION,Calm,,13:10,
            EMOTION_OBSERVATION,Calm|Calm,,,
        """), mental)
        val first = result.drafts.first().payload.fact as PersonalEntry
        assertEquals("14:02", first.observed?.time)
        assertNull(first.observed?.zone)
        assertEquals("  preserve  ", first.context)
        val detail = first.detail as EmotionObservation
        assertNull(detail.intensity)
        assertEquals(listOf("Calm", "好奇"), detail.labels.values.map { it.name })
        assertEquals(setOf("2", "3"), result.problems.keys)
    }

    @Test fun explicitlyScaledZeroIsNotAnOmittedValue() {
        val result = map(parse("""
            Type,Labels,Intensity,Scale,Version,Minimum,Maximum
            EMOTION_OBSERVATION,Peaceful,0.00,Energy,1,0,5
            EMOTION_OBSERVATION,Peaceful,2,,,,
            EMOTION_OBSERVATION,Peaceful,,Energy,1,0,5
            EMOTION_OBSERVATION,Peaceful,6,Energy,1,0,5
        """), mental)
        val row = result.drafts.first().payload.fact as PersonalEntry
        assertEquals(BigDecimal("0.00"), (row.detail as EmotionObservation).intensity?.value)
        assertEquals(setOf("2", "3", "4"), result.problems.keys)
    }

    @Test fun structuredFactsRequireExplicitSourceVersionDomainAndAttribution() {
        val table = parse("""
            [
              {"schemaVersion":1,"domain":"HEALTH","kind":"VISIT","source":"Diary","sourceId":"v","text":"Original"},
              {"schemaVersion":1,"domain":"MENTAL","kind":"VISIT","source":"Diary","sourceId":"w","text":"Wrong owner"},
              {"schemaVersion":2,"domain":"HEALTH","kind":"VISIT","source":"Diary","sourceId":"x","text":"Unknown version"},
              {"schemaVersion":1,"domain":"HEALTH","kind":"VISIT","sourceId":"y","text":"Missing source"},
              {"schemaVersion":1,"domain":"HEALTH","kind":"DOCUMENTED_CONDITION","source":"Diary","sourceId":"z","text":"No attribution"}
            ]
        """, Source.STRUCTURED)
        val result = map(table)
        val visit = result.drafts.first().payload.fact as PersonalEntry
        assertEquals("Original", (visit.detail as Visit).note)
        assertNull(visit.observed)
        assertEquals(setOf("2", "3", "4", "5"), result.problems.keys)
        assertThrows(IllegalArgumentException::class.java) {
            table.mappedPersonalRows(table.headers.map(PersonalColumn::match).map { if (it == PersonalColumn.DOMAIN) null else it })
        }
    }

    @Test fun metricsRequireExactVersionUnitAndValueAndNeverGuessUnknownColumns() {
        val def = MetricDefinition(UUID.randomUUID(), health.id, "Reading", MetricSpec.Numeric("cm"), 2)
        val result = map(parse("""
            Type,Date,Metric,Version,Value,Unit,Second value
            METRIC,2026-12-01,Reading,2,0.020,cm,
            METRIC,2026-12-01,Reading,2,72,,
            METRIC,2026-12-01,Reading,1,72,cm,
            METRIC,2026-12-01,Reading,2,72,cm,10
            METRIC,2026-12-01,Reading,2,"1,234",cm,
            METRIC,2026-12-01,Reading,2,72,kg,
            METRIC,,Reading,2,72,cm,
        """), metrics = listOf(def))
        assertEquals(6, result.problems.size)
        val observation = (result.drafts.first().payload.fact as PersonalMeasurement).observation()
        assertEquals(MetricValue.Numeric(BigDecimal("0.020"), "cm"), observation.value)
        assertEquals(LocalDate.parse("2026-12-01"), observation.observedOn)
    }

    @Test fun dependentRowsCannotGuessDuplicateParentsOrDropUnsupportedValues() {
        val result = map(parse("""
            Type,Text,Source ID,Parent ID,Value
            SYMPTOM_EPISODE,First,s1,,
            SYMPTOM_EPISODE,Second,s1,,
            SYMPTOM_UPDATE,Changed,u1,s1,
            VISIT,Unclear,v1,,88
            EVENT,Wrong space,e1,,
        """))
        assertEquals(setOf("3", "4", "5"), result.problems.keys)
        val table = parse("Kind,Type\nVISIT,VISIT")
        assertThrows(IllegalArgumentException::class.java) { map(table) }
    }
}
