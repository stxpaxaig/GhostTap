package com.ghosttap.termuxhost

import com.ghosttap.core.vnic.VnicExecutionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class AndroidProviderBridgeTest {
    @Test
    fun `attached Android provider receives typed request and returns correlated result`() {
        val bridge = AndroidProviderBridge(defaultRequestTimeoutMs = 2_000L)
        bridge.attach("session-1", setOf("android.bluetooth.ble"))

        val execution = CompletableFuture.supplyAsync {
            bridge.execute(
                providerId = "android.bluetooth.ble",
                capabilityId = "ble.gatt.read",
                args = mapOf("deviceId" to "device-1", "characteristicUuid" to "uuid-1")
            )
        }

        var delivered = bridge.next("session-1", 4).getJSONArray("requests")
        val deliveryDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1)
        while (delivered.length() == 0 && System.nanoTime() < deliveryDeadline) {
            Thread.sleep(10)
            delivered = bridge.next("session-1", 4).getJSONArray("requests")
        }
        assertEquals(1, delivered.length())
        val request = delivered.getJSONObject(0)
        assertEquals("android.bluetooth.ble", request.getString("providerId"))
        assertEquals("ble.gatt.read", request.getString("capabilityId"))
        assertEquals("device-1", request.getJSONObject("arguments").getString("deviceId"))

        assertTrue(
            bridge.complete(
                sessionId = "session-1",
                requestId = request.getString("requestId"),
                ok = true,
                evidence = "Android GATT read returned a response.",
                output = "010203",
                error = ""
            )
        )
        val result = execution.get(2, TimeUnit.SECONDS)
        assertEquals(VnicExecutionState.VERIFIED, result.state)
        assertEquals("010203", result.raw)
    }

    @Test
    fun `unattached provider fails without dispatch`() {
        val bridge = AndroidProviderBridge()
        val result = bridge.execute("android.bluetooth.ble", "ble.gatt.read", emptyMap())
        assertEquals(VnicExecutionState.FAILED, result.state)
        assertTrue(result.evidence.contains("disconnected"))
    }
}
