package com.ghosttap.core

import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.EvidenceProvenance
import com.ghosttap.core.vnic.WorldEvidenceIngestion
import com.ghosttap.core.vnic.WorldEncounter
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Executable signal-analysis path for iNTERCEPT-derived capabilities.
 *
 * This is part of Ghost Tap's core intelligence: capture parsing, protocol
 * decoding, feature extraction, fingerprinting and encounter publication all
 * happen in one call. File imports remain hypotheses about a physical source;
 * captures delivered by a live, identified adapter can use the live entry
 * points and are recorded as observations.
 */
data class SignalIntelligenceReport(
    val targetId: String,
    val channel: WorldChannel,
    val acquisition: String,
    val frequencyHz: Long?,
    val preset: String?,
    val pulseCount: Int,
    val totalDurationMicros: Long,
    val protocolId: String?,
    val parserId: String?,
    val confidence: Double,
    val decodedFields: Map<String, String>,
    val featureSummary: Map<String, String>,
    val fingerprint: String,
    val warnings: List<String>,
    val encounter: WorldEncounter
) {
    val decoded: Boolean get() = protocolId != null

    fun summary(): String = buildString {
        append(if (decoded) "Signal decoded: $protocolId" else "Signal analyzed; no installed decoder validated a protocol")
        append("\nCapture: ").append(acquisition)
        append("\nChannel: ").append(channel)
        frequencyHz?.let { append("\nFrequency: ").append(it).append(" Hz") }
        preset?.let { append("\nRadio preset: ").append(it) }
        append("\nPulses: ").append(pulseCount)
        append("\nDuration: ").append(totalDurationMicros).append(" µs")
        append("\nFingerprint: ").append(fingerprint)
        if (decodedFields.isNotEmpty()) {
            append("\nDecoded fields:")
            decodedFields.forEach { (name, value) -> append("\n- ").append(name).append(": ").append(value) }
        }
        if (featureSummary.isNotEmpty()) {
            append("\nSignal features:")
            featureSummary.forEach { (name, value) -> append("\n- ").append(name).append(": ").append(value) }
        }
        if (warnings.isNotEmpty()) {
            append("\nNotes:")
            warnings.forEach { append("\n- ").append(it) }
        }
        append("\nEncounter: ").append(targetId)
        append("\nIdentity remains ").append(encounter.identity)
        append("; protocol decoding does not identify the transmitting device.")
    }
}

object SignalIntelligenceEngine {
    private const val MAX_CAPTURE_TEXT = 2_000_000

    /** Parse and decode an imported Flipper Sub-GHz RAW file. */
    fun analyzeFlipperSubGhzFile(
        text: String,
        targetId: String = "signal-import:${UUID.randomUUID()}"
    ): SignalIntelligenceReport {
        require(text.length <= MAX_CAPTURE_TEXT) { "Capture file exceeds the 2 MB analysis limit." }
        return when (val parsed = FlipperSubGhzRawParser.parse(text, "Ghost Tap imported Flipper Sub-GHz capture")) {
            is SubGhzImportResult.RawCapture -> analyzeSubGhzCapture(
                parsed.capture, targetId, WorldEvidenceGrade.HYPOTHESIS, "file-import"
            )
            is SubGhzImportResult.UnsupportedProtocol ->
                throw IllegalArgumentException("Capture protocol ${parsed.protocol} is not a RAW timing capture; no compatible decoder was selected.")
            is SubGhzImportResult.Invalid -> throw IllegalArgumentException(parsed.reason)
        }
    }

