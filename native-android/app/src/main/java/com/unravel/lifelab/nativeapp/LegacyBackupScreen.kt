package com.unravel.lifelab.nativeapp

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val EXPORT_FILE_NAME = "lifelab-legacy-original-backup.json"

private fun importIoErrorMessage(reason: LegacyBackupIoException.Reason): String = when (reason) {
    LegacyBackupIoException.Reason.INVALID_URI ->
        "The selected file could not be opened."
    LegacyBackupIoException.Reason.READ_FAILED ->
        "Could not read the selected file."
    LegacyBackupIoException.Reason.TOO_LARGE ->
        "The selected file is too large to import."
    LegacyBackupIoException.Reason.EMPTY ->
        "The selected file is empty."
    LegacyBackupIoException.Reason.WRITE_FAILED ->
        "Could not read the selected file."
}

private fun importErrorMessage(reason: LegacyImportReason): String = when (reason) {
    LegacyImportReason.ALREADY_HAS_DATA ->
        "Import refused: this app already contains data. Legacy import only works into an empty target."
    LegacyImportReason.DIFFERENT_ARCHIVE ->
        "Import refused: a different legacy backup was already imported. Only the exact same archive can be re-imported."
    LegacyImportReason.INVALID_BACKUP ->
        "Import refused: the selected file is not a valid legacy backup."
    LegacyImportReason.ARCHIVE_CORRUPT ->
        "Import refused: the backup failed its integrity check."
    LegacyImportReason.IMPORT_FAILED ->
        "Import failed. Nothing was changed."
    LegacyImportReason.ARCHIVE_NOT_FOUND ->
        "No imported legacy backup is available to export."
}

private fun exportRestoreErrorMessage(reason: LegacyImportReason): String = when (reason) {
    LegacyImportReason.ARCHIVE_NOT_FOUND ->
        "No imported legacy backup is available to export."
    LegacyImportReason.ARCHIVE_CORRUPT ->
        "The stored original backup failed its integrity check and cannot be exported."
    else ->
        "Could not prepare the original backup for export."
}

private fun exportWriteErrorMessage(reason: LegacyBackupIoException.Reason): String = when (reason) {
    LegacyBackupIoException.Reason.INVALID_URI ->
        "The selected destination could not be opened."
    LegacyBackupIoException.Reason.WRITE_FAILED ->
        "Could not write the export file."
    LegacyBackupIoException.Reason.EMPTY,
    LegacyBackupIoException.Reason.TOO_LARGE,
    LegacyBackupIoException.Reason.READ_FAILED ->
        "The original backup could not be exported safely."
}

