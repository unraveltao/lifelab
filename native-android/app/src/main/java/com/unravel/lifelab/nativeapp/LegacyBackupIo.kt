package com.unravel.lifelab.nativeapp

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

class LegacyBackupIoException(val reason: Reason) : Exception(reason.name) {
    enum class Reason {
        INVALID_URI,
        READ_FAILED,
        TOO_LARGE,
        EMPTY,
        WRITE_FAILED,
    }
}

object LegacyBackupIo {
    private const val MAX_BYTES = 48 * 1024 * 1024
    private const val BUFFER_SIZE = 64 * 1024

    suspend fun readBounded(resolver: ContentResolver, uri: Uri): ByteArray {
        if (uri.scheme != "content") {
            throw LegacyBackupIoException(LegacyBackupIoException.Reason.INVALID_URI)
        }
        return try {
            withContext(Dispatchers.IO) {
                val stream: InputStream = resolver.openInputStream(uri)
                    ?: throw LegacyBackupIoException(LegacyBackupIoException.Reason.READ_FAILED)
                stream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        if (output.size() + read > MAX_BYTES) {
                            throw LegacyBackupIoException(LegacyBackupIoException.Reason.TOO_LARGE)
                        }
                        output.write(buffer, 0, read)
                    }
                    val bytes = output.toByteArray()
                    if (bytes.isEmpty()) {
                        throw LegacyBackupIoException(LegacyBackupIoException.Reason.EMPTY)
                    }
                    bytes
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LegacyBackupIoException) {
            throw e
        } catch (_: Exception) {
            throw LegacyBackupIoException(LegacyBackupIoException.Reason.READ_FAILED)
        }
    }

    suspend fun writeOriginal(resolver: ContentResolver, uri: Uri, bytes: ByteArray) {
        if (uri.scheme != "content") {
            throw LegacyBackupIoException(LegacyBackupIoException.Reason.INVALID_URI)
        }
        if (bytes.isEmpty()) {
            throw LegacyBackupIoException(LegacyBackupIoException.Reason.EMPTY)
        }
        if (bytes.size > MAX_BYTES) {
            throw LegacyBackupIoException(LegacyBackupIoException.Reason.TOO_LARGE)
        }
        try {
            withContext(Dispatchers.IO) {
                ensureActive()
                val stream: OutputStream = resolver.openOutputStream(uri, "wt")
                    ?: throw LegacyBackupIoException(LegacyBackupIoException.Reason.WRITE_FAILED)
                stream.use { output ->
                    ensureActive()
                    output.write(bytes)
                    output.flush()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LegacyBackupIoException) {
            throw e
        } catch (_: Exception) {
            throw LegacyBackupIoException(LegacyBackupIoException.Reason.WRITE_FAILED)
        }
    }
}
