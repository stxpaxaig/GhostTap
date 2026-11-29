package com.ghosttap.core

import com.ghosttap.data.DiscoveredCharacteristic
import com.ghosttap.data.DiscoveredDescriptor
import com.ghosttap.data.DiscoveredService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GattIntelligenceTest {

    @Test
    fun `profile counts observed GATT structure and access features`() {
        val services = listOf(
            DiscoveredService(
                uuid = "0000180a-0000-1000-8000-00805f9b34fb",
                characteristics = listOf(
                    DiscoveredCharacteristic(
                        uuid = "00002a29-0000-1000-8000-00805f9b34fb",
                        properties = listOf("READ"),
                        permissions = listOf("READ"),
                        descriptors = listOf(
                            DiscoveredDescriptor(
                                uuid = "00002901-0000-1000-8000-00805f9b34fb"
                            )
                        )
                    )
                ),
                primary = true
            ),
            DiscoveredService(
                uuid = "f000aa00-0451-4000-b000-000000000000",
                characteristics = listOf(
                    DiscoveredCharacteristic(
                        uuid = "f000aa01-0451-4000-b000-000000000000",
                        properties = listOf("WRITE", "NOTIFY"),
                        permissions = listOf("WRITE_ENCRYPTED")
                    )
                ),
                primary = false
            )
        )

        val profile = GattIntelligence.analyze(services)
        assertEquals(2, profile.serviceCount)
        assertEquals(1, profile.primaryServiceCount)
        assertEquals(1, profile.secondaryServiceCount)
        assertEquals(1, profile.mappedServiceCount)
        assertEquals(1, profile.unmappedServiceCount)
        assertEquals(2, profile.characteristicCount)
        assertEquals(1, profile.mappedCharacteristicCount)
        assertEquals(1, profile.unmappedCharacteristicCount)
        assertEquals(1, profile.descriptorCount)
        assertEquals(1, profile.readableCount)
        assertEquals(1, profile.writableCount)
        assertEquals(1, profile.notifyCount)
        assertEquals(1, profile.securedAttributeCount)
        assertTrue(profile.recommendations.any { it.contains("do not guess") })
    }

    @Test
    fun `empty discovery asks for a real connection rather than inventing capabilities`() {
        val profile = GattIntelligence.analyze(emptyList())
        assertEquals(0, profile.serviceCount)
        assertEquals(0, profile.characteristicCount)
        assertEquals(0, profile.writableCount)
        assertTrue(profile.recommendations.single().contains("Connect to the peripheral"))
    }
}