    /** Parse and decode an imported Flipper infrared file. */
    fun analyzeFlipperInfraredFile(
        text: String,
        targetId: String = "signal-import:${UUID.randomUUID()}"
    ): SignalIntelligenceReport {
        require(text.length <= 1_000_000) { "Infrared capture file exceeds the 1 MB analysis limit." }
        val imported = FlipperInfraredFileParser.parse(text, "Ghost Tap imported Flipper infrared capture")
        if (imported !is FlipperInfraredImportResult.Imported) {
            val invalid = imported as FlipperInfraredImportResult.Invalid
            throw IllegalArgumentException(invalid.reason)
        }
        val file = imported.summary
        val capture = file.rawCapture
        val parsed = capture?.let { BuiltInSignalParsers.createRegistry().parseBest(it) }
        val protocol = parsed?.protocolId ?: file.protocol
        val fields = linkedMapOf<String, String>()
        file.addressBytes?.let { fields["address_bytes"] = it }
        file.commandBytes?.let { fields["command_bytes"] = it }
        parsed?.fields?.forEach { fields[it.name] = it.value }
        val pulseCount = capture?.pulseCount ?: 0
        val duration = capture?.totalDurationMicros() ?: 0L
        val featureMap = capture?.let(::infraredFeatures).orEmpty()
        val confidence = parsed?.confidence?.toDouble() ?: if (file.type == "parsed") 0.85 else 0.0
        val warnings = buildList {
            if (parsed == null && file.type == "raw") add("Raw IR timing was retained and analyzed, but no installed decoder validated a protocol.")
            add("Imported file evidence is not proof that the original transmitter is present now.")
        }
        return publish(
            targetId = targetId,
            channel = WorldChannel.INFRARED,
            acquisition = "file-import",
            evidenceGrade = WorldEvidenceGrade.HYPOTHESIS,
            frequencyHz = capture?.carrierFrequencyHz,
            preset = null,
            pulseCount = pulseCount,
            totalDurationMicros = duration,
            protocolId = protocol,
            parserId = parsed?.parserId ?: if (file.type == "parsed") "flipper-ir-parsed-record" else null,
            confidence = confidence,
            decodedFields = fields,
            featureSummary = featureMap,
            rawFingerprint = capture?.timingText() ?: "${file.protocol}|${file.addressBytes}|${file.commandBytes}",
            warnings = warnings
        )
    }

    /**
     * Entry point for a real Sub-GHz adapter. The adapter must pass its actual
     * capture object; this records OBSERVED evidence, not simulator evidence.
     */
    fun analyzeLiveSubGhzCapture(
        capture: SubGhzRawFileCapture,
        targetId: String
    ): SignalIntelligenceReport = analyzeSubGhzCapture(
        capture, targetId, WorldEvidenceGrade.OBSERVED, "live-adapter"
    )

    /** Entry point for a real IR receiver/bridge that supplies actual timings. */
    fun analyzeLiveInfraredCapture(
        capture: RawSignalCapture,
        targetId: String
    ): SignalIntelligenceReport {
        require(capture.signalKind == RawSignalCapture.SignalKind.INFRARED)
        val parsed = BuiltInSignalParsers.createRegistry().parseBest(capture)
        return publish(
            targetId = targetId,
            channel = WorldChannel.INFRARED,
            acquisition = "live-adapter:${capture.source}",
            evidenceGrade = WorldEvidenceGrade.OBSERVED,
            frequencyHz = capture.carrierFrequencyHz,
            preset = null,
            pulseCount = capture.pulseCount,
            totalDurationMicros = capture.totalDurationMicros(),
            protocolId = parsed?.protocolId,
            parserId = parsed?.parserId,
            confidence = parsed?.confidence?.toDouble() ?: 0.0,
            decodedFields = parsed?.fields?.associate { it.name to it.value }.orEmpty(),
            featureSummary = infraredFeatures(capture),
            rawFingerprint = capture.timingText(),
            warnings = parsed?.warnings.orEmpty() + if (parsed == null) listOf("Capture was observed but no installed IR decoder validated a protocol.") else emptyList()
        )
    }

    private fun analyzeSubGhzCapture(
        capture: SubGhzRawFileCapture,
        targetId: String,
        evidenceGrade: WorldEvidenceGrade,
        acquisition: String
    ): SignalIntelligenceReport {
        val parsed = BuiltInSubGhzParsers.createRegistry().parseBest(capture)
        val decoded = parsed?.second
        val fields = if (decoded == null) emptyMap() else mapOf(
            "bit_count" to decoded.bitCount.toString(),
            "key_hex" to decoded.keyHex,
            "short_pulse_us" to decoded.shortPulseMicros.toString(),
            "long_pulse_us" to decoded.longPulseMicros.toString()
        )
        val features = subGhzFeatures(capture)
        val warnings = buildList {
            if (decoded == null) add("No installed Sub-GHz decoder validated this frame. Raw timing and measured features were retained for further protocol work.")
            else add(decoded.explanation)
            if (acquisition == "file-import") add("Imported capture is not proof that the original transmitter is present now.")
            add("Decoding a fixed-code frame does not authorize transmission or prove control of a receiver.")
        }
        return publish(
            targetId = targetId,
            channel = WorldChannel.SUB_GHZ,
            acquisition = acquisition,
            evidenceGrade = evidenceGrade,
            frequencyHz = capture.frequencyHz,
            preset = capture.preset,
            pulseCount = capture.pulseCount(),
            totalDurationMicros = capture.timings().sumOf { kotlin.math.abs(it) },
            protocolId = parsed?.first?.let { decoded?.let { _ -> "Princeton" } },
            parserId = parsed?.first,
            confidence = decoded?.confidence?.toDouble() ?: 0.0,
            decodedFields = fields,
            featureSummary = features,
            rawFingerprint = capture.timingText(),
            warnings = warnings
        )
    }

