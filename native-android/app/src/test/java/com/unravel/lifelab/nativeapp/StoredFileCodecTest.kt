package com.unravel.lifelab.nativeapp

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class StoredFileCodecTest {
    private fun prepare(bytes: ByteArray, limit: Int = StoredFileCodec.MAX_BYTES) =
        StoredFileCodec.prepare(ByteArrayInputStream(bytes), "sample.txt", "text/plain", 1, limit)

    @Test fun roundTripAcrossChunkBoundary() {
        val input = ByteArray(StoredFileCodec.CHUNK_BYTES + 17) { (it % 251).toByte() }
        val prepared = prepare(input)
        assertEquals(input.size.toLong(), prepared.entry.byteCount)
        assertEquals(2, prepared.entry.chunkCount)
        assertEquals(0, prepared.chunks[0].chunkIndex)
        assertEquals(17, prepared.chunks[1].bytes.size)
        assertArrayEquals(input, StoredFileCodec.restore(prepared.entry, prepared.chunks))
    }

    @Test fun emptyFileAndKnownSha() {
        val prepared = prepare(byteArrayOf())
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", prepared.entry.sha256)
        assertEquals(0, prepared.entry.chunkCount)
        assertArrayEquals(byteArrayOf(), StoredFileCodec.restore(prepared.entry, prepared.chunks))
    }

    @Test fun exactLimitAllowedButOverflowRejected() {
        assertEquals(3L, prepare(byteArrayOf(1, 2, 3), 3).entry.byteCount)
        assertThrows(IllegalArgumentException::class.java) { prepare(byteArrayOf(1, 2, 3, 4), 3) }
        assertThrows(IllegalArgumentException::class.java) { prepare(byteArrayOf(), StoredFileCodec.MAX_BYTES + 1) }
    }

    @Test fun shortAndZeroReadsMakeProgress() {
        val input = object : InputStream() {
            private val bytes = byteArrayOf(1, 0, 3)
            private var position = 0
            override fun read(): Int = if (position == bytes.size) -1 else bytes[position++].toInt() and 255
            override fun read(b: ByteArray, off: Int, len: Int): Int = if (position == 0) 0 else {
                val value = read()
                if (value < 0) -1 else { b[off] = value.toByte(); 1 }
            }
        }
        val p = StoredFileCodec.prepare(input, "a", "text/plain", 1)
        assertArrayEquals(byteArrayOf(1, 0, 3), StoredFileCodec.restore(p.entry, p.chunks))
    }

    @Test fun wrongHashOrForeignChunkCannotRestore() {
        val p = prepare(byteArrayOf(65, 66))
        assertThrows(IllegalArgumentException::class.java) { StoredFileCodec.restore(p.entry.copy(sha256 = "bad"), p.chunks) }
        assertThrows(IllegalArgumentException::class.java) { StoredFileCodec.restore(p.entry, listOf(p.chunks[0].copy(fileId = "other"))) }
        assertThrows(IllegalArgumentException::class.java) { StoredFileCodec.restore(p.entry, listOf(p.chunks[0].copy(bytes = byteArrayOf(67, 68)))) }
    }

    @Test fun orderingAndLengthAreVerified() {
        val p = prepare(ByteArray(StoredFileCodec.CHUNK_BYTES + 1))
        assertThrows(IllegalArgumentException::class.java) { StoredFileCodec.restore(p.entry, p.chunks.reversed()) }
        assertThrows(IllegalArgumentException::class.java) { StoredFileCodec.restore(p.entry.copy(byteCount = p.entry.byteCount - 1), p.chunks) }
        assertThrows(IllegalArgumentException::class.java) { StoredFileCodec.restore(p.entry, p.chunks.dropLast(1)) }
    }

    @Test fun displayMetadataSanitizedAndBounded() {
        val p = StoredFileCodec.prepare(ByteArrayInputStream(byteArrayOf()), "a/b\\c\u0000" + "x".repeat(250), "invalid", 1)
        assertTrue(p.entry.displayName.length <= 180)
        assertFalse(p.entry.displayName.contains('/'))
        assertFalse(p.entry.displayName.contains('\\'))
        assertFalse(p.entry.displayName.contains('\u0000'))
        assertEquals("application/octet-stream", p.entry.mimeType)
        val dot = StoredFileCodec.prepare(ByteArrayInputStream(byteArrayOf()), "..", "", 1)
        assertEquals("Imported file", dot.entry.displayName)
    }

    @Test fun cancellationBeforeReadDoesNotReturnPreparedData() {
        assertThrows(CancellationException::class.java) {
            StoredFileCodec.prepare(ByteArrayInputStream(byteArrayOf(1)), "f", "text/plain", 1) {
                throw CancellationException("synthetic")
            }
        }
    }
}
