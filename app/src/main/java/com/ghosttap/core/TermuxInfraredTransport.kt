package com.ghosttap.core

import org.json.JSONArray
import org.json.JSONObject

data class InfraredFrequencyRange(val minHz: Long, val maxHz: Long)

data class ValidatedInfraredPattern(
    val frequencyHz: Long,
    val timingsMicros: List<Long>
) {
    val normalizedCsv: String get() = timingsMicros.joinToString(",")
    val totalDurationMicros: Long get() = timingsMicros.sum()
}

sealed class InfraredPatternValidation {
    data class Valid(val pattern: ValidatedInfraredPattern) : InfraredPatternValidation()
    data class Invalid(val reason: String) : InfraredPatternValidation()
}

/**
 * Validates and dispatches one raw Flipper .ir timing capture through
 * Termux:API. This is deliberately one-shot: no repeat loop, mass
 * broadcast, or inferred target response.
 */
object TermuxInfraredTransport {
    const val MIN_FREQUENCY_HZ = 10_000L
    const val MAX_FREQUENCY_HZ = 100_000L
    const val MAX_PULSES = 1_024
    const val MAX_SINGLE_DURATION_MICROS = 1_000_000L
    const val MAX_TOTAL_DURATION_MICROS = 2_000_000L

    /** TermuxViewModel wraps command output with state/exit/stdout evidence. */
    fun extractStdout(evidence: String): String {
        val marker = "STDOUT:\n"
        val start = evidence.indexOf(marker)
        if (start < 0) return evidence.trim()
        return evidence.substring(start + marker.length)
            .substringBefore("\nSTDERR:")
            .trim()
    }

    /** Parses the exact ConsumerIrManager frequency ranges reported by Termux:API. */
    fun parseFrequencyRanges(evidence: String): List<InfraredFrequencyRange> {
        val stdout = extractStdout(evidence)
        if (stdout.isBlank() || apiError(stdout) != null) return emptyList()
        val start = stdout.indexOf('[')
        val end = stdout.lastIndexOf(']')
        if (start < 0 || end < start) return emptyList()
        val array = runCatching { JSONArray(stdout.substring(start, end + 1)) }.getOrNull()
            ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val min = item.optLong("min", -1L)
                val max = item.optLong("max", -1L)
                if (min in MIN_FREQUENCY_HZ..MAX_FREQUENCY_HZ &&
                    max in min..MAX_FREQUENCY_HZ
                ) {
                    add(InfraredFrequencyRange(min, max))
                }
            }
        }
    }

    /** A requested carrier must be inside a real hardware-reported range. */
    fun chooseSupportedFrequency(
        requestedHz: Long,
        ranges: List<InfraredFrequencyRange>
    ): Long? {
        if (requestedHz !in MIN_FREQUENCY_HZ..MAX_FREQUENCY_HZ) return null
        return requestedHz.takeIf { frequency ->
            ranges.any { frequency in it.minHz..it.maxHz }
        }
    }

    /**
     * Android ConsumerIrManager accepts microsecond intervals and limits
     * a single pattern to less than two seconds. Keep the command bounded
     * before it ever reaches the Termux shell.
     */
    fun validateRawPattern(
        frequencyHz: Long,
        rawTimings: String
    ): InfraredPatternValidation {
        if (frequencyHz !in MIN_FREQUENCY_HZ..MAX_FREQUENCY_HZ) {
            return InfraredPatternValidation.Invalid("Carrier frequency must be between 10 kHz and 100 kHz.")
        }
        val tokens = rawTimings.trim().split(Regex("""[,\s]+""")).filter { it.isNotBlank() }
        if (tokens.size !in 2..MAX_PULSES) {
            return InfraredPatternValidation.Invalid("Raw IR timing count must be between 2 and " + MAX_PULSES + " pulses.")
        }
        val durations = tokens.mapIndexed { index, token ->
            val parsed = token.toLongOrNull()
                ?: return InfraredPatternValidation.Invalid("Timing " + (index + 1) + " is not a whole number of microseconds.")
            if (parsed !in 1L..MAX_SINGLE_DURATION_MICROS) {
                return InfraredPatternValidation.Invalid("Each IR timing must be between 1 and 1,000,000 microseconds.")
            }
            parsed
        }
        val total = durations.sum()
        if (total >= MAX_TOTAL_DURATION_MICROS) {
            return InfraredPatternValidation.Invalid("The raw IR pattern must be shorter than two seconds.")
        }
        return InfraredPatternValidation.Valid(ValidatedInfraredPattern(frequencyHz, durations))
    }

    /** Numeric-only validated values make this shell command injection-safe. */
    fun buildTransmitCommand(pattern: ValidatedInfraredPattern): String {
        require(pattern.frequencyHz in MIN_FREQUENCY_HZ..MAX_FREQUENCY_HZ)
        require(pattern.timingsMicros.size in 2..MAX_PULSES)
        require(pattern.timingsMicros.all { it in 1L..MAX_SINGLE_DURATION_MICROS })
        require(pattern.totalDurationMicros < MAX_TOTAL_DURATION_MICROS)
        return "termux-infrared-transmit -f " + pattern.frequencyHz +
            " '" + pattern.normalizedCsv + "'"
    }

    /** Returns a Termux:API error message when the API returned one. */
    fun apiError(evidence: String): String? {
        val stdout = extractStdout(evidence)
        val start = stdout.indexOf('{')
        if (start < 0) return null
        val obj = runCatching { JSONObject(stdout.substring(start)) }.getOrNull()
            ?: return Regex(""""API_ERROR"\s*:\s*"([^"]+)"""")
                .find(stdout)?.groupValues?.getOrNull(1)
        if (!obj.has("API_ERROR")) return null
        return obj.optString("API_ERROR").takeIf { it.isNotBlank() }
    }
}
