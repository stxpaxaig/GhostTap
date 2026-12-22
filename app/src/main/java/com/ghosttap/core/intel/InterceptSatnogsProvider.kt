package com.ghosttap.core.intel

import com.ghosttap.core.vnic.EvidenceProvenance
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.WorldEvidenceIngestion
import com.ghosttap.core.vnic.WorldEncounter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class SatnogsTransmitter(
    val id: String?,
    val description: String,
    val downlinkLowMhz: Double?,
    val downlinkHighMhz: Double?,
    val uplinkLowMhz: Double?,
    val uplinkHighMhz: Double?,
    val centerFrequencyMhz: Double?,
    val mode: String,
    val baud: Double?,
    val status: String,
    val type: String,
    val service: String,
    val inverted: Boolean,
    val unconfirmed: Boolean
) {
    val isActive: Boolean get() = status.equals("active", ignoreCase = true)
}

data class SatnogsTransmitterReport(
    val noradId: Int,
    val retrievedAtMs: Long,
    val apiUrl: String,
    val transmitters: List<SatnogsTransmitter>,
    val stale: Boolean = false
) {
    fun summary(): String = buildString {
        val active = transmitters.count { it.isActive }
        append("SatNOGS DB transmitter catalogue for NORAD ").append(noradId)
            .append(": ").append(transmitters.size).append(" record(s), ")
            .append(active).append(" marked active; retrieved ")
            .append(Instant.ofEpochMilli(retrievedAtMs)).append(".")
        if (transmitters.isEmpty()) {
            append("\nNo transmitter records were returned for this NORAD ID.")
        } else {
            transmitters.take(16).forEach { tx ->
                append("\n- [").append(tx.status.uppercase(Locale.US)).append("] ")
                append(tx.description.ifBlank { tx.type.ifBlank { "Transmitter" } })
                tx.downlinkLowMhz?.let { low ->
                    append(" · downlink ").append(formatRange(low, tx.downlinkHighMhz))
                }
                tx.uplinkLowMhz?.let { low ->
                    append(" · uplink ").append(formatRange(low, tx.uplinkHighMhz))
                }
                if (tx.mode.isNotBlank()) append(" · ").append(tx.mode)
                tx.baud?.takeIf { it > 0.0 }?.let { append(" · ").append(formatNumber(it)).append(" baud") }
                if (tx.service.isNotBlank()) append(" · ").append(tx.service)
                if (tx.inverted) append(" · inverted")
                if (tx.unconfirmed) append(" · unconfirmed record")
            }
            if (transmitters.size > 16) append("\n… and ").append(transmitters.size - 16).append(" more record(s).")
        }
        append("\nThis is community-maintained catalogue reference, not a live transmission observation.")
        append("\nUplink frequencies are informational only; Ghost Tap does not transmit.")
        if (stale) append("\nWARNING: refresh failed; these are cached/stale SatNOGS records.")
        append("\nData: SatNOGS DB (Libre Space Foundation), CC BY-SA 4.0 — https://db.satnogs.org/about/")
    }

    private fun formatRange(low: Double, high: Double?): String {
        val first = formatNumber(low)
        return if (high == null || kotlin.math.abs(high - low) < 0.000001) {
            "$first MHz"
        } else {
            "$first–${formatNumber(high)} MHz"
        }
    }

    private fun formatNumber(value: Double): String =
        String.format(Locale.US, "%.3f", value).trimEnd('0').trimEnd('.')
}

/**
 * Software-only transmitter catalog from the SatNOGS DB public API.
 *
 * Records are CC BY-SA 4.0 reference data, not live RF observations. Results
 * are joined to the same public:satellite:norad:<id> encounter used by the
 * CelesTrak TLE provider. No receiver hardware or transmit capability is
 * implied by a catalog entry.
 */
object InterceptSatnogsProvider {
    const val SOURCE_ID = "satnogs.db.transmitters"
    const val API_BASE_URL = "https://db.satnogs.org/api/transmitters/"
    const val ATTRIBUTION = "SatNOGS DB (Libre Space Foundation), CC BY-SA 4.0"
    const val LICENSE_URL = "https://creativecommons.org/licenses/by-sa/4.0/"

    private const val CACHE_TTL_MS = 24 * 60 * 60 * 1000L
    private const val TIMEOUT_MS = 8_000
    private const val MAX_RESPONSE_BYTES = 2_000_000

    private data class CacheEntry(val report: SatnogsTransmitterReport, val fetchedAtMs: Long)
    private val cache = ConcurrentHashMap<Int, CacheEntry>()

    fun buildApiUrl(noradId: Int): String {
        require(noradId in 1..999_999) { "NORAD ID is out of range." }
        return "${API_BASE_URL}?satellite__norad_cat_id=$noradId&format=json"
    }

    suspend fun fetchAndPublish(noradId: Int): SatnogsTransmitterReport = withContext(Dispatchers.IO) {
        require(noradId in 1..999_999) { "NORAD ID must be between 1 and 999999." }
        val now = System.currentTimeMillis()
        val cached = cache[noradId]
        if (cached != null && now - cached.fetchedAtMs < CACHE_TTL_MS) {
            recordReport(cached.report)
            return@withContext cached.report
        }

        val url = buildApiUrl(noradId)
        try {
            val retrievedAt = System.currentTimeMillis()
            val report = parseTransmitterList(fetchJson(url), noradId, retrievedAt, url)
            cache[noradId] = CacheEntry(report, retrievedAt)
            recordReport(report)
            report
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (cached != null) {
                val stale = cached.report.copy(stale = true)
                recordReport(stale)
                stale
            } else {
                throw error
            }
        }
    }

