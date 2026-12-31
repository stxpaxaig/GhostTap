package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class InterceptPlannerIntegrationTest {
    private fun register(id: String) {
        CapabilityRegistry.register(
            IntelCapability(
                id = id,
                title = id,
                detail = "Test capability",
                category = "INTERCEPT",
                readOnly = true,
                riskLevel = "READ",
                run = { OpResult(true, "ok") }
            )
        )
    }


    @Test fun rfDiscoveryIntentDoesNotFallThroughToBluetoothDiscovery() {
        val plan = Planner.planFor(
            IntelTarget(
                kind = "MANUAL",
                title = "Find strongest broadcasting frequency being emitted right now",
                text = "Trace the radio source and establish a communication"
            ),
            CapabilityRegistry
        )
        assertFalse(plan.any { it.capabilityId.startsWith("ble.") })
        assertFalse(plan.any { it.capabilityId == "scan.connect-strongest" })
    }

    @Test fun remoteReceiverIntentSelectsKiwiProviderAndParsesFrequency() {
        val id = "intel.intercept.find-remote-kiwisdr"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Find a KiwiSDR receiver for 7.2 MHz", text = "Search WebSDR"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("7200.0", step!!.args["frequency_khz"])
        assertTrue(step.auto)
    }

    @Test fun issTransmitterFrequencyIntentSelectsSatnogsReferenceLookup() {
        val id = "intel.intercept.lookup-satellite-transmitters"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "What frequencies does the ISS use?", text = "Show downlink and uplink information"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("25544", step!!.args["norad_id"])
        assertTrue(step.auto)
        assertFalse(plan.any { it.capabilityId == "intel.intercept.refresh-satellite-elements" })
    }

    @Test fun explicitNoradFrequencyIntentRoutesToSatnogsLookup() {
        val id = "intel.intercept.lookup-satellite-transmitters"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Show downlink frequencies for NORAD 28654", text = "Satellite transmitter catalog"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("28654", step!!.args["norad_id"])
        assertTrue(step.auto)
    }

    @Test fun satelliteFrequencyWithoutIdRequestsInputInsteadOfRefreshingTles() {
        val id = "intel.intercept.lookup-satellite-transmitters"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "What are the satellite transmitter frequencies?", text = "Show uplinks and downlinks"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertTrue(step!!.args.isEmpty())
        assertFalse(step.auto)
        assertFalse(plan.any { it.capabilityId == "intel.intercept.refresh-satellite-elements" })
    }

    @Test fun satelliteIntentSelectsRelevantCelestrakGroup() {
        val id = "intel.intercept.refresh-satellite-elements"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Find NOAA weather satellite orbital elements", text = "TLE"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("noaa", step!!.args["group"])
    }

    @Test fun spaceWeatherIntentSelectsNoaaProvider() {
        val id = "intel.intercept.space-weather-briefing"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Check current solar wind and geomagnetic conditions", text = "space weather"),
            CapabilityRegistry
        )
        assertTrue(plan.any { it.capabilityId == id && it.auto })
    }
    @Test fun nearbyAircraftIntentSelectsPublicAdsbProvider() {
        val id = "intel.intercept.find-public-aircraft"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Find aircraft around me within 40 nm", text = "Show nearby planes"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("40", step!!.args["radius_nm"])
        assertTrue(step.auto)
    }
    @Test fun issPassIntentSelectsEmbeddedSgp4Prediction() {
        val id = "intel.intercept.predict-satellite-passes"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "When is the next ISS pass over me?", text = "Predict visible pass"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("25544", step!!.args["norad_id"])
        assertEquals("stations", step.args["group"])
        assertFalse(plan.any { it.capabilityId == "intel.intercept.refresh-satellite-elements" })
        assertTrue(step.auto)
    }
    @Test fun droneRemoteIdIntentSelectsSharedObservationReview() {
        val id = "intel.intercept.remote-id-observations"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Find drones using Remote ID", text = "Show nearby UAV broadcasts"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("24", step!!.args["hours"])
        assertTrue(step.auto)
    }

    @Test fun measuredSignalFrequencyIntentSelectsLocalAndWikiIdentification() {
        val id = "intel.intercept.identify-signal"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Identify the signal at 433.92 MHz with OOK modulation and 12.5 kHz bandwidth", text = "What protocol could this be?"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("433920000", step!!.args["frequency_hz"])
        assertEquals("OOK", step.args["modulation"])
        assertEquals("12500", step.args["bandwidth_hz"])
        assertEquals("US", step.args["region"])
        assertTrue(step.auto)
    }


    @Test fun connectKiwiSdrIntentSelectsLiveRemoteSessionOperation() {
        val id = "intel.intercept.connect-remote-kiwisdr"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Connect to KiwiSDR remote:kiwisdr:rx.example:8073 at 7.2 MHz USB", text = "Listen to the remote receiver"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("7200.0", step!!.args["frequency_khz"])
        assertEquals("usb", step.args["mode"])
        assertEquals("remote:kiwisdr:rx.example:8073", step.args["receiver_id"])
        assertTrue(step.auto)
    }

    @Test fun disconnectKiwiSdrIntentSelectsSessionShutdown() {
        val id = "intel.intercept.disconnect-remote-kiwisdr"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Disconnect KiwiSDR", text = "Stop listening"),
            CapabilityRegistry
        )
        assertTrue(plan.any { it.capabilityId == id })
    }


    @Test fun crossDomainCorrelationIntentSelectsSharedWorldEvidenceEngine() {
        val id = "intel.intercept.correlate-world-evidence"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(
                kind = "MANUAL",
                title = "Cross-correlate observations from the last 5 minutes",
                text = "Run relationship analysis across the world evidence"
            ),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("300", step!!.args["window_seconds"])
        assertTrue(step.auto)
    }


    @Test fun tscmCaptureIntentSelectsAnonymousEnvironmentBaselineOperation() {
        val id = "intel.intercept.tscm.capture-environment-baseline"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Record a TSCM environment baseline named office", text = "Capture current environment"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("office", step!!.args["baseline_name"])
        assertTrue(step.auto)
    }

    @Test fun tscmComparisonIntentSelectsExistingVnicBaselineOperation() {
        val id = "intel.intercept.tscm.compare-environment-baseline"
        register(id)
        val plan = Planner.planFor(
            IntelTarget(kind = "MANUAL", title = "Compare current environment with baseline named office", text = "Check TSCM baseline health"),
            CapabilityRegistry
        )
        val step = plan.firstOrNull { it.capabilityId == id }
        assertNotNull(step)
        assertEquals("office", step!!.args["baseline_name"])
        assertTrue(step.auto)
    }


}
