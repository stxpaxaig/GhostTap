package com.ghosttap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmvReferenceDataTest {

    @Test
    fun `resolves common payment application schemes from AID prefixes`() {
        assertEquals("Visa", EmvReferenceData.applicationName("A0000000031010"))
        assertEquals("Mastercard", EmvReferenceData.applicationName("a0000000041010"))
        assertEquals("American Express", EmvReferenceData.applicationName("A00000002501"))
        assertNull(EmvReferenceData.applicationName("DEADBEEF"))
    }

    @Test
    fun `decodes packed BCD ISO numeric country and currency codes`() {
        assertEquals(840, EmvReferenceData.numericCode(byteArrayOf(0x08, 0x40)))
        assertEquals("United States", EmvReferenceData.countryName(byteArrayOf(0x08, 0x40)))
        assertEquals("Euro (EUR)", EmvReferenceData.currencyName(byteArrayOf(0x09, 0x78)))
        assertNull(EmvReferenceData.currencyName(byteArrayOf(0x0A, 0x78)))
    }

    @Test
    fun `formats valid EMV dates and rejects malformed values`() {
        assertEquals("12/25", EmvReferenceData.formatDate(byteArrayOf(0x25, 0x12, 0x31)))
        assertNull(EmvReferenceData.formatDate(byteArrayOf(0x25, 0x19, 0x31)))
        assertNull(EmvReferenceData.formatDate(byteArrayOf(0x2A, 0x12, 0x31)))
    }

    @Test
    fun `decodes only valid single byte PIN try counters`() {
        assertEquals(3, EmvReferenceData.pinTriesRemaining(byteArrayOf(0x03)))
        assertNull(EmvReferenceData.pinTriesRemaining(byteArrayOf(0x10)))
        assertNull(EmvReferenceData.pinTriesRemaining(byteArrayOf(0x03, 0x00)))
        assertNull(EmvReferenceData.pinTriesRemaining(byteArrayOf(0xFF.toByte())))
    }
}
