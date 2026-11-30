package com.ghosttap.core

/**
 * Immutable snapshot of bytes obtained from a real transport or imported
 * capture. The original bytes are retained unchanged; rendering and parsing
 * always operate on defensive copies.
 */
class RawProtocolCapture(
    bytes: ByteArray,
    val source: String,
    val protocolId: String? = null,
    val capturedAtMillis: Long = System.currentTimeMillis()
) {
    private val original = bytes.copyOf()

    init {
        require(source.isNotBlank()) { "Capture source must be identified" }
        require(protocolId == null || protocolId.isNotBlank())
        require(capturedAtMillis >= 0L)
    }

    val byteCount: Int get() = original.size

    /** A defensive copy; callers cannot mutate the stored evidence. */
    fun bytes(): ByteArray = original.copyOf()

    /** Compact uppercase hex, with no inserted or omitted bytes. */
    fun fullHex(): String = original.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    /**
     * Conventional offset / hex / ASCII view. Non-printable bytes are shown
     * as dots. The ASCII column is an aid only; it never replaces raw bytes.
     */
    fun hexDump(bytesPerLine: Int = 16): String {
        require(bytesPerLine in 1..64) { "Bytes per line must be between 1 and 64" }
        if (original.isEmpty()) return "(empty capture)"

        val output = StringBuilder()
        var offset = 0
        while (offset < original.size) {
            val end = minOf(offset + bytesPerLine, original.size)
            val chunk = original.copyOfRange(offset, end)
            val hex = chunk.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
            val paddedHex = hex.padEnd(bytesPerLine * 3 - 1, ' ')
            val ascii = chunk.joinToString("") {
                val value = it.toInt() and 0xFF
                if (value in 0x20..0x7E) value.toChar().toString() else "."
            }
            if (output.isNotEmpty()) output.append('\n')
            output.append("%08X  %s  |%s|".format(offset, paddedHex, ascii))
            offset = end
        }
        return output.toString()
    }
}

/** Parsed interpretation travels alongside, never instead of, raw evidence. */
data class ProtocolCaptureAnalysis(
    val capture: RawProtocolCapture,
    val parsed: ProtocolParseResult?
)

/**
 * Apply the best evidence-matched parser while retaining the exact capture
 * for display, export, re-parsing, and independent verification.
 */
fun analyzeProtocolCapture(
    registry: ProtocolParserRegistry,
    evidence: Set<String>,
    capture: RawProtocolCapture
): ProtocolCaptureAnalysis = ProtocolCaptureAnalysis(
    capture = capture,
    parsed = registry.parseBest(evidence, capture.bytes())
)

/** Convenience entry point with Ghost Tap's built-in passive parsers. */
fun analyzeProtocolCapture(
    evidence: Set<String>,
    capture: RawProtocolCapture
): ProtocolCaptureAnalysis = analyzeProtocolCapture(
    registry = ProtocolParserRegistry(listOf(BerTlvProtocolParser())),
    evidence = evidence,
    capture = capture
)
