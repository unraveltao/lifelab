package com.unravel.lifelab.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID

private const val FIT_HOME = "HOME"
private const val FIT_EDITOR = "EDITOR"
private const val FIT_HISTORY = "HISTORY"
private const val FIT_EXERCISES = "EXERCISES"
private const val FIT_PLANS = "PLANS"
private const val FIT_PROGRESS = "PROGRESS"

private fun activeExercises(records: List<FitnessExerciseRecord>): Map<UUID, FitnessTraining.ExerciseRevision> =
    records.filter { it.lifecycle == FitnessTraining.Lifecycle.ACTIVE.name }
        .groupBy { it.revision.key.id }
        .mapValues { it.value.maxByOrNull { r -> r.revision.key.revision }!!.revision }

@Composable
internal fun FitnessScreen(db: LifeDatabase, onBack: () -> Unit) {
    val repo = remember(db) { FitnessRepository(db) }
    val snapshot by remember(repo) { repo.observe() }.collectAsStateWithLifecycle(initialValue = null)
    var page by rememberSaveable { mutableStateOf(FIT_HOME) }
    var editorId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorSeed by remember { mutableStateOf<StoredFitnessSession?>(null) }
    val active = remember(snapshot) { activeExercises(snapshot?.exercises.orEmpty()) }

    fun openNew() {
        editorId = UUID.randomUUID().toString()
        editorSeed = null
        page = FIT_EDITOR
    }

    fun openExisting(stored: StoredFitnessSession) {
        editorId = stored.session.id.toString()
        editorSeed = stored
        page = FIT_EDITOR
    }

    fun startPlan(plan: FitnessTraining.Plan) {
        val id = UUID.randomUUID()
        val logs = plan.exerciseIds.mapNotNull { active[it] }.map { rev ->
            FitnessTraining.ExerciseLog(UUID.randomUUID(), rev, listOf(FitnessTraining.SetEntry(UUID.randomUUID(), false)))
        }
        val draft = FitnessTraining.Session.start(plan, id, LocalDate.now(), FITNESS_SOURCE).withExercises(logs)
        editorId = id.toString()
        editorSeed = StoredFitnessSession(draft, 0, System.currentTimeMillis())
        page = FIT_EDITOR
    }

    BackHandler {
        if (page == FIT_HOME) onBack() else {
            page = FIT_HOME
            editorSeed = null
            editorId = null
        }
    }

    if (snapshot == null) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Loading fitness...")
        }
        return
    }

    val data = snapshot!!
    when (page) {
        FIT_EDITOR -> {
            val id = editorId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (id == null) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                    TextButton(onClick = { page = FIT_HOME }) { Text("Back") }
                    Text("Missing session")
                }
            } else {
                val initial = editorSeed ?: data.sessions.firstOrNull { it.session.id == id }
                FitnessEditor(
                    repo, initial, id, active,
                    onBack = { page = FIT_HOME; editorSeed = null; editorId = null },
                    onHistory = { page = FIT_HISTORY; editorSeed = null; editorId = null },
                )
            }
        }
        FIT_HISTORY -> FitnessHistory(data.sessions, onOpen = { openExisting(it) }, onBack = { page = FIT_HOME })
        FIT_EXERCISES -> FitnessExercises(repo, active, onBack = { page = FIT_HOME })
        FIT_PLANS -> FitnessPlans(repo, active, data.plans, onStart = { startPlan(it) }, onBack = { page = FIT_HOME })
        FIT_PROGRESS -> FitnessProgress(data.sessions.map { it.session }, active, onBack = { page = FIT_HOME })
        else -> FitnessHome(
            data.sessions.map { it.session }, onQuickLog = { openNew() },
            onHistory = { page = FIT_HISTORY }, onExercises = { page = FIT_EXERCISES },
            onPlans = { page = FIT_PLANS }, onProgress = { page = FIT_PROGRESS }, onBack = onBack,
        )
    }
}

