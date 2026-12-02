package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class FlipperInfraredFileParserTest {
    @Test
    fun importsParsedProtocolSignal() {
        val result = FlipperInfraredFileParser.parse("""
            name: POWER
            type: parsed
            protocol: NEC
            address: 07 00 00 00
            command: 02 00 00 00
        """.trimIndent())
        assertTrue(result is FlipperInfraredImportResult.Imported)
        val summary = (result as FlipperInfraredImportResult.Imported).summary
        assertEquals("POWER", summary.name)
        assertEquals("NEC", summary.protocol)
        assertEquals("07 00 00 00", summary.addressBytes)
        assertNull(summary.rawCapture)
    }

    @Test
    fun importsRawTimingAndRetainsCarrierAndEveryPulse() {
        val result = FlipperInfraredFileParser.parse("""
            name: EXAMPLE
            type: raw
            frequency: 38000
            duty_cycle: 0.330000
            data: 2410 597 1189 599 592 600 1186 602
        """.trimIndent())
        assertTrue(result is FlipperInfraredImportResult.Imported)
        val capture = (result as FlipperInfraredImportResult.Imported).summary.rawCapture!!
        assertEquals(38_000L, capture.carrierFrequencyHz)
        assertEquals(8, capture.pulseCount)
        assertArrayEquals(longArrayOf(2410, 597, 1189, 599, 592, 600, 1186, 602), capture.durationsMicros())
    }

    @Test
    fun rejectsMalformedAndOutOfRangeInputs() {
        val badProtocol = "name: X\ntype: parsed\nprotocol: UNKNOWN\naddress: 01\ncommand: 02"
        assertTrue(FlipperInfraredFileParser.parse(badProtocol) is FlipperInfraredImportResult.Invalid)
        val badFrequency = "name: X\ntype: raw\nfrequency: 999\nduty_cycle: 0.3\ndata: 500 500"
        assertTrue(FlipperInfraredFileParser.parse(badFrequency) is FlipperInfraredImportResult.Invalid)
        val negativeTiming = "name: X\ntype: raw\nfrequency: 38000\nduty_cycle: 0.3\ndata: 500 -500"
        assertTrue(FlipperInfraredFileParser.parse(negativeTiming) is FlipperInfraredImportResult.Invalid)
        val duplicate = "name: X\ntype: parsed\nprotocol: NEC\naddress: 01\ncommand: 02\ncommand: 03"
        assertTrue(FlipperInfraredFileParser.parse(duplicate) is FlipperInfraredImportResult.Invalid)
    }

    @Test
    fun registersInBuiltInProtocolRegistryAndKeepsPassiveBoundary() {
        val registry = BuiltInProtocolParsers.createRegistry()
        assertTrue(registry.all().any { it.id == "flipper.infrared-file" })
        val bytes = "name: POWER\ntype: parsed\nprotocol: NEC\naddress: 01\ncommand: 02".toByteArray()
        val parsed = registry.parseBest(setOf("flipper-ir-file"), bytes)
        assertEquals("Flipper infrared file", parsed?.protocolId)
        assertEquals(ParserSafetyClass.PASSIVE_DECODE,
            registry.all().first { it.id == "flipper.infrared-file" }.safetyClass)
    }
}
