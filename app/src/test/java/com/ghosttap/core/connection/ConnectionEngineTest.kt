package com.ghosttap.core.connection

import com.ghosttap.core.vnic.ProviderRuntimeRegistry
import com.ghosttap.core.vnic.ProviderRuntimeState
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.Assert.*
import org.junit.Test

class ConnectionEngineTest {

    @Test fun tcpSessionsUpdateNetworkProviderWithoutTouchingWifiScanProvider() {
        ProviderRuntimeRegistry.clearForTests()
        try {
            ProviderRuntimeRegistry.register(
                id = "android.wifi.scan",
                label = "Wi-Fi discovery",
                detail = "Wi-Fi scan lifecycle",
                initialState = ProviderRuntimeState.INITIALIZED
            )
            ProviderRuntimeRegistry.register(
                id = "android.network.sessions",
                label = "Network sessions",
                detail = "Persistent socket lifecycle",
                worldChannels = setOf(WorldChannel.TCP_UDP)
            )
            val engine = ConnectionEngine()
            val id = "tcp:example.test:443"
            engine.begin(id, "TCP_SOCKET", "Opening TLS endpoint")
            assertEquals(
                ProviderRuntimeState.DISCOVERING,
                ProviderRuntimeRegistry.get("android.network.sessions")!!.state
            )
            assertEquals(
                ProviderRuntimeState.INITIALIZED,
                ProviderRuntimeRegistry.get("android.wifi.scan")!!.state
            )

            val socket = Any()
            engine.attachHandle(id, socket)
            engine.connected(id, "TCP socket established")
            assertEquals(
                ProviderRuntimeState.CONNECTED,
                ProviderRuntimeRegistry.get("android.network.sessions")!!.state
            )
            assertEquals(
                ProviderRuntimeState.INITIALIZED,
                ProviderRuntimeRegistry.get("android.wifi.scan")!!.state
            )

            engine.disconnected(id, "peer closed")
            assertEquals(
                ProviderRuntimeState.INITIALIZED,
                ProviderRuntimeRegistry.get("android.network.sessions")!!.state
            )
        } finally {
            ProviderRuntimeRegistry.clearForTests()
        }
    }


    @Test fun sessionIsNotLiveUntilTransportConfirmsIt() {
        var now = 100L
        val engine = ConnectionEngine(now = { now })
        val opening = engine.begin("ble:one", "BLE_GATT")
        assertEquals(ConnectionState.CONNECTING, opening.state)
        now++
        val live = engine.connected("ble:one")!!
        assertEquals(ConnectionState.CONNECTED, live.state)
        assertEquals(101L, live.lastStateChangeAtMs)
    }

    @Test fun inboundAndOutboundTrafficBelongToTheSameSession() {
        var now = 10L
        val engine = ConnectionEngine(now = { now })
        engine.begin("rfcomm:one", "BLUETOOTH_RFCOMM")
        engine.connected("rfcomm:one")
        now = 20L
        engine.outbound("rfcomm:one")
        now = 30L
        val received = engine.inbound("rfcomm:one")!!
        assertEquals(20L, received.lastOutboundAtMs)
        assertEquals(30L, received.lastInboundAtMs)
        assertEquals(ConnectionState.CONNECTED, received.state)
    }

    @Test fun unexpectedLossCanBeTrackedAndRecoveredWithoutLosingHistory() {
        var now = 1L
        val engine = ConnectionEngine(now = { now })
        engine.begin("ble:two", "BLE_GATT")
        engine.connected("ble:two")
        engine.setCapabilities("ble:two", setOf("read", "notify"))
        engine.disconnected("ble:two", "remote disconnected")
        assertEquals(ConnectionState.DISCONNECTED, engine.get("ble:two")!!.state)
        now = 2L
        engine.reconnecting("ble:two", "retry 1")
        now = 3L
        val restored = engine.begin("ble:two", "BLE_GATT", "reconnect")
        assertEquals(1, restored.reconnectAttempts)
        assertEquals(setOf("read", "notify"), restored.capabilities)
        engine.connected("ble:two")
        assertEquals(ConnectionState.CONNECTED, engine.get("ble:two")!!.state)
    }