@Composable
private fun FitnessHome(
    sessions: List<FitnessTraining.Session>, onQuickLog: () -> Unit, onHistory: () -> Unit,
    onExercises: () -> Unit, onPlans: () -> Unit, onProgress: () -> Unit, onBack: () -> Unit,
) {
    val weekStart = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val summary = FitnessTraining.summary(
        sessions, FITNESS_SPACE_ID, FitnessTraining.Window(weekStart, weekStart.plusDays(7)),
    )
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Fitness", style = MaterialTheme.typography.headlineSmall)
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("This week", style = MaterialTheme.typography.titleMedium)
                Text("${summary.sessions} completed session" + if (summary.sessions == 1) "" else "s")
                Text(
                    when {
                        summary.sessions == 0 -> "No recorded duration"
                        summary.recordedMinutes != null -> "${summary.recordedMinutes} min recorded"
                        else -> "Recorded duration unknown"
                    },
                )
                if (summary.unknownDurationCount > 0) Text("${summary.unknownDurationCount} without duration")
            }
        }
        Button(onClick = onQuickLog, modifier = Modifier.fillMaxWidth()) { Text("Quick log") }
        OutlinedCard(onClick = onHistory, modifier = Modifier.fillMaxWidth()) { Text("History", Modifier.padding(16.dp)) }
        OutlinedCard(onClick = onExercises, modifier = Modifier.fillMaxWidth()) { Text("Custom exercises", Modifier.padding(16.dp)) }
        OutlinedCard(onClick = onPlans, modifier = Modifier.fillMaxWidth()) { Text("Plans", Modifier.padding(16.dp)) }
        OutlinedCard(onClick = onProgress, modifier = Modifier.fillMaxWidth()) { Text("Progress", Modifier.padding(16.dp)) }
    }
}

@Composable
private fun FitnessHistory(
    sessions: List<StoredFitnessSession>, onOpen: (StoredFitnessSession) -> Unit, onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Fitness history", style = MaterialTheme.typography.headlineSmall)
        if (sessions.isEmpty()) Text("No sessions yet.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(sessions, key = { it.session.id.toString() }) { stored ->
                val s = stored.session
                OutlinedCard(onClick = { onOpen(stored) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(s.title)
                        Text(
                            (if (s.completedAt != null) "Completed" else "Draft") + " · " +
                                (s.observedOn?.toString() ?: "Date unknown") + " · " +
                                (s.durationMinutes?.let { "$it min" } ?: "Duration unknown"),

                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FitnessExercises(
    repo: FitnessRepository, active: Map<UUID, FitnessTraining.ExerciseRevision>, onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<FitnessFieldPreset>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Custom exercises", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(category, { category = it }, label = { Text("Category (optional)") }, modifier = Modifier.fillMaxWidth())
        Text("Fields", style = MaterialTheme.typography.titleMedium)
        FitnessFieldPreset.entries.forEach { preset ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = preset in selected,
                    onCheckedChange = { checked -> selected = if (checked) selected + preset else selected - preset },
                )
                Text(preset.label)
            }
        }
        Button(
            onClick = {
                error = null
                status = null
                scope.launch {
                    try {
                        repo.createExercise(name, category.ifBlank { null }, selected.toList())
                        name = ""
                        category = ""
                        selected = emptySet()
                        status = "Exercise saved"
                    } catch (e: Exception) {
                        error = e.message ?: "Could not save exercise"
                    }
                }
            },
            enabled = name.isNotBlank() && selected.isNotEmpty(),
        ) { Text("Save exercise") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        status?.let { Text(it) }
        active.values.sortedBy { it.name }.forEach { rev ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(rev.name)
                    rev.category?.let { Text(it) }
                    Text(rev.fields.joinToString(", ") { it.metric.name + (it.unit?.let { u -> " (${u.symbol})" } ?: "") })
                }
            }
        }
    }
}

@Composable
private fun FitnessPlans(
    repo: FitnessRepository, active: Map<UUID, FitnessTraining.ExerciseRevision>,
    plans: List<StoredFitnessPlan>, onStart: (FitnessTraining.Plan) -> Unit, onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(listOf<UUID>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Plans", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(title, { title = it }, label = { Text("Plan title") }, modifier = Modifier.fillMaxWidth())
        active.values.sortedBy { it.name }.forEach { rev ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = rev.key.id in selected,
                    onCheckedChange = { checked ->
                        selected = if (checked) selected + rev.key.id else selected - rev.key.id
                    },
                )
                Text(rev.name)
            }
        }
        Button(
            onClick = {
                error = null
                status = null
                scope.launch {
                    try {
                        repo.savePlan(
                            FitnessTraining.Plan(
                                FitnessTraining.PlanKey(FITNESS_SPACE_ID, UUID.randomUUID(), 1), title, selected,
                            ),
                            0,
                        )
                        title = ""
                        selected = emptyList()
                        status = "Plan saved"
                    } catch (e: Exception) {
                        error = e.message ?: "Could not save plan"
                    }
                }
            },
            enabled = title.isNotBlank(),
        ) { Text("Save plan") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        status?.let { Text(it) }
        plans.filter { it.lifecycle == FitnessTraining.Lifecycle.ACTIVE.name }.forEach { stored ->
            val plan = stored.plan
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(plan.title)
                    Text(plan.exerciseIds.mapNotNull { active[it]?.name }.joinToString(", ").ifBlank { "No exercises" })
                    Button(onClick = { onStart(plan) }) { Text("Start log") }
                }
            }
        }
    }
}

