package com.ghosttap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtendedGattClassifierTest {
    @Test
    fun `binary sensor service identifies sensor without needing a name`() {
        val result = DeviceClassifier.identify(
            DeviceSignals(
                protocol = "BLE",
                gattServices = listOf("0000183b-0000-1000-8000-00805f9b34fb")
            )
        )
        assertEquals("SENSOR", result.label)
    }

    @Test
    fun `hearing access service is recognized as hearing device`() {
        val result = DeviceClassifier.identify(
            DeviceSignals(
                protocol = "BLE",
                gattServices = listOf("00001854-0000-1000-8000-00805f9b34fb")
            )
        )
        assertEquals("HEARING DEVICE", result.label)
    }

    @Test
    fun `deep explanation names newer standard services from the expanded catalog`() {
        val lines = DeviceClassifier.explainDeep(
            DeviceSignals(
                protocol = "BLE",
                gattServices = listOf("0000183b-0000-1000-8000-00805f9b34fb")
            )
        )
        assertTrue(lines.any { it.contains("Binary Sensor") })
    }

    @Test
    fun `an unassigned service UUID is not treated as a SIG service`() {
        assertEquals(
            null,
            SigUuids.serviceName("00001817-0000-1000-8000-00805f9b34fb")
        )
    }
}
