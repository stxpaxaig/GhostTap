package com.ghosttap.core.intel

/**
 * Conservative frequency/modulation heuristic ported from iNTERCEPT
 * utils/signal_guess.py at d1a655e41123ee25d5b2179d7706be90cbd568b7.
 * Every result is a HYPOTHESIS, never a protocol/device identity.
 */
enum class SignalGuessConfidence { LOW, MEDIUM, HIGH }

data class SignalAlternative(val label: String, val confidence: SignalGuessConfidence, val score: Int)

data class SignalGuessResult(
    val frequencyHz: Long, val modulation: String?, val bandwidthHz: Long?,
    val region: String, val primaryLabel: String, val confidence: SignalGuessConfidence,
    val alternatives: List<SignalAlternative>, val explanation: String,
    val tags: List<String>, val scores: Map<String, Int>
) {
    val confidenceValue: Double get() = when (confidence) {
        SignalGuessConfidence.LOW -> 0.35
        SignalGuessConfidence.MEDIUM -> 0.55
        SignalGuessConfidence.HIGH -> 0.70
    }
}

private data class SignalTypeDefinition(
    val label: String, val tags: List<String>, val description: String,
    val frequencyRanges: List<LongRange>, val modulationHints: List<String>,
    val bandwidthRange: LongRange?, val baseScore: Int,
    val burstType: Boolean, val regions: Set<String>
)

