package com.ghosttap.core

import org.junit.Assert.assertTrue
import org.junit.Test

class EmvEngineTest {

    @Test
    fun `recorded demo card still completes the same EMV flow and stays test-only`() {
        val result = EmvEngine.runDemoCard()
        assertTrue(result.success)
        assertTrue(result.report.contains("DEMO CARD"))
        assertTrue(result.report.contains("Code checks out"))
        assertTrue(result.report.contains("not a real bank"))
        assertTrue(result.report.contains("test number, made up"))
    }
}
