package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
fun LifeBottomBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    onQuickNote: () -> Unit,
    onQuickTask: () -> Unit,
    onImportFile: () -> Unit,
    onAddTransaction: (() -> Unit)? = null,
    personalActions: List<Pair<String, () -> Unit>> = emptyList(),
) {
    var expanded by remember { mutableStateOf(false) }
    val tabs = listOf("Overview" to Icons.Outlined.Home, "Notes" to Icons.Outlined.Create, "Tasks" to Icons.Outlined.CheckCircle, "Menu" to Icons.Outlined.Menu)
    Box(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.weight(1f).height(60.dp),
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 6.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    tabs.forEachIndexed { index, (label, icon) ->
                        val active = selected == index
                        val tint = if (active) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        val pill = if (active) Modifier.clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer) else Modifier
                        Box(
                            Modifier.weight(1f).height(48.dp)
                                .selectable(selected = active, role = Role.Tab, onClick = { onSelect(index) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.fillMaxWidth().padding(horizontal = 2.dp).height(48.dp).then(pill), contentAlignment = Alignment.Center) {
                                Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Box {
                Surface(
                    onClick = { expanded = true },
                    modifier = Modifier.size(56.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Add, "Quick actions", modifier = Modifier.size(24.dp))
                    }
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, shape = RoundedCornerShape(16.dp), modifier = Modifier.width(211.dp)) {
                    personalActions.forEach { (label, action) ->
                        DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(Icons.Outlined.Add, null) },
                            onClick = { expanded = false; action() })
                    }
                    if (onAddTransaction != null) {
                        DropdownMenuItem(text = { Text("Add transaction") }, leadingIcon = { ShortcutIcon(FinancePage.Accounts) },
                            onClick = { expanded = false; onAddTransaction() })
                    }
                    DropdownMenuItem(text = { Text("Quick Note") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                        onClick = { expanded = false; onQuickNote() })
                    DropdownMenuItem(text = { Text("Quick Task") }, leadingIcon = { Icon(Icons.Outlined.CheckCircle, null) },
                        onClick = { expanded = false; onQuickTask() })
                    DropdownMenuItem(text = { Text("Import File") }, leadingIcon = { ImportFileIcon() },
                        onClick = { expanded = false; onImportFile() })
                }
            }
        }
    }
}

@Composable
private fun ImportFileIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(color, Offset(w * x1, h * y1), Offset(w * x2, h * y2), 1.6.dp.toPx(), StrokeCap.Round)
        }
        line(.24f,.10f,.60f,.10f); line(.60f,.10f,.77f,.27f)
        line(.77f,.27f,.77f,.88f); line(.77f,.88f,.24f,.88f)
        line(.24f,.88f,.24f,.10f); line(.60f,.10f,.60f,.27f); line(.60f,.27f,.77f,.27f)
        line(.50f,.38f,.50f,.70f); line(.38f,.58f,.50f,.70f); line(.62f,.58f,.50f,.70f)
    }
}