    @Test fun subscriptionsAreNotClaimedUntilTransportConfirmsThem() {
        val engine = ConnectionEngine()
        engine.begin("ble:three", "BLE_GATT")
        engine.connected("ble:three")
        engine.subscriptionResult("ble:three", "service/characteristic", true, false)
        assertTrue(engine.get("ble:three")!!.subscriptions.isEmpty())
        engine.subscriptionResult("ble:three", "service/characteristic", true, true)
        assertEquals(setOf("service/characteristic"), engine.get("ble:three")!!.subscriptions)
        engine.disconnected("ble:three", "link lost")
        assertTrue(engine.get("ble:three")!!.subscriptions.isEmpty())
        assertEquals(setOf("service/characteristic"), engine.get("ble:three")!!.rememberedSubscriptions)
    }

    @Test fun engineRequiresAndReleasesTheActualNativeHandle() {
        val engine = ConnectionEngine()
        engine.begin("ble:handle", "BLE_GATT")
        engine.connected("ble:handle")
        assertFalse(engine.isLive("ble:handle"))
        val nativeHandle = Any()
        engine.attachHandle("ble:handle", nativeHandle)
        assertTrue(engine.isLive("ble:handle"))
        assertSame(nativeHandle, engine.handle("ble:handle"))
        engine.disconnected("ble:handle", "remote dropped")
        assertFalse(engine.isLive("ble:handle"))
        assertFalse(engine.hasHandle("ble:handle"))
    }

    @Test fun previouslyLiveConnectionMustReestablishAfterProcessRestart() {
        val engine = ConnectionEngine()
        val active = ConnectionSnapshot(
            id = "ble:active", transport = "BLE_GATT",
            state = ConnectionState.CONNECTED, startedAtMs = 1L, lastStateChangeAtMs = 2L,
            capabilities = setOf("read", "notify"),
            rememberedSubscriptions = setOf("service/characteristic")
        )
        engine.begin(active.id, active.transport)
        engine.connected(active.id)
        engine.attachHandle(active.id, Any())
        assertTrue(engine.isLive(active.id))
        engine.restore(active)
        assertEquals(ConnectionState.RESTORE_REQUIRED, engine.get(active.id)!!.state)
        assertFalse(engine.isLive(active.id))
        assertFalse(engine.hasHandle(active.id))
        assertEquals(setOf("read", "notify"), engine.get(active.id)!!.capabilities)
        assertEquals(emptySet<String>(), engine.get(active.id)!!.subscriptions)
        assertEquals(setOf("service/characteristic"), engine.get(active.id)!!.rememberedSubscriptions)
    }

    @Test fun processRestoreKeepsClosedHistoryClosedButNeverRestoresItsHandle() {
        val engine = ConnectionEngine()
        val closed = ConnectionSnapshot(
            id = "tcp:host:80", transport = "TCP_SOCKET",
            state = ConnectionState.CLOSED, startedAtMs = 1L, lastStateChangeAtMs = 2L,
            capabilities = setOf("tcp.stream.read")
        )
        engine.attachHandle(closed.id, Any())
        engine.restore(closed)
        assertEquals(ConnectionState.CLOSED, engine.get(closed.id)!!.state)
        assertFalse(engine.isLive(closed.id))
        assertFalse(engine.hasHandle(closed.id))
    }

    @Test fun usbSerialSessionRequiresDriverHandleAndTracksBidirectionalTraffic() {
        var now = 100L
        val engine = ConnectionEngine(now = { now })
        val id = "usb:1a86:7523:/dev/bus/usb/001/002"
        engine.begin(id, "USB_SERIAL", "Opening CH340")
        val driverHandle = Any()
        engine.attachHandle(id, driverHandle)
        engine.setCapabilities(id, setOf("serial.rx", "serial.tx", "serial.configure", "serial.dtr", "serial.rts"))
        engine.connected(id, "CH340 opened at 115200 baud")
        assertTrue(engine.isLive(id))
        now = 110L
        engine.outbound(id)
        now = 120L
        engine.inbound(id)
        val active = engine.get(id)!!
        assertEquals(110L, active.lastOutboundAtMs)
        assertEquals(120L, active.lastInboundAtMs)
        assertEquals(setOf("serial.rx", "serial.tx", "serial.configure", "serial.dtr", "serial.rts"), active.capabilities)
        engine.disconnected(id, "USB device physically removed")
        assertFalse(engine.isLive(id))
        assertFalse(engine.hasHandle(id))
        assertEquals(ConnectionState.DISCONNECTED, engine.get(id)!!.state)
    }

