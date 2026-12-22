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
                text = "This local VNIC core test is running."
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
    @Test
    fun persistentCoreReturnsEveryRelevantCapabilityWithoutTwelveStepTruncation() = runBlocking {
        val capabilities = (1..20).map { index ->
            VnicCapabilityInfo(
                id = "net.wifi.action$index",
                title = "Wireless network action $index",
                description = "Wi-Fi network discovery and inspection operation.",
                riskLevel = "READ",
                verified = true,
                category = "NETWORK"
            )
        }
        val researcher = object : VnicResearchPort {
            override suspend fun research(query: String) =
                VnicResearchReport(query, emptyList(), emptyList(), 0, 0)
        }
        val core = VnicCore(
            memory = InMemoryVnicMemory(),
            researcher = researcher,
            reasoner = LocalRuleReasoner()
        )
        val result = core.process(
            VnicObservation("wireless-network", "Investigate Wi-Fi network"),
            capabilities = capabilities,
            executor = null
        )

        assertEquals(20, result.plan.size)
    }

}
