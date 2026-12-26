package com.unravel.lifelab.nativeapp

enum class DrawerGlyph {
    INBOX,
    ARCHIVE,
    TRASH,
    FOLDER,
    LIST,
}

data class CollectionDrawerEntry(
    val key: String,
    val label: String,
    val count: Int?,
    val custom: Boolean = false,
    val enabled: Boolean = true,
    val glyph: DrawerGlyph? = null,
    val treeItem: Boolean = false,
    val depth: Int = 0,
    val hasChildren: Boolean = false,
    val expanded: Boolean = false,
    val accessibilityLabel: String? = null,
    val unavailableReason: String? = null,
    val countDescription: String? = null,
)

data class CollectionDrawerFilter(
    val key: String,
    val label: String,
    val count: Int,
    val selected: Boolean,
)

data class CollectionDrawerModel(
    val systemEntries: List<CollectionDrawerEntry>,
    val customEntries: List<CollectionDrawerEntry>,
    val filters: List<CollectionDrawerFilter>,
) {
    companion object {
        const val NOTE_INBOX_KEY = "unclassified"
        const val TASK_INBOX_KEY = "inbox"
        const val ARCHIVE_KEY = "archive"
        const val TRASH_KEY = "trash"
        const val NOTE_FOLDER_PREFIX = "folder:"
        const val TASK_LIST_PREFIX = "list:"
        const val FILTER_ALL_NOTES_KEY = "all"
        const val FILTER_FAVORITES_KEY = "favorites"
        const val FILTER_ALL_TASKS_KEY = "all"
        const val FILTER_STARRED_KEY = "starred"
        const val FILTER_TODAY_KEY = "today"
        private const val UNNAMED_TASK_LIST = "Unnamed list"

        fun notes(
            notes: List<Note>,
            folders: List<NoteFolder>,
            selectedKey: String?,
            expandedIds: Collection<String> = emptySet(),
        ): CollectionDrawerModel {
            val tree = NoteFolderTree.build(folders.filter { it.lifecycle == LifecycleState.ACTIVE })
            val expanded = expandedIds.toSet()
            val inboxCount = CollectionLogic.filterNotes(
                notes,
                CollectionLogic.NoteFilter.UNCLASSIFIED,
            ).size
            val systemEntries = systemEntries(
                NOTE_INBOX_KEY, inboxCount, "note", "folder",
                notes.count { it.lifecycle == LifecycleState.ARCHIVED },
                notes.count { it.lifecycle == LifecycleState.TRASH },
                folders.count { it.lifecycle == LifecycleState.TRASH },
            )
            val counts = notes.filter { it.lifecycle == LifecycleState.ACTIVE }.groupingBy { it.folderId }.eachCount()
            val duplicateNames = tree.allRows.groupingBy { NoteFolderMoveUi.displayLabel(it.label) }.eachCount()
            val customEntries = tree.visibleRows(expandedIds).map { row ->
                noteFolderEntry(row, counts[row.id] ?: 0, expanded, (duplicateNames[NoteFolderMoveUi.displayLabel(row.label)] ?: 0) > 1)
            }
            val allNotes = CollectionLogic.filterNotes(
                notes,
                CollectionLogic.NoteFilter.ALL,
            ).size
            val favoriteNotes = CollectionLogic.filterNotes(
                notes,
                CollectionLogic.NoteFilter.FAVORITES,
            ).size
            val filters = listOf(
                filter(FILTER_ALL_NOTES_KEY, "All notes", allNotes, selectedKey),
                filter(FILTER_FAVORITES_KEY, "Favorites", favoriteNotes, selectedKey),
            )
            return CollectionDrawerModel(
                systemEntries = systemEntries,
                customEntries = customEntries,
                filters = filters,
            )
        }

        fun tasks(
            tasks: List<Task>,
            lists: List<TaskList>,
            today: String,
            selectedKey: String?,
        ): CollectionDrawerModel {
            val inboxCount = CollectionLogic.filterTasks(
                tasks,
                CollectionLogic.TaskFilter.INBOX,
                today,
            ).size
            val systemEntries = systemEntries(
                TASK_INBOX_KEY, inboxCount, "task", "list",
                tasks.count { it.lifecycle == LifecycleState.ARCHIVED },
                tasks.count { it.lifecycle == LifecycleState.TRASH },
                lists.count { it.lifecycle == LifecycleState.TRASH },
            )
            val counts = tasks.filter { it.lifecycle == LifecycleState.ACTIVE }.groupingBy { it.listId }.eachCount()
            val customEntries = lists.filter { it.lifecycle == LifecycleState.ACTIVE }.distinctBy { it.id }.map { list ->
                val count = counts[list.id] ?: 0
                val name = list.name.trim().ifEmpty { UNNAMED_TASK_LIST }
                val label = if (name == "Inbox") "$name [${list.id}]" else name
                val description = countDescription(count, "task", "tasks")
                CollectionDrawerEntry(
                    key = TASK_LIST_PREFIX + list.id,
                    label = label,
                    count = count,
                    custom = true,
                    enabled = true,
                    glyph = DrawerGlyph.LIST,
                    treeItem = false,
                    depth = 0,
                    hasChildren = false,
                    expanded = false,
                    accessibilityLabel = "$label, id ${list.id}",
                    countDescription = description,
                )
            }
            val allTasks = CollectionLogic.filterTasks(
                tasks,
                CollectionLogic.TaskFilter.ALL,
                today,
            ).size
            val starredTasks = CollectionLogic.filterTasks(
                tasks,
                CollectionLogic.TaskFilter.STARRED,
                today,
            ).size
            val todayTasks = CollectionLogic.filterTasks(
                tasks,
                CollectionLogic.TaskFilter.TODAY,
                today,
            ).size
            val filters = listOf(
                filter(FILTER_ALL_TASKS_KEY, "All tasks", allTasks, selectedKey),
                filter(FILTER_STARRED_KEY, "Starred", starredTasks, selectedKey),
                filter(FILTER_TODAY_KEY, "Today", todayTasks, selectedKey),
            )
            return CollectionDrawerModel(
                systemEntries = systemEntries,
                customEntries = customEntries,
                filters = filters,
            )
        }

        fun expandedNoteIds(
            folders: List<NoteFolder>,
            selectedKey: String?,
            existingExpandedIds: Collection<String>,
        ): Set<String> {
            val tree = NoteFolderTree.build(folders.filter { it.lifecycle == LifecycleState.ACTIVE })
            val result = LinkedHashSet<String>()
            for (id in existingExpandedIds) {
                val row = tree.rowFor(id)
                if (row != null && row.hasChildren) result.add(id)
            }
            val selectedFolderId = folderIdFromKey(selectedKey)
            if (selectedFolderId != null) {
                for (ancestor in tree.initialExpandedIds(selectedFolderId)) {
                    val row = tree.rowFor(ancestor)
                    if (row != null && row.hasChildren) result.add(ancestor)
                }
            }
            return result
        }

        fun folderIdFromKey(key: String?): String? =
            if (key != null && key.startsWith(NOTE_FOLDER_PREFIX)) {
                key.removePrefix(NOTE_FOLDER_PREFIX).ifEmpty { null }
            } else {
                null
            }

        private fun systemEntries(
            inboxKey: String,
            inbox: Int,
            record: String,
            collection: String,
            archived: Int,
            trashed: Int,
            trashedCollections: Int,
        ): List<CollectionDrawerEntry> {
            fun records(count: Int) = countDescription(count, record, "${record}s")
            val trashDescription = if (trashedCollections == 0) records(trashed) else {
                records(trashed) + ", " + countDescription(trashedCollections, collection, "${collection}s")
            }
            return listOf(
                CollectionDrawerEntry(inboxKey, "Inbox", inbox, glyph = DrawerGlyph.INBOX,
                    accessibilityLabel = "Inbox", countDescription = records(inbox)),
                CollectionDrawerEntry(ARCHIVE_KEY, "Archive", archived, glyph = DrawerGlyph.ARCHIVE,
                    accessibilityLabel = "Archive", countDescription = records(archived)),
                CollectionDrawerEntry(TRASH_KEY, "Trash", trashed + trashedCollections, glyph = DrawerGlyph.TRASH,
                    accessibilityLabel = "Trash", countDescription = trashDescription),
            )
        }

        private fun noteFolderEntry(
            row: NoteFolderTreeRow,
            count: Int,
            expandedIds: Set<String>,
            duplicateName: Boolean,
        ): CollectionDrawerEntry {
            val label = noteFolderLabel(row, duplicateName)
            val description = countDescription(count, "note", "notes")
            val accessibility = NoteFolderMoveUi.rowContentDescription(row, null)
            return CollectionDrawerEntry(
                key = NOTE_FOLDER_PREFIX + row.id,
                label = label,
                count = count,
                custom = true,
                enabled = true,
                glyph = DrawerGlyph.FOLDER,
                treeItem = true,
                depth = row.depth,
                hasChildren = row.hasChildren,
                expanded = row.hasChildren && expandedIds.contains(row.id),
                accessibilityLabel = accessibility,
                countDescription = description,
            )
        }

        private fun noteFolderLabel(row: NoteFolderTreeRow, duplicateName: Boolean): String {
            val safe = NoteFolderMoveUi.displayLabel(row.label)
            if (row.label.isBlank() || safe == NoteFolderMoveUi.ROOT_LABEL || duplicateName) return "$safe [${row.id}]"
            return safe
        }

        private fun filter(
            key: String,
            label: String,
            count: Int,
            selectedKey: String?,
        ): CollectionDrawerFilter = CollectionDrawerFilter(
            key = key,
            label = label,
            count = count,
            selected = selectedKey == key,
        )

        private fun countDescription(
            count: Int,
            singular: String,
            plural: String,
        ): String = if (count == 1) "1 $singular" else "$count $plural"
    }
}
