package com.ghosttap.core

/**
 * Read-only importer for Flipper/Unleashed infrared .ir files.
 *
 * Supports parsed protocol records and raw mark/space timing captures.
 * Imported timings are preserved as a RawSignalCapture; this class never
 * acquires IR, transmits signals, or infers a device identity.
 */
data class FlipperInfraredFileSummary(
    val name: String,
    val type: String,
    val protocol: String?,
    val addressBytes: String?,
    val commandBytes: String?,
    val rawCapture: RawSignalCapture?
)

sealed class FlipperInfraredImportResult {
    data class Imported(val summary: FlipperInfraredFileSummary) : FlipperInfraredImportResult()
    data class Invalid(val reason: String) : FlipperInfraredImportResult()
}

object FlipperInfraredFileParser {
    private const val MAX_FILE_CHARS = 1_000_000
    private const val MAX_PULSES = RawSignalCapture.MAX_PULSES
    private const val MIN_FREQUENCY_HZ = 10_000L
    private const val MAX_FREQUENCY_HZ = 100_000L
    private const val MAX_PULSE_MICROS = 1_000_000L

    private val supportedProtocols = setOf(
        "NEC", "NECext", "NEC42", "Samsung32", "RC5", "RC5X", "RC6",
        "SIRC", "Kaseikyo", "RCA", "Pioneer"
    )

    fun parse(text: String, sourceLabel: String = "imported Flipper .ir"): FlipperInfraredImportResult {
        if (text.length > MAX_FILE_CHARS) return invalid("File exceeds the import size limit.")
        if (sourceLabel.isBlank()) return invalid("Source label must not be blank.")

        val fields = linkedMapOf<String, String>()
        for ((index, rawLine) in text.lineSequence().withIndex()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val separator = line.indexOf(':')
            if (separator <= 0) continue
            val key = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()
            if (key == "data") {
                if (fields.putIfAbsent(key, value) != null) return invalid("Duplicate data field on line ${index + 1}.")
            } else if (fields.putIfAbsent(key, value) != null) {
                return invalid("Duplicate field '$key' on line ${index + 1}.")
            }
        }

        val name = fields["name"]?.takeIf { it.isNotBlank() }
            ?: return invalid("Missing signal name.")
        val type = fields["type"]?.lowercase()
            ?: return invalid("Missing signal type.")

        return when (type) {
            "parsed" -> parseDecoded(name, fields)
            "raw" -> parseRaw(name, fields, sourceLabel)
            else -> invalid("Unsupported infrared signal type: $type.")
        }
    }

    private fun parseDecoded(name: String, fields: Map<String, String>): FlipperInfraredImportResult {
        val protocol = fields["protocol"] ?: return invalid("Parsed IR signal is missing protocol.")
        if (protocol !in supportedProtocols) return invalid("Unsupported parsed IR protocol: $protocol.")
        val address = parseHexBytes(fields["address"] ?: return invalid("Parsed IR signal is missing address."))
            ?: return invalid("Address must contain 1 to 4 hexadecimal bytes.")
        val command = parseHexBytes(fields["command"] ?: return invalid("Parsed IR signal is missing command."))
            ?: return invalid("Command must contain 1 to 4 hexadecimal bytes.")
        return FlipperInfraredImportResult.Imported(
            FlipperInfraredFileSummary(name, "parsed", protocol, address, command, null)
        )
    }

