package com.ghosttap.core

/**
 * Passive BER-TLV decoder for EMV/ISO 7816 captures.
 *
 * It only interprets bytes already acquired by another component. It does
 * not send APDUs, access payment credentials, or infer issuer authorization.
 * RawProtocolCapture remains the source of truth for the original bytes.
 */
class BerTlvProtocolParser : ProtocolParser {
    override val id: String = "ber-tlv"
    override val protocolId: String = "ber-tlv"
    override val safetyClass: ParserSafetyClass = ParserSafetyClass.PASSIVE_DECODE

    override fun matchScore(evidence: Set<String>): Int = when {
        "emv" in evidence || "emv-apdu" in evidence -> 100
        "iso7816" in evidence -> 90
        "ber-tlv" in evidence -> 85
        else -> 0
    }

    override fun verify(payload: ByteArray): ParserVerification {
        val parsed = runCatching { decode(payload) }.getOrNull()
        return ParserVerification(
            accepted = parsed != null && parsed.isNotEmpty(),
            confidence = if (parsed != null && parsed.isNotEmpty()) 0.99f else 0.0f,
            reason = if (parsed != null && parsed.isNotEmpty())
                "Well-formed BER-TLV structure" else "Payload is not a supported complete BER-TLV structure"
        )
    }

    override fun parse(payload: ByteArray): ProtocolParseResult? {
        val fields = runCatching { decode(payload) }.getOrNull() ?: return null
        if (fields.isEmpty()) return null
        return ProtocolParseResult(
            parserId = id,
            protocolId = protocolId,
            fields = fields,
            warnings = listOf(
                "Values are raw TLV bytes; semantic meaning depends on the tag definition.",
                "This decode does not establish card authenticity or issuer authorization."
            ),
            confidence = 0.99f
        )
    }

    private data class Node(val tag: String, val value: ByteArray, val constructed: Boolean)

    private fun decode(payload: ByteArray): List<ParsedField>? {
        if (payload.isEmpty() || payload.size > MAX_CAPTURE_BYTES) return null
        val fields = mutableListOf<ParsedField>()
        if (!decodeRange(payload, 0, payload.size, 0, fields)) return null
        return fields
    }

    private fun decodeRange(
        bytes: ByteArray,
        start: Int,
        end: Int,
        depth: Int,
        output: MutableList<ParsedField>
    ): Boolean {
        if (depth > MAX_DEPTH || start !in 0..end || end > bytes.size) return false
        var offset = start
        while (offset < end) {
            if (output.size >= MAX_FIELDS) return false
            val node = readNode(bytes, offset, end) ?: return false
            val valueHex = node.value.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
            output += ParsedField(
                key = "tag.${node.tag}",
                value = valueHex,
                source = if (node.constructed) "BER-TLV constructed value" else "BER-TLV primitive value"
            )
            val valueStart = node.valueOffset
            val valueEnd = valueStart + node.value.size
            if (node.constructed && !decodeRange(bytes, valueStart, valueEnd, depth + 1, output)) {
                return false
            }
            offset = valueEnd
        }
        return offset == end
    }

    private data class ReadNode(
        val tag: String,
        val value: ByteArray,
        val valueOffset: Int,
        val constructed: Boolean
    )

    private fun readNode(bytes: ByteArray, start: Int, end: Int): ReadNode? {
        var offset = start
        if (offset >= end) return null
        val first = bytes[offset++].toInt() and 0xFF
        val tagBytes = mutableListOf(first)
        if ((first and 0x1F) == 0x1F) {
            var continued: Boolean
            do {
                if (offset >= end || tagBytes.size >= MAX_TAG_BYTES) return null
                val next = bytes[offset++].toInt() and 0xFF
                tagBytes += next
                continued = (next and 0x80) != 0
            } while (continued)
        }
        if (offset >= end) return null
        val firstLength = bytes[offset++].toInt() and 0xFF
        val length = when {
            firstLength < 0x80 -> firstLength
            firstLength == 0x80 -> return null // Indefinite length is not accepted.
            else -> {
                val count = firstLength and 0x7F
                if (count !in 1..3 || offset + count > end) return null
                var result = 0
                repeat(count) {
                    result = (result shl 8) or (bytes[offset++].toInt() and 0xFF)
                }
                if (result < 0x80) return null // Reject non-minimal long-form lengths.
                result
            }
        }
        if (length < 0 || offset + length > end) return null
        val value = bytes.copyOfRange(offset, offset + length)
        return ReadNode(
            tag = tagBytes.joinToString("") { "%02X".format(it) },
            value = value,
            valueOffset = offset,
            constructed = (first and 0x20) != 0
        )
    }

    private companion object {
        const val MAX_CAPTURE_BYTES = 65536
        const val MAX_DEPTH = 8
        const val MAX_FIELDS = 512
        const val MAX_TAG_BYTES = 4
    }
}
