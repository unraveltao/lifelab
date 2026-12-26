package com.unravel.lifelab.nativeapp

import androidx.room.*
import androidx.room.withTransaction
import com.google.gson.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal val FITNESS_SPACE_ID: UUID = UUID.fromString("0f1e2d3c-4b5a-4678-9a01-23456789abcd")
internal const val FITNESS_SOURCE = "manual"
private const val FITNESS_SCHEMA = 1

internal enum class FitnessFieldPreset(val label: String, val metricName: String, val spec: MetricSpec, val unit: FitnessTraining.Unit) {
    LOAD_KG("Weight kg", "Weight (kg)", MetricSpec.Numeric("kg"), FitnessTraining.Unit.KG),
    LOAD_LB("Weight lb", "Weight (lb)", MetricSpec.Numeric("lb"), FitnessTraining.Unit.LB),
    DISTANCE_KM("Distance km", "Distance (km)", MetricSpec.Numeric("km"), FitnessTraining.Unit.KM),
    DISTANCE_MI("Distance mi", "Distance (mi)", MetricSpec.Numeric("mi"), FitnessTraining.Unit.MI),
    DURATION_MIN("Duration min", "Duration (min)", MetricSpec.Minutes, FitnessTraining.Unit.MIN),
    REPS("Reps", "Repetitions", MetricSpec.Numeric("reps"), FitnessTraining.Unit.REPS),
}

@Entity(tableName = "fitness_exercises", primaryKeys = ["spaceId", "id", "revision"], indices = [Index(value = ["spaceId", "lifecycle"])])
internal data class FitnessExerciseRow(
    val spaceId: String, val id: String, val revision: Int, val name: String, val category: String?,
    val fieldsJson: String, val lifecycle: String, val createdAt: Long,
)

@Entity(tableName = "fitness_plans", primaryKeys = ["spaceId", "id"], indices = [Index(value = ["spaceId", "lifecycle"])])
internal data class FitnessPlanRow(
    val spaceId: String, val id: String, val revision: Int, val title: String, val lifecycle: String,
    val version: Int, val createdAt: Long, val updatedAt: Long,
)

@Entity(tableName = "fitness_plan_exercises", primaryKeys = ["spaceId", "planId", "position"], indices = [Index(value = ["spaceId", "planId"])])
internal data class FitnessPlanExerciseRow(
    val spaceId: String, val planId: String, val position: Int, val exerciseId: String, val exerciseRevision: Int,
)

@Entity(tableName = "fitness_sessions", primaryKeys = ["spaceId", "id"], indices = [Index(value = ["spaceId", "lifecycle"]), Index(value = ["spaceId", "completedAt"])])
internal data class FitnessSessionRow(
    val spaceId: String, val id: String, val title: String, val observedOn: String?, val durationMinutes: Long?,
    val source: String, val planId: String?, val planRevision: Int?, val completedAt: Long?, val lifecycle: String,
    val version: Int, val createdAt: Long, val updatedAt: Long,
)

@Entity(tableName = "fitness_session_snapshots", primaryKeys = ["spaceId", "sessionId"])
internal data class FitnessSessionSnapshotRow(
    val spaceId: String, val sessionId: String, val schemaVersion: Int, val payloadJson: String,
)

@Dao
internal interface FitnessDao {
    @Query("SELECT * FROM fitness_exercises WHERE spaceId=:space ORDER BY name, id, revision")
    suspend fun exercises(space: String): List<FitnessExerciseRow>

    @Query("SELECT * FROM fitness_exercises WHERE spaceId=:space AND id=:id AND revision=:revision")
    suspend fun exercise(space: String, id: String, revision: Int): FitnessExerciseRow?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertExercise(row: FitnessExerciseRow)

    @Query("SELECT * FROM fitness_sessions WHERE spaceId=:space ORDER BY COALESCE(observedOn,'') DESC, createdAt DESC, id")
    suspend fun sessions(space: String): List<FitnessSessionRow>

