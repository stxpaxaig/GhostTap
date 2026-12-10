package com.ghosttap.core.ops

import com.ghosttap.core.OpResult
import com.ghosttap.core.intel.InterceptSignalReferenceIndex
import com.ghosttap.core.intel.InterceptSpaceWeatherProvider

/** Registers iNTERCEPT-derived reference lookup as a real operation in the canonical registry. */
fun registerInterceptSignalOperations() {
    OperationRegistry.register(
        Operation(
            id = "intel.intercept.signal-reference-lookup",
            title = "Look up a signal reference",
            description = "Searches the offline public-scope iNTERCEPT signal catalog by frequency, modulation, or signal name, then records reference-only evidence in the shared world encounter.",
            area = OperationArea.INVESTIGATIONS,
            prerequisites = listOf("Provide a frequency in Hz or MHz, a modulation, or a signal/protocol name."),
            inputs = listOf("frequency_hz", "frequency_mhz", "modulation", "query"),
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf(
                "InterceptSignalReferenceIndex.lookup",
                "WorldEncounterRegistry.observe"
            ),
            execute = { context ->
                val appContext = context.appContext
                    ?: return@Operation OpResult(false, "The app context is not ready; the offline reference catalog cannot be opened.")
                val args = context.pendingArgs
                val frequencyHz = args["frequency_hz"]?.trim()?.toLongOrNull()
                    ?: args["frequency_mhz"]?.trim()?.toDoubleOrNull()
                        ?.takeIf { it > 0.0 && it < 100_000.0 }
                        ?.let { (it * 1_000_000.0).toLong() }
                val modulation = args["modulation"]?.trim()?.takeIf { it.isNotBlank() }
                val query = args["query"]?.trim()?.takeIf { it.isNotBlank() }
                if (frequencyHz == null && modulation == null && query == null) {
                    return@Operation OpResult(false, "Give me a frequency (Hz or MHz), modulation, or signal name to search.")
                }
                if (frequencyHz != null && frequencyHz <= 0L) {
                    return@Operation OpResult(false, "Frequency must be greater than zero.")
                }
                val targetId = "intercept-signal-reference:${System.currentTimeMillis()}"
                val matches = runCatching {
                    InterceptSignalReferenceIndex.lookup(
                        context = appContext,
                        targetId = targetId,
                        frequencyHz = frequencyHz,
                        modulation = modulation,
                        query = query,
                        limit = 8
                    )
                }.getOrElse { error ->
                    return@Operation OpResult(false, "Could not read the offline signal catalog: ${error.message ?: "unknown error"}")
                }
                if (matches.isEmpty()) {
                    OpResult(
                        false,
                        "No matching reference entry was found. This does not mean the frequency is unused or the signal is absent.",
                        "source=${InterceptSignalReferenceIndex.SOURCE_REPOSITORY}; evidence=REFERENCE"
                    )
                } else {
                    val summary = matches.joinToString("\n") { match ->
                        "- ${match.reference.name} (${(match.confidence * 100).toInt()}% catalog match; ${match.matchedBy.joinToString(", ")})"
                    }
                    OpResult(
                        true,
                        "Found ${matches.size} offline catalog lead(s). These are reference-only matches; Ghost Tap did not receive, decode, or verify a signal.\n${summary}",
                        "source=${InterceptSignalReferenceIndex.SOURCE_REPOSITORY}; commit=${InterceptSignalReferenceIndex.SOURCE_COMMIT}; evidence=REFERENCE; encounter=${targetId}"
                    )
                }
            }
        )
    )

    OperationRegistry.register(
        Operation(
            id = "intel.intercept.space-weather-briefing",
            title = "Get a space-weather briefing",
            description = "Fetches public NOAA SWPC Kp, geomagnetic scales, solar-wind and alert data, then publishes timestamped remote-reference evidence into the shared world encounter.",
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
