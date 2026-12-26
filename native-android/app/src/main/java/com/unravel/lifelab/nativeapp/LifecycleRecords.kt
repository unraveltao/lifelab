package com.unravel.lifelab.nativeapp

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// Enum names are stored in Room. IDs are scoped by kind, including numeric record IDs.
enum class LifecycleKind { NOTE, TASK, FOLDER, LIST }

data class LifecycleKey(val kind: LifecycleKind, val itemId: String) {
    val isCollection: Boolean get() = kind == LifecycleKind.FOLDER || kind == LifecycleKind.LIST
}

data class LifecyclePosition(
    @Embedded val state: LifecycleSnapshot,
    val parentId: String?,
    val writeRevision: Long,
) {
    fun validated(): Boolean = writeRevision >= 0L &&
        LifecycleSnapshot.validated(state.lifecycle, state.lifecycleRevision, state.trashedAt, state.trashOrigin) != null

    fun isActive(): Boolean = validated() && state.lifecycle == LifecycleState.ACTIVE
}

/** Capture this from the displayed row, never by reloading an ID just before a write. */
data class LifecycleRef(@Embedded val key: LifecycleKey, @Embedded val position: LifecyclePosition)

fun Note.lifecycleRef() = LifecycleRef(
    LifecycleKey(LifecycleKind.NOTE, id.toString()),
    LifecyclePosition(LifecycleSnapshot(lifecycle, lifecycleRevision, trashedAt, trashOrigin), folderId, writeRevision)
)

fun Task.lifecycleRef() = LifecycleRef(
    LifecycleKey(LifecycleKind.TASK, id.toString()),
    LifecyclePosition(LifecycleSnapshot(lifecycle, lifecycleRevision, trashedAt, trashOrigin), listId, writeRevision)
)

fun NoteFolder.lifecycleRef() = LifecycleRef(
    LifecycleKey(LifecycleKind.FOLDER, id),
    LifecyclePosition(LifecycleSnapshot(lifecycle, lifecycleRevision, trashedAt, trashOrigin), parentId, 0)
)

fun TaskList.lifecycleRef() = LifecycleRef(
    LifecycleKey(LifecycleKind.LIST, id),
    LifecyclePosition(LifecycleSnapshot(lifecycle, lifecycleRevision, trashedAt, trashOrigin), null, 0)
)

enum class RestoreFallback { REQUIRE_ORIGINAL, ALLOW_TOP_LEVEL }

class LifecycleConflict(message: String) : IllegalStateException(message)

internal fun guard(condition: Boolean, message: String = "Record or collection changed. Refresh and try again.") {
    if (!condition) throw LifecycleConflict(message)
}

data class LifecycleReceipt(
    val eventId: Long,
    val changed: List<LifecycleRef>,
    val restoredAtTopLevel: Set<LifecycleKey>,
)

class TrashPreview internal constructor(
    val root: LifecycleRef,
    internal val members: Map<LifecycleKey, LifecyclePosition>,
    internal val ancestors: List<LifecycleRef>,
) {
    val alreadyTrashed = members.values.count { it.state.lifecycle == LifecycleState.TRASH }
    val affectedCollections = members.count { it.key.isCollection && it.value.state.lifecycle != LifecycleState.TRASH }
    val affectedRecords = members.size - alreadyTrashed - affectedCollections
    val previouslyArchived = members.values.count { it.state.lifecycle == LifecycleState.ARCHIVED }
}

// No title, body, link or attachment copies in the journal. The rows stay in place.
@Entity(tableName = "lifecycle_events")
data class LifecycleEvent(
    @PrimaryKey(autoGenerate = true) val eventId: Long = 0,
    val action: String,
    val occurredAt: Long,
    @Embedded(prefix = "root_") val root: LifecycleKey?,
    val memberCount: Int,
    val undoOf: Long? = null,
)

@Entity(
    tableName = "lifecycle_members",
    primaryKeys = ["eventId", "kind", "itemId"],
    indices = [Index(value = ["kind", "itemId", "eventId"])],
    foreignKeys = [
        ForeignKey(entity = LifecycleEvent::class, parentColumns = ["eventId"], childColumns = ["eventId"])
    ]
)
data class LifecycleMember(
    val eventId: Long,
    @Embedded val key: LifecycleKey,
    @Embedded(prefix = "old_") val before: LifecyclePosition,
    @Embedded(prefix = "new_") val after: LifecyclePosition,
)