object InterceptSignalGuessEngine {
    const val SOURCE_REVISION = "d1a655e41123ee25d5b2179d7706be90cbd568b7"
    private val definitions = listOf(
        SignalTypeDefinition(
            label = "FM Broadcast Radio",
            tags = listOf("broadcast", "commercial", "wideband"),
            description = "Commercial FM radio station transmission",
            frequencyRanges = listOf(87500000L..108000000L),
            modulationHints = listOf("WFM", "FM", "WBFM"),
            bandwidthRange = 150000L..250000L,
            baseScore = 15, burstType = false,
            regions = setOf("UK/EU", "US", "GLOBAL")
        ),
        SignalTypeDefinition(
            label = "Airband (Civil Aviation Voice)",
            tags = listOf("aviation", "voice", "aeronautical"),
            description = "Civil aviation voice communications",
            frequencyRanges = listOf(118000000L..137000000L),
            modulationHints = listOf("AM", "A3E"),
            bandwidthRange = 6000L..10000L,
            baseScore = 15, burstType = false,
            regions = setOf("UK/EU", "US", "GLOBAL")
        ),
        SignalTypeDefinition(
            label = "ISM Device (433 MHz)",
            tags = listOf("ism", "short-range", "telemetry", "consumer"),
            description = "Industrial, Scientific, Medical band device",
            frequencyRanges = listOf(433050000L..434790000L),
            modulationHints = listOf("OOK", "ASK", "FSK", "NFM", "FM"),
            bandwidthRange = 10000L..50000L,
            baseScore = 12, burstType = true,
            regions = setOf("UK/EU")
        ),
        SignalTypeDefinition(
            label = "ISM Device (315 MHz)",
            tags = listOf("ism", "short-range", "telemetry", "consumer"),
            description = "Industrial, Scientific, Medical band device (US)",
            frequencyRanges = listOf(315000000L..316000000L),
            modulationHints = listOf("OOK", "ASK", "FSK"),
            bandwidthRange = 10000L..50000L,
            baseScore = 12, burstType = true,
            regions = setOf("US")
        ),
        SignalTypeDefinition(
            label = "ISM Device (868 MHz)",
            tags = listOf("ism", "short-range", "telemetry", "iot"),
            description = "868 MHz ISM band device (LoRa, sensors, IoT)",
            frequencyRanges = listOf(868000000L..868600000L, 869400000L..869650000L),
            modulationHints = listOf("FSK", "GFSK", "LoRa", "OOK", "NFM"),
            bandwidthRange = 10000L..150000L,
            baseScore = 12, burstType = true,
            regions = setOf("UK/EU")
        ),
        SignalTypeDefinition(
            label = "ISM Device (915 MHz)",
            tags = listOf("ism", "short-range", "telemetry", "iot"),
            description = "915 MHz ISM band device (US/Americas)",
            frequencyRanges = listOf(902000000L..928000000L),
            modulationHints = listOf("FSK", "GFSK", "LoRa", "OOK", "NFM", "FHSS"),
            bandwidthRange = 10000L..500000L,
            baseScore = 12, burstType = true,
            regions = setOf("US")
        ),
        SignalTypeDefinition(
            label = "ISM Device (2.4 GHz)",
            tags = listOf("ism", "wifi", "bluetooth", "wireless"),
            description = "2.4 GHz ISM band (WiFi, Bluetooth, wireless devices)",
            frequencyRanges = listOf(2400000000L..2483500000L),
            modulationHints = listOf("OFDM", "DSSS", "FHSS", "GFSK", "WiFi", "BT"),
            bandwidthRange = 1000000L..40000000L,
            baseScore = 10, burstType = false,
            regions = setOf("UK/EU", "US", "GLOBAL")
        ),
        SignalTypeDefinition(
            label = "ISM Device (5.8 GHz)",
            tags = listOf("ism", "wifi", "wireless", "video"),
            description = "5.8 GHz ISM band (WiFi, video links, wireless devices)",
            frequencyRanges = listOf(5725000000L..5875000000L),
            modulationHints = listOf("OFDM", "WiFi"),
            bandwidthRange = 10000000L..80000000L,
            baseScore = 10, burstType = false,
            regions = setOf("UK/EU", "US", "GLOBAL")
        ),
        SignalTypeDefinition(
            label = "TPMS / Vehicle Telemetry",
            tags = listOf("telemetry", "automotive", "burst", "tpms"),
            description = "Tire pressure monitoring or similar vehicle telemetry",
            frequencyRanges = listOf(314900000L..315100000L, 433800000L..434000000L, 433900000L..433940000L),
            modulationHints = listOf("OOK", "ASK", "FSK", "NFM"),
            bandwidthRange = 10000L..40000L,
            baseScore = 10, burstType = true,
            regions = setOf("UK/EU", "US")
        ),
        SignalTypeDefinition(
            label = "Cellular / Mobile Network",
            tags = listOf("cellular", "lte", "mobile", "wideband"),
            description = "Mobile network transmission (2G/3G/4G/5G)",
            frequencyRanges = listOf(791000000L..862000000L, 880000000L..960000000L, 1710000000L..1880000000L, 1920000000L..2170000000L, 2500000000L..2690000000L, 698000000L..756000000L, 824000000L..894000000L, 1850000000L..1995000000L),
            modulationHints = listOf("OFDM", "QAM", "LTE", "4G", "5G", "GSM", "UMTS"),
            bandwidthRange = 200000L..20000000L,
            baseScore = 8, burstType = false,
            regions = setOf("UK/EU", "US", "GLOBAL")
        ),
        SignalTypeDefinition(
            label = "PMR446 Radio",
            tags = listOf("pmr", "voice", "handheld", "license-free"),
            description = "License-free handheld radio communications",
            frequencyRanges = listOf(446000000L..446200000L),
            modulationHints = listOf("NFM", "FM", "DPMR", "dPMR"),
            bandwidthRange = 6250L..12500L,
            baseScore = 14, burstType = false,
            regions = setOf("UK/EU")
        ),
        SignalTypeDefinition(
            label = "Marine VHF Radio",
            tags = listOf("marine", "maritime", "voice", "nautical"),
            description = "Marine VHF voice communications",
            frequencyRanges = listOf(156000000L..162025000L),
            modulationHints = listOf("NFM", "FM"),
            bandwidthRange = 12500L..25000L,
            baseScore = 14, burstType = false,
            regions = setOf("UK/EU", "US", "GLOBAL")
        ),
        SignalTypeDefinition(
            label = "Amateur Radio (2m)",
            tags = listOf("amateur", "ham", "voice", "vhf"),
            description = "Amateur radio 2-meter band",
            frequencyRanges = listOf(144000000L..148000000L),
            modulationHints = listOf("NFM", "FM", "SSB", "USB", "LSB", "CW"),
            bandwidthRange = 2400L..15000L,
            baseScore = 12, burstType = false,
            regions = setOf("UK/EU", "US", "GLOBAL")
        ),
        SignalTypeDefinition(
            label = "Amateur Radio (70cm)",
            tags = listOf("amateur", "ham", "voice", "uhf"),
            description = "Amateur radio 70-centimeter band",
            frequencyRanges = listOf(430000000L..440000000L),
            modulationHints = listOf("NFM", "FM", "SSB", "USB", "LSB", "CW", "D-STAR", "DMR"),
            bandwidthRange = 2400L..15000L,
            baseScore = 12, burstType = false,
            regions = setOf("UK/EU", "US", "GLOBAL")
        ),
        SignalTypeDefinition(
            label = "DECT Cordless Phone",
            tags = listOf("dect", "cordless", "telephony", "consumer"),
            description = "Digital Enhanced Cordless Telecommunications",
            frequencyRanges = listOf(1880000000L..1900000000L, 1920000000L..1930000000L),
            modulationHints = listOf("GFSK", "DECT"),
            bandwidthRange = 1728000L..1728000L,
            baseScore = 12, burstType = false,
            regions = setOf("UK/EU", "US")
        ),
        SignalTypeDefinition(
            label = "DAB Digital Radio",
            tags = listOf("broadcast", "digital", "dab", "wideband"),
            description = "Digital Audio Broadcasting radio",
            frequencyRanges = listOf(174000000L..240000000L),
            modulationHints = listOf("OFDM", "DAB", "DAB+"),
            bandwidthRange = 1500000L..1600000L,
            baseScore = 14, burstType = false,
            regions = setOf("UK/EU")
        ),
        SignalTypeDefinition(
            label = "Pager Network",
            tags = listOf("pager", "pocsag", "flex", "messaging"),
            description = "Paging network transmission (POCSAG/FLEX)",
            frequencyRanges = listOf(153000000L..154000000L, 466000000L..467000000L, 929000000L..932000000L),
            modulationHints = listOf("FSK", "POCSAG", "FLEX"),
            bandwidthRange = 12500L..25000L,
            baseScore = 13, burstType = false,
            regions = setOf("UK/EU", "US")
        ),
        SignalTypeDefinition(
            label = "Weather Satellite (NOAA)",
            tags = listOf("satellite", "weather", "apt", "noaa"),
            description = "NOAA weather satellite APT transmission",
            frequencyRanges = listOf(137000000L..138000000L),
            modulationHints = listOf("APT", "FM", "NFM"),
            bandwidthRange = 34000L..40000L,
            baseScore = 14, burstType = false,
            regions = setOf("GLOBAL")
        ),
        SignalTypeDefinition(
            label = "ADS-B Aircraft Tracking",
            tags = listOf("aviation", "adsb", "surveillance", "tracking"),
            description = "Automatic Dependent Surveillance-Broadcast",
            frequencyRanges = listOf(1090000000L..1090000000L),
            modulationHints = listOf("PPM", "ADSB"),
            bandwidthRange = 1000000L..2000000L,
            baseScore = 15, burstType = true,
            regions = setOf("GLOBAL")
        ),
        SignalTypeDefinition(
            label = "Remote Control / Key Fob",
            tags = listOf("remote", "keyfob", "automotive", "burst", "ism"),
            description = "Wireless remote control or vehicle key fob",
            frequencyRanges = listOf(314900000L..315100000L, 433050000L..434790000L, 867000000L..869000000L),
            modulationHints = listOf("OOK", "ASK", "FSK", "rolling"),
            bandwidthRange = 10000L..50000L,
            baseScore = 10, burstType = true,
            regions = setOf("UK/EU", "US")
        )
    )

