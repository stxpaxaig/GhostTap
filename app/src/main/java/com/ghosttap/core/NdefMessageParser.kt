package com.ghosttap.core

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Bounded, passive NFC Data Exchange Format (NDEF) message decoder.
 *
 * Decodes message/record framing and selected well-known record types (URI
 * and Text). Binary payloads are summarized by length, never dumped into
 * generic investigation output. It never communicates with a tag.
 */
data class NdefRecordSummary(
    val tnf: Int,
    val type: String,
    val id: String?,
    val payloadBytes: Int,
    val interpretedValue: String?
)

data class NdefMessageSummary(val records: List<NdefRecordSummary>)

object NdefMessageParser {
    private const val MAX_MESSAGE_BYTES = 65_536
    private const val MAX_RECORDS = 64
    private const val MAX_TYPE_BYTES = 255
    private const val MAX_ID_BYTES = 255
    private const val MAX_INTERPRETED_CHARS = 2048

    private val uriPrefixes = arrayOf(
        "", "http://www.", "https://www.", "http://", "https://",
        "tel:", "mailto:", "ftp://anonymous:anonymous@", "ftp://ftp.",
        "ftps://", "sftp://", "smb://", "nfs://", "ftp://",
        "dav://", "news:", "telnet://", "imap:", "rtsp://",
        "urn:", "pop:", "sip:", "sips:", "tftp:", "btspp://",
        "btl2cap://", "btgoep://", "tcpobex://", "irdaobex://",
        "file://", "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:",
        "urn:epc:raw:", "urn:epc:", "urn:nfc:"
    )

    fun parse(bytes: ByteArray): NdefMessageSummary? {
        if (bytes.isEmpty() || bytes.size > MAX_MESSAGE_BYTES) return null
        val records = mutableListOf<NdefRecordSummary>()
        var offset = 0
        var first = true
        var ended = false

        while (offset < bytes.size) {
            if (records.size >= MAX_RECORDS || ended) return null
            val header = u8(bytes[offset++])
            val mb = header and 0x80 != 0
            val me = header and 0x40 != 0
            val cf = header and 0x20 != 0
            val sr = header and 0x10 != 0
            val il = header and 0x08 != 0
            val tnf = header and 0x07

            if (mb != first || cf || tnf == 0x06 || tnf == 0x07) return null
            if (offset >= bytes.size) return null
            val typeLength = u8(bytes[offset++])
            val payloadLength: Long = if (sr) {
                if (offset >= bytes.size) return null
                u8(bytes[offset++]).toLong()
            } else {
                if (offset + 4 > bytes.size) return null
                val length = ((u8(bytes[offset]).toLong() shl 24) or
                    (u8(bytes[offset + 1]).toLong() shl 16) or
                    (u8(bytes[offset + 2]).toLong() shl 8) or
                    u8(bytes[offset + 3]).toLong())
                offset += 4
                length
            }
            val idLength = if (il) {
                if (offset >= bytes.size) return null
                u8(bytes[offset++])
            } else 0

            if (typeLength > MAX_TYPE_BYTES || idLength > MAX_ID_BYTES ||
                payloadLength > MAX_MESSAGE_BYTES || payloadLength > Int.MAX_VALUE) return null
            val total = typeLength.toLong() + idLength + payloadLength
            if (total > bytes.size - offset) return null

            val typeBytes = bytes.copyOfRange(offset, offset + typeLength)
            offset += typeLength
            val idBytes = bytes.copyOfRange(offset, offset + idLength)
            offset += idLength
            val payload = bytes.copyOfRange(offset, offset + payloadLength.toInt())
            offset += payload.size

            if (tnf == 0 && (typeLength != 0 || idLength != 0 || payload.isNotEmpty())) return null
            if (tnf == 5 && typeLength != 0) return null

            val type = typeBytes.toString(Charsets.UTF_8)
            val id = if (il) idBytes.toString(Charsets.UTF_8) else null
            records += NdefRecordSummary(
                tnf = tnf,
                type = type,
                id = id,
                payloadBytes = payload.size,
                interpretedValue = interpret(tnf, typeBytes, payload)
            )
            first = false
            ended = me
        }
        if (!ended || records.isEmpty()) return null
        return NdefMessageSummary(records)
    }

    private fun interpret(tnf: Int, type: ByteArray, payload: ByteArray): String? {
        if (tnf != 1 || payload.isEmpty()) return null
        return when (type.toString(Charsets.US_ASCII)) {
            "U" -> {
                val prefix = u8(payload[0])
                if (prefix !in uriPrefixes.indices) null
                else (uriPrefixes[prefix] + payload.copyOfRange(1, payload.size).toString(Charsets.UTF_8))
                    .take(MAX_INTERPRETED_CHARS)
            }
            "T" -> decodeText(payload)
            else -> null
        }
    }

    private fun decodeText(payload: ByteArray): String? {
        if (payload.isEmpty()) return null
        val status = u8(payload[0])
        if (status and 0x40 != 0) return null
        val languageLength = status and 0x3F
        if (languageLength > payload.size - 1) return null
        val charset = if (status and 0x80 != 0) Charset.forName("UTF-16") else StandardCharsets.UTF_8
        val start = 1 + languageLength
        return runCatching { payload.copyOfRange(start, payload.size).toString(charset) }
            .getOrNull()?.take(MAX_INTERPRETED_CHARS)
    }

    private fun u8(value: Byte): Int = value.toInt() and 0xFF
}

/** NDEF message adapter for the shared evidence-driven protocol registry. */
class NdefMessageProtocolParser : ProtocolParser {
    override val id = "nfc.ndef"
    override val protocolId = "NFC NDEF"
    override val safetyClass = ParserSafetyClass.PASSIVE_DECODE

    override fun matchScore(evidence: Set<String>): Int = when {
        evidence.any { it.equals("nfc-ndef", true) || it.equals("ndef", true) } -> 100
        else -> 0
    }

    override fun verify(payload: ByteArray): ParserVerification {
        val parsed = NdefMessageParser.parse(payload)
        return ParserVerification(
            accepted = parsed != null,
            confidence = if (parsed != null) 0.99f else 0.0f,
            reason = if (parsed != null) "Complete NDEF message framing validated." else "Malformed or unsupported NDEF message."
        )
    }

    override fun parse(payload: ByteArray): ProtocolParseResult? {
        val parsed = NdefMessageParser.parse(payload) ?: return null
        val fields = mutableListOf<ParsedField>()
        parsed.records.forEachIndexed { index, record ->
            val prefix = "record.${index + 1}"
            fields += ParsedField("$prefix.tnf", record.tnf.toString(), "NDEF record header")
            fields += ParsedField("$prefix.type", record.type, "NDEF record type")
            record.id?.let { fields += ParsedField("$prefix.id", it, "NDEF record ID") }
            fields += ParsedField("$prefix.payload_bytes", record.payloadBytes.toString(), "NDEF record length")
            record.interpretedValue?.let {
                fields += ParsedField("$prefix.value", it, "NDEF well-known record interpretation")
            }
        }
        return ProtocolParseResult(
            parserId = id,
            protocolId = protocolId,
            fields = fields,
            warnings = listOf("NDEF parsing is passive and operates only on supplied bytes; it does not establish tag authenticity or perform tag operations."),
            confidence = 0.99f
        )
    }
}
