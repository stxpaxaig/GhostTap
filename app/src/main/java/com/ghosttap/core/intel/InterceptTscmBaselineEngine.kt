package com.ghosttap.core.intel

import com.ghosttap.core.vnic.EvidenceProvenance
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.WorldEvidenceIngestion
import com.ghosttap.core.vnic.WorldEncounter
import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.VnicMemoryClass
import com.ghosttap.core.vnic.VnicMemoryRecord
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToLong

data class TscmBaselineSignature(
    val channel: String,
    val protocol: String?,
    val frequencyBucketHz: Long?,
    val observationCount: Int,
    val meanRssiDbm: Double?
) {
    val key: String
        get() = listOf(channel, protocol.orEmpty(), frequencyBucketHz?.toString().orEmpty()).joinToString("|")
}


private fun TscmBaselineSignature.label(): String = buildString {
    append(channel)
    protocol?.let { append(" / ").append(it) }
    frequencyBucketHz?.let { append(" / ").append(it).append(" Hz") }
    append(" (").append(observationCount).append(" observation(s))")
}

data class TscmBaselineSnapshot(
    val name: String,
    val capturedAtMs: Long,
    val evidenceCount: Int,
    val signatures: List<TscmBaselineSignature>
) {
    fun summary(): String =
        "Saved environmental baseline '$name' from $evidenceCount fresh physical observation record(s), " +
            "aggregated into ${signatures.size} anonymous channel/protocol/frequency signature(s). " +
            "No MAC addresses, device identifiers, or location trails are retained."
}

data class TscmBaselineComparison(
    val name: String,
    val baselineCapturedAtMs: Long,
    val comparedAtMs: Long,
    val newSignatures: List<TscmBaselineSignature>,
    val missingSignatures: List<TscmBaselineSignature>,
    val unassessedSignatures: List<TscmBaselineSignature>,
    val rssiShiftsDb: Map<String, Double>,
    val currentEvidenceCount: Int
) {
    fun summary(): String = buildString {
        append("Environmental baseline comparison '$name': ")
        append(newSignatures.size).append(" new signature(s), ")
            .append(missingSignatures.size).append(" absent signature(s) on channels observed now, ")
            .append(unassessedSignatures.size).append(" baseline signature(s) not assessed because their channels were not observed, ")
            .append(rssiShiftsDb.size).append(" notable signal-level shift(s).")
        newSignatures.take(8).forEach { append("\nNew: ").append(it.label()) }
        missingSignatures.take(8).forEach { append("\nNot observed on a currently covered channel: ").append(it.label()) }
        unassessedSignatures.take(8).forEach { append("\nNot assessed (no current channel coverage): ").append(it.label()) }
        rssiShiftsDb.entries.take(8).forEach { (key, delta) ->
            append("\nSignal-level shift: ").append(key).append(" ")
                .append(if (delta > 0) "+" else "").append("%.1f dB".format(delta))
        }
        append("\nThese are environmental differences, not threat findings or device-identity claims.")
    }
}

object InterceptTscmBaselineEngine {
    const val SOURCE_ID = "intercept.tscm.baseline"
    const val SOURCE_REVISION = "d1a655e41123ee25d5b2179d7706be90cbd568b7"
    private const val DEFAULT_MAX_AGE_MS = 15 * 60 * 1000L
    private const val FREQUENCY_BUCKET_HZ = 100_000L
    private const val RSSI_SHIFT_THRESHOLD_DB = 12.0
    private val BASELINE_CHANNELS = setOf(
        WorldChannel.WIFI, WorldChannel.BLE, WorldChannel.BLUETOOTH_CLASSIC,
        WorldChannel.NFC, WorldChannel.RFID, WorldChannel.INFRARED,
        WorldChannel.SUB_GHZ, WorldChannel.IEEE_802154, WorldChannel.CELLULAR
    )

