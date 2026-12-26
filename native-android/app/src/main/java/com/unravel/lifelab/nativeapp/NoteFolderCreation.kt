package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.CancellationException

sealed interface NoteFolderCreateResult {
    data class Created(val folder: NoteFolder) : NoteFolderCreateResult
    data object BlankName : NoteFolderCreateResult
    data object InvalidParent : NoteFolderCreateResult
    data object Failed : NoteFolderCreateResult
}

suspend fun LifeDatabase.createNoteFolder(
    name: String,
    parentId: String?,
    idFactory: () -> String = { UUID.randomUUID().toString() },
): NoteFolderCreateResult {
    val cleanName = name.trim()
    if (cleanName.isEmpty()) return NoteFolderCreateResult.BlankName
    return try {
        val id = idFactory()
        require(id.isNotBlank())
        withTransaction {
            val dao = noteFolderDao()
            if (!CollectionGuard(lifecycleDao()).eligible(LifecycleKind.FOLDER, parentId)) {
                NoteFolderCreateResult.InvalidParent
            } else {
                val folder = NoteFolder(id = id, name = cleanName, parentId = parentId)
                dao.insert(folder)
                NoteFolderCreateResult.Created(folder)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        NoteFolderCreateResult.Failed
    }
}
