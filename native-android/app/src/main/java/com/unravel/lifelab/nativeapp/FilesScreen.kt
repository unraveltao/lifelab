package com.unravel.lifelab.nativeapp

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FilesScreen(
    repository: StoredFileRepository,
    importOnOpen: Boolean,
    onImportHandled: () -> Unit,
    onBack: () -> Unit,
    focusId: String? = null,
    relatedRecords: (@Composable (StoredFile, Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val handleImport by rememberUpdatedState(onImportHandled)
    var files by remember { mutableStateOf<List<StoredFile>?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pickerActive by rememberSaveable { mutableStateOf(false) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerLaunched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(repository, focusId) {
        try { repository.observeAll().collect { rows ->
            files = if (focusId == null) rows else rows.filter { it.id == focusId }
        } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { errorMessage = "Unable to load files." }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        pickerActive = false
        if (uri == null || busy) return@rememberLauncherForActivityResult
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            errorMessage = "Unsupported file source."
            return@rememberLauncherForActivityResult
        }
        busy = true
        errorMessage = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ensureActive()
                    val resolver = context.applicationContext.contentResolver
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (i >= 0 && c.moveToFirst()) c.getString(i)?.takeIf { it.isNotBlank() } else null
                    } ?: "Unnamed file"
                    val mime = resolver.getType(uri) ?: "application/octet-stream"
                    val stream = resolver.openInputStream(uri) ?: error("Unable to open selected file")
                    stream.use { input ->
                        ensureActive()
                        repository.importFile(input, name, mime)
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { errorMessage = "Could not import the selected file." }
            finally { busy = false }
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        pickerActive = false
        val id = exportId
        exportId = null
        if (uri == null || id == null || busy) return@rememberLauncherForActivityResult
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            errorMessage = "Unsupported export destination."
            return@rememberLauncherForActivityResult
        }
        busy = true
        errorMessage = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val (_, bytes) = repository.readVerified(id)
                    ensureActive()
                    val stream = context.applicationContext.contentResolver.openOutputStream(uri, "wt")
                        ?: error("Could not open export destination")
                    stream.use { output -> output.write(bytes); output.flush() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { errorMessage = "Could not export the file." }
            finally { busy = false }
        }
    }
    val startPicker: () -> Unit = {
        if (!busy && !pickerActive) {
            pickerActive = true
            try { picker.launch(arrayOf("*/*")) }
            catch (_: Exception) { pickerActive = false; errorMessage = "File picker unavailable." }
        }
    }
    LaunchedEffect(importOnOpen) {
        if (importOnOpen) {
            if (!pickerLaunched) { pickerLaunched = true; startPicker() }
            handleImport()
        }
    }
    BackHandler { if (!busy && !pickerActive) onBack() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onBack, Modifier.defaultMinSize(48.dp, 48.dp), enabled = !busy && !pickerActive) { Text("Back") }
                Text(if (focusId == null) "Files" else "Linked file", Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge)
                if (focusId == null) TextButton({ startPicker() }, Modifier.defaultMinSize(48.dp, 48.dp), enabled = !busy && !pickerActive) { Text("Import File") }
            }
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            val list = files
            if (list != null) errorMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            when {
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val message = errorMessage
                    if (message == null) CircularProgressIndicator() else Text(message, color = MaterialTheme.colorScheme.error)
                }
                list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (focusId == null) "No files yet." else "File unavailable.")
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.id }) { file ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                Text(file.displayName, style = MaterialTheme.typography.bodyLarge)
                                Text("${file.byteCount} bytes", style = MaterialTheme.typography.bodySmall)
                                relatedRecords?.invoke(file, !busy && !pickerActive)
                            }
                            TextButton(
                                onClick = {
                                    exportId = file.id
                                    pickerActive = true
                                    try { exportPicker.launch(file.displayName) }
                                    catch (_: Exception) {
                                        pickerActive = false
                                        exportId = null
                                        errorMessage = "Export picker unavailable."
                                    }
                                },
                                enabled = !busy && !pickerActive
                            ) { Text("Export") }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
