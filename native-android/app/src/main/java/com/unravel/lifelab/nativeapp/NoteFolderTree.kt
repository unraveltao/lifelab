package com.unravel.lifelab.nativeapp

/**
 * Phase D1: pure, read-only display projection of the stored NoteFolder.parentId graph.
 *
 * This helper never writes to the repository, never repairs folders and never mutates the input
 * list. Every distinct folder id in the input appears exactly once in [allRows], so a broken parent
 * link can never hide a folder or the notes inside it.
 *
 * Placement rules:
 *  - parentId == null          -> genuine root at depth 0.
 *  - parentId == own id        -> self cycle, shown as a fallback root.
 *  - parentId not in the input -> orphan, shown as a fallback root (normalized parentId is null).
 *  - any id still unvisited    -> only reachable through a cycle. The first reachable cycle node in input order
 *                                 becomes a fallback root and the rest hang below it.
 *
 * All traversal is iterative, with an explicit stack and a visited-id guard.
 */

private const val PATH_SEPARATOR = " / "

data class NoteFolderTreeRow(
    val id: String,
    val label: String,
    val parentId: String?,
    val depth: Int,
    val hasChildren: Boolean,
    val fallback: Boolean,
    val displayPath: String,
)

private class TraversalFrame(
    val id: String,
    val parentId: String?,
    val depth: Int,
    val fallback: Boolean,
    val plainPath: String,
)

class NoteFolderTree private constructor(
    val allRows: List<NoteFolderTreeRow>,
    private val rowsById: Map<String, NoteFolderTreeRow>,
) {

    /** Ids that own a disclosure toggle. Passing this to [visibleRows] returns [allRows]. */
    val fullyExpandedIds: Set<String> = allRows.filter { it.hasChildren }.map { it.id }.toSet()

    /** Null for an unknown id, so a deleted destination cannot produce a phantom row. */
    fun rowFor(id: String?): NoteFolderTreeRow? = if (id == null) null else rowsById[id]

    /**
     * Ids that must be expanded to reveal [currentId]. Returns ancestors only, and an empty set when
     * the current id is null or no longer exists. The walk follows normalized parents and is guarded,
     * so it terminates for any input.
     */
    fun initialExpandedIds(currentId: String?): Set<String> {
        val current = rowFor(currentId) ?: return emptySet()
        val expanded = LinkedHashSet<String>()
        var parentId = current.parentId
        while (parentId != null && expanded.add(parentId)) {
            parentId = rowsById[parentId]?.parentId
        }
        return expanded
    }

    /**
     * Rows whose whole ancestor chain is visible and expanded. [allRows] is in pre-order, so a parent
     * is always decided before its children. Unknown ids in [expandedIds] are ignored.
     */
    fun visibleRows(expandedIds: Collection<String>): List<NoteFolderTreeRow> {
        val expanded = HashSet<String>(expandedIds.size)
        expanded.addAll(expandedIds)
        val visible = ArrayList<NoteFolderTreeRow>()
        val visibleIds = HashSet<String>()
        for (row in allRows) {
            val parentId = row.parentId
            if (parentId == null || (visibleIds.contains(parentId) && expanded.contains(parentId))) {
                visible.add(row)
                visibleIds.add(row.id)
            }
        }
        return visible
    }

    companion object {

        fun build(folders: List<NoteFolder>): NoteFolderTree {
            // Distinct by id, first occurrence wins; input order is preserved and never mutated.
            val byId = LinkedHashMap<String, NoteFolder>(folders.size)
            for (folder in folders) {
                if (!byId.containsKey(folder.id)) byId[folder.id] = folder
            }
            val ids = ArrayList<String>(byId.keys)

            val childrenOf = HashMap<String, MutableList<String>>()
            val seeds = ArrayList<String>()
            for (id in ids) {
                val parentId = byId.getValue(id).parentId
                when {
                    parentId == null -> seeds.add(id)
                    parentId == id -> seeds.add(id)
                    !byId.containsKey(parentId) -> seeds.add(id)
                    else -> childrenOf.getOrPut(parentId) { ArrayList() }.add(id)
                }
            }

            val visited = HashSet<String>(ids.size)
            val rows = ArrayList<NoteFolderTreeRow>(ids.size)
            val pending = ArrayDeque<TraversalFrame>()

            fun drain() {
                while (pending.isNotEmpty()) {
                    val frame = pending.removeLast()
                    if (!visited.add(frame.id)) continue
                    val kids = childrenOf[frame.id].orEmpty().filter { !visited.contains(it) }
                    rows.add(
                        NoteFolderTreeRow(
                            id = frame.id,
                            label = byId.getValue(frame.id).name,
                            parentId = frame.parentId,
                            depth = frame.depth,
                            hasChildren = kids.isNotEmpty(),
                            fallback = frame.fallback,
                            displayPath = frame.plainPath,
                        )
                    )
                    for (index in kids.indices.reversed()) {
                        val kid = kids[index]
                        pending.addLast(
                            TraversalFrame(
                                id = kid,
                                parentId = frame.id,
                                depth = frame.depth + 1,
                                fallback = frame.fallback,
                                plainPath = frame.plainPath + PATH_SEPARATOR + byId.getValue(kid).name,
                            )
                        )
                    }
                }
            }

            for (index in seeds.indices.reversed()) {
                val id = seeds[index]
                val folder = byId.getValue(id)
                pending.addLast(TraversalFrame(id, null, 0, folder.parentId != null, folder.name))
            }
            drain()

            // Force any remaining unvisited ids (cycle-only components) into deterministic fallback roots.
            var cursor = 0
            while (cursor < ids.size) {
                val id = ids[cursor]
                cursor++
                if (visited.contains(id)) continue
                // Walk toward the cycle before choosing a display root; a descendant may sort
                // before the loop itself. This preserves valid child edges within that component.
                val chainSeen = HashSet<String>()
                var rootId = id
                while (chainSeen.add(rootId)) {
                    val parent = byId.getValue(rootId).parentId
                    if (parent == null || !byId.containsKey(parent) || visited.contains(parent)) break
                    rootId = parent
                }
                pending.addLast(TraversalFrame(rootId, null, 0, true, byId.getValue(rootId).name))
                drain()
                // Defensive fallback in case an unexpected graph leaves the original id unvisited.
                if (!visited.contains(id)) {
                    pending.addLast(TraversalFrame(id, null, 0, true, byId.getValue(id).name))
                    drain()
                }
            }


            val pathCounts = HashMap<String, Int>(rows.size)
            for (row in rows) pathCounts[row.displayPath] = (pathCounts[row.displayPath] ?: 0) + 1

            val disambiguated = rows.map { row ->
                if ((pathCounts[row.displayPath] ?: 0) > 1) {
                    row.copy(displayPath = row.displayPath + " [" + row.id + "]")
                } else {
                    row
                }
            }

            // Even labels containing literal generated suffixes remain unambiguous.
            val seenPaths = HashSet<String>(disambiguated.size)
            val finalRows = disambiguated.map { row ->
                var path = row.displayPath
                var suffix = 0
                while (!seenPaths.add(path)) {
                    suffix++
                    path = row.displayPath + " [" + row.id + ":" + suffix + "]"
                }
                if (path == row.displayPath) row else row.copy(displayPath = path)
            }

            val rowsById = LinkedHashMap<String, NoteFolderTreeRow>(finalRows.size)
            for (row in finalRows) rowsById[row.id] = row
            return NoteFolderTree(finalRows, rowsById)
        }

    }
}