    private fun parseRaw(
        name: String,
        fields: Map<String, String>,
        sourceLabel: String
    ): FlipperInfraredImportResult {
        val frequency = fields["frequency"]?.toLongOrNull()
            ?: return invalid("Raw IR signal is missing a valid carrier frequency.")
        if (frequency !in MIN_FREQUENCY_HZ..MAX_FREQUENCY_HZ) {
            return invalid("IR carrier frequency is outside the supported 10–100 kHz range.")
        }
        val dutyCycle = fields["duty_cycle"]?.toDoubleOrNull()
            ?: return invalid("Raw IR signal is missing a valid duty cycle.")
        if (!dutyCycle.isFinite() || dutyCycle !in 0.0..1.0) {
            return invalid("IR duty cycle must be between 0.0 and 1.0.")
        }
        val data = fields["data"] ?: return invalid("Raw IR signal is missing timing data.")
        val tokens = data.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.size !in 2..MAX_PULSES) return invalid("Raw IR timing count is outside supported bounds.")
        val durations = LongArray(tokens.size)
        for ((index, token) in tokens.withIndex()) {
            val duration = token.toLongOrNull()
                ?: return invalid("Invalid raw IR timing at position ${index + 1}.")
            if (duration !in 1L..MAX_PULSE_MICROS) {
                return invalid("Raw IR timings must be positive and no greater than 1,000,000 microseconds.")
            }
            durations[index] = duration
        }
        val capture = runCatching {
            RawSignalCapture(
                durationsMicros = durations,
                source = sourceLabel,
                signalKind = RawSignalCapture.SignalKind.INFRARED,
                carrierFrequencyHz = frequency,
                modulation = "infrared-pulse-distance",
                protocolHint = "raw"
            )
        }.getOrElse { return invalid("Raw IR capture failed validation: ${it.message ?: "invalid capture"}.") }
        return FlipperInfraredImportResult.Imported(
            FlipperInfraredFileSummary(name, "raw", null, null, null, capture)
        )
    }

    private fun parseHexBytes(value: String): String? {
        val tokens = value.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty() || tokens.size > 4 || tokens.any { it.length != 2 || it.toIntOrNull(16) == null }) {
            return null
        }
        return tokens.joinToString(" ") { it.uppercase() }
    }

    private fun invalid(reason: String) = FlipperInfraredImportResult.Invalid(reason)
}

/** Protocol registry adapter for passive Flipper infrared file recognition. */
class FlipperInfraredFileProtocolParser : ProtocolParser {
    override val id = "flipper.infrared-file"
    override val protocolId = "Flipper infrared file"
    override val safetyClass = ParserSafetyClass.PASSIVE_DECODE

    override fun matchScore(evidence: Set<String>): Int =
        if (evidence.any { it.equals("flipper-ir-file", true) || it.equals("flipper-infrared-file", true) }) 95 else 0

    override fun verify(payload: ByteArray): ParserVerification {
        val result = FlipperInfraredFileParser.parse(payload.toString(Charsets.UTF_8))
        return when (result) {
            is FlipperInfraredImportResult.Imported ->
                ParserVerification(true, 1.0f, "Flipper infrared file structure validated.")
            is FlipperInfraredImportResult.Invalid ->
                ParserVerification(false, 0.0f, result.reason)
        }
    }

    override fun parse(payload: ByteArray): ProtocolParseResult? {
        val result = FlipperInfraredFileParser.parse(payload.toString(Charsets.UTF_8))
        if (result !is FlipperInfraredImportResult.Imported) return null
        val summary = result.summary
        val fields = mutableListOf(
            ParsedField("name", summary.name, "Flipper IR file"),
            ParsedField("type", summary.type, "Flipper IR file")
        )
        summary.protocol?.let { fields += ParsedField("protocol", it, "Flipper IR file") }
        summary.addressBytes?.let { fields += ParsedField("address_bytes", it, "Flipper IR file") }
        summary.commandBytes?.let { fields += ParsedField("command_bytes", it, "Flipper IR file") }
        summary.rawCapture?.let {
            fields += ParsedField("carrier_frequency_hz", it.carrierFrequencyHz.toString(), "Flipper IR file")
            fields += ParsedField("pulse_count", it.pulseCount.toString(), "Flipper IR timing data")
            fields += ParsedField("total_duration_us", it.totalDurationMicros().toString(), "Flipper IR timing data")
        }
        return ProtocolParseResult(
            parserId = id,
            protocolId = protocolId,
            fields = fields,
            warnings = listOf("Imported IR data is passive evidence only; no signal was transmitted and no device identity is inferred."),
            confidence = 1.0f
        )
    }
}
