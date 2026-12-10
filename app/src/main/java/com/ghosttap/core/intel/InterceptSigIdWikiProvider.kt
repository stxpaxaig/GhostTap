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
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class SigIdWikiMatch(
    val title: String, val url: String, val frequenciesMHz: List<Double>,
    val modes: List<String>, val modulations: List<String>,
    val distanceHz: Long?, val score: Int
)

data class SigIdWikiReport(
    val retrievedAtMs: Long, val matches: List<SigIdWikiMatch>,
    val searchUsed: Boolean, val exactQueries: List<String>, val cached: Boolean = false
) {
    fun summary(): String = buildString {
        append("SigID Wiki reference lookup: ").append(matches.size).append(" candidate page(s).")
        matches.take(10).forEach { match ->
            append('\n').append("- ").append(match.title)
            if (match.frequenciesMHz.isNotEmpty()) append(" — ").append(match.frequenciesMHz.joinToString(", ") { "%.6f MHz".format(it) })
            if (match.modes.isNotEmpty()) append(" — mode ").append(match.modes.joinToString("/"))
            if (match.modulations.isNotEmpty()) append(" — modulation ").append(match.modulations.joinToString("/"))
            match.distanceHz?.let { append(" — ").append(it).append(" Hz from tuned frequency") }
            append('\n').append("  ").append(match.url)
        }
        append('\n').append("Community-maintained reference metadata only; a page match is not a decoded signal identity.")
    }
}

/** Bounded, cached SigID Wiki Semantic MediaWiki lookup; no page text is copied. */
object InterceptSigIdWikiProvider {
    const val API_URL = "https://www.sigidwiki.com/api.php"
    private const val USER_AGENT = "GhostTap-SignalReference/1.0"
    private const val TIMEOUT_MS = 12_000
    private const val MAX_RESPONSE_BYTES = 2_000_000
    private const val CACHE_TTL_MS = 600_000L
    private val cache = ConcurrentHashMap<String, SigIdWikiReport>()

    suspend fun lookup(frequencyMHz: Double, modulation: String? = null, limit: Int = 5): SigIdWikiReport {
        require(frequencyMHz.isFinite() && frequencyMHz in 0.001..100_000.0) { "Frequency must be between 1 kHz and 100 GHz." }
        val boundedLimit = limit.coerceIn(1, 20)
        val normalizedModulation = modulation?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
        val key = "${"%.6f".format(Locale.US, frequencyMHz)}:${normalizedModulation.orEmpty()}:$boundedLimit"
        val now = System.currentTimeMillis()
        cache[key]?.takeIf { now - it.retrievedAtMs < CACHE_TTL_MS }?.let { return it.copy(cached = true) }
        val report = withContext(Dispatchers.IO) {
            val allMatches = mutableListOf<SigIdWikiMatch>()
            val exactQueries = mutableListOf<String>()
            for (token in frequencyVariants(frequencyMHz)) {
                val askQuery = "[[Category:Signal]][[Frequencies::$token MHz]]|?Frequencies|?Mode|?Modulation|limit=${maxOf(10, boundedLimit * 2)}"
                exactQueries += askQuery
                val data = fetchApiJson(mapOf("action" to "ask", "query" to askQuery, "format" to "json"))
                allMatches += parseAskResponse(data)
                if (allMatches.isNotEmpty()) break
            }
            var searchUsed = false
            if (allMatches.isEmpty()) {
                searchUsed = true
                val terms = buildList {
                    if (normalizedModulation != null) add("%.4f MHz %s".format(Locale.US, frequencyMHz, normalizedModulation))
                    add("%.4f MHz".format(Locale.US, frequencyMHz))
                }
                val seenTitles = linkedSetOf<String>()
                for (term in terms) {
                    val search = fetchApiJson(mapOf(
                        "action" to "query", "list" to "search", "srsearch" to term,
                        "srlimit" to maxOf(5, minOf(boundedLimit * 2, 10)).toString(), "format" to "json"
                    ))
                    val results = search.optJSONObject("query")?.optJSONArray("search") ?: continue
                    for (index in 0 until results.length()) {
                        val title = results.optJSONObject(index)?.optString("title")?.trim().orEmpty()
                        if (title.isBlank() || title.length > 256 || title.any { it == '[' || it == ']' || it == '|' || it == '\r' || it == '\n' } || !seenTitles.add(title)) continue
                        val pageQuery = "[[$title]]|?Frequencies|?Mode|?Modulation|limit=1"
                        val page = fetchApiJson(mapOf("action" to "ask", "query" to pageQuery, "format" to "json"))
                        allMatches += parseAskResponse(page)
                        if (allMatches.size >= maxOf(boundedLimit * 3, 12)) break
                    }
                    if (allMatches.isNotEmpty()) break
                }
            }
            SigIdWikiReport(
                System.currentTimeMillis(),
                rankMatches(dedupe(allMatches), frequencyMHz, normalizedModulation).take(boundedLimit),
                searchUsed, exactQueries
            )
        }
        cache[key] = report
        return report
    }

