package com.ghosttap.core.vnic

import com.ghosttap.core.CapabilityCompositionContract
import com.ghosttap.core.CapabilityEnvironmentSnapshot
import com.ghosttap.core.CapabilityPathRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposedVnicExecutionTest {

    @Test
    fun coreExecutesAContractedMultiProviderPathInOrder() = runBlocking {
        val memory = InMemoryVnicMemory()
        memory.remember(
            VnicMemoryRecord(
                type = VnicMemoryClass.SEMANTIC,
                content = "network device identity and protocol investigation"
            )
        )
        val capabilities = listOf(
            VnicCapabilityInfo(
                id = "android.discover",
                title = "Discover network endpoint",
                description = "Find the requested network device",
                riskLevel = "READ",
                verified = false,
                composition = CapabilityCompositionContract(
                    sourceId = "android.network.discovery",
                    providerId = "android.discovery",
                    environment = "android",
                    outputTypes = mapOf("endpoint" to "target.endpoint"),
                    targetKinds = setOf("network-device"),
                    composable = true
                )
            ),
            VnicCapabilityInfo(
                id = "termux.identify",
                title = "Identify endpoint protocol",
                description = "Inspect a known endpoint using Termux protocol tools",
                riskLevel = "READ",
                verified = false,
                composition = CapabilityCompositionContract(
                    sourceId = "termux.network-tools",
                    providerId = "termux.protocol",
                    environment = "termux",
                    protocols = setOf("tcp"),
                    inputTypes = mapOf("endpoint" to "target.endpoint"),
                    outputTypes = mapOf("identity" to "protocol.identity"),
                    targetKinds = setOf("network-device"),
                    composable = true
                )
            ),
            VnicCapabilityInfo(
                id = "android.control",
                title = "Read device state",
                description = "Read the identified device's supported state",
                riskLevel = "READ",
                verified = false,
                composition = CapabilityCompositionContract(
                    sourceId = "android.device-control",
                    providerId = "android.control",
                    environment = "android",
                    requiresProtocols = setOf("tcp"),
                    inputTypes = mapOf("identity" to "protocol.identity"),
                    outputTypes = mapOf("state" to "device.state"),
                    dependsOn = setOf("termux.identify"),
                    targetKinds = setOf("network-device"),
                    composable = true
                )
            )
        )
        val executed = mutableListOf<String>()
        val core = VnicCore(memory = memory)

        val result = core.process(
            observation = VnicObservation(
                subject = "network-device",
                text = "identify network device protocol and state"
            ),
            capabilities = capabilities,
            executor = object : VnicExecutor {
                override suspend fun execute(
                    capabilityId: String,
                    args: Map<String, String>
                ): VnicExecutionOutcome {
                    executed += capabilityId
                    return VnicExecutionOutcome(
                        VnicExecutionState.VERIFIED,
                        "Fixture adapter returned a typed response for $capabilityId"
                    )
                }
            },
            pathwayRequest = CapabilityPathRequest(
                objective = "identify network device and read its state",
                requiredOutputTypes = setOf("device.state"),
                environment = CapabilityEnvironmentSnapshot(
                    providerStates = mapOf(
                        "android.discovery" to "READY",
                        "termux.protocol" to "READY",
                        "android.control" to "READY"
                    ),
                    targetKind = "network-device",
                    targetId = "192.0.2.20"
                )
            )
        )

        assertTrue(result.pathway?.complete == true)
        assertTrue(result.pathway?.executable == true)
        assertEquals(
            listOf("android.discover", "termux.identify", "android.control"),
            executed
        )
        assertEquals(VnicExecutionState.VERIFIED, result.executionState)
    }
}
