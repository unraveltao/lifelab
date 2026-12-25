package com.unravel.lifelab.nativeapp

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

data class PreparedLegacyArchive(
    val entry: LegacyImport,
    val chunks: List<LegacyImportChunk>,
    val document: LegacyJsonDocument,
)

class LegacyArchiveCodecException : Exception("Legacy archive is invalid")

object LegacyArchiveCodec {
    private const val CHUNK_SIZE = 65536
    private const val MAX_BYTES = 48L * 1024L * 1024L
    private const val SHA_HEX_LENGTH = 64
    private const val HEX_DIGITS = "0123456789abcdef"

    fun prepare(raw: ByteArray, importedAt: Long): PreparedLegacyArchive {
        val byteCount = raw.size.toLong()
        if (byteCount < 1L || byteCount > MAX_BYTES) {
            invalid()
        }

        val decoded = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(raw))
                .toString()
        } catch (_: Exception) {
            invalid()
        }

        val document = try {
            LegacyJsonParser.parse(decoded)
        } catch (_: Exception) {
            invalid()
        }

        val sha = sha256Hex(raw)
        val chunkCount = ((byteCount + CHUNK_SIZE - 1L) / CHUNK_SIZE.toLong()).toInt()
        val chunks = ArrayList<LegacyImportChunk>(chunkCount)
        for (index in 0 until chunkCount) {
            val start = index * CHUNK_SIZE
            val end = minOf(start + CHUNK_SIZE, raw.size)
            chunks.add(
                LegacyImportChunk(
                    importSha = sha,
                    chunkIndex = index,
                    bytes = raw.copyOfRange(start, end),
                ),
            )
        }

        val entry = LegacyImport(
            sha256 = sha,
            sourceVersion = document.version,
            byteCount = byteCount,
            chunkCount = chunkCount,
            importedAt = importedAt,
        )
        return PreparedLegacyArchive(entry = entry, chunks = chunks, document = document)
    }

    fun restore(entry: LegacyImport, chunks: List<LegacyImportChunk>): ByteArray {
        val sha = entry.sha256
        if (!isLowerSha256(sha)) {
            invalid()
        }
        if (entry.sourceVersion !in 1..3) {
            invalid()
        }
        val byteCount = entry.byteCount
        if (byteCount < 1L || byteCount > MAX_BYTES) {
            invalid()
        }
        val expectedChunkCount = ((byteCount + CHUNK_SIZE - 1L) / CHUNK_SIZE.toLong()).toInt()
        if (entry.chunkCount != expectedChunkCount) {
            invalid()
        }
        if (chunks.size != expectedChunkCount) {
            invalid()
        }

        for (index in 0 until expectedChunkCount) {
            val chunk = chunks[index]
            if (chunk.importSha != sha) {
                invalid()
            }
            if (chunk.chunkIndex != index) {
                invalid()
            }
            val expectedSize = expectedChunkSize(index, byteCount)
            if (chunk.bytes.size != expectedSize) {
                invalid()
            }
        }

        val restored = ByteArray(byteCount.toInt())
        var offset = 0
        for (index in 0 until expectedChunkCount) {
            val bytes = chunks[index].bytes
            System.arraycopy(bytes, 0, restored, offset, bytes.size)
            offset += bytes.size
        }

        if (offset != restored.size || sha256Hex(restored) != sha) {
            invalid()
        }
        return restored
    }

    private fun expectedChunkSize(index: Int, byteCount: Long): Int {
        val start = index.toLong() * CHUNK_SIZE.toLong()
        val remaining = byteCount - start
        return minOf(CHUNK_SIZE.toLong(), remaining).toInt()
    }

    private fun isLowerSha256(value: String): Boolean {
        if (value.length != SHA_HEX_LENGTH) {
            return false
        }
        for (char in value) {
            val isDigit = char in '0'..'9'
            val isLowerHex = char in 'a'..'f'
            if (!isDigit && !isLowerHex) {
                return false
            }
        }
        return true
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val chars = CharArray(SHA_HEX_LENGTH)
        for (index in digest.indices) {
            val value = digest[index].toInt() and 0xFF
            chars[index * 2] = HEX_DIGITS[value ushr 4]
            chars[index * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return String(chars)
    }

    private fun invalid(): Nothing {
        throw LegacyArchiveCodecException()
    }
}