    @Test fun remoteKiwiWebSocketUsesTheSharedSessionLifecycle() {
        var now = 10L
        val engine = ConnectionEngine(now = { now })
        val id = "remote-kiwisdr:receiver-1"
        engine.begin(id, "REMOTE_KIWISDR_WEBSOCKET", "Opening public receiver")
        val socket = Any()
        engine.attachHandle(id, socket)
        engine.setCapabilities(id, setOf("remote.audio.receive", "remote.receiver.tune", "session.disconnect"))
        engine.connected(id, "WebSocket handshake and audio stream accepted")
        assertTrue(engine.isLive(id))
        assertSame(socket, engine.handle(id))
        now = 20L
        engine.outbound(id)
        now = 30L
        engine.inbound(id)
        assertEquals(20L, engine.get(id)!!.lastOutboundAtMs)
        assertEquals(30L, engine.get(id)!!.lastInboundAtMs)
        assertEquals(setOf("remote.audio.receive", "remote.receiver.tune", "session.disconnect"),
            engine.get(id)!!.capabilities)
        engine.disconnected(id, "Remote receiver closed the session")
        assertFalse(engine.isLive(id))
        assertFalse(engine.hasHandle(id))
        assertEquals(ConnectionState.DISCONNECTED, engine.get(id)!!.state)
    }

    @Test fun reconnectingSessionDropsNativeHandleUntilAnewSocketIsVerified() {
        val engine = ConnectionEngine()
        val id = "remote-kiwisdr:receiver-reconnect"
        engine.begin(id, "REMOTE_KIWISDR_WEBSOCKET", "Opening receiver")
        val firstSocket = Any()
        engine.attachHandle(id, firstSocket)
        engine.connected(id, "First WebSocket verified")
        assertTrue(engine.isLive(id))

        engine.reconnecting(id, "Remote socket dropped; retrying")
        engine.releaseHandle(id)
        val reconnecting = engine.get(id)!!
        assertEquals(ConnectionState.RECONNECTING, reconnecting.state)
        assertEquals(1, reconnecting.reconnectAttempts)
        assertFalse(engine.isLive(id))
        assertFalse(engine.hasHandle(id))

        engine.begin(id, "REMOTE_KIWISDR_WEBSOCKET", "Reconnect attempt")
        val replacementSocket = Any()
        engine.attachHandle(id, replacementSocket)
        engine.connected(id, "Replacement WebSocket verified")
        assertTrue(engine.isLive(id))
        assertSame(replacementSocket, engine.handle(id))
        assertEquals(1, engine.get(id)!!.reconnectAttempts)
    }

    @Test fun nativeSessionLifecycleIsPublishedIntoSharedWorldEvidence() {
        WorldEncounterRegistry.clear()
        try {
            val engine = ConnectionEngine()
            val id = "ble:world-evidence"
            engine.begin(id, "BLE_GATT", "Opening GATT")
            val handle = Any()
            engine.attachHandle(id, handle)
            engine.connected(id, "GATT connection callback confirmed")
            val encounter = WorldEncounterRegistry.get(id)
            assertNotNull(encounter)
            assertTrue(encounter!!.evidence.any {
                it.grade == WorldEvidenceGrade.CONNECTED &&
                    it.metadata["connection.native_handle"] == "true"
            })
            assertFalse(encounter.isIdentityConfirmed)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun remoteReferenceConnectionNeverCountsAsPhysicalDeviceEvidence() {
        WorldEncounterRegistry.clear()
        try {
            val engine = ConnectionEngine()
            val id = "remote-kiwisdr:reference-only"
            engine.begin(id, "REMOTE_KIWISDR_WEBSOCKET", "Opening public receiver")
            engine.attachHandle(id, Any())
            engine.connected(id, "WebSocket handshake accepted")
            val evidence = WorldEncounterRegistry.get(id)!!.evidence
            assertTrue(evidence.any { it.grade == WorldEvidenceGrade.REFERENCE })
            assertFalse(evidence.any { it.isPhysicalWorldEvidence })
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun restoredMetadataIsNeverReportedAsLive() {
        val engine = ConnectionEngine()
        val restored = engine.restoreRequired("usb:one", "USB_SERIAL", 5L, "process restarted")
        assertEquals(ConnectionState.RESTORE_REQUIRED, restored.state)
    }
}