    private fun publish(
        targetId: String,
        channel: WorldChannel,
        acquisition: String,
        evidenceGrade: WorldEvidenceGrade,
        frequencyHz: Long?,
        preset: String?,
        pulseCount: Int,
        totalDurationMicros: Long,
        protocolId: String?,
        parserId: String?,
        confidence: Double,
        decodedFields: Map<String, String>,
        featureSummary: Map<String, String>,
        rawFingerprint: String,
        warnings: List<String>
    ): SignalIntelligenceReport {
        require(targetId.isNotBlank())
        val fingerprint = sha256(
            listOf(channel.name, frequencyHz?.toString().orEmpty(), pulseCount.toString(), rawFingerprint).joinToString("|")
        )
        val evidence = WorldEvidence(
            channel = channel,
            grade = evidenceGrade,
            sourceId = "ghosttap.signal-intelligence",
            summary = buildString {
                append(if (protocolId == null) "Signal timing analyzed" else "Signal protocol decoded: $protocolId")
                append("; pulses=$pulseCount; frequency_hz=${frequencyHz ?: "unknown"}; acquisition=$acquisition")
            },
            fingerprint = "signal:$fingerprint",
            confidence = confidence.coerceIn(0.0, 1.0),
            metadata = buildMap {
                put("acquisition", acquisition)
                put("frequency_hz", frequencyHz?.toString().orEmpty())
                put("preset", preset.orEmpty())
                put("pulse_count", pulseCount.toString())
                put("duration_us", totalDurationMicros.toString())
                put("protocol", protocolId.orEmpty())
                put("parser", parserId.orEmpty())
                decodedFields.forEach { (key, value) -> put("decoded.$key", value.take(256)) }
                featureSummary.forEach { (key, value) -> put("feature.$key", value.take(256)) }
                put("warnings", warnings.joinToString(" | ").take(1000))
            }
        )
        val encounter = WorldEvidenceIngestion.publish(
            targetId = targetId,
            domain = WorldDomain.RADIO,
            evidence = evidence,
            provenance = EvidenceProvenance(
                sourceFamily = "ghosttap.signal-analysis",
                acquisition = acquisition,
                sourceUri = "https://github.com/stxpaxaig/GhostTap",
                sourceRevision = "cba48ada882fa614e2dde08aa90fcc90eebee9a8"
            ),
            candidateLabel = protocolId,
            candidateConfidence = confidence.coerceIn(0.0, 1.0),
            candidateRationale = "A local timing decoder validated the capture as $protocolId. This identifies a protocol candidate, not the transmitting device."
        )
        return SignalIntelligenceReport(
            targetId, channel, acquisition, frequencyHz, preset, pulseCount,
            totalDurationMicros, protocolId, parserId, confidence.coerceIn(0.0, 1.0),
            decodedFields, featureSummary, fingerprint, warnings, encounter
        )
    }

    private fun subGhzFeatures(capture: SubGhzRawFileCapture): Map<String, String> {
        val values = capture.timings()
        val marks = values.filter { it > 0L }
        val spaces = values.filter { it < 0L }.map { kotlin.math.abs(it) }
        return linkedMapOf(
            "modulation_hint" to capture.preset,
            "positive_marks" to marks.size.toString(),
            "negative_spaces" to spaces.size.toString(),
            "min_mark_us" to (marks.minOrNull()?.toString() ?: ""),
            "max_mark_us" to (marks.maxOrNull()?.toString() ?: ""),
            "min_space_us" to (spaces.minOrNull()?.toString() ?: ""),
            "max_space_us" to (spaces.maxOrNull()?.toString() ?: ""),
            "median_mark_us" to median(marks).toString(),
            "median_space_us" to median(spaces).toString()
        )
    }

    private fun infraredFeatures(capture: RawSignalCapture): Map<String, String> {
        val values = capture.durationsMicros()
        return linkedMapOf(
            "mark_space_samples" to values.size.toString(),
            "min_duration_us" to (values.minOrNull()?.toString() ?: ""),
            "max_duration_us" to (values.maxOrNull()?.toString() ?: ""),
            "median_duration_us" to median(values.asList()).toString()
        )
    }

    private fun median(values: List<Long>): Long {
        if (values.isEmpty()) return 0L
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2L else sorted[middle]
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