@Composable
fun LegacyBackupScreen(db: LifeDatabase, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val scope = rememberCoroutineScope()
    val repository = remember(db) { LegacyImportRepository(db) }
    val archiveDao = remember(db) { db.legacyArchiveDao() }

    var isBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var latestArchive by remember { mutableStateOf<LegacyImport?>(null) }
    var latestLoaded by remember { mutableStateOf(false) }
    var archiveLoadSeq by remember { mutableStateOf(0) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingExportBytes by remember { mutableStateOf<ByteArray?>(null) }

    val importPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            pendingImportUri = null
            isBusy = false
            statusMessage = "Import cancelled."
        } else {
            pendingImportUri = uri
            isBusy = false
        }
    }

    val exportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val bytes = pendingExportBytes
        if (uri == null) {
            pendingExportBytes = null
            isBusy = false
            statusMessage = "Export cancelled."
        } else if (bytes == null) {
            pendingExportBytes = null
            isBusy = false
            errorMessage = "Could not prepare the original backup for export."
        } else {
            errorMessage = null
            statusMessage = null
            scope.launch {
                try {
                    LegacyBackupIo.writeOriginal(resolver, uri, bytes)
                    statusMessage = "Exported the original imported backup."
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LegacyBackupIoException) {
                    errorMessage = exportWriteErrorMessage(e.reason)
                } catch (_: Exception) {
                    errorMessage = "Could not write the export file."
                } finally {
                    pendingExportBytes = null
                    isBusy = false
                }
            }
        }
    }

    suspend fun refreshLatestArchive(): Boolean {
        val seq = ++archiveLoadSeq
        return try {
            val latest = archiveDao.getLatestImport()
            if (seq == archiveLoadSeq) {
                latestArchive = latest
                latestLoaded = true
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (seq == archiveLoadSeq) {
                latestArchive = null
                latestLoaded = false
            }
            false
        }
    }

    LaunchedEffect(db) {
        if (!refreshLatestArchive()) {
            errorMessage = "Could not check for an existing imported legacy backup."
        }
    }

    fun startImportPicker() {
        if (isBusy || pendingImportUri != null) return
        errorMessage = null
        statusMessage = null
        pendingImportUri = null
        isBusy = true
        try {
            importPicker.launch(arrayOf("application/json", "*/*"))
        } catch (_: Exception) {
            isBusy = false
            errorMessage = "Could not open the file picker."
        }
    }

    fun startImport(uri: Uri) {
        if (isBusy) return
        isBusy = true
        errorMessage = null
        statusMessage = null
        scope.launch {
            try {
                val raw = LegacyBackupIo.readBounded(resolver, uri)
                val result = repository.importBackup(raw)
                statusMessage = if (result.alreadyImported) {
                    "This exact legacy backup was already imported; skipped. Notes: ${result.noteCount}, tasks: ${result.taskCount}, subtasks: ${result.subtaskCount}."
                } else {
                    "Imported legacy backup. Notes: ${result.noteCount}, tasks: ${result.taskCount}, subtasks: ${result.subtaskCount}."
                }
                if (!refreshLatestArchive()) {
                    errorMessage = "The import finished, but the stored archive could not be checked for export."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LegacyBackupIoException) {
                errorMessage = importIoErrorMessage(e.reason)
            } catch (e: LegacyImportException) {
                errorMessage = importErrorMessage(e.reason)
            } catch (_: Exception) {
                errorMessage = "Import failed. Nothing was changed."
            } finally {
                isBusy = false
            }
        }
    }

    fun startExport() {
        if (isBusy || pendingImportUri != null) return
        if (!latestLoaded) return
        val archive = latestArchive ?: return
        errorMessage = null
        statusMessage = null
        pendingExportBytes = null
        isBusy = true
        scope.launch {
            var pickerLaunched = false
            try {
                val original = repository.restoreOriginal(archive.sha256)
                pendingExportBytes = original
                exportPicker.launch(EXPORT_FILE_NAME)
                pickerLaunched = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: LegacyImportException) {
                pendingExportBytes = null
                errorMessage = exportRestoreErrorMessage(e.reason)
            } catch (_: Exception) {
                pendingExportBytes = null
                errorMessage = "Could not prepare the original backup for export."
            } finally {
                if (!pickerLaunched) isBusy = false
            }
        }
    }

    BackHandler(enabled = true) {
        if (!isBusy) {
            if (pendingImportUri != null) {
                pendingImportUri = null
            } else {
                onDismiss()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = { if (!isBusy && pendingImportUri == null) onDismiss() },
                    enabled = !isBusy
                ) {
                    Text("Back")
                }
                Text(
                    text = "Legacy backup",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = "Import a legacy JSON backup into this app, or export the exact original legacy backup file that was imported. The export here is the original imported archive, not a current-app export of later changes.",
                style = MaterialTheme.typography.bodyMedium
            )

            errorMessage?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            statusMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            OutlinedButton(
                onClick = { startImportPicker() },
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Import legacy backup (JSON)")
            }

            Button(
                onClick = { startExport() },
                enabled = !isBusy && pendingImportUri == null && latestLoaded && latestArchive != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Export ORIGINAL imported backup")
            }

            Text(
                text = when {
                    !latestLoaded -> "Checking for an imported legacy backup…"
                    latestArchive == null -> "No imported legacy backup is available to export."
                    else -> "Export is available for the original imported backup, not a current-app export."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isBusy) {
                Text(
                    text = "Working…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    pendingImportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = {
                if (!isBusy) pendingImportUri = null
            },
            title = { Text("Confirm legacy backup import") },
            text = {
                Text(
                    "Import this legacy backup?\n\n" +
                        "• Import is allowed only into an empty target or when this is the exact same archive already imported.\n" +
                        "• Existing data without this exact imported archive, or a different archive, will be refused.\n" +
                        "• The source file will not be changed, and nothing will be overwritten."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!isBusy) {
                            pendingImportUri = null
                            startImport(uri)
                        }
                    },
                    enabled = !isBusy
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!isBusy) pendingImportUri = null
                    },
                    enabled = !isBusy
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
