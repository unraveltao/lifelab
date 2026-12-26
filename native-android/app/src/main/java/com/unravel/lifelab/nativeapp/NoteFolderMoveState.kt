package com.unravel.lifelab.nativeapp

object NoteFolderMoveUi {
    const val ROOT_LABEL = "Inbox"
    const val UNNAMED_FOLDER = "Unnamed folder"
    private const val INDENT_STEP_DP = 16
    private const val MAX_INDENT_DP = 96

    fun keyFor(id: String?): String = if (id == null) "root:" else "folder:$id"

    fun displayLabel(label: String): String =
        label.trim().ifEmpty { UNNAMED_FOLDER }

    fun displayPath(row: NoteFolderTreeRow): String {
        val path = row.displayPath.trim()
        val label = path.ifEmpty { displayLabel(row.label) }
        return if (label == ROOT_LABEL) "$label [${row.id}]" else label
    }

    fun indentationDp(depth: Int): Int =
        depth.coerceIn(0, MAX_INDENT_DP / INDENT_STEP_DP) * INDENT_STEP_DP

    fun isEligibleDestination(tree: NoteFolderTree?, id: String?): Boolean =
        tree != null && (id == null || tree.rowFor(id)?.fallback == false)

    fun canConfirm(
        currentId: String?,
        selectedId: String?,
        tree: NoteFolderTree?,
        busy: Boolean,
        mixedParents: Boolean = false,
    ): Boolean = !busy && tree != null && (mixedParents || selectedId != currentId) &&
        isEligibleDestination(tree, selectedId)

    fun shouldShowMissing(
        tree: NoteFolderTree?,
        selectedId: String?,
        pendingCreatedId: String?,
    ): Boolean = tree != null && selectedId != null &&
        selectedId != pendingCreatedId && tree.rowFor(selectedId) == null

    fun shouldShowPending(
        tree: NoteFolderTree?,
        pendingCreatedId: String?,
    ): Boolean = tree != null && pendingCreatedId != null && tree.rowFor(pendingCreatedId) == null

    fun rowContentDescription(row: NoteFolderTreeRow, currentId: String?): String {
        val parts = mutableListOf<String>()
        parts.add(displayLabel(row.label))
        parts.add("path ${displayPath(row)}")
        parts.add("id ${row.id}")
        if (row.fallback) parts.add(if (row.depth == 0) "fallback root" else "recovered hierarchy")
        if (row.id == currentId) parts.add("current folder")
        return parts.joinToString(", ")
    }
}
