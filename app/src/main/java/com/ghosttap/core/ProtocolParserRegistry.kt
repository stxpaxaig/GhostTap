package com.ghosttap.core

/**
 * Shared parser contract inspired by mature protocol-plugin architectures.
 *
 * Parsers consume bytes already obtained through an explicit transport. They
 * never open radios, discover devices, or transmit commands themselves.
 * Optional readers may perform bounded, read-only acquisition through a
 * caller-owned session. Mutating operations are intentionally out of scope.
 */
enum class ParserSafetyClass {
    PASSIVE_DECODE,
    BOUNDED_READ_ONLY
}

data class ProtocolEvidence(
    val protocolId: String,
    val source: String,
    val confidence: Float = 1.0f
) {
    init {
        require(protocolId.isNotBlank())
        require(source.isNotBlank())
        require(confidence in 0.0f..1.0f)
    }
}

data class ParserVerification(
    val accepted: Boolean,
    val confidence: Float,
    val reason: String
) {
    init {
        require(confidence in 0.0f..1.0f)
        require(reason.isNotBlank())
    }
}

data class ParsedField(
    val key: String,
    val value: String,
    val source: String,
    val sensitive: Boolean = false
) {
    init {
        require(key.isNotBlank())
        require(source.isNotBlank())
    }
}

data class ProtocolParseResult(
    val parserId: String,
    val protocolId: String,
    val fields: List<ParsedField>,
    val warnings: List<String> = emptyList(),
    val confidence: Float
) {
    init {
        require(parserId.isNotBlank())
        require(protocolId.isNotBlank())
        require(confidence in 0.0f..1.0f)
    }
}

/** A read-only acquisition hook; the transport/session is owned by caller. */
fun interface ReadOnlyProtocolReader {
    fun read(session: Any, request: ReadOnlyReadRequest): ByteArray
}

data class ReadOnlyReadRequest(
    val operationId: String,
    val maxResponseBytes: Int = 4096,
    val timeoutMillis: Int = 3000
) {
    init {
        require(operationId.isNotBlank())
        require(maxResponseBytes in 1..65536)
        require(timeoutMillis in 1..30000)
    }
}

/**
 * A protocol plugin. matchScore is based only on supplied evidence;
 * verify/parse operate only on the payload the caller supplies.
 */
interface ProtocolParser {
    val id: String
    val protocolId: String
    val safetyClass: ParserSafetyClass
    val readOnlyReader: ReadOnlyProtocolReader? get() = null

    /** 0 means no match; 1..100 ranks evidence strength. */
    fun matchScore(evidence: Set<String>): Int

    fun verify(payload: ByteArray): ParserVerification

    /** Return null when verification fails or the payload is unsupported. */
    fun parse(payload: ByteArray): ProtocolParseResult?
}

class ProtocolParserRegistry(parsers: Iterable<ProtocolParser> = emptyList()) {
    private val entries = linkedMapOf<String, ProtocolParser>()

    init {
        parsers.forEach(::register)
    }

    @Synchronized
    fun register(parser: ProtocolParser) {
        require(parser.id.isNotBlank())
        require(parser.protocolId.isNotBlank())
        require(parser.id !in entries) { "Parser already registered: ${parser.id}" }
        entries[parser.id] = parser
    }

    @Synchronized
    fun unregister(parserId: String): Boolean = entries.remove(parserId) != null

    @Synchronized
    fun all(): List<ProtocolParser> = entries.values.toList()

    @Synchronized
    fun candidates(evidence: Set<String>): List<ProtocolParser> =
        entries.values
            .map { it to it.matchScore(evidence).coerceIn(0, 100) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<ProtocolParser, Int>> { it.second }
                .thenBy { it.first.id })
            .map { it.first }

    fun parseBest(evidence: Set<String>, payload: ByteArray): ProtocolParseResult? {
        for (parser in candidates(evidence)) {
            val verification = parser.verify(payload)
            if (!verification.accepted) continue
            val parsed = parser.parse(payload) ?: continue
            return parsed.copy(
                confidence = minOf(parsed.confidence, verification.confidence)
            )
        }
        return null
    }
}
