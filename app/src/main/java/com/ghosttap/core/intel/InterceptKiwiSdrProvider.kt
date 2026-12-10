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
import java.net.URI
import java.net.URL
import java.util.Locale

data class KiwiSdrReceiver(
    val id: String,
    val name: String,
    val endpoint: String,
    val host: String,
    val port: Int,
    val location: String,
    val latitude: Double?,
    val longitude: Double?,
    val antenna: String,
    val users: Int,
    val usersMax: Int,
    val frequencyLowKhz: Double,
    val frequencyHighKhz: Double,
    val available: Boolean,
    val distanceKm: Double? = null,
    val bearingDegrees: Double? = null
)

data class KiwiSdrDirectoryReport(
    val retrievedAtMs: Long,
    val receivers: List<KiwiSdrReceiver>,
    val directoryCount: Int
) {
    fun summary(): String = buildString {
        append("Public KiwiSDR directory: ").append(receivers.size)
            .append(" matching active receiver(s) from ").append(directoryCount).append(" listed.")
        append("\nThese are remote network receivers, not radios in this phone.")
        receivers.take(10).forEachIndexed { index, receiver ->
            append("\n").append(index + 1).append(". ").append(receiver.name)
            if (receiver.location.isNotBlank()) append(" — ").append(receiver.location)
            append("\n   ").append(receiver.endpoint)
            append(" | ").append("%.0f–%.0f kHz".format(receiver.frequencyLowKhz, receiver.frequencyHighKhz))
            append(" | ").append(receiver.users).append("/").append(receiver.usersMax).append(" users")
            receiver.distanceKm?.let { append(" | ").append("%.1f km".format(it)) }
            if (!receiver.available) append(" | currently full")
        }
        append("\nDirectory source: ").append(InterceptKiwiSdrProvider.DIRECTORY_URL)
        append("\nDirectory records are REFERENCE evidence; receiver availability can change before connection.")
    }
}

/**
 * Software-only KiwiSDR directory provider ported from iNTERCEPT's
 * routes/websdr.py. It discovers public remote receiver metadata and feeds
 * it into Ghost Tap's existing world evidence model. It does not connect to
 * a receiver or represent remote reception as phone-local RF observation.
 */
object InterceptKiwiSdrProvider {
    const val SOURCE_ID = "intercept.kiwisdr.directory"
    const val DIRECTORY_URL = "https://rx.skywavelinux.com/kiwisdr_com.js"
    private const val TIMEOUT_MS = 12_000
    private const val MAX_RESPONSE_BYTES = 5_000_000
    private const val CACHE_TTL_MS = 60 * 60 * 1000L

    @Volatile private var cached: KiwiSdrDirectoryReport? = null

    suspend fun fetchAndPublish(
        frequencyKhz: Double? = null,
        latitude: Double? = null,
        longitude: Double? = null
    ): KiwiSdrDirectoryReport {
        require((latitude == null) == (longitude == null)) {
            "Latitude and longitude must be supplied together."
        }
        val now = System.currentTimeMillis()
        val snapshot = cached?.takeIf { now - it.retrievedAtMs < CACHE_TTL_MS }
            ?: withContext(Dispatchers.IO) {
                val raw = fetchDirectory()
                val fetchedAt = System.currentTimeMillis()
                val parsed = parseDirectory(raw)
                parsed.forEach { publishReceiver(it, fetchedAt) }
                KiwiSdrDirectoryReport(fetchedAt, parsed, parsed.size).also { cached = it }
            }
        val filtered = snapshot.receivers.asSequence()
            .filter { receiver ->
                frequencyKhz == null ||
                    (frequencyKhz >= receiver.frequencyLowKhz && frequencyKhz <= receiver.frequencyHighKhz)
            }
            .map { receiver ->
                if (latitude != null && longitude != null && receiver.latitude != null && receiver.longitude != null) {
                    receiver.copy(
                        distanceKm = haversineKm(latitude, longitude, receiver.latitude, receiver.longitude),
                        bearingDegrees = bearing(latitude, longitude, receiver.latitude, receiver.longitude)
                    )
                } else receiver
            }
            .sortedBy { it.distanceKm ?: Double.POSITIVE_INFINITY }
            .toList()
        return KiwiSdrDirectoryReport(snapshot.retrievedAtMs, filtered, snapshot.directoryCount)
    }

