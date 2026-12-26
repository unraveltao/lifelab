package com.unravel.lifelab.nativeapp

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.Query
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import java.time.LocalDate
import java.util.UUID

@Entity(tableName = "personal_batches", primaryKeys = ["spaceId", "id"])
internal data class PersonalBatch(
    @Embedded val session: ImportReview.Session,
    val itemCount: Int, val committedAt: Long, val undoneAt: Long? = null,
)

@Entity(
    tableName = "personal_targets", primaryKeys = ["spaceId", "id"],
    indices = [
        Index(value = ["spaceId", "batchId", "rowKey"], unique = true),
        Index(value = ["spaceId", "namespace", "externalId"], unique = true),
        Index(value = ["spaceId", "readingId"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(entity = PersonalBatch::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "batchId"]),
        ForeignKey(entity = MetricReading::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "readingId"]),
    ],
)
internal data class PersonalTarget(
    val spaceId: UUID, val id: UUID, val batchId: UUID, val rowKey: String, val namespace: String,
    val externalId: String?, val allowRepeat: Boolean, val readingId: UUID?, val parentRevision: Long?,
)

/** Every edit appends a complete snapshot. Revision one is the immutable reviewed fact. */
@Entity(
    tableName = "personal_revisions", primaryKeys = ["spaceId", "id", "revision"],
    indices = [Index(value = ["spaceId", "parentId"])],
    foreignKeys = [
        ForeignKey(entity = PersonalTarget::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "id"]),
        ForeignKey(entity = PersonalTarget::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "parentId"]),
    ],
)
internal data class PersonalRevision(
    val spaceId: UUID, val id: UUID, val kind: DomainRecordKind, val revision: Long,
    @Embedded val state: LifecycleSnapshot, val createdAt: Long, val changedAt: Long,
    val source: String, val observedDay: Long?, val clock: String?, val zone: String?, val context: String?,
    val parentId: UUID?, val wording: String? = null,
    val severity: String? = null, val bodyLocation: String? = null, val status: String? = null,
    val endDay: Long? = null, val endClock: String? = null, val endZone: String? = null,
    val institution: String? = null, val clinician: String? = null,
    val attribution: String? = null, val reference: String? = null, val uncertainty: String? = null,
    val dose: String? = null, val unit: String? = null,
    val labels: String? = null, val intensity: String? = null,
    val scaleId: UUID? = null, val scaleVersion: Int? = null, val scaleName: String? = null,
    val scaleMin: String? = null, val scaleMax: String? = null,
) {
    fun record(): PersonalRecord {
        val detail = when (kind) {
            DomainRecordKind.SYMPTOM_EPISODE -> SymptomEpisode(requireNotNull(wording), severity, bodyLocation,
                endDay?.let { ObservedTime(LocalDate.ofEpochDay(it), endClock, endZone) }, status?.let { EpisodeStatus.valueOf(it) })
            DomainRecordKind.SYMPTOM_UPDATE -> SymptomUpdate(requireNotNull(parentId), requireNotNull(wording))
            DomainRecordKind.VISIT -> Visit(institution, clinician, wording)
            DomainRecordKind.DOCUMENTED_CONDITION -> DocumentedCondition(requireNotNull(wording),
                ConditionSource.valueOf(requireNotNull(attribution)), reference, uncertainty)
            DomainRecordKind.MEDICATION_LOG -> MedicationLog(requireNotNull(wording), dose, unit,
                status?.let { MedicationStatus.valueOf(it) }, parentId)
            DomainRecordKind.EVENT -> Event(requireNotNull(wording))
            DomainRecordKind.EMOTION_OBSERVATION -> {
                val values = JsonParser.parseString(requireNotNull(labels)).asJsonArray.map {
                    val pair = it.asJsonArray
                    EmotionLabel(UUID.fromString(pair[0].asString), pair[1].asString)
                }
                EmotionObservation(EmotionLabels(values), parentId, intensity?.let {
                    EmotionIntensity(it.toBigDecimal(), EmotionScale(requireNotNull(scaleId), requireNotNull(scaleVersion),
                        requireNotNull(scaleName), requireNotNull(scaleMin).toBigDecimal(), requireNotNull(scaleMax).toBigDecimal()))
                })
            }
            else -> error("Unexpected personal record kind")
        }
        val observed = observedDay?.let { ObservedTime(LocalDate.ofEpochDay(it), clock, zone) }
        val entry = PersonalEntry(id, detail, source, observed, context)
        val record = PersonalRecord(entry, revision, state, createdAt, changedAt)
        check(record.stored() == this) { "Inconsistent personal record" }
        return record
    }
}