    fun guess(
        frequencyHz: Long, modulation: String? = null, bandwidthHz: Long? = null,
        durationMs: Long? = null, repetitionCount: Int? = null, region: String = "US"
    ): SignalGuessResult {
        require(frequencyHz in 1L..100_000_000_000L) { "Frequency must be between 1 Hz and 100 GHz." }
        require(bandwidthHz == null || bandwidthHz > 0L) { "Bandwidth must be positive." }
        require(durationMs == null || durationMs >= 0L) { "Duration cannot be negative." }
        require(repetitionCount == null || repetitionCount >= 0) { "Repetition count cannot be negative." }
        val normalizedRegion = normalizeRegion(region)
        val mod = modulation?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
        val scores = linkedMapOf<String, Int>()
        val matched = linkedMapOf<String, SignalTypeDefinition>()
        definitions.forEach { definition ->
            if (normalizedRegion !in definition.regions && "GLOBAL" !in definition.regions) return@forEach
            if (definition.frequencyRanges.none { frequencyHz in it }) return@forEach
            var score = definition.baseScore
            if (mod != null && definition.modulationHints.any { it.uppercase() in mod || mod in it.uppercase() }) score += 5
            val range = definition.bandwidthRange
            if (bandwidthHz != null && range != null) {
                when {
                    bandwidthHz in range -> score += 4
                    bandwidthHz < range.first / 2L || bandwidthHz > range.last * 2L -> score -= 3
                }
            }
            if (definition.burstType) {
                if (durationMs != null && durationMs < 1000L) score += 3
                if (repetitionCount != null && repetitionCount >= 2) score += 2
            }
            score = maxOf(0, score)
            if (score > 0) { scores[definition.label] = score; matched[definition.label] = definition }
        }
        if (scores.isEmpty()) {
            val freqMhz = frequencyHz / 1_000_000.0
            val explanation = if (mod != null) {
                "The signal at %.3f MHz with %s modulation is not matched by this heuristic's current allocation table for %s. This does not mean the frequency is unused.".format(freqMhz, mod, normalizedRegion)
            } else {
                "The signal at %.3f MHz is not matched by this heuristic's current allocation table for %s. This does not mean the frequency is unused; additional measurements may help.".format(freqMhz, normalizedRegion)
            }
            return SignalGuessResult(frequencyHz, mod, bandwidthHz, normalizedRegion, "Unknown Signal",
                SignalGuessConfidence.LOW, emptyList(), explanation, listOf("unknown"), emptyMap())
        }
        val sorted = scores.entries.sortedByDescending { it.value }
        val primary = sorted.first()
        val confidence = calculateConfidence(primary.value, sorted, mod, bandwidthHz)
        val alternatives = sorted.drop(1).take(3).map { entry ->
            SignalAlternative(entry.key, alternativeConfidence(entry.value, primary.value, confidence), entry.value)
        }
        val definition = matched.getValue(primary.key)
        return SignalGuessResult(
            frequencyHz, mod, bandwidthHz, normalizedRegion, primary.key, confidence, alternatives,
            buildExplanation(definition, confidence, frequencyHz, mod, bandwidthHz, durationMs, repetitionCount),
            definition.tags, scores.toMap()
        )
    }