@Composable
private fun FitnessProgress(
    sessions: List<FitnessTraining.Session>, active: Map<UUID, FitnessTraining.ExerciseRevision>, onBack: () -> Unit,
) {
    val exercises = active.values.sortedBy { it.name }
    var exerciseId by remember { mutableStateOf<UUID?>(exercises.firstOrNull()?.key?.id) }
    var metricId by remember { mutableStateOf<UUID?>(null) }
    val exercise = exercises.firstOrNull { it.key.id == exerciseId }
    val fields = exercise?.fields?.filter { it.unit != null } ?: emptyList()
    val field = fields.firstOrNull { it.metric.id == metricId } ?: fields.firstOrNull()
    LaunchedEffect(exercise?.key?.id, fields.size) { if (field != null) metricId = field.metric.id }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Progress", style = MaterialTheme.typography.headlineSmall)
        if (exercises.isEmpty()) {
            Text("Create a custom exercise to track progress.")
        } else {
            Text("Exercise", style = MaterialTheme.typography.titleMedium)
            exercises.forEach { rev ->
                TextButton(onClick = { exerciseId = rev.key.id; metricId = null }) {
                    Text(if (rev.key.id == exerciseId) "• ${rev.name}" else rev.name)
                }
            }
            if (fields.isNotEmpty()) {
                Text("Field", style = MaterialTheme.typography.titleMedium)
                fields.forEach { f ->
                    TextButton(onClick = { metricId = f.metric.id }) {
                        Text(if (f.metric.id == field?.metric?.id) "• ${f.metric.name}" else f.metric.name)
                    }
                }
            }
            val ex = exercise
            val f = field
            if (ex != null && f != null) {
                val peaks = remember(sessions, ex.key.id, f.metric.id, f.unit) {
                    FitnessTraining.progress(
                        sessions, FITNESS_SPACE_ID, ex.key.id, f.metric.id, f.unit!!.dimension, null,
                    )
                }
                if (peaks.isEmpty()) Text("No checked values yet.")
                peaks.forEach { p ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(p.observedOn.toString())
                            Text(
                                formatMetricValue(p.observation.value) + " · canonical " +
                                    canonicalLabel(f.unit!!.dimension) + " " +
                                    p.canonical.stripTrailingZeros().toPlainString(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FitnessEditor(
    repo: FitnessRepository, initial: StoredFitnessSession?, sessionId: UUID,
    active: Map<UUID, FitnessTraining.ExerciseRevision>, onBack: () -> Unit, onHistory: () -> Unit,
) {
    var draft by remember(sessionId) {
        mutableStateOf(
            initial?.session ?: FitnessTraining.Session.draft(
                sessionId, FITNESS_SPACE_ID, "Workout", LocalDate.now(), null, FITNESS_SOURCE,
            ),
        )
    }
    var version by remember(sessionId) { mutableStateOf(initial?.version ?: 0) }
    var dirty by remember(sessionId) { mutableStateOf(initial == null) }
    var titleText by remember(sessionId) { mutableStateOf(initial?.session?.title ?: "Workout") }
    var dateKnown by remember(sessionId) { mutableStateOf(initial?.session?.observedOn != null || initial == null) }
    var dateText by remember(sessionId) {
        mutableStateOf(initial?.session?.observedOn?.toString() ?: LocalDate.now().toString())
    }
    var durationText by remember(sessionId) {
        mutableStateOf(initial?.session?.durationMinutes?.toString() ?: "")
    }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var fieldTexts by remember(sessionId) { mutableStateOf(emptyMap<String, String>()) }
    var invalidKeys by remember(sessionId) { mutableStateOf(emptySet<String>()) }
    val scope = rememberCoroutineScope()
    val readOnly = draft.completedAt != null || draft.lifecycle != FitnessTraining.Lifecycle.ACTIVE
    val activeList = active.values.sortedBy { it.name }
    val observationDate = if (dateKnown) {
        runCatching { LocalDate.parse(dateText.trim()) }.getOrNull() ?: LocalDate.now()
    } else LocalDate.now()

    fun replaceSet(logId: UUID, setId: UUID, transform: (FitnessTraining.SetEntry) -> FitnessTraining.SetEntry) {
        if (readOnly) return
        try {
            val next = draft.exercises.map { log ->
                if (log.id == logId) log.copy(sets = log.sets.map { if (it.id == setId) transform(it) else it }) else log
            }
            draft = draft.withExercises(next)
            dirty = true
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Invalid set"
        }
    }

    fun updateValue(logId: UUID, setId: UUID, field: FitnessTraining.Field, text: String) {
        val key = "$setId:${field.metric.id}"
        fieldTexts = fieldTexts + (key to text)
        val currentSet = draft.exercises.firstOrNull { it.id == logId }?.sets?.firstOrNull { it.id == setId } ?: return
        val existing = currentSet.values.firstOrNull { it.definition.id == field.metric.id }
        if (text.isBlank()) {
            invalidKeys = invalidKeys - key
            replaceSet(logId, setId) { set -> set.copy(values = set.values.filter { it.definition.id != field.metric.id }) }
            return
        }
        try {
            val value = parseFitnessValue(field, text)
            val obs = MetricObservation(
                existing?.id ?: UUID.randomUUID(), field.metric, value, observationDate, FITNESS_SOURCE,
            )
            val nextValues = currentSet.values.filter { it.definition.id != field.metric.id } + obs
            val next = draft.exercises.map { log ->
                if (log.id == logId) log.copy(sets = log.sets.map { if (it.id == setId) it.copy(values = nextValues) else it }) else log
            }
            draft = draft.withExercises(next)
            invalidKeys = invalidKeys - key
            dirty = true
            error = null
        } catch (e: Exception) {
            invalidKeys = invalidKeys + key
            error = e.message ?: "Invalid value"
        }
    }

    fun addExercise(rev: FitnessTraining.ExerciseRevision) {
        if (readOnly) return
        try {
            val log = FitnessTraining.ExerciseLog(
                UUID.randomUUID(), rev, listOf(FitnessTraining.SetEntry(UUID.randomUUID(), false)),
            )
            draft = draft.withExercises(draft.exercises + log)
            dirty = true
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Could not add exercise"
        }
    }

    fun addSet(logId: UUID) {
        if (readOnly) return
        try {
            val next = draft.exercises.map { log ->
                if (log.id == logId) log.copy(sets = log.sets + FitnessTraining.SetEntry(UUID.randomUUID(), false)) else log
            }
            draft = draft.withExercises(next)
            dirty = true
        } catch (e: Exception) {
            error = e.message ?: "Could not add set"
        }
    }

    fun removeSet(logId: UUID, setId: UUID) {
        if (readOnly) return
        try {
            val next = draft.exercises.map { log ->
                if (log.id == logId) log.copy(sets = log.sets.filter { it.id != setId }) else log
            }
            draft = draft.withExercises(next)
            dirty = true
        } catch (e: Exception) {
            error = e.message ?: "Could not remove set"
        }
    }

    fun moveExercise(index: Int, delta: Int) {
        if (readOnly) return
        val list = draft.exercises.toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return
        val tmp = list[index]
        list[index] = list[target]
        list[target] = tmp
        try {
            draft = draft.withExercises(list)
            dirty = true
        } catch (e: Exception) {
            error = e.message ?: "Could not reorder exercises"
        }
    }

    fun removeExercise(logId: UUID) {
        if (readOnly) return
        try {
            draft = draft.withExercises(draft.exercises.filter { it.id != logId })
            dirty = true
        } catch (e: Exception) {
            error = e.message ?: "Could not remove exercise"
        }
    }

    fun retag(session: FitnessTraining.Session, date: LocalDate): FitnessTraining.Session {
        val logs = session.exercises.map { log ->
            log.copy(sets = log.sets.map { set ->
                set.copy(values = set.values.map { MetricObservation(it.id, it.definition, it.value, date, it.source) })
            })
        }
        return session.withExercises(logs)
    }

    fun finalDraft(): FitnessTraining.Session {
        val title = titleText.trim()
        require(title.isNotBlank()) { "Title required" }
        val observed = if (dateKnown) {
            runCatching { LocalDate.parse(dateText.trim()) }.getOrNull() ?: error("Date must be YYYY-MM-DD")
        } else null
        require(observed != null || draft.exercises.none { log -> log.sets.any { it.values.isNotEmpty() } }) { "Choose a date for recorded values" }
        val duration = if (durationText.isBlank()) null else {
            durationText.trim().toLongOrNull()?.also { require(it >= 0) { "Duration must be non-negative" } }
                ?: error("Duration must be whole minutes")
        }
        val base = FitnessTraining.Session.draft(
            draft.id, draft.spaceId, title, observed, duration, draft.source, draft.plan,
        ).withExercises(draft.exercises)
        return if (observed != null) retag(base, observed) else base
    }

    fun save() {
        if (readOnly) return
        if (invalidKeys.isNotEmpty()) {
            error = "Fix invalid values before saving"
            return
        }
        val toSave = try {
            finalDraft()
        } catch (e: Exception) {
            error = e.message ?: "Invalid session"
            return
        }
        busy = true
        error = null
        status = null
        scope.launch {
            try {
                val saved = repo.saveSession(toSave, version)
                version = saved.version
                draft = saved.session
                titleText = saved.session.title
                durationText = saved.session.durationMinutes?.toString() ?: ""
                dateKnown = saved.session.observedOn != null
                dateText = saved.session.observedOn?.toString() ?: ""
                invalidKeys = emptySet()
                dirty = false
                status = "Saved"
            } catch (e: Exception) {
                error = e.message ?: "Save failed"
            } finally {
                busy = false
            }
        }
    }

    fun complete() {
        if (readOnly) return
        if (dirty || version == 0) {
            error = "Save changes before completing"
            return
        }
        if (invalidKeys.isNotEmpty()) {
            error = "Fix invalid values before completing"
            return
        }
        busy = true
        error = null
        status = null
        scope.launch {
            try {
                val saved = repo.completeSession(draft.id, version, Instant.now())
                version = saved.version
                draft = saved.session
                dirty = false
                status = "Completed"
            } catch (e: Exception) {
                error = e.message ?: "Complete failed"
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onBack) { Text("Back") }
            TextButton(onClick = onHistory) { Text("History") }
        }
        Text("Training session", style = MaterialTheme.typography.headlineSmall)
        if (draft.completedAt != null) Text("Completed session is read-only.")
        OutlinedTextField(
            titleText, { titleText = it; dirty = true },
            label = { Text("Title") }, enabled = !readOnly, modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = dateKnown,
                onCheckedChange = { checked ->
                    if (!readOnly) {
                        dateKnown = checked
                        dateText = if (checked) LocalDate.now().toString() else ""
                        dirty = true
                    }
                },
                enabled = !readOnly,
            )
            Text("Date known")
        }
        if (dateKnown) {
            OutlinedTextField(
                dateText, { dateText = it; dirty = true },
                label = { Text("Date YYYY-MM-DD") }, enabled = !readOnly, modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(
            durationText, { durationText = it; dirty = true },
            label = { Text("Duration minutes (optional)") }, enabled = !readOnly,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
        )
        Text("Exercises", style = MaterialTheme.typography.titleMedium)
        if (draft.exercises.isEmpty()) Text("No exercises yet.")
        draft.exercises.forEachIndexed { index, log ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(log.definition.name, Modifier.weight(1f))
                        TextButton(onClick = { moveExercise(index, -1) }, enabled = !readOnly && index > 0) { Text("Up") }
                        TextButton(onClick = { moveExercise(index, 1) }, enabled = !readOnly && index < draft.exercises.lastIndex) { Text("Down") }
                        TextButton(onClick = { removeExercise(log.id) }, enabled = !readOnly) { Text("Remove") }
                    }
                    log.sets.forEachIndexed { setIndex, set ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = set.checked,
                                onCheckedChange = { checked -> replaceSet(log.id, set.id) { it.copy(checked = checked) } },
                                enabled = !readOnly,
                            )
                            Text("Set ${setIndex + 1}", Modifier.weight(1f))
                            TextButton(
                                onClick = { removeSet(log.id, set.id) },
                                enabled = !readOnly && log.sets.size > 1,
                            ) { Text("Remove set") }
                        }
                        log.definition.fields.forEach { field ->
                            val key = "${set.id}:${field.metric.id}"
                            val existing = set.values.firstOrNull { it.definition.id == field.metric.id }
                            OutlinedTextField(
                                value = fieldTexts[key] ?: existing?.let { formatMetricValue(it.value) } ?: "",
                                onValueChange = { updateValue(log.id, set.id, field, it) },
                                label = { Text(field.metric.name + (field.unit?.let { u -> " (${u.symbol})" } ?: "")) },
                                enabled = !readOnly,
                                isError = key in invalidKeys,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    TextButton(onClick = { addSet(log.id) }, enabled = !readOnly) { Text("Add set") }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showPicker = true }, enabled = !readOnly) { Text("Add exercise") }
            DropdownMenu(expanded = showPicker, onDismissRequest = { showPicker = false }) {
                activeList.forEach { rev ->
                    DropdownMenuItem(
                        text = { Text(rev.name) },
                        onClick = { showPicker = false; addExercise(rev) },
                    )
                }
            }
        }
        if (activeList.isEmpty()) Text("Create a custom exercise first.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { save() }, enabled = !readOnly && !busy) { Text("Save") }
            Button(onClick = { complete() }, enabled = !readOnly && !busy && !dirty && version > 0) { Text("Complete") }
        }
        if (dirty && version > 0) Text("Save changes before completing.")
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        status?.let { Text(it) }
    }
}

private fun parseFitnessValue(field: FitnessTraining.Field, text: String): MetricValue = when (val spec = field.metric.spec) {
    is MetricSpec.Numeric -> MetricValue.Numeric(BigDecimal(text.trim()), spec.unit)
    MetricSpec.Minutes -> MetricValue.Minutes(text.trim().toLong())
    else -> error("Unsupported fitness field type")
}

private fun formatMetricValue(v: MetricValue): String = when (v) {
    is MetricValue.Numeric -> v.number.stripTrailingZeros().toPlainString() + (v.unit?.let { " $it" } ?: "")
    is MetricValue.Minutes -> "${v.count} min"
    is MetricValue.Pair -> "${v.first.stripTrailingZeros().toPlainString()} / ${v.second.stripTrailingZeros().toPlainString()} ${v.unit}"
    is MetricValue.Text -> v.raw
    is MetricValue.Ordinal -> v.label
}

private fun canonicalLabel(dimension: FitnessTraining.Dimension): String = when (dimension) {
    FitnessTraining.Dimension.LOAD -> "kg"
    FitnessTraining.Dimension.DISTANCE -> "m"
    FitnessTraining.Dimension.DURATION -> "s"
    FitnessTraining.Dimension.REPETITIONS -> "reps"
}
