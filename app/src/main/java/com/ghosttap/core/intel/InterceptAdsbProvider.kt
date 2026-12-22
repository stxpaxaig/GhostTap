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
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class AdsbAircraft(
    val transponderAddress: String,
    val callsign: String?,
    val registration: String?,
    val aircraftType: String?,
    val positionSource: String?,
    val mlatFields: List<String>,
    val tisbFields: List<String>,
    val latitude: Double?,
    val longitude: Double?,
    val barometricAltitudeFeet: Int?,
    val onGround: Boolean,
    val groundSpeedKnots: Double?,
    val trackDegrees: Double?,
    val verticalRateFeetPerMinute: Int?,
    val squawk: String?,
    val emergency: String?,
    val lastSeenSeconds: Double?,
    val positionAgeSeconds: Double?,
    val rssiDbfs: Double?,
    val sourceObservedAtMs: Long?
)

data class InterceptAdsbReport(
    val retrievedAtMs: Long,
    val feedTimeMs: Long?,
    val radiusNm: Int,
    val aircraft: List<AdsbAircraft>,
    val totalReported: Int,
    val sourceUrl: String
) {
    fun summary(): String = buildString {
        append("Public aircraft feed: ").append(aircraft.size)
            .append(" aircraft returned within ").append(radiusNm).append(" nautical miles.")
        append("\\nRemote community-feed data, not signal reception by this phone.")
        aircraft.take(20).forEach { item ->
            append("\\n- ").append(item.callsign ?: item.registration ?: item.transponderAddress)
            append(" (address ").append(item.transponderAddress).append(")")
            item.aircraftType?.let { append(" / ").append(it) }
            item.positionSource?.let { append(" / source ").append(it) }
            if (item.onGround) append(" / on ground")
            item.barometricAltitudeFeet?.let { append(" / ").append(it).append(" ft") }
            item.groundSpeedKnots?.let { append(" / ").append("%.0f kt".format(it)) }
            item.squawk?.let { append(" / squawk ").append(it) }
            item.emergency?.let { append(" / emergency ").append(it) }
            item.positionAgeSeconds?.let { append(" / position ").append("%.1f s old".format(it)) }
        }
        append("\\nSource: https://api.adsb.lol (ODbL 1.0; attribution/share-alike obligations apply to derived databases).")
    }
}

object InterceptAdsbProvider {
    const val SOURCE_ID = "adsb.lol.public-feed"
    const val SOURCE_BASE = "https://api.adsb.lol"
    private const val TIMEOUT_MS = 10_000
    private const val MAX_RESPONSE_BYTES = 2_000_000
    private const val CACHE_TTL_MS = 60_000L

    @Volatile private var cached: Pair<String, InterceptAdsbReport>? = null

    suspend fun fetchAndPublish(latitude: Double, longitude: Double, radiusNm: Int = 25): InterceptAdsbReport {
        require(latitude.isFinite() && latitude in -90.0..90.0) { "Latitude must be between -90 and 90." }
        require(longitude.isFinite() && longitude in -180.0..180.0) { "Longitude must be between -180 and 180." }
        require(radiusNm in 1..250) { "ADS-B radius must be between 1 and 250 nautical miles." }
        val cacheKey = "${"%.3f".format(Locale.US, latitude)}:${"%.3f".format(Locale.US, longitude)}:$radiusNm"
        val now = System.currentTimeMillis()
        val snapshot = cached?.takeIf { it.first == cacheKey && now - it.second.retrievedAtMs < CACHE_TTL_MS }?.second
            ?: withContext(Dispatchers.IO) {
                val url = "$SOURCE_BASE/v2/point/$latitude/$longitude/$radiusNm"
                parseResponse(fetchText(url), url, System.currentTimeMillis()).also { cached = cacheKey to it }
            }
        snapshot.aircraft.forEach { publishAircraft(it, snapshot.sourceUrl, snapshot.feedTimeMs, snapshot.retrievedAtMs) }
        return snapshot
    }