    fun frequencyAllocations(frequencyHz: Long, region: String = "US"): List<String> {
        require(frequencyHz > 0L)
        val normalizedRegion = normalizeRegion(region)
        return definitions.filter { definition ->
            (normalizedRegion in definition.regions || "GLOBAL" in definition.regions) &&
                definition.frequencyRanges.any { frequencyHz in it }
        }.map { it.label }
    }

    private fun normalizeRegion(region: String): String = when (region.trim().uppercase()) {
        "US", "USA", "UNITED STATES" -> "US"
        "UK/EU", "EU", "UK", "EUROPE" -> "UK/EU"
        else -> "GLOBAL"
    }

    private fun calculateConfidence(
        primaryScore: Int, sorted: List<Map.Entry<String, Int>>,
        modulation: String?, bandwidthHz: Long?
    ): SignalGuessConfidence {
        if (sorted.size == 1) return when {
            primaryScore >= 18 && (modulation != null || bandwidthHz != null) -> SignalGuessConfidence.HIGH
            primaryScore >= 14 -> SignalGuessConfidence.MEDIUM
            else -> SignalGuessConfidence.LOW
        }
        val margin = primaryScore - sorted[1].value
        return when {
            primaryScore >= 18 && margin >= 5 -> SignalGuessConfidence.HIGH
            (primaryScore >= 14 && margin >= 3) || (primaryScore >= 12 && margin >= 2) -> SignalGuessConfidence.MEDIUM
            else -> SignalGuessConfidence.LOW
        }
    }

    private fun alternativeConfidence(
        alternativeScore: Int, primaryScore: Int, primary: SignalGuessConfidence
    ): SignalGuessConfidence {
        val ratio = if (primaryScore > 0) alternativeScore.toDouble() / primaryScore else 0.0
        return when {
            ratio >= 0.9 -> if (primary == SignalGuessConfidence.HIGH) SignalGuessConfidence.MEDIUM else primary
            ratio >= 0.7 -> if (primary == SignalGuessConfidence.HIGH) SignalGuessConfidence.MEDIUM else SignalGuessConfidence.LOW
            else -> SignalGuessConfidence.LOW
        }
    }

    private fun buildExplanation(
        definition: SignalTypeDefinition, confidence: SignalGuessConfidence,
        frequencyHz: Long, modulation: String?, bandwidthHz: Long?,
        durationMs: Long?, repetitionCount: Int?
    ): String {
        val frequencyMhz = frequencyHz / 1_000_000.0
        val lead = when (confidence) {
            SignalGuessConfidence.HIGH -> "is consistent with"
            SignalGuessConfidence.MEDIUM -> "could indicate"
            SignalGuessConfidence.LOW -> "may be associated with"
        }
        val details = mutableListOf<String>()
        modulation?.let { details += "$it modulation" }
        bandwidthHz?.let { details += "~%.1f kHz bandwidth".format(it / 1000.0) }
        if (durationMs != null && durationMs < 1000L) details += "short-burst pattern"
        if (repetitionCount != null && repetitionCount >= 3) details += "repeated transmission"
        return buildString {
            append("Frequency of %.3f MHz %s %s.".format(frequencyMhz, lead, definition.description.lowercase()))
            if (details.isNotEmpty()) append(" Observed characteristics: ").append(details.joinToString(", ")).append(".")
            append(" This is a frequency-based hypothesis, not a decoded or verified device identity.")
        }
    }
}
