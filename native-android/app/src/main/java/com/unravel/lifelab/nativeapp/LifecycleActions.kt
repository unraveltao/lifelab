package com.unravel.lifelab.nativeapp

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal sealed interface LifecyclePrompt {
    data class Trash(val preview: TrashPreview, val label: String) : LifecyclePrompt
    data class Restore(
        val refs: List<LifecycleRef>,
        val action: LifecycleAction,
        val root: TrashCollection?,
        val fallback: Boolean,
    ) : LifecyclePrompt
}

/** Activity-scoped so rotation neither serializes large selections into a Bundle nor repeats writes. */
internal class LifecycleActions(private val db: LifeDatabase) : ViewModel() {
    private val repository = LifecycleRepository(db)
    val retention = RetentionRepository(db)
    val policy = retention.observe().stateIn<TrashRetention?>(
        viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), null,
    )
    val snackbar = SnackbarHostState()
    var selection by mutableStateOf<RecordSelection?>(null)
        private set
    var moving by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var prompt by mutableStateOf<LifecyclePrompt?>(null)
        private set
    private var viewRevision = 0L

    fun clearSelection() {
        viewRevision++
        prompt = null
        selection = null
        moving = false
    }

    fun toggle(filter: String, ref: LifecycleRef) {
        if (busy) return
        val current = selection
        selection = if (current == null) RecordSelection.visible(filter, listOf(ref)) else current.toggle(ref)
    }

    fun selectAll(filter: String, visible: List<LifecycleRef>) {
        if (!busy && visible.isNotEmpty()) selection = RecordSelection.visible(filter, visible)
    }

    fun checkSelection(filter: String, visible: List<LifecycleRef>) {
        if (!busy && selection?.matches(filter, visible) == false) conflict()
    }

    fun showMove(show: Boolean) {
        if (!busy) moving = show && selection != null
    }

    suspend fun createFolder(name: String, parent: String?) = db.createNoteFolder(name, parent)

    fun move(target: String?) {
        val refs = selection?.rows?.values?.toList() ?: return
        runCommand {
            val receipt = repository.move(refs, target)
            completed(receipt, if (target == null) "Moved to Inbox" else "Moved")
        }
    }

    fun preview(ref: LifecycleRef, label: String) {
        val view = viewRevision
        runCommand {
            val preview = repository.previewTrash(ref)
            if (view == viewRevision) prompt = LifecyclePrompt.Trash(preview, label)
        }
    }

    fun change(refs: List<LifecycleRef>, action: LifecycleAction, destinations: LifecycleDestinations) {
        val view = viewRevision
        runCommand {
            when (action) {
                LifecycleAction.ARCHIVE, LifecycleAction.TRASH -> changeRecords(refs, action)
                LifecycleAction.RESTORE, LifecycleAction.UNARCHIVE -> {
                    val root = if (action == LifecycleAction.RESTORE) {
                        val member = refs.single()
                        destinations.restoreRoot(member, repository.trashOwner(member))
                    } else null
                    if (view != viewRevision) return@runCommand
                    val targets = if (root == null) refs else listOf(root.ref)
                    val fallback = targets.any { destinations.needsFallback(it) }
                    if (root != null || fallback) {
                        prompt = LifecyclePrompt.Restore(targets, action, root, fallback)
                    } else {
                        changeRecords(targets, action)
                    }
                }
            }
        }
    }

    fun dismissPrompt() {
        prompt = null
    }

    fun confirm(request: LifecyclePrompt) {
        if (request !== prompt || busy) return
        prompt = null
        runCommand {
            when (request) {
                is LifecyclePrompt.Trash -> completed(repository.trash(request.preview), "Moved to Trash")
                is LifecyclePrompt.Restore -> {
                    val fallback = if (request.fallback) RestoreFallback.ALLOW_TOP_LEVEL
                        else RestoreFallback.REQUIRE_ORIGINAL
                    if (request.root == null) {
                        changeRecords(request.refs, request.action, fallback)
                    } else {
                        completed(repository.restoreCollection(request.root.ref, fallback), "Restored")
                    }
                }
            }
        }
    }

    // The editor owns its draft and its error surface. Close it only after the transaction completes.
    suspend fun changeFromEditor(ref: LifecycleRef, action: LifecycleAction) {
        require(action == LifecycleAction.ARCHIVE || action == LifecycleAction.TRASH)
        changeRecords(listOf(ref), action)
    }

    private suspend fun changeRecords(
        refs: List<LifecycleRef>,
        action: LifecycleAction,
        fallback: RestoreFallback = RestoreFallback.REQUIRE_ORIGINAL,
    ) {
        val receipt = repository.change(refs, action, fallback)
        val message = when (action) {
            LifecycleAction.ARCHIVE -> "Archived"
            LifecycleAction.UNARCHIVE -> "Unarchived"
            LifecycleAction.TRASH -> "Moved to Trash"
            LifecycleAction.RESTORE -> "Restored"
        }
        completed(receipt, message)
    }

    private fun completed(receipt: LifecycleReceipt, message: String) {
        clearSelection()
        snackbar.currentSnackbarData?.dismiss()
        viewModelScope.launch {
            val result = snackbar.showSnackbar(
                receipt.description(message), actionLabel = "Undo", duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                runCommand(undo = true) {
                    repository.undo(receipt.eventId)
                    notifyUser("Change undone")
                }
            }
        }
    }

    private fun runCommand(undo: Boolean = false, block: suspend () -> Unit) {
        if (busy) {
            if (undo) notifyUser("Could not undo while another change was in progress.")
            return
        }
        busy = true
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: LifecycleConflict) {
                conflict(undo)
            } catch (_: Exception) {
                clearSelection()
                notifyUser("Could not complete the change. Check the current rows and try again.")
            } finally {
                busy = false
            }
        }
    }

    private fun conflict(undo: Boolean = false) {
        clearSelection()
        notifyUser(if (undo) "Cannot undo. A record or its original location changed."
            else "Record or collection changed. Review the latest rows and try again.")
    }

    private fun notifyUser(message: String) {
        snackbar.currentSnackbarData?.dismiss()
        viewModelScope.launch { snackbar.showSnackbar(message) }
    }
}
