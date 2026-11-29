package com.ghosttap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvOfflineAuthTest {

    @Test
    fun `AIP flags decode SDA DDA CVM terminal risk issuer authentication and CDA`() {
        val caps = EmvDiagnostics.decodeAip(byteArrayOf(0x7D, 0x00))
        assertTrue(caps?.sda == true)
        assertTrue(caps?.dda == true)
        assertTrue(caps?.cardholderVerification == true)
        assertTrue(caps?.terminalRiskManagement == true)
        assertTrue(caps?.issuerAuthentication == true)
        assertTrue(caps?.cda == true)
        assertTrue(caps?.advertisesOfflineDataAuthentication == true)
    }

    @Test
    fun `certificate object presence is reported separately from cryptographic verification`() {
        val tags = mapOf(
            "8F" to byteArrayOf(0x01),
            "90" to byteArrayOf(0x01),
            "9F32" to byteArrayOf(0x03, 0x01, 0x00, 0x01),
            "9F46" to byteArrayOf(0x02),
            "9F47" to byteArrayOf(0x03, 0x01, 0x00, 0x01),
            "93" to byteArrayOf(0x04),
            "8C" to byteArrayOf(0x9F.toByte(), 0x02, 0x06),
            "9F49" to byteArrayOf(0x9F.toByte(), 0x37, 0x04)
        )
        val assessment = EmvDiagnostics.assessOfflineAuthentication(
            aip = byteArrayOf(0x61, 0x00),
            recordTags = tags,
            signedDynamicData = byteArrayOf(0x55)
        )
        assertTrue(assessment.issuerCertificateMaterialPresent)
        assertTrue(assessment.iccCertificateMaterialPresent)
        assertTrue(assessment.staticAuthenticationDataPresent)
        assertTrue(assessment.signedDynamicDataPresent)
        assertTrue(assessment.cvmListPresent.not())
        assertTrue(assessment.cdol1Present)
        assertTrue(assessment.ddolPresent)
        assertTrue(assessment.missingObjects.isEmpty())
        assertTrue(assessment.verificationStatus.contains("NOT been performed"))
    }

    @Test
    fun `missing certificate objects are listed and never called verified`() {
        val assessment = EmvDiagnostics.assessOfflineAuthentication(
            aip = byteArrayOf(0x60, 0x00),
            recordTags = mapOf("8F" to byteArrayOf(0x01))
        )
        assertFalse(assessment.issuerCertificateMaterialPresent)
        assertTrue(assessment.missingObjects.contains("Issuer public-key certificate (90)"))
        assertTrue(assessment.missingObjects.contains("ICC public-key certificate (9F46)"))
        assertTrue(assessment.verificationStatus.contains("not observed"))
    }

    @Test
    fun `AFL keeps offline authentication record count and rejects malformed entries`() {
        val refs = parseAfl(
            "10010302 18010201 17010100 F8010100 10010204 1001".replace(" ", "")
                .hexToBytes()!!
        )
        assertEquals(2, refs.size)
        assertEquals(2, refs[0].sfi)
        assertEquals(1, refs[0].first)
        assertEquals(3, refs[0].last)
        assertEquals(2, refs[0].offlineAuthenticationRecords)
        assertEquals(3, refs[1].sfi)
        assertEquals(1, refs[1].offlineAuthenticationRecords)
    }

    @Test
    fun `PDOL and CDOL lists are described with byte lengths`() {
        val line = EmvDiagnostics.describeTagList(
            "PDOL",
            listOf("9F02" to 6, "9F37" to 4)
        )
        assertTrue(line.contains("Amount Authorised (6 byte(s))"))
        assertTrue(line.contains("Unpredictable Number (4 byte(s))"))
    }

    @Test
    fun `diagnostic names observed EMV tags without exposing their values`() {
        val lines = EmvDiagnostics.describe(
            aip = byteArrayOf(0x40, 0x00),
            afl = listOf(EmvRecordRef(2, 1, 1, 1)),
            recordTags = mapOf(
                "82" to byteArrayOf(0x40, 0x00),
                "5A" to byteArrayOf(0x12, 0x34, 0x56),
                "8F" to byteArrayOf(0x01)
            )
        )
        val inventory = lines.first { it.startsWith("Observed EMV data objects") }
        assertTrue(inventory.contains("82 Application Interchange Profile"))
        assertTrue(inventory.contains("5A Application PAN"))
        assertFalse(inventory.contains("123456"))
    }

    @Test
    fun `diagnostic states that no active authentication APDUs were sent`() {
        val lines = EmvDiagnostics.describe(
            aip = byteArrayOf(0x40, 0x00),
            afl = listOf(EmvRecordRef(2, 1, 2, 1)),
            recordTags = emptyMap()
        )
        assertTrue(lines.any { it.contains("No INTERNAL AUTHENTICATE or GENERATE AC") })
    }
}
