package com.ghosttap.core.vnic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VnicArgumentResolverTest {

    @Test
    fun extractsOnlyExplicitNetworkAndHardwareArguments() {
        val capability = VnicCapabilityInfo(
            id = "led.control",
            title = "Control LED sign",
            description = "Sends an explicit message and changes the GPIO state.",
            riskLevel = "CONTROL",
            verified = false,
            inputs = listOf("host", "port", "message", "pin", "state")
        )
        val result = VnicArgumentResolver.resolve(
            capability,
            VnicObservation(
                subject = "LED sign",
                text = "Turn LED GPIO4 on at 192.168.4.10 port 8080 and display \"HELLO WORLD\" on the sign"
            ),
            emptyList()
        )
        assertEquals("192.168.4.10", result.args["host"])
        assertEquals("8080", result.args["port"])
        assertEquals("HELLO WORLD", result.args["message"])
        assertEquals("GPIO4", result.args["pin"])
        assertEquals("on", result.args["state"])
        assertTrue(result.unresolvedInputs.isEmpty())
    }

    @Test
    fun usesResearchEvidenceForDiscoveredDeviceIdentifiers() {
        val capability = VnicCapabilityInfo(
            id = "ble.connect",
            title = "Connect to Bluetooth device",
            description = "Connects to a discovered GATT device.",
            riskLevel = "CONFIGURE",
            verified = false,
            inputs = listOf("targetId")
        )
        val result = VnicArgumentResolver.resolve(
            capability,
            VnicObservation("LED controller", "Connect to the LED controller"),
            listOf(
                VnicFinding(
                    query = "LED controller",
                    title = "Bluetooth device",
                    url = "",
                    snippet = "Advertised address AA:BB:CC:DD:EE:FF",
                    source = "fixture",
                    confidence = 0.8
                )
            )
        )
        assertEquals("AA:BB:CC:DD:EE:FF", result.args["targetId"])
        assertTrue(result.unresolvedInputs.isEmpty())
    }

    @Test
    fun extractsExplicitProtocolProbeFromNaturalLanguage() {
        val capability = VnicCapabilityInfo(
            id = "vesp32.send_uart",
            title = "Send UART to VirtualESP32 guest",
            description = "Sends an explicit protocol probe.",
            riskLevel = "WRITE",
            verified = false,
            inputs = listOf("text")
        )
        val result = VnicArgumentResolver.resolve(
            capability,
            VnicObservation(
                "VirtualESP32",
                "Connect to VirtualESP32 using its existing app bridge, not Bluetooth pairing. Check bridge availability, send a PING and verify the PONG response."
            ),
            emptyList()
        )
        assertEquals("PING", result.args["text"])
        assertTrue(result.unresolvedInputs.isEmpty())
    }

    @Test
    fun configureTextRequiresAnExplicitPayload() {
        val capability = VnicCapabilityInfo(
            id = "device.configure",
            title = "Configure device",
            description = "Applies a device configuration payload.",
            riskLevel = "CONFIGURE",
            verified = false,
            inputs = listOf("text")
        )
        val result = VnicArgumentResolver.resolve(
            capability,
            VnicObservation("device", "Configure the device to use its safe default settings."),
            emptyList()
        )
        assertTrue(result.args["text"].isNullOrBlank())
        assertEquals(listOf("text"), result.unresolvedInputs)
    }

    @Test
    fun configureTextAcceptsAnExplicitQuotedPayload() {
        val capability = VnicCapabilityInfo(
            id = "device.configure",
            title = "Configure device",
            description = "Applies a device configuration payload.",
            riskLevel = "CONFIGURE",
            verified = false,
            inputs = listOf("text")
        )
        val result = VnicArgumentResolver.resolve(
            capability,
            VnicObservation("device", "Configure the device with text \"mode=safe\"."),
            emptyList()
        )
        assertEquals("mode=safe", result.args["text"])
        assertTrue(result.unresolvedInputs.isEmpty())
    }

    @Test
    fun doesNotTreatExpectedReplyAsOutboundPayload() {
        val capability = VnicCapabilityInfo(
            id = "vesp32.send_uart",
            title = "Send UART to VirtualESP32 guest",
            description = "Sends an explicit protocol probe.",
            riskLevel = "WRITE",
            verified = false,
            inputs = listOf("text")
        )
        val result = VnicArgumentResolver.resolve(
            capability,
            VnicObservation("VirtualESP32", "Verify the PONG response."),
            emptyList()
        )
        assertTrue(result.args["text"].isNullOrBlank())
        assertEquals(listOf("text"), result.unresolvedInputs)
    }

    @Test
    fun doesNotInventOutboundPayloadFromControlInstruction() {
        val capability = VnicCapabilityInfo(
            id = "vesp32.send-message",
            title = "Send message to VirtualESP32",
            description = "Sends an explicit message to the practice board.",
            riskLevel = "WRITE",
            verified = false,
            inputs = listOf("text")
        )
        val result = VnicArgumentResolver.resolve(
            capability,
            VnicObservation("Practice board", "Turn the LED on"),
            emptyList()
        )
        assertTrue(result.args["text"].isNullOrBlank())
        assertEquals(listOf("text"), result.unresolvedInputs)
    }
    @Test
    fun extractsExplicitRadioFrequencyInRequestedUnits() {
        val capability = VnicCapabilityInfo(
            id = "intel.intercept.identify-signal",
            title = "Identify a radio signal",
            description = "Uses measured center frequency to rank signal hypotheses.",
            riskLevel = "READ",
            verified = false,
            inputs = listOf("frequency_hz", "frequency_khz", "frequency_mhz")
        )
        val result = VnicArgumentResolver.resolve(
            capability,
            VnicObservation("Unknown radio signal", "Identify the signal measured at 433.92 MHz"),
            emptyList()
        )
        assertEquals("433920000", result.args["frequency_hz"])
        assertEquals("433920", result.args["frequency_khz"])
        assertEquals("433.92", result.args["frequency_mhz"])
        assertTrue(result.unresolvedInputs.isEmpty())
    }

}
