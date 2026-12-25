package com.unravel.lifelab.nativeapp

import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

data class PreparedStoredFile(val entry: StoredFile, val chunks: List<StoredFileChunk>)

object StoredFileCodec {
    const val MAX_BYTES = 32 * 1024 * 1024
    const val CHUNK_BYTES = 128 * 1024
    private const val HEX = "0123456789abcdef"

    fun prepare(
        input: InputStream,
        displayName: String,
        mimeType: String,
        importedAt: Long,
        maxBytes: Int = MAX_BYTES,
        checkCancelled: () -> Unit = {},
    ): PreparedStoredFile {
        require(maxBytes in 0..MAX_BYTES) { "maxBytes out of range" }
        val fileId = UUID.randomUUID().toString()
        val name = sanitizeName(displayName)
        val mime = mimeType.trim().lowercase().takeIf {
            it.length <= 100 && it.matches(Regex("[a-z0-9.+_-]+/[a-z0-9.+_-]+"))
        } ?: "application/octet-stream"
        val digest = MessageDigest.getInstance("SHA-256")
        val chunks = ArrayList<StoredFileChunk>()
        val readBuf = ByteArray(CHUNK_BYTES)
        val chunkBuf = ByteArray(CHUNK_BYTES)
        var chunkLen = 0
        var chunkIndex = 0
        var total = 0L
        while (true) {
            checkCancelled()
            val room = maxBytes.toLong() - total
            val cap = minOf(CHUNK_BYTES.toLong(), room + 1).toInt()
            var n = input.read(readBuf, 0, cap)
            if (n < 0) break
            if (n == 0) {
                checkCancelled()
                val one = input.read()
                if (one < 0) break
                readBuf[0] = one.toByte()
                n = 1
            }
            total += n
            if (total > maxBytes.toLong()) throw IllegalArgumentException("Input exceeds limit of $maxBytes bytes")
            digest.update(readBuf, 0, n)
            var offset = 0
            while (offset < n) {
                val take = minOf(n - offset, CHUNK_BYTES - chunkLen)
                System.arraycopy(readBuf, offset, chunkBuf, chunkLen, take)
                chunkLen += take
                offset += take
                if (chunkLen == CHUNK_BYTES) {
                    chunks.add(StoredFileChunk(fileId, chunkIndex++, chunkBuf.copyOf()))
                    chunkLen = 0
                }
            }
        }
        if (chunkLen > 0) chunks.add(StoredFileChunk(fileId, chunkIndex++, chunkBuf.copyOf(chunkLen)))
        val entry = StoredFile(fileId, name, mime, total, hex(digest.digest()), chunks.size, importedAt)
        return PreparedStoredFile(entry, chunks)
    }

    fun restore(entry: StoredFile, chunks: List<StoredFileChunk>): ByteArray {
        require(entry.byteCount in 0L..MAX_BYTES.toLong()) { "byteCount out of range" }
        require(entry.chunkCount >= 0 && chunks.size == entry.chunkCount) { "chunk count mismatch" }
        if (entry.byteCount == 0L) {
            require(chunks.isEmpty()) { "unexpected chunks for empty file" }
            require(entry.sha256 == hex(sha256(ByteArray(0)))) { "checksum mismatch" }
            return ByteArray(0)
        }
        var total = 0L
        for ((index, chunk) in chunks.withIndex()) {
            require(chunk.fileId == entry.id) { "foreign chunk" }
            require(chunk.chunkIndex == index) { "chunk index mismatch" }
            val size = chunk.bytes.size
            require(if (index < chunks.lastIndex) size == CHUNK_BYTES else size in 1..CHUNK_BYTES) { "bad chunk size" }
            total += size
            require(total <= MAX_BYTES.toLong() && total <= entry.byteCount) { "chunk data exceeds bounds" }
        }
        require(total == entry.byteCount) { "byte count mismatch" }
        val out = ByteArray(total.toInt())
        var offset = 0
        for (chunk in chunks) {
            System.arraycopy(chunk.bytes, 0, out, offset, chunk.bytes.size)
            offset += chunk.bytes.size
        }
        require(entry.sha256 == hex(sha256(out))) { "checksum mismatch" }
        return out
    }

    private fun sanitizeName(raw: String): String {
        val cleaned = buildString { for (ch in raw) append(if (ch == '/' || ch == '\\' || Character.isISOControl(ch)) ' ' else ch) }
        return cleaned.trim().replace(Regex("\\s+"), " ").take(180).trim().takeUnless { it.isEmpty() || it == "." || it == ".." } ?: "Imported file"
    }
    private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) { val v = b.toInt() and 0xff; append(HEX[v ushr 4]).append(HEX[v and 0x0f]) }
    }
}