    @Query("SELECT * FROM fitness_sessions WHERE spaceId=:space AND id=:id")
    suspend fun session(space: String, id: String): FitnessSessionRow?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSession(row: FitnessSessionRow)

    @Update
    suspend fun updateSession(row: FitnessSessionRow): Int

    @Query("SELECT * FROM fitness_session_snapshots WHERE spaceId=:space AND sessionId=:id")
    suspend fun snapshot(space: String, id: String): FitnessSessionSnapshotRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSnapshot(row: FitnessSessionSnapshotRow)

    @Query("SELECT * FROM fitness_plans WHERE spaceId=:space ORDER BY title, id")
    suspend fun plans(space: String): List<FitnessPlanRow>

    @Query("SELECT * FROM fitness_plans WHERE spaceId=:space AND id=:id")
    suspend fun plan(space: String, id: String): FitnessPlanRow?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlan(row: FitnessPlanRow)

    @Update
    suspend fun updatePlan(row: FitnessPlanRow): Int

    @Query("SELECT * FROM fitness_plan_exercises WHERE spaceId=:space AND planId=:id ORDER BY position")
    suspend fun planExercises(space: String, id: String): List<FitnessPlanExerciseRow>

    @Query("DELETE FROM fitness_plan_exercises WHERE spaceId=:space AND planId=:id")
    suspend fun deletePlanExercises(space: String, id: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlanExercises(rows: List<FitnessPlanExerciseRow>)
}

internal data class StoredFitnessSession(val session: FitnessTraining.Session, val version: Int, val createdAt: Long)
internal data class FitnessExerciseRecord(val revision: FitnessTraining.ExerciseRevision, val lifecycle: String)
internal data class StoredFitnessPlan(val plan: FitnessTraining.Plan, val lifecycle: String, val version: Int)
internal data class FitnessSnapshot(
    val exercises: List<FitnessExerciseRecord>, val plans: List<StoredFitnessPlan>, val sessions: List<StoredFitnessSession>,
)

internal object FitnessSnapshotCodec {
    fun encodeFields(fields: List<FitnessTraining.Field>): String {
        val arr = JsonArray()
        for (f in fields) {
            val o = JsonObject()
            o.addProperty("metricId", f.metric.id.toString())
            o.addProperty("metricVersion", f.metric.version)
            o.addProperty("unit", f.unit?.name)
            arr.add(o)
        }
        val root = JsonObject()
        root.addProperty("v", FITNESS_SCHEMA)
        root.add("fields", arr)
        return root.toString()
    }

    fun decodeFields(json: String, space: UUID, metrics: Map<Pair<UUID, Int>, MetricDefinition>): List<FitnessTraining.Field> {
        val root = JsonParser.parseString(json).asJsonObject
        require(root.get("v").asInt == FITNESS_SCHEMA) { "Unsupported exercise schema" }
        return root.getAsJsonArray("fields").map { e ->
            val o = e.asJsonObject
            val id = UUID.fromString(o.get("metricId").asString)
            val version = o.get("metricVersion").asInt
            val def = requireNotNull(metrics[id to version]) { "Unknown exercise metric" }
            require(def.spaceId == space) { "Exercise metric is in another space" }
            val unitName = o.get("unit")?.takeIf { !it.isJsonNull }?.asString
            FitnessTraining.Field(def, unitName?.let { FitnessTraining.Unit.valueOf(it) })
        }
    }

    fun encodeExercises(session: FitnessTraining.Session): String {
        val arr = JsonArray()
        for (log in session.exercises) {
            val lo = JsonObject()
            lo.addProperty("id", log.id.toString())
            lo.addProperty("exerciseId", log.definition.key.id.toString())
            lo.addProperty("revision", log.definition.key.revision)
            val sets = JsonArray()
            for (set in log.sets) {
                val so = JsonObject()
                so.addProperty("id", set.id.toString())
                so.addProperty("checked", set.checked)
                val vals = JsonArray()
                for (row in set.values) {
                    val vo = JsonObject()
                    vo.addProperty("id", row.id.toString())
                    vo.addProperty("metricId", row.definition.id.toString())
                    vo.addProperty("metricVersion", row.definition.version)
                    vo.addProperty("observedOn", row.observedOn.toString())
                    vo.addProperty("source", row.source)
                    vo.add("value", encodeValue(row.value))
                    vals.add(vo)
                }
                so.add("values", vals)
                sets.add(so)
            }
            lo.add("sets", sets)
            arr.add(lo)
        }
        val root = JsonObject()
        root.addProperty("v", FITNESS_SCHEMA)
        root.add("exercises", arr)
        return root.toString()
    }

