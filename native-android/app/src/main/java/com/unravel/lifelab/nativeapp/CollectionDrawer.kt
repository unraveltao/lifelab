package com.unravel.lifelab.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CollectionDrawer(
    title: String,
    model: CollectionDrawerModel,
    selectedKey: String,
    onSelect: (String) -> Unit,
    onCreate: () -> Unit,
    onRename: (String) -> Unit,
    onTrash: (String) -> Unit,
    onToggleExpand: (String) -> Unit = {},
    onDrawerOpened: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val destination = (model.systemEntries + model.customEntries).find { it.key == selectedKey }?.label
        ?: model.filters.find { it.selected && it.key != "all" }?.label
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    LaunchedEffect(drawerState.currentValue) {
        if (drawerState.currentValue == DrawerValue.Open) onDrawerOpened()
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = true,
        drawerContent = {
            BoxWithConstraints {
                val drawerWidth = maxWidth * 0.8f
                ModalDrawerSheet(
                    modifier = Modifier.width(drawerWidth),
                    drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                    drawerContainerColor = MaterialTheme.colorScheme.surface,
                    drawerContentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Collections",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))

                        model.systemEntries.forEach { entry ->
                            key(entry.key) {
                                CollectionDrawerRow(
                                    entry = entry,
                                    selected = entry.key == selectedKey,
                                    onSelect = {
                                        onSelect(entry.key)
                                        scope.launch { drawerState.close() }
                                    },
                                    onRename = {
                                        onRename(entry.key)
                                        scope.launch { drawerState.close() }
                                    },
                                    onTrash = {
                                        onTrash(entry.key)
                                        scope.launch { drawerState.close() }
                                    },
                                    onToggleExpand = { onToggleExpand(entry.key) },
                                )
                            }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 2.dp),
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )

                        model.customEntries.forEach { entry ->
                            key(entry.key) {
                                CollectionDrawerRow(
                                    entry = entry,
                                    selected = entry.key == selectedKey,
                                    onSelect = {
                                        onSelect(entry.key)
                                        scope.launch { drawerState.close() }
                                    },
                                    onRename = {
                                        onRename(entry.key)
                                        scope.launch { drawerState.close() }
                                    },
                                    onTrash = {
                                        onTrash(entry.key)
                                        scope.launch { drawerState.close() }
                                    },
                                    onToggleExpand = { onToggleExpand(entry.key) },
                                )
                            }
                        }

                        if (model.filters.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Filters",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                model.filters.forEach { filter ->
                                    FilterChip(
                                        selected = filter.selected,
                                        onClick = {
                                            onSelect(filter.key)
                                            scope.launch { drawerState.close() }
                                        },
                                        label = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(
                                                    text = filter.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                )
                                                Text(
                                                    text = filter.count.toString(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = {
                                onCreate()
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = "Add collection",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = { scope.launch { drawerState.open() } },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = "Open collections" },
                    ) {
                        Text(
                            text = "\u2630",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.clearAndSetSemantics { },
                        )
                    }
                    Text(
                        text = destination?.let { "$title · $it" } ?: title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun CollectionDrawerRow(
    entry: CollectionDrawerEntry,
    selected: Boolean,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onTrash: () -> Unit,
    onToggleExpand: () -> Unit,
) {
    var menuExpanded by remember(entry.key) { mutableStateOf(false) }
    val isEnabled = entry.enabled
    val rowColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val labelColor = when {
        !isEnabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val iconColor = when {
        !isEnabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val countColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val countTextColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(rowColor),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (entry.treeItem) {
            Spacer(Modifier.width((entry.depth.coerceIn(0, 3) * 8).dp))
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (entry.hasChildren) {
                    IconButton(
                        onClick = onToggleExpand,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics {
                                contentDescription = if (entry.expanded) {
                                    "Collapse ${entry.label}"
                                } else {
                                    "Expand ${entry.label}"
                                }
                                stateDescription = if (entry.expanded) "Expanded" else "Collapsed"
                            },
                    ) {
                        DisclosureGlyph(
                            expanded = entry.expanded,
                            tint = iconColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .clickable(enabled = isEnabled, onClick = onSelect)
                .semantics {
                    this.selected = selected
                    if (entry.treeItem && entry.hasChildren) {
                        stateDescription = if (entry.expanded) "Expanded" else "Collapsed"
                    }
                    if (!isEnabled) disabled()
                }
                .padding(
                    start = if (entry.treeItem) 0.dp else 12.dp,
                    end = 4.dp,
                    top = 6.dp,
                    bottom = 6.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            entry.glyph?.let { glyph ->
                DrawerGlyphIcon(
                    glyph = glyph,
                    tint = iconColor,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = entry.accessibilityLabel ?: entry.label
                    },
                )
                entry.unavailableReason?.let { reason ->
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }
            }
            entry.count?.let { count ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = countColor,
                    contentColor = countTextColor,
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .clearAndSetSemantics {
                                entry.countDescription?.let { contentDescription = it }
                            },
                    )
                }
            }
        }
        if (entry.custom) {
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(48.dp).semantics {
                        contentDescription = "More ${entry.label}"
                    },
                ) {
                    Text(
                        text = "⋯",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Move to Trash") },
                        onClick = {
                            menuExpanded = false
                            onTrash()
                        },
                    )
                }
            }
        }
    }
}
