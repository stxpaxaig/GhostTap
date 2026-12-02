package com.ghosttap.core

data class SignalParsedField(val name: String, val value: String)

data class SignalProtocolParseResult(
    val parserId: String,
    val protocolId: String,
    val confidence: Float,
    val fields: List<SignalParsedField>,
    val warnings: List<String> = emptyList()
) {
    init {
        require(parserId.isNotBlank())
        require(protocolId.isNotBlank())
        require(confidence in 0.0f..1.0f)
    }
}

/** Passive decoder contract for pulse/timing captures. */
interface SignalProtocolParser {
    val id: String
    val protocolId: String
    fun matchScore(capture: RawSignalCapture): Int
    fun verify(capture: RawSignalCapture): ParserVerification
    fun parse(capture: RawSignalCapture): SignalProtocolParseResult?
}

class SignalProtocolParserRegistry(initial: Iterable<SignalProtocolParser> = emptyList()) {
    private val parsers = linkedMapOf<String, SignalProtocolParser>()

    init { initial.forEach(::register) }

    @Synchronized
    fun register(parser: SignalProtocolParser) {
        require(parser.id.isNotBlank() && parser.protocolId.isNotBlank())
        require(parser.id !in parsers) { "Signal parser already registered: ${parser.id}" }
        parsers[parser.id] = parser
    }

    @Synchronized
    fun all(): List<SignalProtocolParser> = parsers.values.toList()

    fun parseBest(capture: RawSignalCapture): SignalProtocolParseResult? {
        val candidates = synchronized(this) {
            parsers.values.map { it to it.matchScore(capture).coerceIn(0, 100) }
                .filter { it.second > 0 }
                .sortedWith(compareByDescending<Pair<SignalProtocolParser, Int>> { it.second }
                    .thenBy { it.first.id })
                .map { it.first }
        }
        for (parser in candidates) {
            val verification = parser.verify(capture)
            if (!verification.accepted) continue
            val parsed = parser.parse(capture) ?: continue
            return parsed.copy(confidence = minOf(parsed.confidence, verification.confidence))
        }
        return null
    }
}

class NecInfraredSignalParser : SignalProtocolParser {
    override val id = "infrared.nec"
    override val protocolId = "NEC"

    override fun matchScore(capture: RawSignalCapture): Int =
        if (capture.signalKind == RawSignalCapture.SignalKind.INFRARED) 50 else 0

    override fun verify(capture: RawSignalCapture): ParserVerification {
        val decoded = decodeNecInfrared(capture)
        return ParserVerification(
            accepted = decoded != null,
            confidence = decoded?.confidence ?: 0.0f,
            reason = decoded?.explanation ?: "Timing does not validate as a NEC frame."
        )
    }

    override fun parse(capture: RawSignalCapture): SignalProtocolParseResult? {
        val decoded = decodeNecInfrared(capture) ?: return null
        return SignalProtocolParseResult(
            parserId = id,
            protocolId = protocolId,
            confidence = decoded.confidence,
            fields = if (decoded.repeatFrame) {
                listOf(SignalParsedField("frame", "repeat"))
            } else {
                listOf(
                    SignalParsedField("address", decoded.addressHex),
                    SignalParsedField("command", decoded.commandHex),
                    SignalParsedField("frame", "standard NEC")
                )
            },
            warnings = listOf("Decoded from timing evidence; no device identity or action success is inferred.")
        )
    }
}

class Samsung32SignalParser : SignalProtocolParser {
    override val id = "infrared.samsung32"
    override val protocolId = "Samsung32"

    override fun matchScore(capture: RawSignalCapture): Int =
        if (capture.signalKind == RawSignalCapture.SignalKind.INFRARED) 58 else 0

    override fun verify(capture: RawSignalCapture): ParserVerification {
        val decoded = decodeSamsung32(capture)
        return ParserVerification(decoded != null, decoded?.confidence ?: 0.0f,
            decoded?.explanation ?: "Timing does not validate as a Samsung32 frame.")
    }

    override fun parse(capture: RawSignalCapture): SignalProtocolParseResult? {
        val d = decodeSamsung32(capture) ?: return null
        return SignalProtocolParseResult(
            id, protocolId, d.confidence,
            listOf(SignalParsedField("address", d.addressHex), SignalParsedField("command", d.commandHex)),
            listOf("Passive timing decode only; no device identity or action success is inferred.")
        )
    }
}

class SonySircSignalParser : SignalProtocolParser {
    override val id = "infrared.sony-sirc"
    override val protocolId = "Sony SIRC"

    override fun matchScore(capture: RawSignalCapture): Int =
        if (capture.signalKind == RawSignalCapture.SignalKind.INFRARED) 55 else 0

    override fun verify(capture: RawSignalCapture): ParserVerification {
        val decoded = decodeSonySirc(capture)
        return ParserVerification(
            accepted = decoded != null,
            confidence = decoded?.confidence ?: 0.0f,
            reason = decoded?.explanation ?: "Timing does not validate as a Sony SIRC frame."
        )
    }

    override fun parse(capture: RawSignalCapture): SignalProtocolParseResult? {
        val decoded = decodeSonySirc(capture) ?: return null
        val fields = mutableListOf(
            SignalParsedField("bit_count", decoded.bitCount.toString()),
            SignalParsedField("command", decoded.commandHex),
            SignalParsedField("address", decoded.addressHex)
        )
        decoded.extendedAddressHex?.let { fields += SignalParsedField("extended_address", it) }
        return SignalProtocolParseResult(
            parserId = id,
            protocolId = protocolId,
            confidence = decoded.confidence,
            fields = fields,
            warnings = listOf("Passive timing decode only; no device identity or action success is inferred.")
        )
    }
}

object BuiltInSignalParsers {
    fun createRegistry(): SignalProtocolParserRegistry =
        SignalProtocolParserRegistry(listOf(NecInfraredSignalParser(), SonySircSignalParser(), Samsung32SignalParser()))
}