    internal fun parseAskResponse(data: JSONObject): List<SigIdWikiMatch> {
        val results = data.optJSONObject("query")?.optJSONObject("results") ?: return emptyList()
        val output = mutableListOf<SigIdWikiMatch>()
        val keys = results.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = results.optJSONObject(key) ?: continue
            val printouts = entry.optJSONObject("printouts") ?: JSONObject()
            val frequenciesHz = printouts.optJSONArray("Frequencies").doubleValues()
            val modes = normalizeTokens(printouts.optJSONArray("Mode").textValues())
            val modulations = normalizeTokens(printouts.optJSONArray("Modulation").textValues())
            val title = entry.optString("fulltext").ifBlank { key }.take(256)
            val url = entry.optString("fullurl").takeIf {
                it.startsWith("https://www.sigidwiki.com/wiki/") && it.length <= 512
            } ?: continue
            output += SigIdWikiMatch(
                title, url, frequenciesHz.filter { it > 0.0 }.map { it / 1_000_000.0 }.distinct(),
                modes, modulations, null, 0
            )
        }
        return output
    }

    internal fun rankMatches(matches: List<SigIdWikiMatch>, frequencyMHz: Double, modulation: String?): List<SigIdWikiMatch> {
        val targetHz = frequencyMHz * 1_000_000.0
        val wanted = modulation?.uppercase(Locale.ROOT)
        return matches.map { match ->
            val distance = match.frequenciesMHz.minOfOrNull { kotlin.math.abs(it * 1_000_000.0 - targetHz) }
            var score = when {
                distance == null -> 0
                distance <= 100.0 -> 120
                distance <= 1_000.0 -> 90
                distance <= 10_000.0 -> 70
                distance <= 100_000.0 -> 40
                else -> 0
            }
            if (wanted != null) {
                if (match.modes.any { it == wanted }) score += 25
                if (match.modulations.any { it == wanted }) score += 25
            }
            if (match.title.contains("unidentified", true) || match.title.contains("unknown", true)) score -= 10
            match.copy(distanceHz = distance?.toLong(), score = score)
        }.sortedWith(compareByDescending<SigIdWikiMatch> { it.score }
            .thenBy { it.distanceHz ?: Long.MAX_VALUE }
            .thenBy { it.title.lowercase(Locale.ROOT) })
    }

    fun publishReport(report: SigIdWikiReport, frequencyMHz: Double, modulation: String? = null): List<WorldEncounter> =
        report.matches.map { match ->
            val slug = match.url.substringAfterLast('/').take(160)
            val evidence = WorldEvidence(
                channel = WorldChannel.HTTP_API,
                grade = WorldEvidenceGrade.REFERENCE,
                sourceId = "sigidwiki.public-reference",
                summary = "SigID Wiki lists the community-maintained signal reference '${match.title}' as a possible match for a signal near %.6f MHz.".format(Locale.US, frequencyMHz),
                fingerprint = "sigidwiki:${match.url}",
                confidence = 0.78,
                metadata = buildMap {
                    put("provider", "SigID Wiki")
                    put("page_title", match.title)
                    put("page_url", match.url)
                    put("query_frequency_mhz", frequencyMHz.toString())
                    put("frequencies_mhz", match.frequenciesMHz.joinToString(","))
                    put("modes", match.modes.joinToString(","))
                    put("modulations", match.modulations.joinToString(","))
                    put("distance_hz", match.distanceHz?.toString().orEmpty())
                    put("rank_score", match.score.toString())
                    put("query_modulation", modulation.orEmpty())
                }
            )
            WorldEvidenceIngestion.publish(
                targetId = "public:signal-reference:sigidwiki:$slug",
                domain = WorldDomain.RADIO,
                evidence = evidence,
                provenance = EvidenceProvenance(
                    sourceFamily = "sigidwiki.public-reference",
                    acquisition = "semantic-mediawiki-api",
                    sourceUri = match.url,
                    sourceRevision = "d1a655e41123ee25d5b2179d7706be90cbd568b7",
                    retrievedAtMs = report.retrievedAtMs
                ),
                candidateLabel = match.title,
                candidateConfidence = 0.78,
                candidateRationale = "This community-maintained reference page lists compatible frequency/mode metadata. It is a research lead, not a decoded or verified identity."
            )
        }

    private fun frequencyVariants(frequencyMHz: Double): List<String> = listOf(
        "%.6f".format(Locale.US, frequencyMHz).trimEnd('0').trimEnd('.'),
        "%.4f".format(Locale.US, frequencyMHz).trimEnd('0').trimEnd('.'),
        "%.3f".format(Locale.US, frequencyMHz).trimEnd('0').trimEnd('.')
    ).distinct()

    private fun dedupe(matches: List<SigIdWikiMatch>): List<SigIdWikiMatch> =
        matches.groupBy { it.title + "|" + it.url }.values.map { group ->
            val first = group.first()
            first.copy(
                frequenciesMHz = group.flatMap { it.frequenciesMHz }.distinct(),
                modes = group.flatMap { it.modes }.distinct(),
                modulations = group.flatMap { it.modulations }.distinct()
            )
        }

    private fun normalizeTokens(values: List<String>): List<String> =
        values.flatMap { it.replace("/", ",").split(",") }
            .map { it.trim().uppercase(Locale.ROOT) }.filter { it.isNotBlank() }.distinct()

    private fun fetchApiJson(params: Map<String, String>): JSONObject {
        val query = params.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }
        val connection = URL("$API_URL?$query").openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", USER_AGENT)
        try {
            val status = connection.responseCode
            if (status == 429) throw IOException("SigID Wiki rate limit reached; wait before retrying.")
            if (status !in 200..299) throw IOException("SigID Wiki returned HTTP $status")
            val bytes = connection.inputStream.use { it.readNBytes(MAX_RESPONSE_BYTES + 1) }
            if (bytes.size > MAX_RESPONSE_BYTES) throw IOException("SigID Wiki response exceeded the size limit.")
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            if (json.has("error")) throw IOException("SigID Wiki API returned an error.")
            return json
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONArray?.doubleValues(): List<Double> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                val value = opt(index)
                val number = (value as? Number)?.toDouble() ?: (value as? String)?.toDoubleOrNull()
                if (number != null && number.isFinite()) add(number)
            }
        }
    }

    private fun JSONArray?.textValues(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                optString(index).trim().takeIf { it.isNotBlank() && it != "null" }?.let(::add)
            }
        }
    }
}
