package com.ghosttap.core

/**
 * Parser for NFC Forum Type 2 Tag memory TLV areas.
 *
 * Handles NULL, Lock Control, Memory Control, NDEF Message, Proprietary,
 * and Terminator TLVs. It extracts the NDEF message bytes without altering
 * the source memory image. No tag communication or writes are performed.
 */
data class NfcType2Tlv(
    val type: Int,
    val valueBytes: Int,
    val offset: Int
)

data class NfcType2MemorySummary(
    val tlvs: List<NfcType2Tlv>,
    val ndefMessage: ByteArray?,
    val consumedBytes: Int
)

object NfcType2TlvParser {
    private const val MAX_MEMORY_BYTES = 65_536
    private const val NULL_TLV = 0x00
    private const val LOCK_CONTROL_TLV = 0x01
    private const val MEMORY_CONTROL_TLV = 0x02
    private const val NDEF_MESSAGE_TLV = 0x03
    private const val PROPRIETARY_TLV = 0xFD
    private const val TERMINATOR_TLV = 0xFE

    fun parse(memory: ByteArray): NfcType2MemorySummary? {
        if (memory.isEmpty() || memory.size > MAX_MEMORY_BYTES) return null
        val tlvs = mutableListOf<NfcType2Tlv>()
        var ndef: ByteArray? = null
        var offset = 0
        var terminated = false

        while (offset < memory.size) {
            val tlvOffset = offset
            val type = u8(memory[offset++])
            if (type == NULL_TLV) continue
            if (type == TERMINATOR_TLV) {
                terminated = true
                break
            }
            if (offset >= memory.size) return null

            var length = u8(memory[offset++])
            if (length == 0xFF) {
                if (offset + 2 > memory.size) return null
                length = (u8(memory[offset]) shl 8) or u8(memory[offset + 1])
                offset += 2
            }
            if (length > memory.size - offset) return null

            when (type) {
                LOCK_CONTROL_TLV, MEMORY_CONTROL_TLV -> if (length != 3) return null
                NDEF_MESSAGE_TLV -> {
                    if (ndef != null) return null
                    ndef = memory.copyOfRange(offset, offset + length)
                }
                PROPRIETARY_TLV -> Unit
                else -> Unit // Preserve unknown TLVs as bounded structural metadata.
            }
            tlvs += NfcType2Tlv(type, length, tlvOffset)
            offset += length
        }

        if (!terminated && offset < memory.size) return null
        return NfcType2MemorySummary(tlvs, ndef, offset)
    }

    private fun u8(value: Byte): Int = value.toInt() and 0xFF
}

/** Registry adapter for Type 2 tag memory images containing NFC Forum TLVs. */
class NfcType2TlvProtocolParser : ProtocolParser {
    override val id = "nfc.type2-tlv"
    override val protocolId = "NFC Forum Type 2 TLV"
    override val safetyClass = ParserSafetyClass.PASSIVE_DECODE

    override fun matchScore(evidence: Set<String>): Int =
        if (evidence.any { it.equals("nfc-type2", true) || it.equals("nfc-type2-memory", true) || it.equals("ntag-memory", true) }) 100 else 0

    override fun verify(payload: ByteArray): ParserVerification {
        val parsed = NfcType2TlvParser.parse(payload)
        return ParserVerification(
            accepted = parsed != null,
            confidence = if (parsed != null) 0.98f else 0.0f,
            reason = if (parsed != null) "Type 2 TLV memory structure validated." else "Malformed or truncated Type 2 TLV memory."
        )
    }

    override fun parse(payload: ByteArray): ProtocolParseResult? {
        val parsed = NfcType2TlvParser.parse(payload) ?: return null
        val fields = parsed.tlvs.mapIndexed { index, tlv ->
            ParsedField(
                "tlv.${index + 1}.type",
                "0x%02X".format(tlv.type),
                "NFC Forum Type 2 TLV at offset ${tlv.offset}"
            ) to ParsedField(
                "tlv.${index + 1}.length",
                tlv.valueBytes.toString(),
                "NFC Forum Type 2 TLV length"
            )
        }.flatMap { listOf(it.first, it.second) }.toMutableList()

        val ndef = parsed.ndefMessage
        if (ndef != null) {
            fields += ParsedField("ndef.message_bytes", ndef.size.toString(), "NDEF Message TLV")
            val decoded = NdefMessageParser.parse(ndef)
            decoded?.records?.forEachIndexed { index, record ->
                val prefix = "ndef.record.${index + 1}"
                fields += ParsedField("$prefix.type", record.type, "NDEF record")
                fields += ParsedField("$prefix.payload_bytes", record.payloadBytes.toString(), "NDEF record length")
                record.interpretedValue?.let {
                    fields += ParsedField("$prefix.value", it, "NDEF well-known record interpretation")
                }
            }
        }

        return ProtocolParseResult(
            parserId = id,
            protocolId = protocolId,
            fields = fields,
            warnings = buildList {
                if (ndef == null) add("No NDEF Message TLV was present in the supplied memory image.")
                else if (NdefMessageParser.parse(ndef) == null) add("NDEF TLV was extracted, but its message payload did not pass NDEF validation.")
                add("Passive memory-image parsing only; this does not establish tag authenticity or perform tag operations.")
            },
            confidence = 0.98f
        )
    }
}