    internal fun parseResponse(raw: String, sourceUrl: String, retrievedAtMs: Long): InterceptAdsbReport {
        require(raw.isNotBlank() && raw.length <= MAX_RESPONSE_BYTES) { "ADS-B response is empty or exceeds 2 MB." }
        require(sourceUrl.startsWith("$SOURCE_BASE/v2/point/")) { "Only the fixed adsb.lol point endpoint is accepted." }
        val root = JSONObject(raw)
        val array = root.optJSONArray("ac") ?: throw IllegalArgumentException("ADS-B response has no aircraft array.")
        // readsb timestamps are Unix seconds, including fractional milliseconds.
        val nowSeconds = root.optDouble("now", 0.0).takeIf { it.isFinite() && it > 0.0 }
        val feedTimeMs = nowSeconds?.let { Math.round(it * 1000.0).takeIf { ms -> ms > 0L } }
        val total = root.optInt("total", array.length()).coerceAtLeast(array.length())
        val radius = sourceUrl.substringAfterLast('/').toIntOrNull()?.coerceIn(1, 250) ?: 25
        val records = ArrayList<AdsbAircraft>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val address = item.optString("hex").trim().lowercase(Locale.ROOT)
            if (!address.matches(Regex("~?[0-9a-f]{6,8}"))) continue
            val seen = item.number("seen")?.takeIf { it >= 0.0 && it <= 86_400.0 }
            val positionAge = (item.number("seen_pos") ?: seen)?.takeIf { it >= 0.0 && it <= 86_400.0 }
            val observedAt = feedTimeMs?.let { feed ->
                (feed - ((positionAge ?: 0.0) * 1000.0).toLong()).takeIf { it > 0L }
            }
            val altitudeValue = item.opt("alt_baro")
            val onGround = altitudeValue is String && altitudeValue.equals("ground", ignoreCase = true)
            val altitude = when (altitudeValue) {
                is Number -> altitudeValue.toInt()
                is String -> altitudeValue.toIntOrNull()
                else -> null
            }
            records += AdsbAircraft(
                transponderAddress = address,
                callsign = item.optString("flight").trim().takeIf { it.isNotBlank() && it != "null" },
                registration = item.optString("r").trim().takeIf { it.isNotBlank() && it != "null" },
                aircraftType = item.optString("t").trim().takeIf { it.isNotBlank() && it != "null" },
                positionSource = item.optString("type").trim().takeIf { it.isNotBlank() && it != "null" },
                mlatFields = item.optJSONArray("mlat").stringValues(),
                tisbFields = item.optJSONArray("tisb").stringValues(),
                latitude = item.number("lat")?.takeIf { it in -90.0..90.0 },
                longitude = item.number("lon")?.takeIf { it in -180.0..180.0 },
                barometricAltitudeFeet = altitude,
                onGround = onGround,
                groundSpeedKnots = item.number("gs")?.takeIf { it in 0.0..1500.0 },
                trackDegrees = item.number("track")?.takeIf { it in 0.0..360.0 },
                verticalRateFeetPerMinute = item.optInt("baro_rate", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE },
                squawk = item.optString("squawk").takeIf { it.matches(Regex("[0-7]{4}")) },
                emergency = item.optString("emergency").takeIf { it.isNotBlank() && it != "none" && it != "null" },
                lastSeenSeconds = seen,
                positionAgeSeconds = positionAge,
                rssiDbfs = item.number("rssi")?.takeIf { it in -200.0..0.0 },
                sourceObservedAtMs = observedAt
            )
        }
        return InterceptAdsbReport(retrievedAtMs, feedTimeMs, radius, records.distinctBy { it.transponderAddress }, total, sourceUrl)
    }

    internal fun publishAircraft(
        aircraft: AdsbAircraft,
        sourceUrl: String,
        feedTimeMs: Long?,
        retrievedAtMs: Long
    ): WorldEncounter {
        val label = aircraft.callsign ?: aircraft.registration ?: "Aircraft ${aircraft.transponderAddress.uppercase(Locale.ROOT)}"
        val sourceConfidence = when {
            aircraft.positionSource?.startsWith("adsb_", ignoreCase = true) == true -> 0.9
            aircraft.positionSource?.contains("mlat", ignoreCase = true) == true -> 0.75
            aircraft.positionSource?.contains("tisb", ignoreCase = true) == true -> 0.8
            else -> 0.7
        }
        val evidence = WorldEvidence(
            channel = WorldChannel.HTTP_API,
            grade = WorldEvidenceGrade.REFERENCE,
            sourceId = SOURCE_ID,
            summary = "The public adsb.lol feed reported $label (address ${aircraft.transponderAddress}) in a remote position snapshot" +
                (aircraft.positionSource?.let { " using source $it." } ?: "."),
            fingerprint = "adsb.lol:${aircraft.transponderAddress}",
            confidence = sourceConfidence,
            metadata = buildMap {
                put("provider", "adsb.lol")
                put("license", "ODbL-1.0")
                put("transponder_address", aircraft.transponderAddress)
                aircraft.positionSource?.let { put("position_source", it) }
                if (aircraft.mlatFields.isNotEmpty()) put("mlat_fields", aircraft.mlatFields.joinToString(","))
                if (aircraft.tisbFields.isNotEmpty()) put("tisb_fields", aircraft.tisbFields.joinToString(","))
                aircraft.callsign?.let { put("callsign", it) }
                aircraft.registration?.let { put("registration", it) }
                aircraft.aircraftType?.let { put("aircraft_type", it) }
                aircraft.latitude?.let { put("latitude", it.toString()) }
                aircraft.longitude?.let { put("longitude", it.toString()) }
                aircraft.barometricAltitudeFeet?.let { put("altitude_baro_ft", it.toString()) }
                put("on_ground", aircraft.onGround.toString())
                aircraft.groundSpeedKnots?.let { put("ground_speed_knots", it.toString()) }
                aircraft.trackDegrees?.let { put("track_degrees", it.toString()) }
                aircraft.verticalRateFeetPerMinute?.let { put("vertical_rate_fpm", it.toString()) }
                aircraft.squawk?.let { put("squawk", it) }
                aircraft.emergency?.let { put("emergency", it) }
                aircraft.lastSeenSeconds?.let { put("last_seen_seconds", it.toString()) }
                aircraft.positionAgeSeconds?.let { put("position_age_seconds", it.toString()) }
                aircraft.rssiDbfs?.let { put("rssi_dbfs", it.toString()) }
                feedTimeMs?.let { put("feed_time_ms", it.toString()) }
            }
        )
        return WorldEvidenceIngestion.publish(
            targetId = "public:aircraft:address:${aircraft.transponderAddress}",
            domain = WorldDomain.VEHICLE,
            evidence = evidence,
            provenance = EvidenceProvenance(
                sourceFamily = "adsb.lol.public-aircraft-feed",
                acquisition = "remote-public-api",
                sourceUri = sourceUrl,
                sourceObservedAtMs = aircraft.sourceObservedAtMs ?: feedTimeMs,
                retrievedAtMs = retrievedAtMs
            ),
            candidateLabel = label,
            candidateConfidence = sourceConfidence,
            candidateRationale = "The public aircraft aggregator reports this address and its position source. ADS-B, MLAT and TIS-B fields are distinguished; this feed does not independently verify physical identity."
        )
    }

    private fun fetchText(url: String): String {
        require(url.startsWith("$SOURCE_BASE/v2/point/")) { "Only adsb.lol's fixed HTTPS API is allowed." }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "GhostTap-Android/1.0 (public aircraft data client; ODbL attribution)")
        try {
            val status = connection.responseCode
            if (status == 429) throw IOException("adsb.lol rate limit reached; wait before retrying.")
            if (status !in 200..299) throw IOException("adsb.lol returned HTTP $status")
            val bytes = connection.inputStream.use { it.readNBytes(MAX_RESPONSE_BYTES + 1) }
            if (bytes.size > MAX_RESPONSE_BYTES) throw IOException("ADS-B response exceeded the size limit.")
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.number(key: String): Double? =
        opt(key).let { value -> (value as? Number)?.toDouble() ?: (value as? String)?.toDoubleOrNull() }

    private fun JSONArray?.stringValues(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                optString(index).trim().takeIf { it.isNotBlank() && it != "null" }?.let(::add)
            }
        }
    }
}
