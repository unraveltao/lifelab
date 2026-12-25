package com.unravel.lifelab.nativeapp

import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LegacyArchiveCodecTest {

    private companion object {
        private const val CHUNK_SIZE = 65536
        private const val MAX_ARCHIVE_BYTES = 48L * 1024L * 1024L
    }

    private fun fixtureBytes(name: String): ByteArray {
        val stream = javaClass.getResourceAsStream("/legacy-fixtures/$name")
            ?: throw AssertionError("Missing legacy fixture $name")
        return stream.use { it.readBytes() }
    }

    private fun independentSha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val builder = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            builder.append("0123456789abcdef"[value ushr 4])
            builder.append("0123456789abcdef"[value and 0x0F])
        }
        return builder.toString()
    }

    private fun minimalJsonWithData(payload: String): String =
        "{\"version\":1,\"settings\":{},\"notes\":[],\"tasks\":[]," +
            "\"records\":[],\"experiments\":[],\"data\":\"$payload\"}"

    private fun prepareMultiChunk(importedAt: Long = 987654321L): PreparedLegacyArchive {
        val raw = minimalJsonWithData("汉".repeat(100_000)).toByteArray(Charsets.UTF_8)
        return LegacyArchiveCodec.prepare(raw, importedAt)
    }

    private fun assertRejected(forbidden: String? = null, operation: () -> Unit) {
        try {
            operation()
            fail("Expected LegacyArchiveCodecException")
        } catch (e: LegacyArchiveCodecException) {
            val message = e.message
            assertEquals("Legacy archive is invalid", message)
            if (forbidden != null) {
                assertFalse(message!!.contains(forbidden))
            }
        }
    }

    private fun assertPreparedRoundTrip(
        raw: ByteArray,
        expectedVersion: Int,
        importedAt: Long,
    ): PreparedLegacyArchive {
        val original = raw.copyOf()
        val prepared = LegacyArchiveCodec.prepare(raw, importedAt)
        assertArrayEquals(original, raw)

        val expectedSha = independentSha256Hex(raw)
        val expectedChunkCount = ((raw.size.toLong() + CHUNK_SIZE - 1L) / CHUNK_SIZE.toLong()).toInt()

        assertEquals(expectedSha, prepared.entry.sha256)
        assertEquals(expectedVersion, prepared.entry.sourceVersion)
        assertEquals(raw.size.toLong(), prepared.entry.byteCount)
        assertEquals(expectedChunkCount, prepared.entry.chunkCount)
        assertEquals(importedAt, prepared.entry.importedAt)
        assertEquals(expectedChunkCount, prepared.chunks.size)

        for (index in 0 until expectedChunkCount) {
            val chunk = prepared.chunks[index]
            val start = index * CHUNK_SIZE
            val end = minOf(start + CHUNK_SIZE, raw.size)
            assertEquals(expectedSha, chunk.importSha)
            assertEquals(index, chunk.chunkIndex)
            assertEquals(end - start, chunk.bytes.size)
            assertArrayEquals(raw.copyOfRange(start, end), chunk.bytes)
        }

        assertEquals(String(raw, Charsets.UTF_8), prepared.document.originalJson)
        assertEquals(expectedVersion, prepared.document.version)

        val restored = LegacyArchiveCodec.restore(prepared.entry, prepared.chunks)
        assertArrayEquals(original, restored)
        assertNotSame(prepared.chunks[0].bytes, restored)
        return prepared
    }

    @Test
    fun v1FixturePrepareAndRestoreIsByteExact() {
        val raw = fixtureBytes("v1.json")
        val prepared = assertPreparedRoundTrip(
            raw = raw,
            expectedVersion = 1,
            importedAt = 1_700_000_000_000L,
        )
        assertEquals(1, prepared.entry.chunkCount)
        assertEquals(1, prepared.chunks.size)
        assertEquals(raw.size, prepared.chunks[0].bytes.size)
    }

    @Test
    fun v2FixturePrepareAndRestoreIsByteExact() {
        val raw = fixtureBytes("v2.json")
        val prepared = assertPreparedRoundTrip(
            raw = raw,
            expectedVersion = 2,
            importedAt = 1_700_000_000_001L,
        )
        assertEquals(1, prepared.entry.chunkCount)
        assertEquals(1, prepared.chunks.size)
        assertEquals(raw.size, prepared.chunks[0].bytes.size)
    }

    @Test
    fun v3FixturePrepareAndRestoreIsByteExact() {
        val raw = fixtureBytes("v1-expected-v3.json")
        val prepared = assertPreparedRoundTrip(
            raw = raw,
            expectedVersion = 3,
            importedAt = 1_700_000_000_002L,
        )
        assertEquals(1, prepared.entry.chunkCount)
        assertEquals(1, prepared.chunks.size)
        assertEquals(raw.size, prepared.chunks[0].bytes.size)
    }

    @Test
    fun bomAndWhitespaceArePreservedAndRestoredByteForByte() {
        val rawString = "\uFEFF  {\n\t\"version\" : 1 ,\r\n \"settings\" : { } ,\n" +
            "\"notes\":[],\"tasks\":[],\"records\":[],\"experiments\":[]," +
            "\"custom\":\"keep-me\"\n}  \n"
        val raw = rawString.toByteArray(Charsets.UTF_8)
        assertArrayEquals(
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()),
            raw.copyOfRange(0, 3),
        )
        val prepared = assertPreparedRoundTrip(raw, expectedVersion = 1, importedAt = 42L)
        assertEquals(rawString, prepared.document.originalJson)
        assertArrayEquals(raw, prepared.chunks[0].bytes)
    }

    @Test
    fun emojiSplitAcrossChunkBoundaryIsPreservedAndRestored() {
        val prefix = "{\"version\":1,\"settings\":{},\"notes\":[],\"tasks\":[]," +
            "\"records\":[],\"experiments\":[],\"data\":\""
        val prefixSize = prefix.toByteArray(Charsets.UTF_8).size
        val paddingLength = 65535 - prefixSize
        assertTrue(paddingLength > 0)
        val padding = "a".repeat(paddingLength)
        val emoji = "🚀"
        val rawString = prefix + padding + emoji + "\"}"
        val raw = rawString.toByteArray(Charsets.UTF_8)
        val emojiBytes = emoji.toByteArray(Charsets.UTF_8)
        assertEquals(4, emojiBytes.size)
        val emojiStart = prefixSize + paddingLength
        assertEquals(65535, emojiStart)
        assertArrayEquals(emojiBytes, raw.copyOfRange(emojiStart, emojiStart + emojiBytes.size))
        assertEquals(65535 + 4 + 2, raw.size)

        val prepared = assertPreparedRoundTrip(raw, expectedVersion = 1, importedAt = 777L)
        assertEquals(2, prepared.entry.chunkCount)
        assertEquals(65536, prepared.chunks[0].bytes.size)
        assertEquals(raw.size - 65536, prepared.chunks[1].bytes.size)
        assertEquals(emojiBytes[0], prepared.chunks[0].bytes[65535])
        assertArrayEquals(emojiBytes.copyOfRange(1, 4), prepared.chunks[1].bytes.copyOfRange(0, 3))
        assertEquals(padding + emoji, prepared.document.root.get("data").asString)
    }

    @Test
    fun largeChinesePayloadUsesAllChunkSizesAndIndices() {
        val payload = "汉".repeat(150_000)
        val raw = minimalJsonWithData(payload).toByteArray(Charsets.UTF_8)
        val expectedChunkCount = ((raw.size.toLong() + CHUNK_SIZE - 1L) / CHUNK_SIZE.toLong()).toInt()
        assertTrue(expectedChunkCount >= 3)
        val prepared = assertPreparedRoundTrip(raw, expectedVersion = 1, importedAt = 123L)
        assertEquals(expectedChunkCount, prepared.chunks.size)
        for (index in 0 until expectedChunkCount) {
            val expectedSize = if (index == expectedChunkCount - 1) {
                raw.size - index * CHUNK_SIZE
            } else {
                CHUNK_SIZE
            }
            assertEquals(expectedSize, prepared.chunks[index].bytes.size)
            assertEquals(index, prepared.chunks[index].chunkIndex)
            assertEquals(prepared.entry.sha256, prepared.chunks[index].importSha)
        }
        assertEquals(payload, prepared.document.root.get("data").asString)
        assertArrayEquals(raw, LegacyArchiveCodec.restore(prepared.entry, prepared.chunks))
    }

    @Test
    fun chunkBoundarySizesAndIndicesAreRestoredExactly() {
        val base = minimalJsonWithData("汉".repeat(5_000)).toByteArray(Charsets.UTF_8)
        val targets = listOf(65535, 65536, 65537, 131072, 131073, 196608 + 7)
        for (target in targets) {
            assertTrue(target > base.size)
            val raw = ByteArray(target)
            System.arraycopy(base, 0, raw, 0, base.size)
            for (index in base.size until target) {
                raw[index] = ' '.code.toByte()
            }
            val expectedChunkCount = ((target.toLong() + CHUNK_SIZE - 1L) / CHUNK_SIZE.toLong()).toInt()
            val prepared = assertPreparedRoundTrip(raw, expectedVersion = 1, importedAt = target.toLong())
            assertEquals(expectedChunkCount, prepared.chunks.size)
            for (index in 0 until expectedChunkCount) {
                val start = index * CHUNK_SIZE
                val expectedSize = minOf(CHUNK_SIZE, target - start)
                assertEquals(index, prepared.chunks[index].chunkIndex)
                assertEquals(expectedSize, prepared.chunks[index].bytes.size)
                assertEquals(prepared.entry.sha256, prepared.chunks[index].importSha)
            }
        }
    }

    @Test
    fun malformedUtf8InJsonIsRejectedGenerically() {
        val secret = "PRIVATE_SECRET_UTF8_5a1"
        val head = "{\"version\":1,\"settings\":{},\"notes\":[],\"tasks\":[]," +
            "\"records\":[],\"experiments\":[],\"data\":\"$secret"
        val tail = "\"}"
        val cases = listOf(
            head.toByteArray(Charsets.UTF_8) +
                byteArrayOf(0xC3.toByte(), 0x28.toByte()) +
                tail.toByteArray(Charsets.UTF_8),
            head.toByteArray(Charsets.UTF_8) +
                byteArrayOf(0x80.toByte()) +
                tail.toByteArray(Charsets.UTF_8),
            head.toByteArray(Charsets.UTF_8) +
                byteArrayOf(0xE6.toByte(), 0xB1.toByte()) +
                tail.toByteArray(Charsets.UTF_8),
        )
        for (raw in cases) {
            assertRejected(secret) { LegacyArchiveCodec.prepare(raw, 1L) }
        }
    }

    @Test
    fun emptyInputIsRejectedGenerically() {
        assertRejected { LegacyArchiveCodec.prepare(ByteArray(0), 1L) }
    }

    @Test
    fun unsupportedVersionAndInvalidJsonAreRejectedGenerically() {
        val secret = "PRIVATE_SECRET_JSON_8b2"
        val unsupported = minimalJsonWithData(secret).replace("\"version\":1", "\"version\":4")
        val unsupportedZero = minimalJsonWithData(secret).replace("\"version\":1", "\"version\":0")
        val invalid = "{\"version\":1,\"secret\":\"$secret\",}"
        val truncated = "{\"version\":1,\"settings\":{},\"notes\":[],\"tasks\":[]," +
            "\"records\":[],\"experiments\":[],\"data\":\"$secret"
        for (text in listOf(unsupported, unsupportedZero, invalid, truncated)) {
            assertRejected(secret) { LegacyArchiveCodec.prepare(text.toByteArray(Charsets.UTF_8), 1L) }
        }
    }

    @Test
    fun inputOverLimitIsRejectedGenerically() {
        val raw = ByteArray((MAX_ARCHIVE_BYTES + 1L).toInt())
        assertRejected { LegacyArchiveCodec.prepare(raw, 1L) }
    }

    @Test
    fun restoreRejectsTruncatedMissingDuplicateAndOutOfOrderChunks() {
        val prepared = prepareMultiChunk()
        val entry = prepared.entry
        val chunks = prepared.chunks
        assertTrue(chunks.size >= 3)
        val snapshot = chunks.map { it.bytes.copyOf() }

        assertRejected { LegacyArchiveCodec.restore(entry, chunks.dropLast(1)) }
        assertRejected {
            LegacyArchiveCodec.restore(entry, chunks.filterIndexed { index, _ -> index != 1 })
        }

        val truncatedBytes = chunks.map { it.copy(bytes = it.bytes.copyOf()) }.toMutableList()
        val last = truncatedBytes.last()
        truncatedBytes[truncatedBytes.lastIndex] =
            last.copy(bytes = last.bytes.copyOf(last.bytes.size - 1))
        assertRejected { LegacyArchiveCodec.restore(entry, truncatedBytes) }

        val duplicateIndex = chunks.map { it.copy(bytes = it.bytes.copyOf()) }.toMutableList()
        duplicateIndex[1] = chunks[0].copy(bytes = chunks[0].bytes.copyOf())
        assertRejected { LegacyArchiveCodec.restore(entry, duplicateIndex) }

        val duplicateChunk = chunks.map { it.copy(bytes = it.bytes.copyOf()) }.toMutableList()
        duplicateChunk[1] = duplicateChunk[1].copy(chunkIndex = chunks[0].chunkIndex)
        assertRejected { LegacyArchiveCodec.restore(entry, duplicateChunk) }

        val outOfOrder = chunks.map { it.copy(bytes = it.bytes.copyOf()) }.toMutableList()
        val first = outOfOrder[0]
        outOfOrder[0] = outOfOrder[1]
        outOfOrder[1] = first
        assertRejected { LegacyArchiveCodec.restore(entry, outOfOrder) }

        chunks.forEachIndexed { index, chunk ->
            assertArrayEquals(snapshot[index], chunk.bytes)
            assertEquals(index, chunk.chunkIndex)
        }
    }

    @Test
    fun restoreRejectsWrongImportShaAndMalformedHashes() {
        val prepared = prepareMultiChunk()
        val entry = prepared.entry
        val chunks = prepared.chunks
        val realSha = entry.sha256
        val otherSha = independentSha256Hex("other".toByteArray(Charsets.UTF_8))
        assertNotEquals(realSha, otherSha)

        assertRejected { LegacyArchiveCodec.restore(entry.copy(sha256 = otherSha), chunks) }

        val wrongChunkSha = chunks.map { it.copy(bytes = it.bytes.copyOf()) }.toMutableList()
        wrongChunkSha[0] = wrongChunkSha[0].copy(importSha = otherSha)
        assertRejected { LegacyArchiveCodec.restore(entry, wrongChunkSha) }

        val rekeyedChunks = chunks.map {
            it.copy(importSha = otherSha, bytes = it.bytes.copyOf())
        }
        assertRejected {
            LegacyArchiveCodec.restore(entry.copy(sha256 = otherSha), rekeyedChunks)
        }

        val uppercase = "A" + realSha.drop(1)
        assertNotEquals(realSha, uppercase)
        val malformedHashes = listOf(
            uppercase,
            "g" + realSha.drop(1),
            realSha.dropLast(1),
            realSha + "0",
            "",
            "0".repeat(63) + "Z",
        )
        for (badHash in malformedHashes) {
            assertRejected { LegacyArchiveCodec.restore(entry.copy(sha256 = badHash), chunks) }
        }

        val malformedChunk = chunks.map { it.copy(bytes = it.bytes.copyOf()) }.toMutableList()
        malformedChunk[0] = malformedChunk[0].copy(importSha = uppercase)
        assertRejected { LegacyArchiveCodec.restore(entry, malformedChunk) }
    }

    @Test
    fun restoreRejectsChangedBytesOfSameSizeAndWrongByteCountOrChunkCount() {
        val prepared = prepareMultiChunk()
        val entry = prepared.entry
        val chunks = prepared.chunks

        val changed = chunks.map { it.copy(bytes = it.bytes.copyOf()) }.toMutableList()
        val changedBytes = changed[1].bytes
        changedBytes[10] = (changedBytes[10].toInt() xor 0x01).toByte()
        assertEquals(chunks[1].bytes.size, changedBytes.size)
        assertRejected { LegacyArchiveCodec.restore(entry, changed) }

        val changedLast = chunks.map { it.copy(bytes = it.bytes.copyOf()) }.toMutableList()
        val lastBytes = changedLast.last().bytes
        lastBytes[lastBytes.lastIndex] = (lastBytes[lastBytes.lastIndex].toInt() xor 0x01).toByte()
        assertRejected { LegacyArchiveCodec.restore(entry, changedLast) }

        assertRejected {
            LegacyArchiveCodec.restore(entry.copy(byteCount = entry.byteCount - 1L), chunks)
        }
        assertRejected {
            LegacyArchiveCodec.restore(entry.copy(byteCount = entry.byteCount + 1L), chunks)
        }
        assertRejected { LegacyArchiveCodec.restore(entry.copy(byteCount = 0L), chunks) }
        assertRejected { LegacyArchiveCodec.restore(entry.copy(byteCount = -1L), chunks) }
        assertRejected {
            LegacyArchiveCodec.restore(
                entry.copy(byteCount = MAX_ARCHIVE_BYTES + 1L),
                chunks,
            )
        }
        assertRejected {
            LegacyArchiveCodec.restore(entry.copy(chunkCount = entry.chunkCount - 1), chunks)
        }
        assertRejected {
            LegacyArchiveCodec.restore(entry.copy(chunkCount = entry.chunkCount + 1), chunks)
        }
        assertRejected { LegacyArchiveCodec.restore(entry.copy(chunkCount = 0), chunks) }
        assertRejected { LegacyArchiveCodec.restore(entry.copy(chunkCount = 1), chunks) }
    }

    @Test
    fun restoreRejectsSourceVersionOutsideSupportedRange() {
        val prepared = prepareMultiChunk()
        for (version in listOf(Int.MIN_VALUE, -1, 0, 4, Int.MAX_VALUE)) {
            assertRejected {
                LegacyArchiveCodec.restore(
                    prepared.entry.copy(sourceVersion = version),
                    prepared.chunks,
                )
            }
        }
    }

    @Test
    fun prepareAndRestoreDoNotMutateOriginalRawOrChunks() {
        val raw = minimalJsonWithData("汉".repeat(100_000)).toByteArray(Charsets.UTF_8)
        val rawSnapshot = raw.copyOf()
        val prepared = LegacyArchiveCodec.prepare(raw, 55L)
        assertArrayEquals(rawSnapshot, raw)
        val chunkSnapshots = prepared.chunks.map { it.bytes.copyOf() }

        val restored = LegacyArchiveCodec.restore(prepared.entry, prepared.chunks)
        assertArrayEquals(rawSnapshot, restored)
        assertNotSame(raw, restored)
        restored[0] = (restored[0].toInt() xor 0x01).toByte()
        assertArrayEquals(rawSnapshot, raw)
        prepared.chunks.forEachIndexed { index, chunk ->
            assertArrayEquals(chunkSnapshots[index], chunk.bytes)
            assertEquals(index, chunk.chunkIndex)
        }

        val tamperedChunks = prepared.chunks.map { it.copy(bytes = it.bytes.copyOf()) }.toMutableList()
        tamperedChunks[0].bytes[0] = (tamperedChunks[0].bytes[0].toInt() xor 0x01).toByte()
        assertRejected { LegacyArchiveCodec.restore(prepared.entry, tamperedChunks) }
        prepared.chunks.forEachIndexed { index, chunk ->
            assertArrayEquals(chunkSnapshots[index], chunk.bytes)
        }
        assertArrayEquals(rawSnapshot, LegacyArchiveCodec.restore(prepared.entry, prepared.chunks))
    }
}
