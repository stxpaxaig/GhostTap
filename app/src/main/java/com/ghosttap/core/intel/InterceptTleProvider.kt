package com.ghosttap.core.intel

import com.ghosttap.core.vnic.EvidenceProvenance
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.WorldEvidenceIngestion
import com.ghosttap.core.vnic.WorldEncounter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneOffset

data class InterceptTleRecord(
    val name: String,
    val noradId: Int,
    val line1: String,
    val line2: String,
    val epochText: String,
    val epochMs: Long,
    val inclinationDegrees: Double,
    val raanDegrees: Double,
    val eccentricity: Double,
    val argumentOfPerigeeDegrees: Double,
    val meanAnomalyDegrees: Double,
    val meanMotionRevolutionsPerDay: Double
)

data class InterceptTleReport(
    val group: String,
    val retrievedAtMs: Long,
    val records: List<InterceptTleRecord>
) {
    fun summary(): String = buildString {
        append("CelesTrak TLE group '").append(group).append("': ")
            .append(records.size).append(" satellite element set(s) retrieved.")
        append("\nThese are public orbital catalog records, not observations of satellites overhead.")
        records.take(12).forEach { item ->
            append("\n- ").append(item.name).append(" (NORAD ").append(item.noradId).append(")")
            append(": inclination ").append("%.2f°".format(item.inclinationDegrees))
            append(", eccentricity ").append("%.6f".format(item.eccentricity))
            append(", mean motion ").append("%.5f rev/day".format(item.meanMotionRevolutionsPerDay))
            append(", TLE epoch ").append(item.epochText)
        }
        append("\nSource: ").append(InterceptTleProvider.BASE_URL)
        append("\nPass prediction is computed by the separate InterceptOrbitPredictionEngine using SGP4/SDP4 propagation.")
    }
}

/**
 * Software-only CelesTrak TLE acquisition extracted from iNTERCEPT's
 * routes/satellite.py and data/tle_store.py. TLEs are remote REFERENCE
 * evidence. This provider does not claim a satellite is currently visible
 * and does not calculate pass predictions; see InterceptOrbitPredictionEngine.
 */
object InterceptTleProvider {
    const val SOURCE_ID = "intercept.celestrak.tle"
    const val BASE_URL = "https://celestrak.org/NORAD/elements/gp.php"
    private const val TIMEOUT_MS = 15_000
    private const val MAX_RESPONSE_BYTES = 2_000_000

    val ALLOWED_GROUPS: Set<String> = setOf(
        "stations", "weather", "noaa", "goes", "resource", "sarsat", "dmc",
        "tdrss", "argos", "planet", "spire", "geo", "intelsat", "ses",
        "iridium", "iridium-NEXT", "starlink", "oneweb", "amateur", "cubesat", "visual"
    )

    suspend fun fetchAndPublish(group: String = "stations"): InterceptTleReport {
        require(group in ALLOWED_GROUPS) { "Unsupported CelesTrak group '$group'." }
        return withContext(Dispatchers.IO) {
            val url = "$BASE_URL?GROUP=$group&FORMAT=tle"
            val raw = fetchText(url)
            val retrievedAt = System.currentTimeMillis()
            val records = parseTleSet(raw)
            records.forEach { publishRecord(it, group, url, retrievedAt) }
            InterceptTleReport(group, retrievedAt, records)
        }
    }

    internal fun parseTleSet(raw: String): List<InterceptTleRecord> {
        require(raw.isNotBlank() && raw.length <= MAX_RESPONSE_BYTES) {
            "CelesTrak response is empty or exceeds the 2 MB limit."
        }
        val lines = raw.lineSequence().map { it.trim().removeSuffix("\r") }.filter { it.isNotBlank() }.toList()
        val records = ArrayList<InterceptTleRecord>()
        var index = 0
        while (index + 2 < lines.size) {
            val name = lines[index].removePrefix("0 ").trim()
            val line1 = lines[index + 1]
            val line2 = lines[index + 2]
            if (!line1.startsWith("1 ") || !line2.startsWith("2 ")) {
                index++
                continue
            }
            parseRecord(name, line1, line2)?.let(records::add)
            index += 3
        }
        return records.distinctBy { it.noradId }
    }