    suspend fun capture(
        name: String,
        encounters: List<WorldEncounter>,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS
    ): TscmBaselineSnapshot {
        val normalizedName = normalizeName(name)
        require(nowMs > 0L)
        require(maxAgeMs in 60_000L..86_400_000L) { "Baseline observation age must be between 1 minute and 24 hours." }
        val observations = freshPhysicalEvidence(encounters, nowMs, maxAgeMs)
        require(observations.isNotEmpty()) {
            "No fresh physical observations are available. Run supported Wi-Fi/Bluetooth/device discovery first; reference and simulated data cannot form a physical baseline."
        }
        val snapshot = TscmBaselineSnapshot(normalizedName, nowMs, observations.size, aggregate(observations))
        val key = baselineKey(normalizedName)
        val record = VnicMemoryRecord(
            type = VnicMemoryClass.EPISODIC,
            content = "ghosttap_tscm_baseline $key name=$normalizedName captured_at=$nowMs evidence_count=${snapshot.evidenceCount} signature_count=${snapshot.signatures.size}",
            context = encode(snapshot),
            confidence = 0.55,
            ts = nowMs
        )
        val memoryId = WorldEncounterRegistry.rememberMemoryRecord(record)
            ?: throw IllegalStateException("The existing VNIC persistent memory store is not attached; no baseline was saved.")
        publish(
            key,
            snapshot.summary(),
            nowMs,
            mapOf(
                "baseline_name" to normalizedName,
                "evidence_count" to snapshot.evidenceCount.toString(),
                "signature_count" to snapshot.signatures.size.toString(),
                "memory_record_id" to memoryId.toString(),
                "analysis" to "anonymous-environment-baseline"
            )
        )
        return snapshot
    }

    suspend fun compare(
        name: String,
        encounters: List<WorldEncounter>,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS
    ): TscmBaselineComparison {
        val normalizedName = normalizeName(name)
        require(nowMs > 0L)
        require(maxAgeMs in 60_000L..86_400_000L) { "Baseline observation age must be between 1 minute and 24 hours." }
        val key = baselineKey(normalizedName)
        val record = WorldEncounterRegistry.recallMemoryRecords(key, limit = 1, type = VnicMemoryClass.EPISODIC)
            .firstOrNull { it.content.contains("ghosttap_tscm_baseline") && it.content.contains(key) }
            ?: throw IllegalStateException("No saved baseline named '$normalizedName' was found in VNIC memory.")
        val baseline = decode(normalizedName, record.context)
        val observations = freshPhysicalEvidence(encounters, nowMs, maxAgeMs)
        require(observations.isNotEmpty()) {
            "No fresh physical observations are available for comparison. A baseline cannot be compared against an empty or reference-only scan."
        }
        val current = aggregate(observations)
        val baselineByKey = baseline.signatures.associateBy { it.key }
        val currentByKey = current.associateBy { it.key }
        val coveredChannels = current.map { it.channel }.toSet()
        val newSignatures = current.filter { it.key !in baselineByKey }
        val missing = baseline.signatures.filter { it.key !in currentByKey && it.channel in coveredChannels }
        val unassessed = baseline.signatures.filter { it.key !in currentByKey && it.channel !in coveredChannels }
        val shifts = baseline.signatures.mapNotNull { old ->
            val fresh = currentByKey[old.key] ?: return@mapNotNull null
            val before = old.meanRssiDbm ?: return@mapNotNull null
            val after = fresh.meanRssiDbm ?: return@mapNotNull null
            if (old.observationCount < 2 || fresh.observationCount < 2) return@mapNotNull null
            val delta = after - before
            if (abs(delta) < RSSI_SHIFT_THRESHOLD_DB) null else old.key to delta
        }.toMap()
        val comparison = TscmBaselineComparison(
            normalizedName, baseline.capturedAtMs, nowMs, newSignatures, missing,
            unassessed, shifts, observations.size
        )
        publish(
            key,
            comparison.summary(),
            nowMs,
            mapOf(
                "baseline_name" to normalizedName,
                "new_signature_count" to newSignatures.size.toString(),
                "missing_signature_count" to missing.size.toString(),
                "unassessed_signature_count" to unassessed.size.toString(),
                "rssi_shift_count" to shifts.size.toString(),
                "analysis" to "anonymous-environment-baseline-diff"
            )
        )
        return comparison
    }

    private data class Observation(
        val channel: String,
        val protocol: String?,
        val frequencyBucketHz: Long?,
        val rssiDbm: Double?
    )

