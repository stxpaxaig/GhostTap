package com.ghosttap.core.vnic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderRuntimeRegistryTest {
    @Test
    fun evidencePublicationAdvancesTheMatchingProviderLifecycle() {
        ProviderRuntimeRegistry.clearForTests()
        try {
            ProviderRuntimeRegistry.register(
                id = "reference.adsb",
                label = "ADS-B",
                detail = "Registered"
            )
            WorldEncounterRegistry.clear()
            WorldEvidenceIngestion.publish(
                targetId = "public:aircraft:test",
                domain = WorldDomain.VEHICLE,
                evidence = WorldEvidence(
                    channel = WorldChannel.HTTP_API,
                    grade = WorldEvidenceGrade.REFERENCE,
                    sourceId = "adsb.lol.public-aircraft-feed",
                    summary = "Public feed returned one aircraft record."
                ),
                provenance = EvidenceProvenance(
                    sourceFamily = "adsb.lol.public-aircraft-feed",
                    acquisition = "public-api"
                )
            )
            val provider = ProviderRuntimeRegistry.get("reference.adsb")!!
            assertEquals(ProviderRuntimeState.READY, provider.state)
            assertTrue(provider.detail.contains("public-aircraft-feed"))
        } finally {
            WorldEncounterRegistry.clear()
            ProviderRuntimeRegistry.clearForTests()
        }
    }

    @Test
    fun failedProviderOperationDoesNotReportReady() {
        ProviderRuntimeRegistry.clearForTests()
        WorldEncounterRegistry.clear()
        try {
            ProviderRuntimeRegistry.register(
                id = "android.infrared.consumer-ir",
                label = "Consumer IR",
                detail = "Initialized"
            )
            WorldEvidenceIngestion.publish(
                targetId = "operation-run:termux.infrared.transmit-raw",
                domain = WorldDomain.DEVICE,
                evidence = WorldEvidence(
                    channel = WorldChannel.INFRARED,
                    grade = WorldEvidenceGrade.REFERENCE,
                    sourceId = "operation.termux.infrared.transmit-raw",
                    summary = "The IR hardware check failed; no transmission was sent.",
                    metadata = mapOf("execution.result" to "failed")
                ),
                provenance = EvidenceProvenance(
                    sourceFamily = "operation.runner",
                    acquisition = "typed-operation-result"
                )
            )
            assertEquals(
                ProviderRuntimeState.DEGRADED,
                ProviderRuntimeRegistry.get("android.infrared.consumer-ir")!!.state
            )
        } finally {
            WorldEncounterRegistry.clear()
            ProviderRuntimeRegistry.clearForTests()
        }
    }

    @Test
    fun providerStateTransitionsRetainOneRecordAndCapabilityUnion() {
        ProviderRuntimeRegistry.clearForTests()
        try {
            ProviderRuntimeRegistry.register(
                id = "android.bluetooth.ble",
                label = "Bluetooth LE",
                detail = "Registered",
                capabilityIds = setOf("ble.scan"),
                worldChannels = setOf(WorldChannel.BLE)
            )
            ProviderRuntimeRegistry.transition(
                "android.bluetooth.ble",
                ProviderRuntimeState.PERMISSION_REQUIRED,
                "Android permission required."
            )
            ProviderRuntimeRegistry.transition(
                "android.bluetooth.ble",
                ProviderRuntimeState.DISCOVERING,
                "Scan active.",
                capabilityIds = setOf("ble.connect")
            )
            val provider = ProviderRuntimeRegistry.get("android.bluetooth.ble")!!
            assertEquals(ProviderRuntimeState.DISCOVERING, provider.state)
            assertEquals(setOf("ble.scan", "ble.connect"), provider.capabilityIds)
            assertEquals(setOf(WorldChannel.BLE), provider.worldChannels)
            assertEquals(1, ProviderRuntimeRegistry.all().size)
            assertTrue(ProviderRuntimeRegistry.snapshot.value.any { it.id == provider.id })
        } finally {
            ProviderRuntimeRegistry.clearForTests()
        }
    }
}
