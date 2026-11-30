package com.ghosttap.core

/**
 * Passive importer for Flipper-compatible Sub-GHz RAW capture files.
 * This parser only imports capture evidence; it cannot transmit or replay.
 */
data class SubGhzRawFileCapture(
    val version: Int,
    val frequencyHz: Long,
    val preset: String,
    val signedDurationsMicros: LongArray,
    val originalRawLines: List<String>,
    val sourceLabel: String
) {
    init {
        require(version == 1)
        require(frequencyHz in 100_000_000L..1_000_000_000L)
        require(preset.isNotBlank())
        require(signedDurationsMicros.isNotEmpty())
        require(signedDurationsMicros.all { it != 0L })
        require(sourceLabel.isNotBlank())
    }

    fun timings(): LongArray = signedDurationsMicros.copyOf()
    fun timingText(): String = signedDurationsMicros.joinToString(" ")
    fun pulseCount(): Int = signedDurationsMicros.size
}

sealed class SubGhzImportResult {
    data class RawCapture(val capture: SubGhzRawFileCapture) : SubGhzImportResult()
    data class UnsupportedProtocol(val protocol: String, val frequencyHz: Long?) : SubGhzImportResult()
    data class Invalid(val reason: String) : SubGhzImportResult()
}

object FlipperSubGhzRawParser {
    private const val MAX_FILE_CHARS = 2_000_000
    private const val MAX_PULSES = 200_000

    fun parse(text: String, sourceLabel: String = "imported .sub"): SubGhzImportResult {
        if (text.length > MAX_FILE_CHARS) return SubGhzImportResult.Invalid("File exceeds import size limit.")
        val values = linkedMapOf<String, String>()
        val rawLines = mutableListOf<String>()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val separator = trimmed.indexOf(':')
            if (separator <= 0) continue
            val key = trimmed.substring(0, separator).trim()
            val value = trimmed.substring(separator + 1).trim()
            if (key == "RAW_Data") rawLines += value else values.putIfAbsent(key, value)
        }

        if (values["Filetype"] != "Flipper SubGhz RAW File") {
            return SubGhzImportResult.Invalid("This is not a Flipper Sub-GHz RAW capture file.")
        }
        val version = values["Version"]?.toIntOrNull()
            ?: return SubGhzImportResult.Invalid("Missing or invalid file version.")
        if (version != 1) return SubGhzImportResult.Invalid("Unsupported Sub-GHz file version: $version.")
        val frequency = values["Frequency"]?.toLongOrNull()
            ?: return SubGhzImportResult.Invalid("Missing or invalid frequency.")
        if (frequency !in 100_000_000L..1_000_000_000L) {
            return SubGhzImportResult.Invalid("Frequency is outside the supported metadata range.")
        }
        val preset = values["Preset"].orEmpty()
        if (preset.isBlank()) return SubGhzImportResult.Invalid("Missing radio preset.")
        val protocol = values["Protocol"].orEmpty()
        if (protocol != "RAW") return SubGhzImportResult.UnsupportedProtocol(protocol, frequency)
        if (rawLines.isEmpty()) return SubGhzImportResult.Invalid("No RAW_Data capture frames were found.")

        val durations = ArrayList<Long>()
        for (line in rawLines) {
            val tokens = line.split(Regex("\\s+")).filter { it.isNotBlank() }
            for (token in tokens) {
                val duration = token.toLongOrNull()
                    ?: return SubGhzImportResult.Invalid("Invalid pulse duration: $token.")
                if (duration == 0L || duration == Long.MIN_VALUE) {
                    return SubGhzImportResult.Invalid("Pulse durations must be non-zero signed integers.")
                }
                durations += duration
                if (durations.size > MAX_PULSES) {
                    return SubGhzImportResult.Invalid("Capture exceeds the pulse-count limit.")
                }
            }
        }
        if (durations.isEmpty()) return SubGhzImportResult.Invalid("RAW capture contains no pulse durations.")
        return SubGhzImportResult.RawCapture(
            SubGhzRawFileCapture(
                version, frequency, preset, durations.toLongArray(), rawLines.toList(), sourceLabel
            )
        )
    }
}
