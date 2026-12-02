package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class NfcType2TlvParserTest {
    @Test fun extractsNdefMessageFromType2MemoryAndDecodesUri() {
        val ndef = byteArrayOf(0xD1.toByte(), 0x01, 0x0C, 0x55, 0x04) + "example.com".toByteArray()
        val memory = byteArrayOf(0x00, 0x03, ndef.size.toByte()) + ndef + byteArrayOf(0xFE.toByte(), 0x00)
        val parsed = NfcType2TlvParser.parse(memory)!!
        assertEquals(1, parsed.tlvs.size)
        assertEquals(0x03, parsed.tlvs.single().type)
        assertEquals(ndef.toList(), parsed.ndefMessage!!.toList())

        val result = NfcType2TlvProtocolParser().parse(memory)!!
        assertEquals("NFC Forum Type 2 TLV", result.protocolId)
        assertEquals("https://example.com", result.fields.first { it.key == "ndef.record.1.value" }.value)
    }

    @Test fun supportsExtendedLengthNdefTlv() {
        val payload = ByteArray(260) { 0x41 }
        val memory = byteArrayOf(0x03, 0xFF.toByte(), 0x01, 0x04) + payload + byteArrayOf(0xFE.toByte())
        val parsed = NfcType2TlvParser.parse(memory)!!
        assertEquals(260, parsed.ndefMessage!!.size)
        assertEquals(260, parsed.tlvs.single().valueBytes)
    }

    @Test fun validatesLockAndMemoryControlTlvLengths() {
        val valid = byteArrayOf(0x01, 0x03, 0xA0.toByte(), 0x10, 0x44, 0x02, 0x03, 0xA0.toByte(), 0x10, 0x44, 0xFE.toByte())
        assertNotNull(NfcType2TlvParser.parse(valid))
        val invalid = byteArrayOf(0x01, 0x02, 0xA0.toByte(), 0x10, 0xFE.toByte())
        assertNull(NfcType2TlvParser.parse(invalid))
    }

    @Test fun rejectsTruncatedExtendedLengthAndPayloads() {
        assertNull(NfcType2TlvParser.parse(byteArrayOf(0x03, 0xFF.toByte(), 0x01)))
        assertNull(NfcType2TlvParser.parse(byteArrayOf(0x03, 0x05, 0x01, 0x02)))
    }

    @Test fun rejectsDuplicateNdefTlvsAndHandlesTerminator() {
        assertNull(NfcType2TlvParser.parse(byteArrayOf(0x03, 0x00, 0x03, 0x00, 0xFE.toByte())))
        val memory = byteArrayOf(0x03, 0x00, 0xFE.toByte(), 0x03, 0x00)
        val parsed = NfcType2TlvParser.parse(memory)!!
        assertEquals(1, parsed.tlvs.size)
        assertEquals(3, parsed.consumedBytes)
    }

    @Test fun registryRoutesType2MemoryEvidence() {
        val parser = NfcType2TlvProtocolParser()
        assertEquals(100, parser.matchScore(setOf("ntag-memory")))
        assertEquals(0, parser.matchScore(setOf("nfc-ndef")))
        assertTrue(parser.verify(byteArrayOf(0x03, 0x00, 0xFE.toByte())).accepted)
        assertFalse(parser.verify(byteArrayOf(0x03, 0x05, 0x01)).accepted)
    }
}
