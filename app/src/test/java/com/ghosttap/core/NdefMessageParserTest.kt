package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class NdefMessageParserTest {
    @Test fun decodesWellKnownUriRecordAndPrefixCompression() {
        val payload = byteArrayOf(0x04, *"example.com".toByteArray())
        val message = byteArrayOf(0xD1.toByte(), 0x01, payload.size.toByte(), 0x55) + payload
        val parsed = NdefMessageParser.parse(message)!!
        assertEquals(1, parsed.records.size)
        assertEquals("U", parsed.records.single().type)
        assertEquals("https://example.com", parsed.records.single().interpretedValue)
        val result = NdefMessageProtocolParser().parse(message)!!
        assertEquals("https://example.com", result.fields.first { it.key == "record.1.value" }.value)
    }

    @Test fun decodesWellKnownTextRecordAndLanguageMetadata() {
        val payload = byteArrayOf(0x02, 0x65, 0x6E) + "Hello Ghost Tap".toByteArray()
        val message = byteArrayOf(0xD1.toByte(), 0x01, payload.size.toByte(), 0x54) + payload
        val record = NdefMessageParser.parse(message)!!.records.single()
        assertEquals("T", record.type)
        assertEquals("Hello Ghost Tap", record.interpretedValue)
    }

    @Test fun decodesMultipleRecordsAndOptionalRecordId() {
        val first = byteArrayOf(0x91.toByte(), 0x01, 0x01, 0x54, 0x02)
        val secondPayload = byteArrayOf(0x04) + "openai.com".toByteArray()
        val second = byteArrayOf(0x59, 0x01, secondPayload.size.toByte(), 0x01, 0x55, 0x41) + secondPayload
        val parsed = NdefMessageParser.parse(first + second)!!
        assertEquals(2, parsed.records.size)
        assertEquals("A", parsed.records[1].id)
        assertEquals("https://openai.com", parsed.records[1].interpretedValue)
    }

    @Test fun supportsLongRecordPayloadLength() {
        val payload = ByteArray(300) { 0x41 }
        val message = byteArrayOf(0xC1.toByte(), 0x01, 0x00, 0x00, 0x01, 0x2C, 0x58) + payload
        val record = NdefMessageParser.parse(message)!!.records.single()
        assertEquals(300, record.payloadBytes)
        assertNull(record.interpretedValue)
    }

    @Test fun rejectsTruncatedMalformedAndUnsupportedChunkedMessages() {
        assertNull(NdefMessageParser.parse(byteArrayOf(0xD1.toByte(), 0x01)))
        assertNull(NdefMessageParser.parse(byteArrayOf(0x51, 0x01, 0x01, 0x55, 0x00)))
        assertNull(NdefMessageParser.parse(byteArrayOf(0xF1.toByte(), 0x01, 0x00, 0x55)))
        assertNull(NdefMessageParser.parse(byteArrayOf(0xD6.toByte(), 0x00, 0x00)))
    }

    @Test fun rejectsInvalidTextLanguageLengthAndTrailingBytes() {
        val invalidText = byteArrayOf(0xD1.toByte(), 0x01, 0x01, 0x54, 0x05)
        val malformedTextRecord = NdefMessageParser.parse(invalidText)!!.records.single()
        assertNull(malformedTextRecord.interpretedValue)
        val valid = byteArrayOf(0xD1.toByte(), 0x01, 0x01, 0x55, 0x00)
        assertNull(NdefMessageParser.parse(valid + byteArrayOf(0x00)))
    }

    @Test fun registryRoutesNdefEvidenceAndIgnoresUnrelatedEvidence() {
        val parser = NdefMessageProtocolParser()
        val message = byteArrayOf(0xD1.toByte(), 0x01, 0x01, 0x55, 0x00)
        assertEquals(100, parser.matchScore(setOf("nfc-ndef")))
        assertEquals(0, parser.matchScore(setOf("iso7816")))
        assertTrue(parser.verify(message).accepted)
        assertFalse(parser.verify(byteArrayOf(0x00)).accepted)
    }
}
