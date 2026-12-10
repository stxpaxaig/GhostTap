package com.ghosttap.core.ops

import com.ghosttap.core.OpResult
import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidenceIngestion
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.EvidenceProvenance
import com.ghosttap.core.intel.InterceptSigIdWikiProvider
import com.ghosttap.core.intel.InterceptEvidenceCorrelationEngine
import com.ghosttap.core.intel.InterceptTscmBaselineEngine
import com.ghosttap.core.intel.InterceptSignalGuessEngine
import com.ghosttap.core.SignalIntelligenceEngine
import com.ghosttap.core.intel.InterceptSpaceWeatherProvider
import com.ghosttap.core.intel.InterceptTleProvider
import com.ghosttap.core.intel.InterceptKiwiSdrProvider
import com.ghosttap.core.intel.KiwiSdrSessionManager
import com.ghosttap.core.intel.InterceptAdsbProvider
import com.ghosttap.core.intel.InterceptOrbitPredictionEngine
import com.ghosttap.core.intel.InterceptSatnogsProvider
import com.ghosttap.KiwiSdrPlaybackService

/** Connects iNTERCEPT-derived decoders and public data providers to Ghost Tap's canonical operations. */
fun registerInterceptSignalOperations() {
    OperationRegistry.register(
        Operation(
            id = "intel.intercept.analyze-signal-capture",
            title = "Analyze a captured signal",
            description = "Imports a Flipper IR or Sub-GHz capture, runs Ghost Tap's native protocol decoders and timing analysis, fingerprints the capture, and publishes the result into the shared world encounter used by VNIC and the capability planner.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Provide a Flipper .ir or RAW .sub capture file as text. Live adapter integrations can call SignalIntelligenceEngine directly."),
            inputs = listOf("capture_format", "capture_text", "target_id"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "SignalIntelligenceEngine.analyzeFlipperInfraredFile",
                "SignalIntelligenceEngine.analyzeFlipperSubGhzFile",
                "BuiltInSignalParsers.createRegistry",
                "BuiltInSubGhzParsers.createRegistry",
                "WorldEvidenceIngestion.publish"
            ),
            execute = { context ->
                val args = context.pendingArgs
                val format = args["capture_format"]?.trim()?.lowercase()
                    ?: return@Operation OpResult(false, "Specify capture_format as ir or subghz.")
                val text = args["capture_text"]
                    ?: return@Operation OpResult(false, "Provide the capture_text from your Flipper .ir or RAW .sub file.")
                if (text.isBlank()) return@Operation OpResult(false, "The capture file is empty.")
                val targetId = args["target_id"]?.trim()?.takeIf { it.isNotBlank() }
                    ?: "signal-import:${System.currentTimeMillis()}"
                val report = runCatching {
                    when (format) {
                        "ir", "infrared", "flipper-ir" ->
                            SignalIntelligenceEngine.analyzeFlipperInfraredFile(text, targetId)
                        "subghz", "sub-ghz", "flipper-sub" ->
                            SignalIntelligenceEngine.analyzeFlipperSubGhzFile(text, targetId)
                        else -> throw IllegalArgumentException("Unsupported capture_format '$format'. Use ir or subghz.")
                    }
                }.getOrElse { error ->
                    return@Operation OpResult(false, "Signal analysis failed: ${error.message ?: "invalid capture"}")
                }
                OpResult(
                    true,
                    report.summary(),
                    "encounter=${report.targetId}; evidence=${report.encounter.evidence.lastOrNull()?.grade}; protocol=${report.protocolId ?: "unknown"}; fingerprint=${report.fingerprint}"
                )
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.space-weather-briefing",
            title = "Get a space-weather briefing",
            description = "Fetches public NOAA SWPC Kp, geomagnetic scales, solar-wind and alert data, then publishes timestamped provider evidence into Ghost Tap's shared world encounter.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Internet access for NOAA's public HTTPS data feeds."),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "InterceptSpaceWeatherProvider.fetchAndPublish",
                "InterceptSpaceWeatherProvider.recordSnapshot",
                "WorldEvidenceIngestion.publish"
            ),
            execute = { context ->
                val appContext = context.appContext
                    ?: return@Operation OpResult(false, "The app context is not ready; NOAA data cannot be requested.")
                val snapshot = runCatching {
                    InterceptSpaceWeatherProvider.fetchAndPublish(appContext)
                }.getOrElse { error ->
                    return@Operation OpResult(false, "NOAA space-weather request failed: ${error.message ?: "unknown error"}")
                } ?: return@Operation OpResult(
                    false,
                    "NOAA SWPC feeds are unavailable and no cached result exists. No space-weather observation was recorded."
                )
                OpResult(
                    true,
                    snapshot.summary(),
                    "provider=NOAA SWPC; evidence=REFERENCE; retrieved_at=${snapshot.retrievedAtMs}; stale=${snapshot.stale}"
                )
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.find-remote-kiwisdr",
            title = "Find remote KiwiSDR receivers",
            description = "Queries the public KiwiSDR receiver directory over HTTPS, filters active receivers, and publishes receiver metadata as remote REFERENCE evidence. This uses remote receiver infrastructure; it does not claim that Ghost Tap's phone has an SDR.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Internet access. Optional frequency_khz and latitude/longitude filters narrow the public receiver directory."),
            inputs = listOf("frequency_khz", "latitude", "longitude"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "InterceptKiwiSdrProvider.fetchAndPublish",
                "InterceptKiwiSdrProvider.parseDirectory",
                "WorldEvidenceIngestion.publish"
            ),
            execute = { context ->
                val args = context.pendingArgs
                val frequency = args["frequency_khz"]?.toDoubleOrNull()
                if (args["frequency_khz"] != null && (frequency == null || frequency < 0.0 || frequency > 30_000.0)) {
                    return@Operation OpResult(false, "frequency_khz must be between 0 and 30000.")
                }
                val latitude = args["latitude"]?.toDoubleOrNull()
                val longitude = args["longitude"]?.toDoubleOrNull()
                if ((args["latitude"] != null && latitude == null) ||
                    (args["longitude"] != null && longitude == null) ||
                    ((latitude == null) != (longitude == null)) ||
                    (latitude != null && latitude !in -90.0..90.0) ||
                    (longitude != null && longitude !in -180.0..180.0)
                ) {
                    return@Operation OpResult(false, "Provide both valid latitude and longitude values, or omit both.")
                }
                val report = runCatching {
                    InterceptKiwiSdrProvider.fetchAndPublish(
                        frequencyKhz = frequency,
                        latitude = latitude,
                        longitude = longitude
                    )
                }.getOrElse { error ->
                    return@Operation OpResult(false, "KiwiSDR directory request failed: " + (error.message ?: "unknown error"))
                }
                OpResult(
                    true,
                    report.summary(),
                    "provider=public KiwiSDR directory; evidence=REFERENCE; retrieved_at=${report.retrievedAtMs}; receivers=${report.receivers.size}"
                )
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.find-public-aircraft",
            title = "Find public ADS-B aircraft",
            description = "Queries the public adsb.lol community feed around a supplied GPS point and publishes aircraft positions as remote REFERENCE evidence with ODbL attribution. This is not phone-local radio reception.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Internet access and a valid GPS latitude/longitude. Radius is limited to 1–250 nautical miles."),
            inputs = listOf("latitude", "longitude", "radius_nm"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "InterceptAdsbProvider.fetchAndPublish",
                "InterceptAdsbProvider.parseResponse",
                "WorldEvidenceIngestion.publish"
            ),
            execute = { context ->
                val args = context.pendingArgs
                val radius = args["radius_nm"]?.toIntOrNull() ?: 25
                if (radius !in 1..250) return@Operation OpResult(false, "radius_nm must be between 1 and 250.")
                var latitude = args["latitude"]?.toDoubleOrNull()
                var longitude = args["longitude"]?.toDoubleOrNull()
                if (latitude == null && longitude == null) {
                    val appContext = context.appContext
                        ?: return@Operation OpResult(false, "App context unavailable; provide latitude and longitude.")
                    val location = runCatching {
                        val manager = appContext.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager
                        manager.getProviders(true).mapNotNull { provider -> manager.getLastKnownLocation(provider) }.maxByOrNull { it.time }
                    }.getOrNull()
                    latitude = location?.latitude
                    longitude = location?.longitude
                }
                val resolvedLatitude = latitude ?: return@Operation OpResult(false, "No usable phone location is available. Grant location permission or provide latitude and longitude.")
                val resolvedLongitude = longitude ?: return@Operation OpResult(false, "No usable phone location is available. Grant location permission or provide latitude and longitude.")
                if (!resolvedLatitude.isFinite() || resolvedLatitude !in -90.0..90.0 ||
                    !resolvedLongitude.isFinite() || resolvedLongitude !in -180.0..180.0
                ) return@Operation OpResult(false, "The observer coordinates are outside valid latitude/longitude bounds.")
                val report = runCatching { InterceptAdsbProvider.fetchAndPublish(resolvedLatitude, resolvedLongitude, radius) }.getOrElse { error ->
                    return@Operation OpResult(false, "Public ADS-B lookup failed: " + (error.message ?: "unknown error"))
                }
                OpResult(
                    true,
                    report.summary(),
                    "provider=adsb.lol; license=ODbL-1.0; evidence=REFERENCE; retrieved_at=${report.retrievedAtMs}; aircraft=${report.aircraft.size}; total=${report.totalReported}"
                )
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.predict-satellite-passes",
            title = "Predict satellite passes",
            description = "Fetches a public CelesTrak TLE, propagates it with Vallado SGP4/SDP4, computes observer look angles and AOS/TCA/LOS windows, and publishes model-derived REFERENCE evidence into the shared world encounter.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Internet access, a NORAD catalog ID, and either a phone location fix or supplied observer coordinates."),
            inputs = listOf("norad_id", "group", "latitude", "longitude", "altitude_m", "hours", "minimum_elevation_degrees"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "InterceptTleProvider.fetchAndPublish",
                "InterceptOrbitPredictionEngine.predictPasses",
                "InterceptOrbitPredictionEngine.publishReport",
                "WorldEvidenceIngestion.publish"
            ),
            execute = { context ->
                val args = context.pendingArgs
                val noradId = args["norad_id"]?.toIntOrNull()
                    ?: return@Operation OpResult(false, "Provide a NORAD catalog ID (for the ISS, use 25544).")
                if (noradId !in 1..999_999) return@Operation OpResult(false, "NORAD ID is out of range.")
                val group = args["group"]?.trim()?.takeIf { it.isNotBlank() } ?: "stations"
                val hours = args["hours"]?.toIntOrNull() ?: 24
                val minimumElevation = args["minimum_elevation_degrees"]?.toDoubleOrNull() ?: 10.0
                val altitude = args["altitude_m"]?.toDoubleOrNull() ?: 0.0
                if (hours !in 1..72 || !minimumElevation.isFinite() || minimumElevation !in 0.0..90.0 ||
                    !altitude.isFinite() || altitude !in -500.0..20_000.0
                ) {
                    return@Operation OpResult(false, "Use hours 1–72, minimum elevation 0–90 degrees, and altitude -500–20000 metres.")
                }
                var latitude = args["latitude"]?.toDoubleOrNull()
                var longitude = args["longitude"]?.toDoubleOrNull()
                if (latitude == null && longitude == null) {
                    val appContext = context.appContext
                        ?: return@Operation OpResult(false, "App context unavailable; provide observer coordinates.")
                    val location = runCatching {
                        val manager = appContext.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager
                        manager.getProviders(true).mapNotNull { provider -> manager.getLastKnownLocation(provider) }.maxByOrNull { it.time }
                    }.getOrNull()
                    latitude = location?.latitude
                    longitude = location?.longitude
                }
                val observerLatitude = latitude ?: return@Operation OpResult(false, "No usable location fix. Grant location permission or provide latitude and longitude.")
                val observerLongitude = longitude ?: return@Operation OpResult(false, "No usable location fix. Grant location permission or provide latitude and longitude.")
                if (!observerLatitude.isFinite() || observerLatitude !in -90.0..90.0 ||
                    !observerLongitude.isFinite() || observerLongitude !in -180.0..180.0
                ) return@Operation OpResult(false, "Observer coordinates are outside valid latitude/longitude bounds.")
                val tleReport = runCatching { InterceptTleProvider.fetchAndPublish(group) }.getOrElse { error ->
                    return@Operation OpResult(false, "CelesTrak TLE refresh failed: " + (error.message ?: "unknown error"))
                }
                val satellite = tleReport.records.firstOrNull { it.noradId == noradId }
                    ?: return@Operation OpResult(false, "NORAD $noradId was not present in the CelesTrak '$group' group. Choose the correct group or satellite ID.")
                val passReport = runCatching {
                    InterceptOrbitPredictionEngine.predictPasses(
                        satellite = satellite,
                        observerLatitude = observerLatitude,
                        observerLongitude = observerLongitude,
                        observerAltitudeMeters = altitude,
                        horizonHours = hours,
                        minimumElevationDegrees = minimumElevation
                    )
                }.getOrElse { error ->
                    return@Operation OpResult(false, "SGP4 prediction failed: " + (error.message ?: "unknown error"))
                }
                val sourceUrl = "${InterceptTleProvider.BASE_URL}?GROUP=$group&FORMAT=tle"
                InterceptOrbitPredictionEngine.publishReport(passReport, sourceUrl)
                OpResult(
                    true,
                    passReport.summary(),
                    "provider=CelesTrak+SGP4; NORAD=$noradId; passes=${passReport.passes.size}; evidence=REFERENCE; prediction_only=true"
                )
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.lookup-satellite-transmitters",
            title = "Look up satellite transmitter frequencies",
            description = "Queries the public SatNOGS DB transmitter catalogue for a NORAD ID, converts frequency ranges to MHz, and publishes CC BY-SA 4.0 REFERENCE data into the same satellite encounter as CelesTrak TLEs. Catalogue entries are not live RF observations and never trigger transmissions.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Internet access and a valid NORAD catalog ID."),
            inputs = listOf("norad_id"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "InterceptSatnogsProvider.fetchAndPublish",
                "InterceptSatnogsProvider.parseTransmitterList",
                "InterceptSatnogsProvider.recordReport",
                "WorldEvidenceIngestion.publish"
            ),
            execute = { context ->
                val noradId = context.pendingArgs["norad_id"]?.toIntOrNull()
                    ?: return@Operation OpResult(false, "Provide a NORAD catalog ID, for example 25544 for the ISS.")
                if (noradId !in 1..999_999) return@Operation OpResult(false, "NORAD ID must be between 1 and 999999.")
                val report = runCatching {
                    InterceptSatnogsProvider.fetchAndPublish(noradId)
                }.getOrElse { error ->
                    return@Operation OpResult(false, "SatNOGS transmitter lookup failed: " + (error.message ?: "unknown error"))
                }
                OpResult(
                    true,
                    report.summary(),
                    "provider=SatNOGS DB; NORAD=$noradId; transmitters=${report.transmitters.size}; active=${report.transmitters.count { it.isActive }}; evidence=REFERENCE; license=CC-BY-SA-4.0; stale=${report.stale}"
                )
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.remote-id-observations",
            title = "Review Remote ID drone observations",
            description = "Reads recent ASTM F3411 Remote ID broadcasts already received by the phone's native BLE scanner from the shared world encounter model. This operation does not activate a scanner or control a drone.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Run the existing Ghost Tap Bluetooth LE scan. BLE Remote ID broadcasts are decoded automatically when present."),
            inputs = listOf("hours"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "InterceptRemoteIdParser.parseServiceData",
                "InterceptRemoteIdIngestion.publishLocation",
                "WorldEncounterRegistry.all"
            ),
            execute = { context ->
                val hours = context.pendingArgs["hours"]?.toIntOrNull() ?: 24
                if (hours !in 1..168) return@Operation OpResult(false, "hours must be between 1 and 168.")
                val cutoff = System.currentTimeMillis() - hours * 3_600_000L
                val encounters = WorldEncounterRegistry.all()
                    .filter { it.domain == WorldDomain.VEHICLE }
                    .mapNotNull { encounter ->
                        val evidence = encounter.evidence
                            .filter { it.sourceId == "android.ble.remote-id" && it.observedAt >= cutoff }
                            .maxByOrNull { it.observedAt }
                        evidence?.let { encounter to it }
                    }
                    .sortedByDescending { it.second.observedAt }
                if (encounters.isEmpty()) {
                    return@Operation OpResult(false, "No Remote ID broadcasts have been observed in the last $hours hour(s). Start the Bluetooth LE scan and move within reception range.")
                }
                val summary = buildString {
                    append("Recent ASTM F3411 Remote ID observations: ").append(encounters.size).append(".")
                    encounters.take(20).forEach { (encounter, evidence) ->
                        append("\\n- ").append(evidence.metadata["uas_id"]?.ifBlank { null } ?: "Unidentified UAS")
                        append(": ").append(evidence.metadata["latitude"]).append(", ").append(evidence.metadata["longitude"])
                        append("; altitude ").append(evidence.metadata["altitude_m"]).append(" m")
                        append("; speed ").append(evidence.metadata["speed_mps"]).append(" m/s")
                        append("; heading ").append(evidence.metadata["heading_degrees"]).append("°")
                        append("; RSSI ").append(evidence.metadata["rssi_dbm"]).append(" dBm")
                        append("; encounter ").append(encounter.id.take(8))
                    }
                    append("\\nThese are received BLE broadcasts. Identity/operator claims remain unverified.")
                }
                OpResult(true, summary, "source=android.ble.remote-id; evidence=OBSERVED; window_hours=$hours; count=${encounters.size}")
            }
        )
    )


    OperationRegistry.register(
        Operation(
            id = "intel.intercept.identify-signal",
            title = "Identify a radio signal",
            description = "Combines iNTERCEPT frequency/modulation heuristics with a bounded SigID Wiki public-reference lookup. Heuristic output is HYPOTHESIS evidence; external pages remain REFERENCE evidence. No signal is decoded by this operation.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Provide a measured center frequency. Modulation and bandwidth improve ranking but are optional."),
            inputs = listOf("frequency_hz", "frequency_mhz", "modulation", "bandwidth_hz", "duration_ms", "repetition_count", "region"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "InterceptSignalGuessEngine.guess",
                "InterceptSigIdWikiProvider.lookup",
                "InterceptSigIdWikiProvider.publishReport",
                "WorldEvidenceIngestion.publish"
            ),
            execute = { context ->
                val args = context.pendingArgs
                val frequencyHz = args["frequency_hz"]?.toLongOrNull() ?: args["frequency_mhz"]?.toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it in 0.000001..100_000.0 }?.let { (it * 1_000_000.0).toLong() }
                    ?: return@Operation OpResult(false, "Provide frequency_hz or frequency_mhz between 1 kHz and 100 GHz.")
                val modulation = args["modulation"]?.trim()?.takeIf { it.isNotBlank() }
                val bandwidth = args["bandwidth_hz"]?.toLongOrNull()
                val duration = args["duration_ms"]?.toLongOrNull()
                val repetitions = args["repetition_count"]?.toIntOrNull()
                val region = args["region"]?.takeIf { it.isNotBlank() } ?: "US"
                val guess = runCatching {
                    InterceptSignalGuessEngine.guess(frequencyHz, modulation, bandwidth, duration, repetitions, region)
                }.getOrElse { error ->
                    return@Operation OpResult(false, "Signal heuristic rejected the measurement: " + (error.message ?: "invalid input"))
                }
                val now = System.currentTimeMillis()
                val modKey = modulation?.uppercase()?.replace(Regex("[^A-Z0-9_-]"), "") ?: "unknown"
                val evidence = WorldEvidence(
                    channel = WorldChannel.USER_SUPPLIED,
                    grade = WorldEvidenceGrade.HYPOTHESIS,
                    sourceId = "intercept.signal-guess",
                    summary = guess.explanation,
                    fingerprint = "signal-guess:$frequencyHz:$modKey",
                    observedAt = now,
                    confidence = guess.confidenceValue,
                    metadata = mapOf(
                        "frequency_hz" to frequencyHz.toString(),
                        "frequency_mhz" to (frequencyHz / 1_000_000.0).toString(),
                        "modulation" to modulation.orEmpty(),
                        "bandwidth_hz" to (bandwidth?.toString() ?: ""),
                        "duration_ms" to (duration?.toString() ?: ""),
                        "repetition_count" to (repetitions?.toString() ?: ""),
                        "region" to guess.region,
                        "primary_label" to guess.primaryLabel,
                        "confidence" to guess.confidence.name,
                        "tags" to guess.tags.joinToString(","),
                        "alternatives" to guess.alternatives.joinToString(";") { it.label + ":" + it.confidence.name }
                    )
                )
                WorldEvidenceIngestion.publish(
                    targetId = "signal:frequency:$frequencyHz:$modKey",
                    domain = WorldDomain.RADIO,
                    evidence = evidence,
                    provenance = EvidenceProvenance(
                        sourceFamily = "intercept.signal-guess",
                        acquisition = "frequency-modulation-heuristic",
                        sourceRevision = InterceptSignalGuessEngine.SOURCE_REVISION,
                        sourceObservedAtMs = now,
                        retrievedAtMs = now
                    ),
                    candidateLabel = guess.primaryLabel.takeIf { it != "Unknown Signal" },
                    candidateConfidence = guess.confidenceValue,
                    candidateRationale = guess.explanation
                )
                val wikiReport = runCatching {
                    InterceptSigIdWikiProvider.lookup(frequencyHz / 1_000_000.0, modulation, 5)
                }.getOrNull()
                val references = wikiReport?.let {
                    InterceptSigIdWikiProvider.publishReport(it, frequencyHz / 1_000_000.0, modulation)
                }.orEmpty()
                val message = buildString {
                    append(guess.explanation)
                    guess.alternatives.forEach {
                        append('\n').append("Alternative: ").append(it.label).append(" (").append(it.confidence).append(").")
                    }
                    if (wikiReport != null && wikiReport.matches.isNotEmpty()) {
                        append('\n').append(wikiReport.summary())
                    } else {
                        append("\nSigID Wiki returned no matching reference pages or was unavailable; local heuristic results are still available.")
                    }
                }
                OpResult(
                    true, message,
                    "frequency_hz=$frequencyHz; heuristic=HYPOTHESIS; wiki_references=" + references.size + "; external_data=REFERENCE"
                )
            }
        )
    )


    OperationRegistry.register(
        Operation(
            id = "intel.intercept.connect-remote-kiwisdr",
            title = "Connect to a public KiwiSDR",
            description = "Opens a live WebSocket session to a selected public KiwiSDR receiver and plays its PCM audio through Android AudioTrack. The radio is remote; this is not phone-local RF reception.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Find public KiwiSDR receivers first, or provide a receiver_id. Choose a frequency inside the receiver's advertised range."),
            inputs = listOf("receiver_id", "frequency_khz", "mode", "latitude", "longitude"),
            riskLevel = "CONTROL",
            verified = false,
            sourceMethods = listOf("InterceptKiwiSdrProvider.fetchAndPublish", "KiwiSdrProtocol.initialCommands", "KiwiSdrSessionManager.connect", "WorldEvidenceIngestion.publish"),
            execute = { context ->
                val args = context.pendingArgs
                val frequency = args["frequency_khz"]?.toDoubleOrNull()
                    ?: return@Operation OpResult(false, "Provide frequency_khz, for example 7200 for 7.2 MHz.")
                val receiverId = args["receiver_id"]?.trim()?.takeIf { it.isNotBlank() }
                val latitude = args["latitude"]?.toDoubleOrNull()
                val longitude = args["longitude"]?.toDoubleOrNull()
                val directory = runCatching {
                    InterceptKiwiSdrProvider.fetchAndPublish(frequency, latitude, longitude)
                }.getOrElse { error ->
                    return@Operation OpResult(false, "Could not refresh KiwiSDR directory: " + (error.message ?: "network error"))
                }
                val receiver = if (receiverId != null) {
                    directory.receivers.firstOrNull { it.id == receiverId }
                } else {
                    directory.receivers.firstOrNull { it.available }
                } ?: return@Operation OpResult(false, if (receiverId != null)
                    "That receiver_id is not in the current directory results. Run Find KiwiSDR receivers again."
                else "No available public KiwiSDR receiver currently advertises that frequency.")
                if (!receiver.available) return@Operation OpResult(false, "That receiver was listed as full at the last directory refresh.")
                val mode = args["mode"]?.trim()?.takeIf { it.isNotBlank() } ?: "am"
                val appContext = context.appContext
                    ?: return@Operation OpResult(false, "The Android application context is unavailable; cannot start persistent remote audio playback.")
                runCatching { KiwiSdrPlaybackService.start(appContext) }.getOrElse { error ->
                    return@Operation OpResult(false, "Could not start the KiwiSDR foreground playback service: " + (error.message ?: "service start failed"))
                }
                val connected = runCatching {
                    KiwiSdrSessionManager.connect(appContext, receiver, frequency, mode)
                }.getOrElse { error ->
                    KiwiSdrPlaybackService.stop(appContext)
                    return@Operation OpResult(false, "KiwiSDR connection failed: " + (error.message ?: "connection error"))
                }
                val state = KiwiSdrSessionManager.status.value
                if (!connected || state.state != "CONNECTED") {
                    KiwiSdrPlaybackService.stop(appContext)
                    return@Operation OpResult(false, state.error ?: "KiwiSDR connection did not complete.")
                }
                val now = System.currentTimeMillis()
                WorldEvidenceIngestion.publish(
                    targetId = receiver.id,
                    domain = WorldDomain.RADIO,
                    evidence = WorldEvidence(
                        channel = WorldChannel.HTTP_API,
                        grade = WorldEvidenceGrade.CONNECTED,
                        sourceId = "intercept.kiwisdr.session",
                        summary = "Ghost Tap opened a live remote KiwiSDR WebSocket session to " + receiver.name + ", tuned to " + frequency + " kHz in " + mode.uppercase() + " mode.",
                        fingerprint = "kiwisdr-session:" + receiver.id + ":" + frequency + ":" + mode.lowercase() + ":" + now,
                        observedAt = now,
                        confidence = 0.95,
                        metadata = mapOf(
                            "receiver_id" to receiver.id,
                            "receiver_name" to receiver.name,
                            "endpoint" to receiver.endpoint,
                            "frequency_khz" to frequency.toString(),
                            "mode" to mode.lowercase(),
                            "audio_rate_hz" to "44100",
                            "audio_codec" to "PCM_S16LE_MONO",
                            "transport" to "remote-websocket"
                        )
                    ),
                    provenance = EvidenceProvenance(
                        sourceFamily = "intercept.remote-kiwisdr-session",
                        acquisition = "remote-websocket-session",
                        retrievedAtMs = now
                    ),
                    candidateLabel = receiver.name,
                    candidateConfidence = 0.95,
                    candidateRationale = "Ghost Tap completed a live WebSocket session to this public remote receiver. This proves remote session connectivity, not phone-local RF reception."
                )
                val audioStatus = if (state.framesReceived > 0L) {
                    "Received " + state.framesReceived + " remote SND audio frame(s) for Android playback."
                } else {
                    "WebSocket session is open; waiting for the first remote SND audio frame."
                }
                OpResult(true, "Connected to " + receiver.name + " at " + frequency + " kHz (" + mode.uppercase() + "). " + audioStatus,
                    "receiver_id=" + receiver.id + "; state=" + state.state + "; audio_rate_hz=44100; frames=" + state.framesReceived)
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.tune-remote-kiwisdr",
            title = "Tune the active KiwiSDR",
            description = "Changes frequency and demodulation mode on the currently connected remote KiwiSDR session.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("An active public KiwiSDR WebSocket session."),
            inputs = listOf("frequency_khz", "mode"),
            riskLevel = "CONTROL",
            verified = false,
            sourceMethods = listOf("KiwiSdrProtocol.tuneCommand", "KiwiSdrSessionManager.tune"),
            execute = { context ->
                val frequency = context.pendingArgs["frequency_khz"]?.toDoubleOrNull()
                    ?: return@Operation OpResult(false, "Provide frequency_khz.")
                val mode = context.pendingArgs["mode"]?.trim()?.takeIf { it.isNotBlank() } ?: "am"
                val tuned = KiwiSdrSessionManager.tune(frequency, mode)
                val state = KiwiSdrSessionManager.status.value
                OpResult(tuned, if (tuned) "Remote KiwiSDR tuned to " + frequency + " kHz (" + mode.uppercase() + ")."
                    else state.error ?: "No active KiwiSDR session, or the requested frequency/mode is outside the receiver's range.")
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.disconnect-remote-kiwisdr",
            title = "Disconnect the active KiwiSDR",
            description = "Closes the remote KiwiSDR WebSocket and releases Android audio playback resources.",
            area = OperationArea.INVESTIGATIONS,
            riskLevel = "CONTROL",
            verified = false,
            sourceMethods = listOf("KiwiSdrSessionManager.disconnect"),
            execute = { context ->
                KiwiSdrSessionManager.disconnect()
                context.appContext?.let { KiwiSdrPlaybackService.stop(it) }
                OpResult(true, "Remote KiwiSDR session disconnected, foreground playback service stopped, and audio resources released.")
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.remote-kiwisdr-status",
            title = "Check remote KiwiSDR session",
            description = "Reports the current remote receiver connection, tuning and audio-frame status.",
            area = OperationArea.INVESTIGATIONS,
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf("KiwiSdrSessionManager.status"),
            execute = { _ ->
                val state = KiwiSdrSessionManager.status.value
                OpResult(
                    state.state == "CONNECTED",
                    "KiwiSDR " + state.state + ": " + (state.receiverName ?: "no receiver") +
                        "; frequency=" + (state.frequencyKhz ?: "—") + " kHz; mode=" + (state.mode ?: "—") +
                        "; S-meter=" + (state.smeterDbm ?: "—") + " dBm; frames=" + state.framesReceived +
                        "; audio_bytes=" + state.audioBytesReceived +
                        (state.error?.let { "; error=" + it } ?: "")
                )
            }
        )
    )


    OperationRegistry.register(
        Operation(
            id = "intel.intercept.correlate-world-evidence",
            title = "Correlate current world evidence",
            description = "Compares recent observations across the shared world model using conservative iNTERCEPT-derived correlation rules. Results are relationship leads only; encounters are not merged and device identity is never inferred from a shared frequency, protocol label or fingerprint alone.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Recent observations from one or more registered discovery or intelligence providers."),
            inputs = listOf("window_seconds"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "WorldEncounterRegistry.all",
                "InterceptEvidenceCorrelationEngine.correlate",
                "WorldEncounter evidence provenance"
            ),
            execute = { context ->
                val seconds = context.pendingArgs["window_seconds"]?.toLongOrNull() ?: 120L
                if (seconds !in 1L..3600L) {
                    return@Operation OpResult(false, "window_seconds must be between 1 and 3600.")
                }
                val encounters = WorldEncounterRegistry.all()
                val links = InterceptEvidenceCorrelationEngine.correlate(
                    encounters = encounters,
                    windowMs = seconds * 1000L
                )
                if (links.isEmpty()) {
                    return@Operation OpResult(
                        true,
                        "No cross-encounter evidence relationships met the current correlation rules in the last $seconds second(s). This is not proof that no relationship exists.",
                        "encounters=${encounters.size}; links=0; window_seconds=$seconds"
                    )
                }
                val summary = buildString {
                    append("Conservative cross-domain correlation found ").append(links.size)
                        .append(" relationship lead(s) across ").append(encounters.size).append(" encounter(s).")
                    links.take(20).forEach { link ->
                        append("\\n- ").append(link.leftEncounterId.take(80)).append(" ↔ ").append(link.rightEncounterId.take(80))
                        append(": ").append(link.kind).append(" (confidence ")
                            .append("%.2f".format(link.confidence)).append(")")
                        append("; evidence=").append(link.supportingEvidenceIds.joinToString(",").take(120))
                        append(". ").append(link.explanation)
                    }
                    append("\\nThese are contextual relationships only. No device identity was confirmed and no encounters were merged.")
                }
                OpResult(
                    true,
                    summary,
                    "encounters=${encounters.size}; links=${links.size}; window_seconds=$seconds; source_revision=${InterceptEvidenceCorrelationEngine.SOURCE_REVISION}"
                )
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.tscm.capture-environment-baseline",
            title = "Record an environmental baseline",
            description = "Stores an anonymous aggregate of fresh physical observations in the existing VNIC episodic memory. Device addresses, per-device identifiers and location trails are deliberately excluded.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Run the supported local discovery providers in the environment first. Reference and simulator evidence cannot form a physical baseline."),
            inputs = listOf("baseline_name"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf("InterceptTscmBaselineEngine.capture", "WorldEncounterRegistry.all", "WorldEncounterRegistry.rememberMemoryRecord", "VnicMemoryStore.remember"),
            execute = { context ->
                val name = context.pendingArgs["baseline_name"]?.trim()?.takeIf { it.isNotBlank() } ?: "default"
                val snapshot = runCatching {
                    InterceptTscmBaselineEngine.capture(name, WorldEncounterRegistry.all())
                }.getOrElse { error ->
                    return@Operation OpResult(false, "Baseline capture failed: ${error.message ?: "unknown error"}")
                }
                OpResult(
                    true,
                    snapshot.summary(),
                    "baseline=${snapshot.name}; evidence=${snapshot.evidenceCount}; signatures=${snapshot.signatures.size}; store=existing-vnic-episodic-memory; source_revision=${InterceptTscmBaselineEngine.SOURCE_REVISION}"
                )
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.tscm.compare-environment-baseline",
            title = "Compare environment with baseline",
            description = "Compares fresh physical observations with an anonymous baseline stored in the existing VNIC memory. Missing signatures are reported only for channels observed in the current comparison.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("A previously saved baseline and fresh local discovery observations from at least one matching channel."),
            inputs = listOf("baseline_name"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf("InterceptTscmBaselineEngine.compare", "WorldEncounterRegistry.all", "WorldEncounterRegistry.recallMemoryRecords", "VnicMemoryStore.recall"),
            execute = { context ->
                val name = context.pendingArgs["baseline_name"]?.trim()?.takeIf { it.isNotBlank() } ?: "default"
                val comparison = runCatching {
                    InterceptTscmBaselineEngine.compare(name, WorldEncounterRegistry.all())
                }.getOrElse { error ->
                    return@Operation OpResult(false, "Baseline comparison failed: ${error.message ?: "unknown error"}")
                }
                OpResult(
                    true,
                    comparison.summary(),
                    "baseline=${comparison.name}; new=${comparison.newSignatures.size}; missing=${comparison.missingSignatures.size}; unassessed=${comparison.unassessedSignatures.size}; rssi_shifts=${comparison.rssiShiftsDb.size}; evidence=${comparison.currentEvidenceCount}"
                )
            }
        )
    )

}