    internal fun parseTransmitterList(
        json: String,
        noradId: Int,
        retrievedAtMs: Long,
        apiUrl: String = buildApiUrl(noradId)
    ): SatnogsTransmitterReport {
        require(noradId in 1..999_999 && retrievedAtMs > 0L)
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_RESPONSE_BYTES) {
            "SatNOGS response exceeded the 2 MB limit."
        }
        val array = JSONArray(json)
        val records = (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val nestedSatellite = item.optJSONObject("satellite")
            val rowNorad = when {
                item.has("norad_cat_id") && !item.isNull("norad_cat_id") ->
                    item.optInt("norad_cat_id", noradId)
                item.has("satellite__norad_cat_id") && !item.isNull("satellite__norad_cat_id") ->
                    item.optInt("satellite__norad_cat_id", noradId)
                nestedSatellite?.has("norad_cat_id") == true ->
                    nestedSatellite.optInt("norad_cat_id", noradId)
                else -> noradId
            }
            if (rowNorad != noradId) return@mapNotNull null

            SatnogsTransmitter(
                id = item.text("uuid").ifBlank { item.text("id") }.takeIf(String::isNotBlank),
                description = item.text("description").take(180),
                downlinkLowMhz = item.frequencyMhz("downlink_low"),
                downlinkHighMhz = item.frequencyMhz("downlink_high"),
                uplinkLowMhz = item.frequencyMhz("uplink_low"),
                uplinkHighMhz = item.frequencyMhz("uplink_high"),
                centerFrequencyMhz = item.frequencyMhz("center_frequency"),
                mode = item.text("mode").take(48),
                baud = item.number("baud")?.takeIf { it > 0.0 },
                status = item.text("status").ifBlank { "unknown" }.take(32),
                type = item.text("type").take(48),
                service = item.text("service").take(64),
                inverted = item.optBoolean("inverted", false),
                unconfirmed = item.optBoolean("unconfirmed", false)
            )
        }.distinctBy { it.id ?: listOf(it.description, it.downlinkLowMhz, it.mode, it.status).joinToString("|") }
            .sortedWith(compareBy<SatnogsTransmitter>({ !it.isActive }, { it.downlinkLowMhz ?: Double.MAX_VALUE }, { it.description }))

        return SatnogsTransmitterReport(noradId, retrievedAtMs, apiUrl, records)
    }

    fun recordReport(report: SatnogsTransmitterReport): WorldEncounter {
        val canonical = report.transmitters.joinToString("|") {
            listOf(it.id, it.description, it.downlinkLowMhz, it.downlinkHighMhz,
                it.uplinkLowMhz, it.uplinkHighMhz, it.mode, it.baud, it.status, it.unconfirmed)
                .joinToString(":")
        }
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xff) }
        val evidence = WorldEvidence(
            channel = WorldChannel.HTTP_API,
            grade = WorldEvidenceGrade.REFERENCE,
            sourceId = SOURCE_ID,
            summary = report.summary(),
            fingerprint = "satnogs:${report.noradId}:$fingerprint",
            confidence = 0.94,
            metadata = mapOf(
                "provider" to "SatNOGS DB",
                "norad_id" to report.noradId.toString(),
                "transmitter_count" to report.transmitters.size.toString(),
                "active_count" to report.transmitters.count { it.isActive }.toString(),
                "api_url" to report.apiUrl,
                "license" to "CC-BY-SA-4.0",
                "license_url" to LICENSE_URL,
                "attribution" to ATTRIBUTION,
                "stale" to report.stale.toString()
            )
        )
        return WorldEvidenceIngestion.publish(
            targetId = "public:satellite:norad:${report.noradId}",
            domain = WorldDomain.INFRASTRUCTURE,
            evidence = evidence,
            provenance = EvidenceProvenance(
                sourceFamily = "satnogs.transmitters",
                acquisition = "remote-public-api",
                sourceUri = report.apiUrl,
                retrievedAtMs = report.retrievedAtMs
            )
        )
    }

    internal fun clearCacheForTests() {
        cache.clear()
    }

    private fun fetchJson(url: String): String {
        require(url.startsWith("${API_BASE_URL}?satellite__norad_cat_id=")) {
            "Only the fixed SatNOGS transmitter API with a numeric NORAD filter is allowed."
        }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "GhostTap-Android/1.0 (SatNOGS public transmitter catalog)")
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("SatNOGS DB returned HTTP $status")
            val bytes = connection.inputStream.use { it.readBounded(MAX_RESPONSE_BYTES) }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun InputStream.readBounded(maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, 8_192))
        val buffer = ByteArray(8_192)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) throw IOException("SatNOGS response exceeded the 2 MB limit")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun JSONObject.text(key: String): String =
        optString(key).takeUnless { it.equals("null", ignoreCase = true) }?.trim().orEmpty()

    private fun JSONObject.number(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val value = when (val raw = opt(key)) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull()
            else -> null
        }
        return value?.takeIf { it.isFinite() && it >= 0.0 }
    }

    private fun JSONObject.frequencyMhz(key: String): Double? =
        number(key)?.takeIf { it > 0.0 && it <= 100_000_000_000.0 }?.div(1_000_000.0)
}
