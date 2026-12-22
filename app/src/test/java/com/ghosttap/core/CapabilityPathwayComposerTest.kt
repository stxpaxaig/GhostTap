package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class CapabilityPathwayComposerTest {

    private fun cap(
        id: String,
        provider: String,
        inputs: Map<String, String> = emptyMap(),
        outputs: Map<String, String>,
        protocols: Set<String> = emptySet(),
        requiresProtocols: Set<String> = emptySet(),
        dependsOn: Set<String> = emptySet(),
        packages: Set<String> = emptySet(),
        targetKinds: Set<String> = setOf("network-device")
    ) = CapabilityDescriptor(
        id = id,
        title = id,
        detail = "Test capability $id",
        riskLevel = "READ",
        contract = CapabilityCompositionContract(
            sourceId = "source.$provider",
            providerId = provider,
            environment = provider,
            protocols = protocols,
            requiresProtocols = requiresProtocols,
            targetKinds = targetKinds,
            inputTypes = inputs,
            outputTypes = outputs,
            dependsOn = dependsOn,
            requiresPackages = packages,
            composable = true,
            evidenceGrade = "FIXTURE_TESTED"
        )
    )

    private fun environment() = CapabilityEnvironmentSnapshot(
        providerStates = mapOf("android.discovery" to "READY", "termux.protocol" to "READY", "android.control" to "READY"),
        installedPackages = setOf("python"),
        targetKind = "network-device",
        targetId = "192.0.2.10",
        initialValues = mapOf("target.address" to "192.0.2.10")
    )

    @Test
    fun composesDiscoveryProtocolAndControlAcrossProviders() {
        val capabilities = listOf(
            cap("android.discover", "android.discovery", outputs = mapOf("endpoint" to "target.endpoint")),
            cap(
                "termux.identify", "termux.protocol",
                inputs = mapOf("endpoint" to "target.endpoint"),
                outputs = mapOf("identity" to "protocol.identity"),
                protocols = setOf("tcp")
            ),
            cap(
                "android.control", "android.control",
                inputs = mapOf("identity" to "protocol.identity"),
                outputs = mapOf("state" to "device.state"),
                requiresProtocols = setOf("tcp"),
                dependsOn = setOf("termux.identify")
            )
        )

        val result = CapabilityPathwayComposer.compose(
            CapabilityPathRequest("identify and control network device", setOf("device.state"), environment()),
            capabilities
        )

        assertTrue(result.complete)
        assertTrue(result.executable)
        assertEquals(listOf("android.discover", "termux.identify", "android.control"), result.steps.map { it.capabilityId })
        assertEquals(setOf("device.state"), result.satisfiedOutputTypes)
        assertTrue(result.steps.all { it.targetId == "192.0.2.10" })
        assertEquals("android.discover.endpoint", result.steps[1].inputsFrom["endpoint"])
        assertEquals("termux.identify.identity", result.steps[2].inputsFrom["identity"])
    }

    @Test
    fun reportsUnavailableProviderAndMissingPrerequisitesWithoutPretendingExecutable() {
        val capabilities = listOf(
            cap("android.discover", "android.discovery", outputs = mapOf("endpoint" to "target.endpoint")),
            cap(
                "termux.identify", "termux.protocol",
                inputs = mapOf("endpoint" to "target.endpoint"),
                outputs = mapOf("identity" to "protocol.identity"),
                packages = setOf("nmap")
            ),
            cap(
                "android.control", "android.control",
                inputs = mapOf("identity" to "protocol.identity"),
                outputs = mapOf("state" to "device.state"),
                dependsOn = setOf("termux.identify")
            )
        )
        val env = environment().copy(
            providerStates = environment().providerStates + ("termux.protocol" to "STOPPED"),
            installedPackages = emptySet()
        )

        val result = CapabilityPathwayComposer.compose(
            CapabilityPathRequest("identify and control", setOf("device.state"), env),
            capabilities
        )

        assertTrue(result.complete)
        assertFalse(result.executable)
        assertTrue(result.blockers.any { it.contains("STOPPED") })
        assertTrue(result.blockers.any { it.contains("nmap") })
    }

    @Test
    fun doesNotInventCompatibilityFromCapabilityNames() {
        val capabilities = listOf(
            cap("scan.bluetooth", "android.discovery", outputs = mapOf("device" to "ble.device")),
            cap(
                "control.network", "android.control",
                inputs = mapOf("host" to "tcp.endpoint"),
                outputs = mapOf("state" to "device.state")
            )
        )
        val result = CapabilityPathwayComposer.compose(
            CapabilityPathRequest("scan and control", setOf("device.state"), environment()),
            capabilities
        )

        assertFalse(result.complete)
        assertTrue(result.missingOutputTypes.contains("device.state"))
    }

    @Test
    fun requiresExplicitContractsAndTypedStartingInputs() {
        val legacy = CapabilityDescriptor(
            id = "legacy.ping",
            title = "Ping",
            detail = "Legacy capability",
            riskLevel = "READ",
            contract = CapabilityCompositionContract()
        )
        val typed = cap(
            "network.ping", "android.discovery",
            inputs = mapOf("host" to "target.address"),
            outputs = mapOf("reply" to "network.reply")
        )

        val noContract = CapabilityPathwayComposer.compose(
            CapabilityPathRequest("ping", setOf("network.reply"), environment()),
            listOf(legacy)
        )
        val missingInput = CapabilityPathwayComposer.compose(
            CapabilityPathRequest(
                "ping", setOf("network.reply"),
                environment().copy(initialValues = emptyMap())
            ),
            listOf(typed)
        )

        assertFalse(noContract.complete)
        assertFalse(missingInput.complete)
    }
}
