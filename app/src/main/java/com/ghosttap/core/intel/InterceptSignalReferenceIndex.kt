package com.ghosttap.core.intel

import android.content.Context
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.WorldEncounter
import com.ghosttap.core.vnic.WorldEncounterRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** One entry from the curated iNTERCEPT offline signal-reference dataset. */
data class InterceptSignalReference(
    val id: String,
    val name: String,
    val description: String,
    val categories: List<String>,
    val frequencyRanges: List<SignalFrequencyRange>,
    val modulations: List<String>,
    val regions: List<String>,
    val referenceUrl: String?
)

data class SignalFrequencyRange(val minHz: Long, val maxHz: Long) {
    init {
        require(minHz >= 0L && maxHz >= minHz)
    }

    fun contains(frequencyHz: Long): Boolean = frequencyHz in minHz..maxHz
}

data class InterceptSignalMatch(
    val reference: InterceptSignalReference,
    val confidence: Double,
    val matchedBy: List<String>
)

/**
 * Offline reference provider derived from iNTERCEPT's 594-entry signals.json.
 *
 * This bundled subset is intentionally limited to public/consumer/amateur/
 * weather/aviation/maritime/satellite/ISM reference categories. A match is a
 * REFERENCE-grade lead, never an observation, identity confirmation, decoder
 * result, or proof that a transmitter is present.
 */
object InterceptSignalReferenceIndex {
    const val SOURCE_REPOSITORY = "https://github.com/smittix/intercept"
    const val SOURCE_COMMIT = "d1a655e41123ee25d5b2179d7706be90cbd568b7"
    const val SOURCE_FILE = "data/signals.json"
    const val SOURCE_LICENSE = "Apache-2.0"
    private const val ASSET_PATH = "intercept/signals-public.json"

    @Volatile private var cached: List<InterceptSignalReference>? = null

