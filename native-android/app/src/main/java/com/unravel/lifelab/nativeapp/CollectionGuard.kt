package com.unravel.lifelab.nativeapp

// Walk stored links, never the display tree's synthetic roots for broken paths.
// A null root requests the entire forest in import order and rejects unreachable rows.
internal fun parentFirstFolders(folders: List<NoteFolder>, rootId: String? = null): List<NoteFolder> {
    val children = folders.groupBy { it.parentId }
    val visited = hashSetOf<String>()
    val result = if (rootId == null) {
        ArrayList(children[null].orEmpty())
    } else {
        val root = folders.singleOrNull { it.id == rootId } ?: throw LifecycleConflict("Invalid folder root.")
        arrayListOf(root)
    }
    var index = 0
    while (index < result.size) {
        val id = result[index++].id
        guard(id.isNotBlank() && visited.add(id), "Invalid folder tree.")
        result.addAll(children[id].orEmpty())
    }
    guard(rootId != null || result.size == folders.size, "Unreachable folders.")
    return result
}

/** Transaction-local view. Never cache a hierarchy across transactions. */
internal class CollectionGuard(private val dao: LifecycleDao) {
    private val collections = mutableMapOf<LifecycleKey, LifecycleRef>()

    suspend fun find(key: LifecycleKey): LifecycleRef? {
        val id = key.itemId
        if (id.isBlank()) return null
        collections[key]?.let { return it }
        val ref = when (key.kind) {
            LifecycleKind.FOLDER -> dao.folder(id)?.lifecycleRef()
            LifecycleKind.LIST -> dao.taskList(id)?.lifecycleRef()
            LifecycleKind.NOTE, LifecycleKind.TASK -> {
                val number = id.toLongOrNull() ?: return null
                if (number <= 0 || number.toString() != id) return null
                if (key.kind == LifecycleKind.NOTE) dao.note(number) else dao.task(number)
            }
        }
        if (key.isCollection && ref != null) collections[key] = ref
        return ref
    }

    suspend fun checkCurrent(ref: LifecycleRef) {
        guard(ref.position.validated() && find(ref.key) == ref)
    }

    suspend fun eligible(kind: LifecycleKind, parent: String?): Boolean =
        ancestors(kind, parent) != null

    private suspend fun ancestors(kind: LifecycleKind, parent: String?): List<LifecycleRef>? {
        if (parent == null) return emptyList()
        if (kind == LifecycleKind.LIST) return null
        val owner = if (kind == LifecycleKind.TASK) LifecycleKind.LIST else LifecycleKind.FOLDER
        val path = mutableListOf<LifecycleRef>()
        val seen = hashSetOf<String>()
        var id: String? = parent
        while (id != null) {
            if (!seen.add(id)) return null
            val row = find(LifecycleKey(owner, id)) ?: return null
            if (!row.position.isActive()) return null
            path.add(row)
            id = row.position.parentId
        }
        return path
    }

    suspend fun preview(root: LifecycleRef): TrashPreview {
        checkCurrent(root)
        guard(root.key.isCollection && root.position.state.lifecycle != LifecycleState.TRASH)
        val path = ancestors(root.key.kind, root.position.parentId) ?: throw LifecycleConflict("Invalid collection path.")
        return TrashPreview(root, scope(root), path)
    }

    /** Include independent trash in the snapshot, but never take ownership of it. */
    suspend fun scope(root: LifecycleRef): Map<LifecycleKey, LifecyclePosition> {
        val rows = linkedMapOf(root.key to root.position)
        if (root.key.kind == LifecycleKind.LIST) {
            for (task in dao.tasksIn(root.key.itemId)) rows[task.key] = task.position
        } else {
            guard(root.key.kind == LifecycleKind.FOLDER)
            val folders = parentFirstFolders(dao.folders(), root.key.itemId)
            for (folder in folders) {
                val ref = folder.lifecycleRef()
                collections[ref.key] = ref
                rows[ref.key] = ref.position
            }
            // Stay below the SQLite bind limit on API 26. No note bodies enter a preview.
            for (chunk in folders.chunked(500)) {
                for (note in dao.notesIn(chunk.map { it.id })) rows[note.key] = note.position
            }
        }
        for ((key, row) in rows) {
            guard(row.validated())
            if (key == root.key || row.state.lifecycle == LifecycleState.TRASH) continue
            val owner = if (key.kind == LifecycleKind.TASK) LifecycleKind.LIST else LifecycleKind.FOLDER
            val parent = rows[LifecycleKey(owner, checkNotNull(row.parentId))]
            guard(parent != null && parent.state.lifecycle != LifecycleState.TRASH, "Inconsistent trash membership.")
        }
        return rows
    }
}
