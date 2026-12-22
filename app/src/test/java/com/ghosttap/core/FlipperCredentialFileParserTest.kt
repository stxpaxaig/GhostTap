package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class FlipperCredentialFileParserTest {
    private val lf = """
        Filetype: Flipper RFID key
        Version: 1
        Key type: EM4100
        Data: 01 23 45 67 89
    """.trimIndent()

    private val ibutton = """
        Filetype: Flipper iButton key
        Version: 2
        Protocol: DS1992
        Rom Data: 08 DE AD BE EF FA CE 4E
        Sram Data: 01 02 03 04
    """.trimIndent()

    @Test fun importsLfRfidWithProtocolAndLengthWithoutExposingCredentialBytes() {
        val result = FlipperCredentialFileParser.parse(lf)
        assertTrue(result is FlipperCredentialImportResult.Imported)
        val summary = (result as FlipperCredentialImportResult.Imported).summary
        assertEquals("LF RFID", summary.family)
        assertEquals("EM4100", summary.protocol)
        assertEquals(5, summary.totalDataBytes)
    }

    @Test fun importsVersionTwoDallasIbuttonAndReportsProtocolDependentFields() {
        val result = FlipperCredentialFileParser.parse(ibutton)
        assertTrue(result is FlipperCredentialImportResult.Imported)
        val summary = (result as FlipperCredentialImportResult.Imported).summary
        assertEquals("DS1992", summary.protocol)
        assertEquals(mapOf("Rom Data" to 8, "Sram Data" to 4), summary.dataFields)
    }

    @Test fun acceptsLegacyIbuttonVersionOne() {
        val legacy = """
            Filetype: Flipper iButton key
            Version: 1
            Key type: Cyfral
            Data: 01 02
        """.trimIndent()
        val result = FlipperCredentialFileParser.parse(legacy) as FlipperCredentialImportResult.Imported
        assertEquals("Cyfral", result.summary.protocol)
        assertEquals(2, result.summary.totalDataBytes)
    }

    @Test fun rejectsUnknownProtocolsAndMalformedHex() {
        assertTrue(FlipperCredentialFileParser.parse(lf.replace("EM4100", "Mystery125")) is FlipperCredentialImportResult.Invalid)
        assertTrue(FlipperCredentialFileParser.parse(lf.replace("01 23 45 67 89", "01 23 GG 67 89")) is FlipperCredentialImportResult.Invalid)
    }

    @Test fun rejectsWrongDallasRomLengthAndDuplicateFields() {
        assertTrue(FlipperCredentialFileParser.parse(ibutton.replace("08 DE AD BE EF FA CE 4E", "08 DE AD")) is FlipperCredentialImportResult.Invalid)
        assertTrue(FlipperCredentialFileParser.parse(lf + "\nData: 00") is FlipperCredentialImportResult.Invalid)
    }

    @Test fun builtInRegistryRoutesFlipperCredentialFiles() {
        val registry = BuiltInProtocolParsers.createRegistry()
        val parsed = registry.parseBest(setOf("flipper-ibutton-file"), ibutton.toByteArray())
        assertNotNull(parsed)
        assertEquals("DS1992", parsed!!.fields.first { it.key == "protocol" }.value)
        assertNull(registry.parseBest(setOf("unrelated-file"), ibutton.toByteArray()))
    }

    @Test fun registryAdapterReturnsOnlyStructuralMetadata() {
        val parser = FlipperCredentialFileProtocolParser()
        assertEquals(95, parser.matchScore(setOf("flipper-ibutton-file")))
        val parsed = parser.parse(ibutton.toByteArray())!!
        assertEquals("Flipper credential file", parsed.protocolId)
        assertTrue(parsed.fields.any { it.key == "protocol" && it.value == "DS1992" })
        assertFalse(parsed.fields.any { it.value.contains("DE AD BE EF") })
        assertTrue(parsed.warnings.single().contains("withheld"))
    }
}
