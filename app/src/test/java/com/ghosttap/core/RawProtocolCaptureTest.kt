package com.ghosttap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RawProtocolCaptureTest {
    @Test
    fun retainsExactBytesAndFormatsFullHex() {
        val input = byteArrayOf(0x00, 0x41, 0x7F, 0xFF.toByte())
        val capture = RawProtocolCapture(input, source = "unit-test", protocolId = "example")
        assertEquals(4, capture.byteCount)
        assertEquals("00 41 7F FF", capture.fullHex())
        assertEquals(listOf<Byte>(0x00, 0x41, 0x7F, 0xFF.toByte()), capture.bytes().toList())
    }

    @Test
    fun inputAndReturnedArraysCannotMutateStoredEvidence() {
        val input = byteArrayOf(0x01, 0x02)
        val capture = RawProtocolCapture(input, source = "unit-test")
        input[0] = 0x7F
        val returned = capture.bytes()
        returned[1] = 0x7F
        assertEquals("01 02", capture.fullHex())
        assertNotSame(input, capture.bytes())
    }

    @Test
    fun hexDumpShowsOffsetsHexAndPrintableAscii() {
        val capture = RawProtocolCapture(
            byteArrayOf(0x41, 0x42, 0x00, 0x7E, 0xFF.toByte()),
            source = "unit-test"
        )
        val dump = capture.hexDump(bytesPerLine = 4)
        assertTrue(dump.contains("00000000"))
        assertTrue(dump.contains("41 42 00 7E"))
        assertTrue(dump.contains("|AB.~|"))
        assertTrue(dump.contains("00000004"))
        assertTrue(dump.contains("FF"))
    }

    @Test
    fun emptyCaptureIsExplicitAndLineWidthIsBounded() {
        assertEquals(
            "(empty capture)",
            RawProtocolCapture(byteArrayOf(), source = "unit-test").hexDump()
        )
        try {
            RawProtocolCapture(byteArrayOf(0x01), source = "unit-test").hexDump(0)
            throw AssertionError("Expected invalid line width to fail")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun analysisKeepsRawCaptureWhenNoParserMatches() {
        val capture = RawProtocolCapture(byteArrayOf(0x01, 0x02), source = "test")
        val result = analyzeProtocolCapture(ProtocolParserRegistry(), setOf("unknown"), capture)
        assertTrue(result.capture === capture)
        assertNull(result.parsed)
        assertEquals("01 02", result.capture.fullHex())
    }

    @Test
    fun builtInAnalysisUsesBerTlvParserAndRetainsOriginalHex() {
        val bytes = byteArrayOf(0x5A, 0x02, 0x12, 0x34)
        val capture = RawProtocolCapture(bytes, source = "test", protocolId = "emv")
        val result = analyzeProtocolCapture(setOf("emv"), capture)
        assertEquals("5A 02 12 34", result.capture.fullHex())
        assertEquals("ber-tlv", result.parsed?.parserId)
        assertEquals("1234", result.parsed?.fields?.firstOrNull { it.key == "tag.5A" }?.value)
    }

    @Test
    fun builtInAnalysisRoutesFlipperRfidFileAndRetainsExactSourceBytes() {
        val file = """
            Filetype: Flipper RFID key
            Version: 1
            Key type: EM4100
            Data: 01 23 45 67 89
        """.trimIndent()
        val capture = RawProtocolCapture(file.toByteArray(), source = "imported .rfid")
        val result = analyzeProtocolCapture(setOf("flipper-rfid-file"), capture)
        assertTrue(result.capture === capture)
        assertEquals("flipper.credential-file", result.parsed?.parserId)
        assertEquals("EM4100", result.parsed?.fields?.firstOrNull { it.key == "protocol" }?.value)
        assertEquals(file, String(result.capture.bytes()))
    }

    @Test
    fun builtInAnalysisRoutesNdefCaptureAndRetainsOriginalBytes() {
        val ndef = byteArrayOf(0xD1.toByte(), 0x01, 0x0C, 0x55, 0x04) + "example.com".toByteArray()
        val capture = RawProtocolCapture(ndef, source = "NFC tag capture", protocolId = "nfc-ndef")
        val result = analyzeProtocolCapture(setOf("nfc-ndef"), capture)
        assertTrue(result.capture === capture)
        assertEquals("nfc.ndef", result.parsed?.parserId)
        assertEquals("https://example.com", result.parsed?.fields?.firstOrNull { it.key == "record.1.value" }?.value)
        assertEquals(ndef.toList(), result.capture.bytes().toList())
    }

    @Test
    fun builtInAnalysisRoutesType2MemoryThroughTlvAndNdefDecoders() {
        val ndef = byteArrayOf(0xD1.toByte(), 0x01, 0x0C, 0x55, 0x04) + "example.com".toByteArray()
        val memory = byteArrayOf(0x03, ndef.size.toByte()) + ndef + byteArrayOf(0xFE.toByte())
        val capture = RawProtocolCapture(memory, source = "NFC Type 2 memory image")
        val result = analyzeProtocolCapture(setOf("nfc-type2-memory"), capture)
        assertTrue(result.capture === capture)
        assertEquals("nfc.type2-tlv", result.parsed?.parserId)
        assertEquals("https://example.com", result.parsed?.fields?.firstOrNull { it.key == "ndef.record.1.value" }?.value)
        assertEquals(memory.toList(), result.capture.bytes().toList())
    }

    @Test
    fun analysisKeepsRawCaptureBesideSuccessfulDecode() {
        val parser = object : ProtocolParser {
            override val id = "test-parser"
            override val protocolId = "test"
            override val safetyClass = ParserSafetyClass.PASSIVE_DECODE
            override fun matchScore(evidence: Set<String>) = if ("test" in evidence) 100 else 0
            override fun verify(payload: ByteArray) =
                ParserVerification(payload.size == 2, 1.0f, "Two-byte test frame")
            override fun parse(payload: ByteArray): ProtocolParseResult? {
                if (!verify(payload).accepted) return null
                return ProtocolParseResult(
                    parserId = id,
                    protocolId = protocolId,
                    fields = emptyList(),
                    confidence = 1.0f
                )
            }
        }
        val capture = RawProtocolCapture(byteArrayOf(0x10, 0x20), source = "test", protocolId = "test")
        val result = analyzeProtocolCapture(ProtocolParserRegistry(listOf(parser)), setOf("test"), capture)
        assertTrue(result.capture === capture)
        assertEquals("10 20", result.capture.fullHex())
        assertEquals("test-parser", result.parsed?.parserId)
    }
}
