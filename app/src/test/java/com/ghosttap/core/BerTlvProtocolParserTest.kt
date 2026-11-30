package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class BerTlvProtocolParserTest {
    private val parser = BerTlvProtocolParser()

    @Test fun decodesNestedEmvTlvAndKeepsConstructedAndLeafValues() {
        // 77 0A { 82 02 1234, 5A 04 12345678 }
        val bytes = byteArrayOf(
            0x77, 0x0A, 0x82.toByte(), 0x02, 0x12, 0x34,
            0x5A, 0x04, 0x12, 0x34, 0x56, 0x78
        )
        val result = parser.parse(bytes)
        assertNotNull(result)
        assertEquals("ber-tlv", result!!.parserId)
        assertTrue(result.fields.any { it.key == "tag.77" })
        assertTrue(result.fields.any { it.key == "tag.82" && it.value == "1234" })
        assertTrue(result.fields.any { it.key == "tag.5A" && it.value == "12345678" })
    }

    @Test fun rejectsTruncatedAndIndefiniteLengthPayloads() {
        assertFalse(parser.verify(byteArrayOf(0x5A, 0x04, 0x01)).accepted)
        assertFalse(parser.verify(byteArrayOf(0x77, 0x80.toByte(), 0x00)).accepted)
    }

    @Test fun registrySelectsPassiveTlvParserFromEmvEvidence() {
        val registry = ProtocolParserRegistry(listOf(parser))
        val result = registry.parseBest(
            setOf("emv", "iso7816"),
            byteArrayOf(0x5A, 0x02, 0x12, 0x34)
        )
        assertEquals("ber-tlv", result?.parserId)
        assertEquals(ParserSafetyClass.PASSIVE_DECODE, parser.safetyClass)
    }
}
