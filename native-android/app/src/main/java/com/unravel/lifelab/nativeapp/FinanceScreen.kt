package com.unravel.lifelab.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unravel.lifelab.nativeapp.FinanceLedger.Kind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

@Composable
internal fun FinanceScreen(state: FinanceState, page: FinancePage, bottomBar: @Composable (FinanceLedger.Account?) -> Unit) {
    if (page == FinancePage.Import) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding()) {
                FinanceImportScreen(state.repository, state::back)
            }
        }
        return
    }

    var discard by remember(page) { mutableStateOf(false) }
    fun back() {
        if (state.busy) return
        when {
            page is FinancePage.Editor && page.review != null -> page.review = null
            page is FinancePage.Editor && page.fields != page.initial -> discard = true
            page is FinancePage.Create && page.fields != page.initial -> discard = true
            else -> state.back()
        }
    }
    BackHandler { back() }
    if (discard) FinanceConfirm("Discard changes?", "Unsaved changes will be lost.", "Discard", { discard = false }, state::back)
    var account by remember(page) { mutableStateOf<FinanceLedger.Account?>(null) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = { if (page.root) bottomBar(account) },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::back, enabled = !state.busy) {
                    Icon(Icons.Filled.ArrowBack, "Back")
                }
                Text(page.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { message ->
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { state.error = null }) { Text("Dismiss") }
                }
            }
            FinanceRead(state.repository, source = { state.repository.observe().map { FinanceIndex(it) } }) { index ->
                val filter = (page as? FinancePage.Transactions)?.filter?.accountId
                SideEffect { account = index.suggestedAccount(filter) }
                key(page) {
                    when (page) {
                        FinancePage.Overview -> FinanceOverview(state, index)
                        FinancePage.Accounts -> FinanceAccounts(state, index)
                        FinancePage.Categories -> FinanceCategories(state, index)
                        FinancePage.Notes -> FinanceNotes(state)
                        is FinancePage.Transactions -> FinanceTransactions(state, index, page)
                        is FinancePage.Detail -> FinanceDetail(state, index, page.id)
                        is FinancePage.Editor -> FinanceEditor(state, index, page)
                        is FinancePage.Create -> FinanceCreate(state, page)
                        is FinancePage.Receipt -> FinanceReceiptScreen(state, index, page)
                        is FinancePage.MonthlyNote, is FinancePage.Local, FinancePage.Import -> Unit // Handled by the existing editors.
                    }
                }
            }
        }
    }
}

/** Restart reads on a new identity. Never show the previous record while the next one loads. */
@Composable
internal fun <T : Any> FinanceRead(
    vararg keys: Any?,
    showProgress: Boolean = true,
    source: () -> Flow<T>,
    content: @Composable (T) -> Unit,
) {
    // Treat the complete query as one key. Drop the old collector and its last value together.
    val request = keys.toList()
    var attempt by remember(request) { mutableIntStateOf(0) }
    val result by key(request, attempt) {
        remember(request, attempt) {
            source().map { Result.success(it) }.catch { e ->
                if (e is CancellationException) throw e
                emit(Result.failure(e))
            }.flowOn(Dispatchers.Default)
        }.collectAsStateWithLifecycle(initialValue = null)
    }
    val value = result?.getOrNull()
    when {
        value != null -> content(value)
        result == null -> if (showProgress) LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> TextButton(onClick = { attempt++ }) { Text("Could not load records. Retry") }
    }
}

@Composable
internal fun FinanceBody(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
internal fun FinanceHeading(title: String) {
    Text(title, Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun FinanceCaption(text: String) {
    val colors = MaterialTheme.colorScheme
    val muted = colors.onSurfaceVariant
    val contrast = (colors.background.luminance() + 0.05f) / (muted.luminance() + 0.05f)
    val tint = if (contrast in 1f..4.5f) lerp(muted, colors.onSurface, 0.25f) else muted
    Text(text, style = MaterialTheme.typography.bodyMedium, color = tint)
}

@Composable
internal fun FinanceAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled) { Text(label) }
}

@Composable
internal fun FinanceRow(title: String, subtitle: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(vertical = 10.dp), verticalArrangement = Arrangement.Center) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        subtitle?.let { FinanceCaption(it) }
    }
}

@Composable
internal fun <T> FinanceChoices(
    values: List<T>,
    selection: T,
    label: (T) -> String,
    enabled: Boolean = true,
    select: (T) -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    val highlight = if (palette.surface == Color.White) Color(0xFFE2EFE7) else palette.primaryContainer
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { item ->
            val selected = selection == item
            Surface(shape = RoundedCornerShape(20.dp),
                color = if (selected) highlight else palette.surfaceContainerLow,
                contentColor = if (selected) palette.onPrimaryContainer else palette.onSurface) {
                Box(Modifier.selectable(selected, enabled, Role.RadioButton) { select(item) }
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center) {
                    Text(label(item), style = if (selected) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
internal fun financeTint(kind: Kind): Color {
    val colors = MaterialTheme.colorScheme
    return when (kind) {
        Kind.INCOME -> if (colors.surface.luminance() < 0.5f) Color(0xFF8AD6AC) else Color(0xFF327A55)
        Kind.EXPENSE -> colors.error
        Kind.TRANSFER -> colors.onSurface
    }
}

@Composable
internal fun FinanceConfirm(
    title: String,
    message: String,
    action: String,
    cancel: () -> Unit,
    confirm: () -> Unit,
) {
    AlertDialog(onDismissRequest = cancel, containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = confirm) { Text(action) } },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } })
}
