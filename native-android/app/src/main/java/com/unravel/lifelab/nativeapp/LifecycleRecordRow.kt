package com.unravel.lifelab.nativeapp

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LifecycleRecordRow(
    ref: LifecycleRef,
    title: String,
    filter: String,
    actions: LifecycleActions,
    destinations: LifecycleDestinations,
    enabled: Boolean,
    onOpen: () -> Unit,
    preview: @Composable () -> Unit,
    content: @Composable RowScope.(editable: Boolean) -> Unit,
) {
    val selection = actions.selection
    val selected = selection?.rows?.containsKey(ref.key) == true
    val active = ref.position.isActive()
    val trash = ref.position.state.lifecycle == LifecycleState.TRASH
    val available = enabled && !actions.busy
    var reading by remember(ref) { mutableStateOf(false) }
    var menu by remember(ref) { mutableStateOf(false) }
    fun select() {
        menu = false
        actions.toggle(filter, ref)
    }
    fun change(action: LifecycleAction) {
        reading = false
        menu = false
        actions.change(listOf(ref), action, destinations)
    }

    val click = if (selection != null) {
        Modifier.toggleable(
            value = selected, enabled = available, role = Role.Checkbox, onValueChange = { select() }
        )
    } else {
        Modifier.combinedClickable(
            enabled = available,
            onClickLabel = if (active) "Open" else "Read",
            onLongClickLabel = if (trash) null else "Select",
            onLongClick = if (trash) null else ({ select() }),
            onClick = { if (active) onOpen() else reading = true },
        )
    }

    SwipeToTrash(ref, available && !trash && selection == null, { change(LifecycleAction.TRASH) }) {
        Column(
            Modifier.fillMaxWidth()
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                .then(click)
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (selection != null) {
                    Checkbox(checked = selected, onCheckedChange = null, enabled = available, modifier = Modifier.size(48.dp))
                }
                content(active && selection == null)
                if (selection == null) {
                    Box {
                        IconButton(onClick = { menu = true }, enabled = available) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More options for $title")
                        }
                        DropdownMenu(expanded = menu && available, onDismissRequest = { menu = false }) {
                            if (trash) {
                                DropdownMenuItem(text = { Text("Restore") }, onClick = { change(LifecycleAction.RESTORE) })
                            } else {
                                DropdownMenuItem(text = { Text("Select") }, onClick = { select() })
                                val action = if (active) LifecycleAction.ARCHIVE else LifecycleAction.UNARCHIVE
                                DropdownMenuItem(
                                    text = { Text(if (active) "Archive" else "Unarchive") },
                                    onClick = { change(action) },
                                )
                                DropdownMenuItem(text = { Text("Move to Trash") }, onClick = { change(LifecycleAction.TRASH) })
                            }
                        }
                    }
                }
            }
            if (trash) TrashEstimate(actions, ref, destinations)
        }
    }

    if (reading) {
        AlertDialog(
            onDismissRequest = { reading = false },
            title = { Text(if (trash) "Trash" else "Archive") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    preview()
                }
            },
            confirmButton = {
                TextButton(
                    enabled = available,
                    onClick = { change(if (trash) LifecycleAction.RESTORE else LifecycleAction.UNARCHIVE) },
                ) { Text(if (trash) "Restore" else "Unarchive") }
            },
            dismissButton = { TextButton(onClick = { reading = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun SwipeToTrash(
    ref: LifecycleRef,
    enabled: Boolean,
    onTrash: () -> Unit,
    content: @Composable () -> Unit,
) {
    var drag by remember(ref, enabled) { mutableFloatStateOf(0f) }
    val latestTrash by rememberUpdatedState(onTrash)
    val offset by animateFloatAsState(drag, label = "Trash swipe")
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (!enabled) Modifier else Modifier.pointerInput(ref) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Leave rightward drags to the collection drawer and vertical drags to the list.
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, delta ->
                        if (delta < 0f) {
                            change.consume()
                            drag = delta
                        }
                    } ?: return@awaitEachGesture
                    val released = horizontalDrag(start.id) { change ->
                        drag = (drag + change.positionChange().x).coerceIn(-size.width.toFloat(), 0f)
                        change.consume()
                    }
                    val commit = released && drag < -size.width * 0.4f
                    drag = 0f
                    if (commit) latestTrash()
                }
            }),
    ) {
        if (offset < 0f) {
            Box(
                Modifier.matchParentSize().background(MaterialTheme.colorScheme.errorContainer).padding(16.dp),
                contentAlignment = androidx.compose.ui.AbsoluteAlignment.CenterRight,
            ) {
                Text("Trash", color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        Box(Modifier.absoluteOffset { IntOffset(offset.roundToInt(), 0) }) { content() }
    }
}

@Composable
private fun TrashEstimate(actions: LifecycleActions, ref: LifecycleRef, destinations: LifecycleDestinations) {
    val owner = LocalLifecycleOwner.current
    val policy by actions.policy.collectAsStateWithLifecycle()
    val current = policy ?: return
    var estimate by remember(ref, current, destinations) { mutableStateOf<RetentionEstimate?>(null) }
    LaunchedEffect(owner, ref, current, destinations) {
        if (current == TrashRetention.NEVER) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                estimate = try {
                    actions.retention.estimate(ref)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                delay(60_000)
            }
        }
    }
    val origin = if (ref.position.state.trashOrigin == LifecycleState.ARCHIVED) "From Archive · " else ""
    Text(
        origin + retentionLabel(current, estimate),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
    )
}
