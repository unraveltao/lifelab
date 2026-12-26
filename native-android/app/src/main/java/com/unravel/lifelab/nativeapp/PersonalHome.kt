package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
private fun SectionHeader(title: String, action: String, open: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = open) { Text(action, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun RowScope.SpaceShortcut(symbol: PaperSymbol, label: String, open: () -> Unit) {
    Column(
        Modifier.weight(1f).clickable(role = Role.Button, onClick = open).heightIn(min = 60.dp).padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PaperIcon(symbol)
        Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun HomeRecord(symbol: PaperSymbol, title: String, caption: String, open: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open)
            .heightIn(min = 56.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PaperIcon(symbol)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    HorizontalDivider()
}

@Composable
internal fun SpaceOverview(state: PersonalState, space: PersonalSpace, canImport: Boolean) {
    val repo = state.repository(space)
    val health = space == PersonalSpace.HEALTH
    fun records(section: RecordSection = RecordSection.ALL, filter: String? = null) {
        state.open(PersonalPage.Records(space, section).also { it.filter = filter })
    }
    fun metrics() = state.open(PersonalPage.Metrics(space))
    val edge = MaterialTheme.colorScheme.outlineVariant
    PaperColumn {
        val radius = RoundedCornerShape(10.dp)
        Row(Modifier.fillMaxWidth().clip(radius).border(1.dp, edge, radius)
            .clickable(role = Role.Button) { state.open(PersonalPage.Write(space, space.ref, task = false)) }
            .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaperIcon(if (health) PaperSymbol.NOTE else PaperSymbol.PENCIL)
            Text(if (health) "Quick Note" else "Reflection", style = MaterialTheme.typography.bodyLarge)
        }
        FinanceRead(repo, source = { state.timeline(space, RecordSection.ALL, LifecycleState.ACTIVE) }) { rows ->
            val recent = rows.filter { it.timestamp != null && it.taskStatus == null }
                .sortedByDescending { it.timestamp }.take(3)
            Column {
                SectionHeader("Recent records", "See all") { records() }
                if (recent.isEmpty()) FinanceCaption("No recent entries. Open all records or add one below.")
                recent.forEach { row ->
                    val caption = if (row.target is RecordId.Note) row.caption.substringAfterLast('\n')
                        else row.caption.substringBefore('\n')
                    HomeRecord(row.symbol(), row.title, caption) { state.follow(space, row.target) }
                }
            }
            FinanceRead(repo, source = { repo.metrics.observe() }) { snapshot ->
                val pins = snapshot.definitions.filter { it.visibleOnOverview }.sortedBy { it.pinOrder }
                Column {
                    if (pins.isEmpty()) {
                        TextButton(onClick = ::metrics) { Text("Manage metrics") }
                    } else {
                        SectionHeader("My metrics", "Manage", ::metrics)
                        pins.forEach { metric ->
                            HomeRecord(metric.icon.symbol, metric.name, snapshot.overviewText(metric)) {
                                state.follow(space, space.domain(DomainRecordKind.METRIC_DEFINITION, metric.id))
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                if (health) {
                    SpaceShortcut(PaperSymbol.SYMPTOM, "Symptoms") { records(RecordSection.SYMPTOMS) }
                    SpaceShortcut(PaperSymbol.HISTORY, "History") { records(RecordSection.HISTORY) }
                } else {
                    SpaceShortcut(PaperSymbol.EMOTION, "Check-in") {
                        state.open(PersonalPage.Edit(space, DomainRecordKind.EMOTION_OBSERVATION))
                    }
                    SpaceShortcut(PaperSymbol.EVENT, "Events") { records(filter = DomainRecordKind.EVENT.personalLabel()) }
                }
                SpaceShortcut(PaperSymbol.NOTE, "Notes") { records(filter = "Note") }
                if (canImport) SpaceShortcut(PaperSymbol.IMPORT, "Import") { state.open(PersonalPage.Import(space)) }
            }
            HorizontalDivider()
            for (type in listOf(PickType.NOTES, PickType.TASKS)) {
                val notes = type == PickType.NOTES
                val group = if (notes) ActivityGroup.NOTES else ActivityGroup.TASKS
                val related = rows.filter { it.group == group }
                Column {
                    SectionHeader(if (notes) "Related notes" else "Related tasks", "Link") {
                        state.open(PersonalPage.Pick(space, space.ref, type))
                    }
                    if (related.isEmpty()) FinanceCaption(if (notes) "No linked notes." else "No linked tasks.")
                    related.take(2).forEach { row ->
                        if (notes) HomeRecord(PaperSymbol.NOTE, row.title, row.caption.substringBefore('\n')) {
                            state.follow(space, row.target)
                        } else PersonalRow(row.title, row.caption, row.taskStatus) { state.follow(space, row.target) }
                    }
                    if (related.size > 2) TextButton({ records(filter = if (notes) "Note" else "Task") }) {
                        Text("See all (${related.size})")
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PaperIcon(PaperSymbol.LINK)
                Box(Modifier.weight(1f).padding(start = 12.dp)) {
                    PersonalRow("Manage space links", "Notes, tasks and local files") {
                        state.open(PersonalPage.Links(space, space.ref))
                    }
                }
            }
        }
    }
}
