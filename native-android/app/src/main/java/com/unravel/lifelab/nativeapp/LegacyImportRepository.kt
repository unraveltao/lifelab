package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LegacyImportResult(
    val sha256: String,
    val alreadyImported: Boolean,
    val noteCount: Int,
    val taskCount: Int,
    val subtaskCount: Int,
)

class LegacyImportException(val reason: Reason) : Exception(reason.name) {
    enum class Reason {
        ALREADY_HAS_DATA,
        DIFFERENT_ARCHIVE,
        INVALID_BACKUP,
        ARCHIVE_CORRUPT,
        IMPORT_FAILED,
        ARCHIVE_NOT_FOUND,
    }
}

typealias LegacyImportReason = LegacyImportException.Reason

class LegacyImportRepository(private val db: LifeDatabase) {
    suspend fun importBackup(
        raw: ByteArray,
        importedAt: Long = System.currentTimeMillis(),
    ): LegacyImportResult {
        if (raw.isEmpty() || raw.size > 48 * 1024 * 1024) {
            throw LegacyImportException(LegacyImportReason.INVALID_BACKUP)
        }
        val rawCopy = raw.copyOf()

        val prepared = try {
            withContext(Dispatchers.Default) {
                val archive = LegacyArchiveCodec.prepare(rawCopy, importedAt)
                val v3 = LegacySchemaMigration.toV3(archive.document)
                val notePlan = LegacyNoteMapping.fromV3(v3)
                val taskPlan = LegacyTaskMapping.fromV3(v3)
                PreparedImport(
                    entry = archive.entry,
                    chunks = archive.chunks.toList(),
                    // Legacy exports may list a child before its parent. Keep creation guards enabled.
                    notePlan = notePlan.copy(folders = parentFirstFolders(notePlan.folders)),
                    taskPlan = taskPlan,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: LegacyArchiveCodecException) {
            throw LegacyImportException(LegacyImportReason.INVALID_BACKUP)
        } catch (_: LegacyJsonException) {
            throw LegacyImportException(LegacyImportReason.INVALID_BACKUP)
        } catch (_: LegacyMigrationException) {
            throw LegacyImportException(LegacyImportReason.INVALID_BACKUP)
        } catch (_: LegacyRelationException) {
            throw LegacyImportException(LegacyImportReason.INVALID_BACKUP)
        } catch (_: LifecycleConflict) {
            throw LegacyImportException(LegacyImportReason.INVALID_BACKUP)
        } catch (_: LegacyNoteMappingException) {
            throw LegacyImportException(LegacyImportReason.INVALID_BACKUP)
        } catch (_: LegacyTaskMappingException) {
            throw LegacyImportException(LegacyImportReason.INVALID_BACKUP)
        } catch (_: Exception) {
            throw LegacyImportException(LegacyImportReason.IMPORT_FAILED)
        }

        val sha = prepared.entry.sha256
        val noteCount = prepared.notePlan.notes.size
        val taskCount = prepared.taskPlan.tasks.size
        val subtaskCount = prepared.taskPlan.tasks.sumOf { it.subtasks.size }

        return try {
            db.withTransaction {
                val archiveDao = db.legacyArchiveDao()
                val existing = archiveDao.getImport(sha)
                if (existing != null) {
                    val storedChunks = archiveDao.getChunks(sha)
                    val restored = restoreVerified(existing, storedChunks)
                    if (!restored.contentEquals(rawCopy)) {
                        throw LegacyImportException(LegacyImportReason.ARCHIVE_CORRUPT)
                    }
                    return@withTransaction LegacyImportResult(
                        sha256 = sha,
                        alreadyImported = true,
                        noteCount = noteCount,
                        taskCount = taskCount,
                        subtaskCount = subtaskCount,
                    )
                }

                if (archiveDao.countImports() > 0) {
                    throw LegacyImportException(LegacyImportReason.DIFFERENT_ARCHIVE)
                }
                if (archiveDao.nativeRecordCount() > 0L || archiveDao.hasLifecycleHistory()) {
                    throw LegacyImportException(LegacyImportReason.ALREADY_HAS_DATA)
                }

                archiveDao.insertImport(prepared.entry)
                archiveDao.insertChunks(prepared.chunks)

                val mappings = ArrayList<LegacyIdMap>()
                val noteNativeIds = HashMap<String, Long>()

                val noteFolderDao = db.noteFolderDao()
                for (folder in prepared.notePlan.folders) {
                    noteFolderDao.insert(folder)
                    mappings.add(
                        LegacyIdMap(
                            importSha = sha,
                            kind = "folder",
                            parentLegacyId = "",
                            legacyId = folder.id,
                            nativeId = folder.id,
                        ),
                    )
                }

                val taskListDao = db.taskListDao()
                for (list in prepared.taskPlan.lists) {
                    taskListDao.insert(list)
                    mappings.add(
                        LegacyIdMap(
                            importSha = sha,
                            kind = "list",
                            parentLegacyId = "",
                            legacyId = list.id,
                            nativeId = list.id,
                        ),
                    )
                }
                mappings.add(
                    LegacyIdMap(
                        importSha = sha,
                        kind = "list",
                        parentLegacyId = "",
                        legacyId = "inbox",
                        nativeId = null,
                    ),
                )

                val noteDao = db.noteDao()
                for (item in prepared.notePlan.notes) {
                    val nativeId = noteDao.insert(item.note)
                    if (nativeId <= 0L) {
                        throw LegacyImportException(LegacyImportReason.IMPORT_FAILED)
                    }
                    noteNativeIds[item.legacyId] = nativeId
                    mappings.add(
                        LegacyIdMap(
                            importSha = sha,
                            kind = "note",
                            parentLegacyId = "",
                            legacyId = item.legacyId,
                            nativeId = nativeId.toString(),
                        ),
                    )
                }

                val taskDao = db.taskDao()
                val subtaskDao = db.subtaskDao()
                for (item in prepared.taskPlan.tasks) {
                    val taskNativeId = taskDao.insert(item.task)
                    if (taskNativeId <= 0L) {
                        throw LegacyImportException(LegacyImportReason.IMPORT_FAILED)
                    }
                    mappings.add(
                        LegacyIdMap(
                            importSha = sha,
                            kind = "task",
                            parentLegacyId = "",
                            legacyId = item.legacyId,
                            nativeId = taskNativeId.toString(),
                        ),
                    )

                    for (subtaskItem in item.subtasks) {
                        val subtaskNativeId = subtaskDao.insert(
                            subtaskItem.subtask.copy(taskId = taskNativeId),
                        )
                        if (subtaskNativeId <= 0L) {
                            throw LegacyImportException(LegacyImportReason.IMPORT_FAILED)
                        }
                        mappings.add(
                            LegacyIdMap(
                                importSha = sha,
                                kind = "subtask",
                                parentLegacyId = item.legacyId,
                                legacyId = subtaskItem.legacyId,
                                nativeId = subtaskNativeId.toString(),
                            ),
                        )
                    }

                    val legacyNoteId = item.legacyNoteId
                    if (legacyNoteId != null) {
                        val noteNativeId = noteNativeIds[legacyNoteId]
                            ?: throw LegacyImportException(LegacyImportReason.IMPORT_FAILED)
                        mappings.add(
                            LegacyIdMap(
                                importSha = sha,
                                kind = "task_note",
                                parentLegacyId = item.legacyId,
                                legacyId = legacyNoteId,
                                nativeId = noteNativeId.toString(),
                            ),
                        )
                    }
                }

                archiveDao.insertMappings(mappings)

                val storedEntry = archiveDao.getImport(sha)
                    ?: throw LegacyImportException(LegacyImportReason.IMPORT_FAILED)
                val storedChunks = archiveDao.getChunks(sha)
                val restored = restoreVerified(storedEntry, storedChunks)
                if (!restored.contentEquals(rawCopy)) {
                    throw LegacyImportException(LegacyImportReason.ARCHIVE_CORRUPT)
                }

                LegacyImportResult(
                    sha256 = sha,
                    alreadyImported = false,
                    noteCount = noteCount,
                    taskCount = taskCount,
                    subtaskCount = subtaskCount,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LegacyImportException) {
            throw e
        } catch (_: Exception) {
            throw LegacyImportException(LegacyImportReason.IMPORT_FAILED)
        }
    }

    suspend fun restoreOriginal(sha: String): ByteArray {
        return try {
            db.withTransaction {
                val archiveDao = db.legacyArchiveDao()
                val entry = archiveDao.getImport(sha)
                    ?: throw LegacyImportException(LegacyImportReason.ARCHIVE_NOT_FOUND)
                val chunks = archiveDao.getChunks(sha)
                restoreVerified(entry, chunks)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LegacyImportException) {
            throw e
        } catch (_: Exception) {
            throw LegacyImportException(LegacyImportReason.IMPORT_FAILED)
        }
    }

    private fun restoreVerified(entry: LegacyImport, chunks: List<LegacyImportChunk>): ByteArray {
        return try {
            LegacyArchiveCodec.restore(entry, chunks)
        } catch (_: LegacyArchiveCodecException) {
            throw LegacyImportException(LegacyImportReason.ARCHIVE_CORRUPT)
        }
    }

    private data class PreparedImport(
        val entry: LegacyImport,
        val chunks: List<LegacyImportChunk>,
        val notePlan: LegacyNotePlan,
        val taskPlan: LegacyTaskPlan,
    )
}