    internal fun parseDirectory(raw: String): List<KiwiSdrReceiver> {
        require(raw.isNotBlank() && raw.length <= MAX_RESPONSE_BYTES) { "KiwiSDR directory response is empty or too large." }
        val assignment = Regex("(?s)var\\s+kiwisdr_com\\s*=\\s*(\\[.*])\\s*;?").find(raw)
        val arrayText = assignment?.groupValues?.get(1)
            ?: Regex("(?s)(\\[\\s*\\{.*\\}\\s*])").find(raw)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("The KiwiSDR directory did not contain a receiver array.")
        val normalized = arrayText.replace(Regex(",\\s*([}\\]])"), "$1")
        val entries = JSONArray(normalized)
        val result = ArrayList<KiwiSdrReceiver>(entries.length())
        for (index in 0 until entries.length()) {
            val item = entries.optJSONObject(index) ?: continue
            if (!item.optString("status").equals("active", ignoreCase = true)) continue
            if (item.optString("offline").equals("yes", ignoreCase = true)) continue
            val rawUrl = item.optString("url").trim()
            if (rawUrl.isBlank()) continue
            val uri = runCatching {
                URI(if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) rawUrl else "http://$rawUrl")
            }.getOrNull() ?: continue
            val host = uri.host?.takeIf { it.isNotBlank() } ?: continue
            val port = if (uri.port in 1..65535) uri.port else 8073
            val scheme = uri.scheme?.lowercase(Locale.ROOT)?.takeIf { it == "http" || it == "https" } ?: "http"
            val endpoint = "$scheme://$host:$port"
            val gps = parseGps(item.optString("gps"))
            val bands = parseBands(item.optString("bands", "0-30000000"))
            val users = item.intValue("users", 0).coerceAtLeast(0)
            val usersMax = item.intValue("users_max", 4).coerceAtLeast(1)
            val name = cleanText(item.optString("name")).ifBlank { "Unknown KiwiSDR" }
            val id = "remote:kiwisdr:${host.lowercase(Locale.ROOT)}:$port"
            result += KiwiSdrReceiver(
                id = id,
                name = name,
                endpoint = endpoint,
                host = host,
                port = port,
                location = cleanText(item.optString("loc")),
                latitude = gps?.first,
                longitude = gps?.second,
                antenna = cleanText(item.optString("antenna")),
                users = users,
                usersMax = usersMax,
                frequencyLowKhz = bands.first,
                frequencyHighKhz = bands.second,
                available = users < usersMax
            )
        }
        return result.distinctBy { it.id }
    }

    internal fun publishReceiver(
        receiver: KiwiSdrReceiver,
        retrievedAtMs: Long = System.currentTimeMillis()
    ): WorldEncounter {
        val evidence = WorldEvidence(
            channel = WorldChannel.HTTP_API,
            grade = WorldEvidenceGrade.REFERENCE,
            sourceId = SOURCE_ID,
            summary = "Public KiwiSDR directory lists ${receiver.name} at ${receiver.endpoint}; active status and advertised receiver metadata were listed at retrieval time.",
            fingerprint = "kiwisdr:${receiver.id}|${receiver.frequencyLowKhz}|${receiver.frequencyHighKhz}",
            confidence = 0.85,
            metadata = mapOf(
                "provider" to "Public KiwiSDR receiver directory",
                "endpoint" to receiver.endpoint,
                "host" to receiver.host,
                "port" to receiver.port.toString(),
                "location" to receiver.location,
                "latitude" to (receiver.latitude?.toString() ?: ""),
                "longitude" to (receiver.longitude?.toString() ?: ""),
                "antenna" to receiver.antenna,
                "users" to receiver.users.toString(),
                "users_max" to receiver.usersMax.toString(),
                "available_at_retrieval" to receiver.available.toString(),
                "frequency_low_khz" to receiver.frequencyLowKhz.toString(),
                "frequency_high_khz" to receiver.frequencyHighKhz.toString()
            )
        )
        return WorldEvidenceIngestion.publish(
            targetId = receiver.id,
            domain = WorldDomain.RADIO,
            evidence = evidence,
            provenance = EvidenceProvenance(
                sourceFamily = "intercept.remote-kiwisdr-directory",
                acquisition = "remote-public-directory",
                sourceUri = DIRECTORY_URL,
                sourceRevision = "d1a655e41123ee25d5b2179d7706be90cbd568b7",
                retrievedAtMs = retrievedAtMs
            ),
            candidateLabel = receiver.name,
            candidateConfidence = 0.85,
            candidateRationale = "The public KiwiSDR directory advertises this receiver. This is a remote receiver candidate, not a current connection or proof of reception."
        )
    }

    private fun fetchDirectory(): String {
        val connection = URL(DIRECTORY_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept", "application/javascript, application/json, text/plain")
        connection.setRequestProperty("User-Agent", "GhostTap-Android/1.0 (public KiwiSDR directory client)")
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("KiwiSDR directory returned HTTP $status")
            val bytes = connection.inputStream.use { it.readNBytes(MAX_RESPONSE_BYTES + 1) }
            if (bytes.size > MAX_RESPONSE_BYTES) throw IOException("KiwiSDR directory exceeded the response-size limit")
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun cleanText(value: String): String =
        value.replace(Regex("<[^>]*>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(180)

    private fun parseGps(value: String): Pair<Double, Double>? {
        val match = Regex("\\(?\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)\\s*\\)?").find(value)
            ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return lat to lon
    }

    private fun parseBands(value: String): Pair<Double, Double> {
        val parts = value.split("-")
        if (parts.size != 2) return 0.0 to 30_000.0
        val lowHz = parts[0].trim().toDoubleOrNull() ?: return 0.0 to 30_000.0
        val highHz = parts[1].trim().toDoubleOrNull() ?: return 0.0 to 30_000.0
        if (lowHz < 0 || highHz <= lowHz || highHz > 1_000_000_000.0) return 0.0 to 30_000.0
        return lowHz / 1000.0 to highHz / 1000.0
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val radius = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return radius * 2 * kotlin.math.asin(kotlin.math.sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = kotlin.math.sin(dLon) * kotlin.math.cos(p2)
        val x = kotlin.math.cos(p1) * kotlin.math.sin(p2) -
            kotlin.math.sin(p1) * kotlin.math.cos(p2) * kotlin.math.cos(dLon)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }

    private fun JSONObject.intValue(name: String, default: Int): Int =
        optString(name).toIntOrNull() ?: optInt(name, default)
}
