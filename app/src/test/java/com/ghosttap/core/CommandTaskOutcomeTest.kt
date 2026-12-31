package com.ghosttap.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandTaskOutcomeTest {
    @Test
    fun reportsFailureWhenCapabilityFailsEvenIfDispatcherReturnsNormally() {
        assertEquals("FAILED", CommandTaskOutcome.classify(listOf(
            "INTELLIGENCE: answer_from_context · state FAILED",
            "EXECUTION: Capability 'ble.connect' failed: Bluetooth connection not established: Not connected"
        )))
    }

    @Test
    fun reportsPartialWhenOneCapabilityPassesAndAnotherFails() {
        assertEquals("PARTIAL", CommandTaskOutcome.classify(listOf(
            "PASS: scan completed", "FAIL: connection not established"
        )))
    }

    @Test
    fun reportsCompletedWhenNoFailureWasObserved() {
        assertEquals("COMPLETED", CommandTaskOutcome.classify(listOf("PASS: connected")))
    }
}
