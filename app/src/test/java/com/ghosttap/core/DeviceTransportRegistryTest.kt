package com.ghosttap.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DeviceTransportRegistryTest {
    private class FakeTransport : DeviceTransport {
        override val descriptor = TransportDescriptor(
            id = "test.usb", title = "Test USB", kind = DeviceTransportKind.USB_SERIAL,
            supportedDomains = setOf("io.usb_serial"),
            requiredHardware = setOf("USB-UART adapter"),
            evidence = CapabilityEvidenceLevel.TEST_FIXTURE_ONLY
        )
        override suspend fun probe() = TransportProbeResult(true, "fixture detected", evidence = CapabilityEvidenceLevel.TEST_FIXTURE_ONLY)
        override suspend fun connect(target: TransportTarget) =
            TransportConnectionResult(true, "fixture-session", target, "connected in test")
        override suspend fun disconnect(sessionId: String) = sessionId == "fixture-session"
    }

    @Test fun registryFindsTransportByDomain() {
        val transport = FakeTransport()
        val registry = DeviceTransportRegistry(listOf(transport))
        assertSame(transport, registry.supportingDomain("io.usb_serial").single())
        assertTrue(registry.supportingDomain("radio.subghz").isEmpty())
    }

    @Test fun transportConnectionRequiresSessionEvidence() = runBlocking {
        val transport = FakeTransport()
        val target = TransportTarget("board-1", "Test board")
        val result = transport.connect(target)
        assertTrue(result.connected)
        assertEquals("fixture-session", result.sessionId)
        assertTrue(transport.disconnect(result.sessionId!!))
    }

    @Test(expected = IllegalArgumentException::class)
    fun connectedResultCannotOmitSessionId() {
        TransportConnectionResult(true, null, TransportTarget("x", "X"), "not actually connected")
    }

    @Test fun sessionStateRequiresRealConnectionTransition() {
        val session = DeviceSessionStateMachine()
        session.transition(DeviceSessionState.DISCOVERED)
        session.transition(DeviceSessionState.CONNECTING)
        session.transition(DeviceSessionState.CONNECTED)
        session.transition(DeviceSessionState.DEGRADED)
        session.transition(DeviceSessionState.DISCONNECTING)
        session.transition(DeviceSessionState.DISCONNECTED)
        assertEquals(DeviceSessionState.DISCONNECTED, session.state)
    }

    @Test(expected = IllegalArgumentException::class)
    fun sessionCannotJumpFromDiscoveredToConnected() {
        val session = DeviceSessionStateMachine()
        session.transition(DeviceSessionState.DISCOVERED)
        session.transition(DeviceSessionState.CONNECTED)
    }
}
