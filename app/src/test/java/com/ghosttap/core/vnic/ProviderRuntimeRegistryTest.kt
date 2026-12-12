package com.ghosttap.core.vnic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderRuntimeRegistryTest {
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
