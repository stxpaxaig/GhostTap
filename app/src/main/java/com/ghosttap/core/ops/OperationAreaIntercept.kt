package com.ghosttap.core.ops

import com.ghosttap.core.OpResult
import com.ghosttap.core.SignalIntelligenceEngine
import com.ghosttap.core.intel.InterceptSpaceWeatherProvider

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
                "WorldEncounterRegistry.observe"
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
                "WorldEncounterRegistry.observe"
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
}