    fun decodeExercises(
        json: String, space: UUID,
        exercises: Map<Triple<UUID, UUID, Int>, FitnessTraining.ExerciseRevision>,
        metrics: Map<Pair<UUID, Int>, MetricDefinition>,
    ): List<FitnessTraining.ExerciseLog> {
        val root = JsonParser.parseString(json).asJsonObject
        require(root.get("v").asInt == FITNESS_SCHEMA) { "Unsupported session schema" }
        return root.getAsJsonArray("exercises").map { e ->
            val o = e.asJsonObject
            val exId = UUID.fromString(o.get("exerciseId").asString)
            val rev = o.get("revision").asInt
            val def = requireNotNull(exercises[Triple(space, exId, rev)]) { "Unknown exercise revision" }
            val sets = o.getAsJsonArray("sets").map { se ->
                val s = se.asJsonObject
                val values = s.getAsJsonArray("values").map { ve ->
                    val v = ve.asJsonObject
                    val metricId = UUID.fromString(v.get("metricId").asString)
                    val version = v.get("metricVersion").asInt
                    val metric = requireNotNull(metrics[metricId to version]) { "Unknown metric version" }
                    MetricObservation(
                        UUID.fromString(v.get("id").asString), metric, decodeValue(v.getAsJsonObject("value")),
                        LocalDate.parse(v.get("observedOn").asString), v.get("source").asString,
                    )
                }
                FitnessTraining.SetEntry(UUID.fromString(s.get("id").asString), s.get("checked").asBoolean, values)
            }
            FitnessTraining.ExerciseLog(UUID.fromString(o.get("id").asString), def, sets)
        }
    }

    private fun encodeValue(v: MetricValue): JsonObject {
        val o = JsonObject()
        when (v) {
            is MetricValue.Numeric -> {
                o.addProperty("type", "numeric")
                o.addProperty("number", v.number.toString())
                o.addProperty("unit", v.unit)
            }
            is MetricValue.Pair -> {
                o.addProperty("type", "pair")
                o.addProperty("first", v.first.toString())
                o.addProperty("second", v.second.toString())
                o.addProperty("unit", v.unit)
            }
            is MetricValue.Minutes -> {
                o.addProperty("type", "minutes")
                o.addProperty("count", v.count)
            }
            is MetricValue.Text -> {
                o.addProperty("type", "text")
                o.addProperty("raw", v.raw)
            }
            is MetricValue.Ordinal -> {
                o.addProperty("type", "ordinal")
                o.addProperty("label", v.label)
            }
        }
        return o
    }