internal fun PersonalRecord.stored(): PersonalRevision {
    val detail = entry.detail
    val observed = entry.observed
    val row = PersonalRevision(detail.space.id, entry.id, detail.kind, revision, state, createdAt, changedAt,
        entry.source, observed?.date?.toEpochDay(), observed?.time, observed?.zone, entry.context, detail.parent?.id)
    return when (detail) {
        is SymptomEpisode -> row.copy(wording = detail.label, severity = detail.severity, bodyLocation = detail.bodyLocation,
            endDay = detail.end?.date?.toEpochDay(), endClock = detail.end?.time, endZone = detail.end?.zone, status = detail.status?.name)
        is SymptomUpdate -> row.copy(wording = detail.change)
        is Visit -> row.copy(institution = detail.institution, clinician = detail.clinician, wording = detail.note)
        is DocumentedCondition -> row.copy(wording = detail.wording, attribution = detail.attribution.name,
            reference = detail.reference, uncertainty = detail.uncertainty)
        is MedicationLog -> row.copy(wording = detail.name, dose = detail.dose, unit = detail.unit, status = detail.status?.name)
        is Event -> row.copy(wording = detail.title)
        is EmotionObservation -> {
            val labels = JsonArray()
            detail.labels.values.forEach { label ->
                labels.add(JsonArray().apply { add(label.id.toString()); add(label.name) })
            }
            val scale = detail.intensity?.scale
            row.copy(labels = labels.toString(), intensity = detail.intensity?.value?.toString(),
                scaleId = scale?.id, scaleVersion = scale?.version, scaleName = scale?.name,
                scaleMin = scale?.minimum?.toString(), scaleMax = scale?.maximum?.toString())
        }
    }
}

private const val CURRENT_PERSONAL = """
    SELECT r.* FROM personal_revisions r
    JOIN personal_targets t ON t.spaceId=r.spaceId AND t.id=r.id
    JOIN personal_batches b ON b.spaceId=t.spaceId AND b.id=t.batchId
    WHERE r.spaceId=:space AND b.undoneAt IS NULL AND
    r.revision=(SELECT MAX(v.revision) FROM personal_revisions v WHERE v.spaceId=r.spaceId AND v.id=r.id)"""

@Dao
internal interface PersonalDao {
    @Insert suspend fun addBatch(row: PersonalBatch)
    @Insert suspend fun addTarget(row: PersonalTarget)
    @Insert suspend fun append(row: PersonalRevision)

    @Query(CURRENT_PERSONAL + " ORDER BY r.observedDay IS NULL, r.observedDay, r.clock, r.createdAt, r.id")
    suspend fun current(space: UUID): List<PersonalRevision>

    @Query(CURRENT_PERSONAL + " AND r.id=:id")
    suspend fun current(space: UUID, id: UUID): PersonalRevision?

    @Query("SELECT * FROM personal_revisions WHERE spaceId=:space AND revision=1")
    suspend fun originals(space: UUID): List<PersonalRevision>

    @Query("SELECT * FROM personal_revisions WHERE spaceId=:space AND scaleId IS NOT NULL")
    suspend fun scales(space: UUID): List<PersonalRevision>

    @Query("SELECT * FROM personal_targets WHERE spaceId=:space")
    suspend fun targets(space: UUID): List<PersonalTarget>

    @Query("SELECT * FROM personal_batches WHERE spaceId=:space ORDER BY committedAt, id")
    suspend fun batches(space: UUID): List<PersonalBatch>

    @Query("SELECT * FROM record_edges WHERE spaceId=:space AND transactionId IS NULL AND batchId IS NOT NULL")
    suspend fun batchEdges(space: UUID): List<RecordEdge>

    @Query("UPDATE personal_batches SET undoneAt=:time WHERE spaceId=:space AND id=:id AND undoneAt IS NULL")
    suspend fun reverse(space: UUID, id: UUID, time: Long): Int
}
