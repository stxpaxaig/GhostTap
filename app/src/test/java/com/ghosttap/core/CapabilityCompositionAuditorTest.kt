package com.ghosttap.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CapabilityCompositionAuditorTest {

    private fun descriptor(
        id: String,
        contract: CapabilityCompositionContract
    ) = CapabilityDescriptor(
        id = id,
        title = id,
        detail = "test capability",
        riskLevel = "READ",
        contract = contract
    )

    @Test
    fun reportsIncompleteCompositionContractsWithoutDroppingCapabilities() {
        val capabilities = listOf(
            descriptor("complete", CapabilityCompositionContract(
                sourceId = "source.network",
                providerId = "android.network",
                protocols = setOf("tcp"),
                outputTypes = mapOf("endpoint" to "tcp.endpoint"),
                composable = true,
                evidenceGrade = "ADAPTER_CONNECTED"
            )),
            descriptor("missing-provider", CapabilityCompositionContract(
                sourceId = "source.ble",
                protocols = setOf("ble-gatt"),
                outputTypes = mapOf("service" to "ble.service"),
                composable = true,
                evidenceGrade = "SIMULATED"
            )),
            descriptor("legacy", CapabilityCompositionContract())
        )

        val audit = CapabilityCompositionAuditor.audit(capabilities)

        assertEquals(3, audit.totalCapabilities)
        assertEquals(2, audit.explicitlyComposable)
        assertEquals(1, audit.fullyContracted)
        assertEquals(listOf("missing-provider"), audit.missingProvider)
        assertEquals(1, audit.nonComposable)
    }

    @Test
    fun emptyInventoryIsReportedWithoutInventingCapabilities() {
        val audit = CapabilityCompositionAuditor.audit(emptyList())

        assertEquals(0, audit.totalCapabilities)
        assertEquals(0, audit.explicitlyComposable)
        assertEquals(0, audit.fullyContracted)
        assertEquals(0, audit.nonComposable)
    }
}
