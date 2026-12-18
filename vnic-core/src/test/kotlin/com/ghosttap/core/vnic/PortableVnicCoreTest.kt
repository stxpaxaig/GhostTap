package com.ghosttap.core.vnic

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableVnicCoreTest {

    @Test
    fun cognitionCoreRunsWithPortableMemoryAndNoAndroidRuntime() = runBlocking {
        val core = VnicCore(memory = InMemoryVnicMemory())
        val result = core.process(
            VnicObservation(
                subject = "portable-core-check",
                text = "Remember that this local VNIC core test is running."
            )
        )

        assertEquals("store_context", result.action)
        assertEquals(VnicExecutionState.IDENTIFIED, result.executionState)
        assertTrue(result.phases.any { it.startsWith("OBSERVE:") })
        assertTrue(result.phases.any { it.startsWith("RETAIN:") })
    }

    @Test
    fun localReasonerCanPlanWithoutRemoteAiConfiguration() {
        val reasoner = LocalRuleReasoner()
        val plan = reasoner.planFor(
            "check bluetooth devices",
            listOf(
                VnicCapabilityInfo(
                    id = "ble.scan",
                    title = "Scan Bluetooth devices",
                    description = "Discover BLE advertisements",
                    riskLevel = "READ",
                    verified = false
                ),
                VnicCapabilityInfo(
                    id = "net.ping",
                    title = "Ping network host",
                    description = "Check IP connectivity",
                    riskLevel = "READ",
                    verified = false
                )
            ),
            emptyList(),
            emptyList()
        )

        assertTrue(plan.contains("ble.scan"))
        assertEquals("Built-in helper", reasoner.name)
    }
}
