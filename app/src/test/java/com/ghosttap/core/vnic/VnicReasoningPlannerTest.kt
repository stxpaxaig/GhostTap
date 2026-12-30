package com.ghosttap.core.vnic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VnicReasoningPlannerTest {

    @Test
    fun hyphenatedWifiFindsNetworkOperations() {
        val capabilities = listOf(
            VnicCapabilityInfo(
                id = "net.scan-wifi",
                title = "Find devices on Wi-Fi",
                description = "Discovers devices on the local wireless network.",
                riskLevel = "READ",
                verified = true,
                category = "NETWORK"
            )
        )
        val plan = LocalRuleReasoner().planFor(
            "Find devices on Wi-Fi",
            capabilities,
            emptyList(),
            emptyList()
        )
        assertEquals(listOf("net.scan-wifi"), plan)
    }

    @Test
    fun explicitControlGoalCanSelectControlCapability() {
        val capabilities = listOf(
            VnicCapabilityInfo(
                id = "net.read-status",
                title = "Read LED status",
                description = "Reads the current LED state.",
                riskLevel = "READ",
                verified = true,
                category = "NETWORK"
            ),
            VnicCapabilityInfo(
                id = "led.gpio4.control",
                title = "Turn LED GPIO4 on",
                description = "Changes the requested LED output state.",
                riskLevel = "CONTROL",
                verified = false,
                category = "ESP32",
                inputs = listOf("pin", "state")
            )
        )
        val plan = LocalRuleReasoner().planFor(
            "Turn LED GPIO4 on",
            capabilities,
            emptyList(),
            emptyList()
        )
        assertTrue(plan.contains("led.gpio4.control"))
    }

    @Test
    fun plannerReturnsEveryRelevantOperationWithoutATwelveItemCeiling() {
        val capabilities = (1..20).map { index ->
            VnicCapabilityInfo(
                id = "net.wifi.action$index",
                title = "Wireless network action $index",
                description = "Wi-Fi network discovery and inspection operation.",
                riskLevel = "READ",
                verified = true,
                category = "NETWORK"
            )
        }
        val plan = LocalRuleReasoner().planFor(
            "Investigate Wi-Fi network",
            capabilities,
            emptyList(),
            emptyList()
        )
        assertEquals(20, plan.size)
    }
    @Test
    fun investigationDoesNotSelectWriteOrControlOperations() {
        val capabilities = listOf(
            VnicCapabilityInfo(
                id = "led.read-status",
                title = "Read LED status",
                description = "Reads the current LED state.",
                riskLevel = "READ",
                verified = true,
                category = "ESP32"
            ),
            VnicCapabilityInfo(
                id = "led.gpio4.control",
                title = "Turn LED GPIO4 on",
                description = "Changes the requested LED output state.",
                riskLevel = "CONTROL",
                verified = false,
                category = "ESP32",
                inputs = listOf("pin", "state")
            )
        )
        val plan = LocalRuleReasoner().planFor(
            "Investigate the LED sign and identify its controls",
            capabilities,
            emptyList(),
            emptyList()
        )
        assertTrue(plan.contains("led.read-status"))
        assertFalse(plan.contains("led.gpio4.control"))
    }

    @Test
    fun coreRejectsRemoteWritePlanWhenObjectiveOnlyRequestsInvestigation() = kotlinx.coroutines.runBlocking {
        val reasoner = object : VnicReasoningProvider {
            override val name = "test reasoner"
            override fun hypotheses(observation: String, knownFacts: List<String>) = emptyList<String>()
            override fun planFor(goal: String, capabilityIds: List<String>) = listOf("led.gpio4.control")
        }
        val researcher = object : VnicResearchPort {
            override suspend fun research(query: String) =
                VnicResearchReport(query, emptyList(), emptyList(), 0, 0)
        }
        val core = VnicCore(
            memory = InMemoryVnicMemory(),
            researcher = researcher,
            reasoner = reasoner
        )
        val executed = mutableListOf<String>()
        val result = core.process(
            VnicObservation("LED sign", "Investigate the LED sign and identify its controls"),
            capabilities = listOf(
                VnicCapabilityInfo(
                    id = "led.gpio4.control",
                    title = "Turn LED GPIO4 on",
                    description = "Changes the LED output.",
                    riskLevel = "CONTROL",
                    verified = false,
                    category = "ESP32",
                    inputs = listOf("pin", "state")
                )
            ),
            executor = object : VnicExecutor {
                override suspend fun execute(capabilityId: String, args: Map<String, String>): VnicExecutionOutcome {
                    executed += capabilityId
                    return VnicExecutionOutcome(VnicExecutionState.VERIFIED, "test")
                }
            }
        )
        assertTrue(result.phases.any { it.contains("withheld because the objective did not explicitly request") })
        assertTrue(executed.isEmpty())
    }

    @Test
    fun naturalBluetoothCommandExpandsToDiscoveryConnectionAndGattInspection() {
        val capabilities = listOf(
            VnicCapabilityInfo("ble.scan", "Scan nearby Bluetooth devices", "Discovers nearby BLE peripherals and RSSI.", "READ", true, "BLUETOOTH"),
            VnicCapabilityInfo("ble.connect", "Connect to a Bluetooth device", "Opens and retains a live GATT connection.", "CONFIGURE", true, "BLUETOOTH"),
            VnicCapabilityInfo("ble.read-everything", "Read everything from this device", "Enumerates services and reads available characteristics.", "READ", true, "BLUETOOTH"),
            VnicCapabilityInfo("ble.listen-everything", "Listen to everything on this device", "Subscribes to available notifications.", "CONFIGURE", true, "BLUETOOTH"),
            VnicCapabilityInfo("ble.listen-everything", "Listen to all notifications", "Subscribes to available notification characteristics.", "CONFIGURE", true, "BLUETOOTH")
        )
        val plan = LocalRuleReasoner().planFor(
            "Find the nearest Bluetooth device and communicate with it, leave connection open with next options",
            capabilities, emptyList(), emptyList()
        )
        assertTrue(plan.contains("ble.scan"))
        assertTrue("communicate/open/leave connection must expose explicit connect capability", plan.contains("ble.connect"))
        assertTrue(plan.contains("ble.read-everything"))
        assertTrue(plan.contains("ble.listen-everything"))
    }

    @Test
    fun naturalNfcHexDumpCommandFindsDecodeAndCompatibleTagTransferCapabilities() {
        val capabilities = listOf(
            VnicCapabilityInfo("nfc.read-card", "Read this card", "Reads the card against the phone and selects the right deep read.", "READ", true, "NFC"),
            VnicCapabilityInfo("nfc.read-facts", "What kind of card is this?", "Identifies the chip, technology and capacity.", "READ", true, "NFC"),
            VnicCapabilityInfo("nfc.copy-to-second-card", "Copy this card onto that card", "Copies compatible tag data, then waits for a different second card.", "WRITE", true, "NFC")
        )
        val plan = LocalRuleReasoner().planFor(
            "Break down the hex and NFC protocol dump, then prepare compatible data for transfer to the next tag",
            capabilities, emptyList(), emptyList()
        )
        assertTrue(plan.contains("nfc.read-card"))
        assertTrue(plan.contains("nfc.read-facts"))
        assertTrue(plan.contains("nfc.copy-to-second-card"))
    }

    @Test
    fun naturalUsbCableAndFirmwareCommandFindsEnumerationAndInspection() {
        val capabilities = listOf(
            VnicCapabilityInfo("usb.enumerate", "Enumerate connected USB devices", "Reads USB descriptors and attached interfaces.", "READ", true, "USB"),
            VnicCapabilityInfo("usb.inspect-serial", "Inspect USB serial adapter", "Identifies serial chipset and UART endpoints.", "READ", true, "USB"),
            VnicCapabilityInfo("usb.firmware-compatibility", "Check firmware flashing compatibility", "Checks bootloader and firmware compatibility before programming.", "READ", true, "USB")
        )
        val plan = LocalRuleReasoner().planFor(
            "Read this cord and what it is connected to, and tell me whether it can be flashed",
            capabilities, emptyList(), emptyList()
        )
        assertTrue(plan.contains("usb.enumerate"))
        assertTrue(plan.contains("usb.inspect-serial"))
        assertTrue(plan.contains("usb.firmware-compatibility"))
    }

    @Test
    fun naturalRfIntentSelectsExistingSignalAnalysisWithoutMisroutingToBluetoothOrVirtualEsp32() {
        val capabilities = listOf(
            VnicCapabilityInfo("intel.intercept.analyze-signal-capture", "Analyze a captured signal", "Imports and analyzes a signal capture.", "READ", true, "RADIO"),
            VnicCapabilityInfo("intel.intercept.identify-signal", "Identify a radio signal", "Uses measured frequency and modulation evidence.", "READ", true, "RADIO"),
            VnicCapabilityInfo("intel.intercept.find-remote-kiwisdr", "Find remote KiwiSDR receivers", "Searches a public receiver directory.", "READ", true, "RADIO"),
            VnicCapabilityInfo("ble.start_scan", "Find Bluetooth devices", "Scans nearby Bluetooth devices.", "READ", true, "BLUETOOTH"),
            VnicCapabilityInfo("vesp32.check-installed", "Check VirtualESP32 installation", "Checks the virtual ESP32 runtime.", "READ", true, "ESP32")
        )
        val plan = LocalRuleReasoner().planFor(
            "Snag the strongest RF frequency being emitted right now and simulate it in the lab",
            capabilities, emptyList(), emptyList()
        )
        assertTrue(plan.contains("intel.intercept.identify-signal"))
        assertTrue(plan.contains("intel.intercept.analyze-signal-capture"))
        assertFalse("A local RF request must not silently become a remote receiver search.", plan.contains("intel.intercept.find-remote-kiwisdr"))
        assertFalse("An RF request must not be misrouted to Bluetooth scanning.", plan.contains("ble.start_scan"))
        assertFalse("An RF request must not be misrouted to the unrelated ESP32 simulator.", plan.contains("vesp32.check-installed"))
    }

    @Test
    fun emvPaymentCardAnalysisNeverRoutesToCredentialTransfer() {
        val capabilities = listOf(
            VnicCapabilityInfo("nfc.read-payment-card", "Read a payment card", "Reads EMV application and payment-card protocol data.", "READ", true, "NFC"),
            VnicCapabilityInfo("nfc.copy-to-second-card", "Copy this card onto that card", "Copies compatible NDEF data to a different tag.", "WRITE", true, "NFC")
        )
        val plan = LocalRuleReasoner().planFor(
            "Read the EMV payment card protocol and prepare the full dump for transfer to another card",
            capabilities, emptyList(), emptyList()
        )
        assertTrue(plan.contains("nfc.read-payment-card"))
        assertFalse("Payment-card protocol data must not be routed to a tag-write/clone operation.", plan.contains("nfc.copy-to-second-card"))
    }

    @Test
    fun remoteKiwiSdrOperationsRequireExplicitRemoteReceiverIntent() {
        val capability = VnicCapabilityInfo(
            "intel.intercept.find-remote-kiwisdr",
            "Find remote KiwiSDR receivers",
            "Queries the public receiver directory.",
            "READ",
            true,
            "RADIO"
        )
        val reasoner = LocalRuleReasoner()
        val localRfPlan = reasoner.planFor(
            "Snag the strongest RF frequency being emitted right now",
            listOf(capability), emptyList(), emptyList()
        )
        val remotePlan = reasoner.planFor(
            "Find remote KiwiSDR receivers near 433 MHz",
            listOf(capability), emptyList(), emptyList()
        )
        assertFalse(localRfPlan.contains(capability.id))
        assertTrue(remotePlan.contains(capability.id))
    }

}
