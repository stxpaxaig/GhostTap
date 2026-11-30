package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class ApduStatusWordTest {
    @Test fun successAndMoreDataAreClassified() {
        assertEquals(ApduStatusWord.Category.SUCCESS, decodeApduStatusWord(0x90, 0x00).category)
        assertEquals(ApduStatusWord.Category.SUCCESS, decodeApduStatusWord(0x61, 0x10).category)
    }

    @Test fun securityFailureIsNotReportedAsGenericError() {
        val result = decodeApduStatusWord(0x69, 0x82)
        assertEquals(ApduStatusWord.Category.SECURITY, result.category)
        assertTrue(result.meaning.contains("AUTHENTICATION REQUIRED"))
    }

    @Test fun retryCounterIsDecodedOnlyFor63Cx() {
        assertEquals(3, decodeApduStatusWord(0x63, 0xC3).retryCounter)
        assertNull(decodeApduStatusWord(0x63, 0x00).retryCounter)
    }

    @Test fun responseKeepsExactRawBytesAndSeparatesStatus() {
        val bytes = byteArrayOf(0x6F, 0x02, 0x90.toByte(), 0x00)
        val result = inspectApduResponse(bytes)
        assertArrayEquals(byteArrayOf(0x6F, 0x02), result.data)
        assertEquals("90 00", result.status.statusHex)
        assertEquals("6F 02 90 00", result.raw.fullHex())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsResponseWithoutStatusWord() {
        inspectApduResponse(byteArrayOf(0x01))
    }
}