    fun load(context: Context): List<InterceptSignalReference> {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: context.applicationContext.assets.open(ASSET_PATH).bufferedReader().use {
                parse(it.readText())
            }.also { cached = it }
        }
    }

    internal fun parse(json: String): List<InterceptSignalReference> {
        val root = JSONArray(json)
        val out = ArrayList<InterceptSignalReference>(root.length())
        for (index in 0 until root.length()) {
            val item = root.optJSONObject(index) ?: continue
            val id = item.optString("id").trim()
            val name = item.optString("name").trim()
            if (id.isBlank() || name.isBlank()) continue
            val ranges = item.optJSONArray("frequency_ranges").toStringArrayObjects().mapNotNull { range ->
                val min = range.optLong("min_hz", -1L)
                val max = range.optLong("max_hz", -1L)
                if (min >= 0L && max >= min) SignalFrequencyRange(min, max) else null
            }
            out += InterceptSignalReference(
                id = id,
                name = name,
                description = item.optString("description"),
                categories = item.optJSONArray("categories").toStringArray(),
                frequencyRanges = ranges,
                modulations = item.optJSONArray("modulations").stringValues(),
                regions = item.optJSONArray("regions").stringValues(),
                referenceUrl = item.optString("sigidwiki_url").takeIf { it.startsWith("https://") }
            )
        }
        return out
    }

    fun match(
        entries: List<InterceptSignalReference>,
        frequencyHz: Long? = null,
        modulation: String? = null,
        query: String? = null,
        limit: Int = 8
    ): List<InterceptSignalMatch> {
        val normalizedModulation = modulation?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
        val terms = query.orEmpty().lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }
            .distinct()
        if (frequencyHz == null && normalizedModulation == null && terms.isEmpty()) return emptyList()
        if (frequencyHz != null && frequencyHz <= 0L) return emptyList()

        return entries.mapNotNull { entry ->
            val frequencyMatch = frequencyHz != null && entry.frequencyRanges.any { it.contains(frequencyHz) }
            if (frequencyHz != null && !frequencyMatch) return@mapNotNull null
            val modulationMatch = normalizedModulation != null &&
                entry.modulations.any { it.equals(normalizedModulation, ignoreCase = true) }
            val searchable = (entry.name + " " + entry.description + " " + entry.categories.joinToString(" "))
                .lowercase(Locale.ROOT)
            val matchedTerms = terms.filter { searchable.contains(it) }
            if (terms.isNotEmpty() && matchedTerms.isEmpty() && frequencyHz == null && !modulationMatch) {
                return@mapNotNull null
            }
            if (normalizedModulation != null && !modulationMatch && frequencyHz == null && terms.isEmpty()) {
                return@mapNotNull null
            }

            val matchedBy = buildList {
                if (frequencyMatch) add("frequency")
                if (modulationMatch) add("modulation")
                if (matchedTerms.isNotEmpty()) add("reference text")
            }
            val textCoverage = if (terms.isEmpty()) 0.0 else matchedTerms.size.toDouble() / terms.size
            val score = when {
                frequencyMatch -> 0.72 + (if (modulationMatch) 0.15 else 0.0) +
                    (if (matchedTerms.isNotEmpty()) 0.08 * textCoverage else 0.0)
                modulationMatch && matchedTerms.isNotEmpty() -> 0.48 + 0.12 * textCoverage
                modulationMatch -> 0.45
                else -> 0.55 + 0.30 * textCoverage
            }.coerceIn(0.0, 0.99)
            InterceptSignalMatch(entry, score, matchedBy)
        }.sortedWith(compareByDescending<InterceptSignalMatch> { it.confidence }.thenBy { it.reference.name })
            .take(limit.coerceIn(1, 20))
    }

    fun lookup(
        context: Context,
        targetId: String,
        frequencyHz: Long? = null,
        modulation: String? = null,
        query: String? = null,
        limit: Int = 8
    ): List<InterceptSignalMatch> {
        val matches = match(load(context), frequencyHz, modulation, query, limit)
        recordMatches(targetId, frequencyHz, modulation, matches)
        return matches
    }

    /** Publish reference leads into the existing encounter registry; never promote identity. */
    fun recordMatches(
        targetId: String,
        frequencyHz: Long?,
        modulation: String?,
        matches: List<InterceptSignalMatch>
    ): WorldEncounter? {
        if (matches.isEmpty()) return WorldEncounterRegistry.get(targetId)
        var encounter: WorldEncounter? = null
        matches.forEach { match ->
            val ref = match.reference
            val evidence = WorldEvidence(
                channel = WorldChannel.REPOSITORY,
                grade = WorldEvidenceGrade.REFERENCE,
                sourceId = "intercept.signal-reference",
                summary = "Offline catalog lead: ${ref.name}. This is a reference match only; no RF signal was captured or decoded.",
                fingerprint = "intercept:${ref.id}:${frequencyHz ?: 0L}:${modulation.orEmpty()}",
                confidence = match.confidence,
                metadata = mapOf(
                    "source_repository" to SOURCE_REPOSITORY,
                    "source_commit" to SOURCE_COMMIT,
                    "source_file" to SOURCE_FILE,
                    "license" to SOURCE_LICENSE,
                    "reference_id" to ref.id,
                    "reference_url" to (ref.referenceUrl ?: ""),
                    "frequency_hz" to (frequencyHz?.toString() ?: ""),
                    "modulation" to (modulation ?: ""),
                    "matched_by" to match.matchedBy.joinToString(",")
                )
            )
            encounter = WorldEncounterRegistry.observe(
                targetId = targetId,
                domain = WorldDomain.PROTOCOL,
                evidence = evidence,
                candidateLabel = ref.name,
                candidateConfidence = match.confidence,
                candidateRationale = "Matched an offline iNTERCEPT signal-reference entry by ${match.matchedBy.joinToString(", ")}. Reference evidence is not proof of the current signal's identity."
            )
        }
        return encounter
    }

    internal fun clearCacheForTests() {
        cached = null
    }

    private fun JSONArray?.stringValues(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
    }

    private fun JSONArray?.toStringArrayObjects(): List<JSONObject> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it) }
    }
}