    private fun decodeValue(o: JsonObject): MetricValue = when (val t = o.get("type").asString) {
        "numeric" -> MetricValue.Numeric(
            o.get("number").asString.toBigDecimal(),
            o.get("unit")?.takeIf { !it.isJsonNull }?.asString,
        )
        "pair" -> MetricValue.Pair(
            o.get("first").asString.toBigDecimal(),
            o.get("second").asString.toBigDecimal(),
            o.get("unit").asString,
        )
        "minutes" -> MetricValue.Minutes(o.get("count").asLong)
        "text" -> MetricValue.Text(o.get("raw").asString)
        "ordinal" -> MetricValue.Ordinal(o.get("label").asString)
        else -> error("Unknown metric value type: $t")
    }
}

internal class FitnessRepository(
    private val db: LifeDatabase, private val spaceId: UUID = FITNESS_SPACE_ID,
) {
    private val dao = db.fitnessDao()
    private val metricDao = db.metricDao()

    private suspend fun metricDefinitions(): Map<Pair<UUID, Int>, MetricDefinition> =
        metricDao.versions(spaceId).associate { (it.id to it.version) to it.definition() }

    private fun exerciseRevision(row: FitnessExerciseRow, metrics: Map<Pair<UUID, Int>, MetricDefinition>): FitnessTraining.ExerciseRevision {
        val key = FitnessTraining.ExerciseKey(UUID.fromString(row.spaceId), UUID.fromString(row.id), row.revision)
        return FitnessTraining.ExerciseRevision(key, row.name, row.category, FitnessSnapshotCodec.decodeFields(row.fieldsJson, key.spaceId, metrics))
    }

    private suspend fun decodeSessionRow(
        row: FitnessSessionRow, exerciseRows: List<FitnessExerciseRow>,
        metrics: Map<Pair<UUID, Int>, MetricDefinition>,
    ): StoredFitnessSession {
        val snap = requireNotNull(dao.snapshot(spaceId.toString(), row.id)) { "Missing session snapshot" }
        val ex = exerciseRows.associate {
            Triple(UUID.fromString(it.spaceId), UUID.fromString(it.id), it.revision) to exerciseRevision(it, metrics)
        }
        val logs = FitnessSnapshotCodec.decodeExercises(snap.payloadJson, spaceId, ex, metrics)
        val plan = if (row.planId != null && row.planRevision != null) {
            FitnessTraining.PlanKey(spaceId, UUID.fromString(row.planId), row.planRevision)
        } else null
        val base = FitnessTraining.Session.draft(
            UUID.fromString(row.id), spaceId, row.title, row.observedOn?.let { LocalDate.parse(it) },
            row.durationMinutes, row.source, plan,
        ).withExercises(logs)
        val completed = row.completedAt?.let { base.complete(Instant.ofEpochMilli(it)) } ?: base
        return StoredFitnessSession(
            completed.withLifecycle(FitnessTraining.Lifecycle.valueOf(row.lifecycle)), row.version, row.createdAt,
        )
    }

    suspend fun snapshot(): FitnessSnapshot = db.withTransaction {
        val metrics = metricDefinitions()
        val exRows = dao.exercises(spaceId.toString())
        val exRecords = exRows.map { FitnessExerciseRecord(exerciseRevision(it, metrics), it.lifecycle) }
        val plans = dao.plans(spaceId.toString()).map { p ->
            val ids = dao.planExercises(spaceId.toString(), p.id).map { UUID.fromString(it.exerciseId) }
            StoredFitnessPlan(
                FitnessTraining.Plan(FitnessTraining.PlanKey(spaceId, UUID.fromString(p.id), p.revision), p.title, ids),
                p.lifecycle, p.version,
            )
        }
        val sessions = dao.sessions(spaceId.toString()).map { decodeSessionRow(it, exRows, metrics) }
        FitnessSnapshot(exRecords, plans, sessions)
    }

    fun observe(): Flow<FitnessSnapshot> = db.invalidationTracker
        .createFlow("fitness_exercises", "fitness_sessions", "fitness_session_snapshots", "fitness_plans", "fitness_plan_exercises", "metric_versions")
        .map { snapshot() }

    suspend fun getSession(id: UUID): StoredFitnessSession? = db.withTransaction {
        val row = dao.session(spaceId.toString(), id.toString()) ?: return@withTransaction null
        decodeSessionRow(row, dao.exercises(spaceId.toString()), metricDefinitions())
    }

    fun observeSession(id: UUID): Flow<StoredFitnessSession?> = db.invalidationTracker
        .createFlow("fitness_sessions", "fitness_session_snapshots", "fitness_exercises", "metric_versions")
        .map { getSession(id) }

    private fun validateSession(
        session: FitnessTraining.Session, exerciseRows: List<FitnessExerciseRow>,
        metrics: Map<Pair<UUID, Int>, MetricDefinition>,
    ) {
        val map = exerciseRows.associateBy { Triple(UUID.fromString(it.spaceId), UUID.fromString(it.id), it.revision) }
        for (log in session.exercises) {
            val row = requireNotNull(map[Triple(session.spaceId, log.definition.key.id, log.definition.key.revision)]) {
                "Unknown exercise revision"
            }
            require(row.lifecycle == FitnessTraining.Lifecycle.ACTIVE.name) { "Exercise unavailable" }
            val stored = exerciseRevision(row, metrics)
            stored.validateForCommit(log.definition)
            require(stored.name == log.definition.name && stored.category == log.definition.category) { "Exercise revision changed" }
            for (set in log.sets) log.definition.validate(set.values)
        }
    }

    suspend fun saveSession(session: FitnessTraining.Session, expectedVersion: Int): StoredFitnessSession = db.withTransaction {
        require(session.spaceId == spaceId) { "Session is in another space" }
        require(session.completedAt == null) { "Completed sessions are read-only" }
        require(session.lifecycle == FitnessTraining.Lifecycle.ACTIVE) { "Only active drafts can be saved" }
        val metrics = metricDefinitions()
        val exRows = dao.exercises(spaceId.toString())
        validateSession(session, exRows, metrics)
        require(session.exercises.flatMap { it.sets }.flatMap { it.values }.all { it.observedOn == session.observedOn }) { "Recorded values require the session date" }
        val now = System.currentTimeMillis()
        val existing = dao.session(spaceId.toString(), session.id.toString())
        val version: Int
        val createdAt: Long
        if (existing == null) {
            require(expectedVersion == 0) { "Session changed; reload" }
            version = 1
            createdAt = now
            dao.insertSession(
                FitnessSessionRow(
                    spaceId.toString(), session.id.toString(), session.title, session.observedOn?.toString(),
                    session.durationMinutes, session.source, session.plan?.id?.toString(), session.plan?.revision,
                    null, session.lifecycle.name, version, createdAt, now,
                ),
            )
        } else {
            require(existing.completedAt == null) { "Completed sessions are read-only" }
            require(existing.version == expectedVersion) { "Session changed; reload" }
            require(existing.lifecycle == FitnessTraining.Lifecycle.ACTIVE.name) { "Session unavailable" }
            version = existing.version + 1
            createdAt = existing.createdAt
            val next = existing.copy(
                title = session.title, observedOn = session.observedOn?.toString(),
                durationMinutes = session.durationMinutes, source = session.source,
                planId = session.plan?.id?.toString(), planRevision = session.plan?.revision,
                lifecycle = session.lifecycle.name, version = version, updatedAt = now,
            )
            check(dao.updateSession(next) == 1) { "Session changed; reload" }
        }
        dao.putSnapshot(
            FitnessSessionSnapshotRow(
                spaceId.toString(), session.id.toString(), FITNESS_SCHEMA, FitnessSnapshotCodec.encodeExercises(session),
            ),
        )
        StoredFitnessSession(session, version, createdAt)
    }

    suspend fun completeSession(id: UUID, expectedVersion: Int, at: Instant): StoredFitnessSession = db.withTransaction {
        val row = requireNotNull(dao.session(spaceId.toString(), id.toString())) { "Session not found" }
        val exRows = dao.exercises(spaceId.toString())
        val metrics = metricDefinitions()
        if (row.completedAt != null) return@withTransaction decodeSessionRow(row, exRows, metrics)
        require(row.version == expectedVersion) { "Session changed; reload" }
        require(row.lifecycle == FitnessTraining.Lifecycle.ACTIVE.name) { "Session unavailable" }
        val current = decodeSessionRow(row, exRows, metrics).session
        val completed = current.complete(at)
        val next = row.copy(
            completedAt = at.toEpochMilli(), updatedAt = System.currentTimeMillis(), version = row.version + 1,
        )
        check(dao.updateSession(next) == 1) { "Session changed; reload" }
        StoredFitnessSession(completed, next.version, row.createdAt)
    }

    private fun presetMetricId(preset: FitnessFieldPreset): UUID =
        UUID.nameUUIDFromBytes("fitness:${FITNESS_SPACE_ID}:${preset.name}".toByteArray())

    suspend fun createExercise(
        name: String, category: String?, presets: List<FitnessFieldPreset>,
    ): FitnessTraining.ExerciseRevision = db.withTransaction {
        require(name.isNotBlank()) { "Exercise name required" }
        require(presets.isNotEmpty()) { "Choose at least one field" }
        require(presets.distinct().size == presets.size) { "Duplicate field" }
        val metrics = metricDefinitions().toMutableMap()
        val fields = presets.map { preset ->
            val id = presetMetricId(preset)
            val def = MetricDefinition(id, spaceId, preset.metricName, preset.spec, 1)
            val existing = metrics[id to 1]
            if (existing == null) {
                metricDao.addVersion(def.storedVersion())
                if (metricDao.displays(spaceId).none { it.id == id }) {
                    metricDao.addDisplay(MetricDisplay(spaceId, id, 1, def.name, null, false))
                }
                metrics[id to 1] = def
            } else {
                require(existing.spec == def.spec) { "Metric preset changed" }
            }
            FitnessTraining.Field(metrics.getValue(id to 1), preset.unit)
        }
        val exerciseId = UUID.randomUUID()
        val key = FitnessTraining.ExerciseKey(spaceId, exerciseId, 1)
        val revision = FitnessTraining.ExerciseRevision(
            key, name.trim(), category?.trim()?.takeIf { it.isNotEmpty() }, fields,
        )
        dao.insertExercise(
            FitnessExerciseRow(
                spaceId.toString(), exerciseId.toString(), 1, revision.name, revision.category,
                FitnessSnapshotCodec.encodeFields(revision.fields), FitnessTraining.Lifecycle.ACTIVE.name,
                System.currentTimeMillis(),
            ),
        )
        revision
    }

    suspend fun savePlan(plan: FitnessTraining.Plan, expectedVersion: Int): StoredFitnessPlan = db.withTransaction {
        require(plan.key.spaceId == spaceId) { "Plan is in another space" }
        val current = dao.plan(spaceId.toString(), plan.key.id.toString())
        val now = System.currentTimeMillis()
        val version = if (current == null) {
            require(expectedVersion == 0) { "Plan changed; reload" }
            require(plan.key.revision == 1) { "Invalid plan revision" }
            1
        } else {
            require(current.version == expectedVersion) { "Plan changed; reload" }
            require(plan.key.revision == current.revision + 1) { "Invalid plan revision" }
            current.version + 1
        }
        val row = FitnessPlanRow(
            spaceId.toString(), plan.key.id.toString(), plan.key.revision, plan.title,
            current?.lifecycle ?: FitnessTraining.Lifecycle.ACTIVE.name, version,
            current?.createdAt ?: now, now,
        )
        if (current == null) dao.insertPlan(row) else check(dao.updatePlan(row) == 1) { "Plan changed; reload" }
        dao.deletePlanExercises(spaceId.toString(), plan.key.id.toString())
        val exRows = dao.exercises(spaceId.toString())
        val rows = plan.exerciseIds.mapIndexed { index, exerciseId ->
            val rev = exRows.filter {
                it.id == exerciseId.toString() && it.lifecycle == FitnessTraining.Lifecycle.ACTIVE.name
            }.maxByOrNull { it.revision } ?: error("Unknown exercise")
            FitnessPlanExerciseRow(
                spaceId.toString(), plan.key.id.toString(), index, exerciseId.toString(), rev.revision,
            )
        }
        if (rows.isNotEmpty()) dao.insertPlanExercises(rows)
        StoredFitnessPlan(plan, row.lifecycle, version)
    }
}

internal class FitnessSessionSource(db: LifeDatabase, spaceId: UUID = FITNESS_SPACE_ID) {
    private val repository = FitnessRepository(db, spaceId)
    fun observeSession(id: UUID): Flow<StoredFitnessSession?> = repository.observeSession(id)
    suspend fun getSession(id: UUID): StoredFitnessSession? = repository.getSession(id)
}