    private fun freshPhysicalEvidence(
        encounters: List<WorldEncounter>,
        nowMs: Long,
        maxAgeMs: Long
    ): List<Observation> = encounters.flatMap { encounter ->
        encounter.evidence.asSequence()
            .filter { it.isPhysicalWorldEvidence && it.channel in BASELINE_CHANNELS && nowMs - it.observedAt in 0..maxAgeMs }
            .map { evidence ->
                val protocol = evidence.metadata.entries.firstOrNull {
                    it.key.equals("protocol", true) || it.key.equals("protocol_id", true)
                }?.value?.trim()?.lowercase()
                    ?.replace(Regex("[^a-z0-9._-]"), "")?.take(40)?.takeIf { it.isNotBlank() }
                val frequencyMhz = evidence.metadata.entries.firstOrNull {
                    it.key.equals("frequency_mhz", true) || it.key.equals("frequencyMhz", true)
                }?.value?.toDoubleOrNull()
                val frequencyHz = evidence.metadata["frequency_hz"]?.toDoubleOrNull()
                    ?: evidence.metadata["center_frequency_hz"]?.toDoubleOrNull()
                    ?: frequencyMhz?.times(1_000_000.0)
                val frequencyBucket = frequencyHz?.takeIf { it.isFinite() && it > 0.0 && it <= 100_000_000_000.0 }
                    ?.div(FREQUENCY_BUCKET_HZ)?.roundToLong()?.times(FREQUENCY_BUCKET_HZ)
                val rssi = listOf("rssi_dbm", "rssi", "signal_dbm", "power_dbm", "level_dbm")
                    .firstNotNullOfOrNull { key -> evidence.metadata[key]?.toDoubleOrNull() }
                    ?.takeIf { it.isFinite() && it in -150.0..0.0 }
                Observation(evidence.channel.name, protocol, frequencyBucket, rssi)
            }.toList()
    }

    private fun aggregate(observations: List<Observation>): List<TscmBaselineSignature> =
        observations.groupBy { listOf(it.channel, it.protocol.orEmpty(), it.frequencyBucketHz?.toString().orEmpty()).joinToString("|") }
            .map { (_, rows) ->
                val first = rows.first()
                val rssiValues = rows.mapNotNull { it.rssiDbm }
                TscmBaselineSignature(
                    first.channel, first.protocol, first.frequencyBucketHz, rows.size,
                    rssiValues.takeIf { it.isNotEmpty() }?.average()
                )
            }.sortedBy { it.key }

    private fun encode(snapshot: TscmBaselineSnapshot): String {
        val signatures = JSONArray()
        snapshot.signatures.forEach { item ->
            signatures.put(
                JSONObject()
                    .put("channel", item.channel)
                    .put("protocol", item.protocol ?: JSONObject.NULL)
                    .put("frequency_bucket_hz", item.frequencyBucketHz ?: JSONObject.NULL)
                    .put("observation_count", item.observationCount)
                    .put("mean_rssi_dbm", item.meanRssiDbm ?: JSONObject.NULL)
            )
        }
        return JSONObject()
            .put("version", 1)
            .put("name", snapshot.name)
            .put("captured_at_ms", snapshot.capturedAtMs)
            .put("evidence_count", snapshot.evidenceCount)
            .put("signatures", signatures)
            .toString()
    }

    private fun decode(name: String, json: String): TscmBaselineSnapshot {
        val root = JSONObject(json)
        require(root.optInt("version") == 1) { "Saved baseline version is unsupported." }
        val rows = root.optJSONArray("signatures") ?: JSONArray()
        val signatures = (0 until rows.length()).mapNotNull { index ->
            val item = rows.optJSONObject(index) ?: return@mapNotNull null
            val channel = item.optString("channel").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val protocol = item.optString("protocol").takeIf { it.isNotBlank() && it != "null" }
            val frequency = if (item.isNull("frequency_bucket_hz")) null else item.optLong("frequency_bucket_hz")
            val rssi = if (item.isNull("mean_rssi_dbm")) null else item.optDouble("mean_rssi_dbm")
            TscmBaselineSignature(
                channel, protocol, frequency, item.optInt("observation_count").coerceAtLeast(0),
                rssi?.takeIf(Double::isFinite)
            )
        }
        return TscmBaselineSnapshot(name, root.optLong("captured_at_ms"), root.optInt("evidence_count"), signatures)
    }

    private fun publish(key: String, summary: String, observedAtMs: Long, metadata: Map<String, String>) {
        WorldEvidenceIngestion.publish(
            targetId = "environment:tscm-baseline:$key",
            domain = WorldDomain.OTHER,
            evidence = WorldEvidence(
                channel = WorldChannel.OTHER,
                grade = WorldEvidenceGrade.HYPOTHESIS,
                sourceId = SOURCE_ID,
                summary = summary,
                fingerprint = "tscm-baseline:$key:$observedAtMs",
                observedAt = observedAtMs,
                confidence = 0.55,
                metadata = metadata
            ),
            provenance = EvidenceProvenance(
                sourceFamily = SOURCE_ID,
                acquisition = "local-derived-analysis",
                sourceRevision = SOURCE_REVISION,
                retrievedAtMs = System.currentTimeMillis()
            )
        )
    }

    private fun normalizeName(value: String): String {
        val normalized = value.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(48)
        require(normalized.length in 3..48) { "baseline_name must contain 3–48 letters or numbers." }
        return normalized
    }

    private fun baselineKey(name: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(name.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