    private fun parseRecord(name: String, line1: String, line2: String): InterceptTleRecord? = runCatching {
        require(line1.length >= 63 && line2.length >= 63)
        val norad1 = line1.substring(2, 7).trim().toInt()
        val norad2 = line2.substring(2, 7).trim().toInt()
        require(norad1 > 0 && norad1 == norad2)
        val epoch = line1.substring(18, 32).trim()
        val epochMs = parseEpoch(epoch)
        val inclination = line2.substring(8, 16).trim().toDouble()
        val raan = line2.substring(17, 25).trim().toDouble()
        val eccentricity = ("0." + line2.substring(26, 33).trim()).toDouble()
        val argument = line2.substring(34, 42).trim().toDouble()
        val anomaly = line2.substring(43, 51).trim().toDouble()
        val meanMotion = line2.substring(52, 63).trim().toDouble()
        require(inclination in 0.0..180.0)
        require(raan in 0.0..360.0 && argument in 0.0..360.0 && anomaly in 0.0..360.0)
        require(eccentricity >= 0.0 && eccentricity < 1.0 && meanMotion > 0.0)
        InterceptTleRecord(
            name = name.ifBlank { "NORAD $norad1" },
            noradId = norad1,
            line1 = line1,
            line2 = line2,
            epochText = epoch,
            epochMs = epochMs,
            inclinationDegrees = inclination,
            raanDegrees = raan,
            eccentricity = eccentricity,
            argumentOfPerigeeDegrees = argument,
            meanAnomalyDegrees = anomaly,
            meanMotionRevolutionsPerDay = meanMotion
        )
    }.getOrNull()

    private fun parseEpoch(value: String): Long {
        require(value.length >= 5)
        val shortYear = value.substring(0, 2).toInt()
        val year = if (shortYear < 57) 2000 + shortYear else 1900 + shortYear
        val dayOfYear = value.substring(2).toDouble()
        require(dayOfYear >= 1.0 && dayOfYear < 367.0)
        val wholeDays = kotlin.math.floor(dayOfYear - 1.0).toLong()
        val fractionalNanos = ((dayOfYear - 1.0 - wholeDays) * 86_400_000_000_000.0).toLong()
        return LocalDate.of(year, 1, 1).atStartOfDay(ZoneOffset.UTC)
            .plusDays(wholeDays).toInstant().toEpochMilli() + fractionalNanos / 1_000_000L
    }

    internal fun publishRecord(
        record: InterceptTleRecord,
        group: String,
        sourceUrl: String,
        retrievedAtMs: Long
    ): WorldEncounter {
        val evidence = WorldEvidence(
            channel = WorldChannel.HTTP_API,
            grade = WorldEvidenceGrade.REFERENCE,
            sourceId = SOURCE_ID,
            summary = "CelesTrak publishes orbital elements for ${record.name} (NORAD ${record.noradId}) in group '$group'.",
            fingerprint = "celestrak:${record.noradId}:${record.epochText}",
            confidence = 0.98,
            metadata = mapOf(
                "provider" to "CelesTrak GP",
                "group" to group,
                "norad_id" to record.noradId.toString(),
                "tle_epoch" to record.epochText,
                "tle_line1" to record.line1,
                "tle_line2" to record.line2,
                "inclination_degrees" to record.inclinationDegrees.toString(),
                "raan_degrees" to record.raanDegrees.toString(),
                "eccentricity" to record.eccentricity.toString(),
                "argument_of_perigee_degrees" to record.argumentOfPerigeeDegrees.toString(),
                "mean_anomaly_degrees" to record.meanAnomalyDegrees.toString(),
                "mean_motion_revolutions_per_day" to record.meanMotionRevolutionsPerDay.toString()
            )
        )
        return WorldEvidenceIngestion.publish(
            targetId = "public:satellite:norad:${record.noradId}",
            domain = WorldDomain.INFRASTRUCTURE,
            evidence = evidence,
            provenance = EvidenceProvenance(
                sourceFamily = "intercept.celestrak-tle",
                acquisition = "remote-public-tle",
                sourceUri = sourceUrl,
                sourceRevision = "d1a655e41123ee25d5b2179d7706be90cbd568b7",
                sourceObservedAtMs = record.epochMs,
                retrievedAtMs = retrievedAtMs
            ),
            candidateLabel = record.name,
            candidateConfidence = 0.98,
            candidateRationale = "CelesTrak catalog metadata identifies this NORAD record. This is a catalog candidate, not an observation of a satellite overhead."
        )
    }

    private fun fetchText(url: String): String {
        require(url.startsWith("$BASE_URL?GROUP=")) { "Only fixed CelesTrak GP endpoints are allowed." }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept", "text/plain")
        connection.setRequestProperty("User-Agent", "GhostTap-Android/1.0 (public CelesTrak GP client)")
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("CelesTrak returned HTTP $status")
            val bytes = connection.inputStream.use { it.readNBytes(MAX_RESPONSE_BYTES + 1) }
            if (bytes.size > MAX_RESPONSE_BYTES) throw IOException("CelesTrak response exceeded the size limit")
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }
}
