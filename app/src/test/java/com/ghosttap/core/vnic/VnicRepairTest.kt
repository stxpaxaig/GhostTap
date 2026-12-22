package com.ghosttap.core.vnic

import com.ghosttap.core.TestHttpStub

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test

/**
 * Tests for local VNIC planning and execution repairs. No remote AI transport exists.
 */
class VnicRepairTest */
class VnicRepairTest {

    private class StubResearcher(private val findings: List<VnicFinding>) : VnicResearchPort {
        override suspend fun research(query: String): VnicResearchReport =
            VnicResearchReport(query, findings, listOf("stub"), 0, 1)
    }

    private class RecordingExecutor(private val outcome: VnicExecutionOutcome) : VnicExecutor {
        val executed = mutableListOf<String>()
        override suspend fun execute(capabilityId: String, args: Map<String, String>): VnicExecutionOutcome {
            executed += capabilityId
            return outcome
        }
    }

    /** Returns ids the model must never be allowed to invent. */
    private class InventingReasoner : VnicReasoningProvider {
        override val name = "Inventing test reasoner"
        override fun hypotheses(observation: String, knownFacts: List<String>): List<String> =
            listOf("test hypothesis")
        override fun planFor(goal: String, capabilityIds: List<String>): List<String> =
            listOf("invented.device.probe", "ble.scan", "made.up.id")
    }

    private val bleScanCap = VnicCapabilityInfo("ble.scan", "BLE scan", "scan bluetooth", "READ", false)

    @Test
    fun zeroFindingsStillPlansButStaysResearchRequired() = runBlocking {
        val mem = InMemoryVnicMemory()
        val core = VnicCore(memory = mem, researcher = StubResearcher(emptyList()))
        // No memory, no graph entry, research returns zero findings.
        val result = core.process(
            VnicObservation("ZXQ-9999", "Investigate the ZXQ-9999 bluetooth gadget"),
            capabilities = listOf(bleScanCap)
        )
        assertEquals("research_required", result.action)
        assertEquals(listOf("ble.scan"), result.plan)
        assertEquals(VnicExecutionState.IDENTIFIED, result.executionState)
        assertTrue(result.phases.none { it.startsWith("PLAN: dropped") })
    }

    @Test
    fun storeContextPlanIsCandidateOnly() = runBlocking {
        var developCalls = 0
        val exec = RecordingExecutor(VnicExecutionOutcome(VnicExecutionState.VERIFIED, "ok"))
        val core = VnicCore(memory = InMemoryVnicMemory(), researcher = StubResearcher(emptyList()))
        val result = core.process(
            VnicObservation("SYNTH-TARGET-01", "The SYNTH-TARGET-01 bluetooth device is a synthetic test target"),
            capabilities = listOf(bleScanCap),
            executor = exec,
            developProcedure = { _, steps, _ ->
                developCalls++
                VnicDevelopedProcedure("vnic.test", steps, true, listOf("test"))
            }
        )
        assertEquals("store_context", result.action)
        // A plan IS produced for the statement, but it is a candidate only.
        assertEquals(listOf("ble.scan"), result.plan)
        assertEquals(0, developCalls)
        assertTrue(exec.executed.isEmpty())
        assertTrue(result.phases.any { it.contains("DEVELOP: plan recorded as candidate procedure") })
        assertTrue(result.phases.any { it.contains("ACT: store_context") })
        assertEquals(VnicExecutionState.IDENTIFIED, result.executionState)
    }

    @Test
    fun inventedPlanIdsAreDroppedAndNamedNeverExecuted() = runBlocking {
        val mem = InMemoryVnicMemory()
        val exec = RecordingExecutor(VnicExecutionOutcome(VnicExecutionState.VERIFIED, "ok"))
        val core = VnicCore(memory = mem, researcher = StubResearcher(emptyList()), reasoner = InventingReasoner())
        val result = core.process(
            VnicObservation("ZXQ-9999", "Investigate the ZXQ-9999 bluetooth gadget"),
            capabilities = listOf(bleScanCap),
            executor = exec
        )
        assertEquals(listOf("ble.scan"), result.plan)
        assertEquals(listOf("ble.scan"), exec.executed)
        assertTrue(result.phases.any { it.startsWith("PLAN: dropped 2 id(s)") })
        assertTrue(result.phases.any { it.contains("invented.device.probe") && it.contains("made.up.id") })
    }
}
