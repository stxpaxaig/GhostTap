package com.ghosttap.core

/**
 * Read-only import and structural validation for Flipper LF RFID and iButton
 * key files. Credential bytes are intentionally not copied into generic
 * investigation results, logs, or protocol summaries.
 */
sealed class FlipperCredentialImportResult {
    data class Imported(val summary: FlipperCredentialSummary) : FlipperCredentialImportResult()
    data class Invalid(val reason: String) : FlipperCredentialImportResult()
}

data class FlipperCredentialSummary(
    val family: String,
    val protocol: String,
    val version: Int,
    val dataFields: Map<String, Int>,
    val sourceLabel: String
) {
    /** Total number of credential bytes, without exposing their values. */
    val totalDataBytes: Int get() = dataFields.values.sum()
}

object FlipperCredentialFileParser {
    private const val MAX_FILE_CHARS = 128_000
    private const val MAX_DATA_BYTES = 4096

    private val lfProtocols = setOf(
        "EM4100", "H10301", "Idteck", "Indala26", "IOProxXSF", "AWID",
        "FDX-A", "FDX-B", "HIDProx", "HIDExt", "Pyramid", "Viking",
        "Jablotron", "Paradox", "PAC/Stanley", "Keri", "Gallagher", "GProxII"
    )
    private val ibuttonProtocols = setOf(
        "DS1990", "DS1992", "DS1996", "DS1971", "DS1420",
        "DSGeneric", "Cyfral", "Metakom"
    )
    private val dallasProtocols = setOf(
        "DS1990", "DS1992", "DS1996", "DS1971", "DS1420", "DSGeneric"
    )

    fun parse(text: String, sourceLabel: String = "imported Flipper credential"): FlipperCredentialImportResult {
        if (text.length > MAX_FILE_CHARS) return invalid("File exceeds the import size limit.")
        if (sourceLabel.isBlank()) return invalid("Source label must not be blank.")

        val fields = linkedMapOf<String, String>()
        for ((index, raw) in text.lineSequence().withIndex()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            if (key in fields) return invalid("Duplicate field '$key' on line ${index + 1}.")
            fields[key] = value
        }

        val fileType = fields["Filetype"] ?: return invalid("Missing Filetype field.")
        val version = fields["Version"]?.toIntOrNull() ?: return invalid("Missing or invalid Version field.")
        if (version !in 1..2) return invalid("Unsupported credential file version: $version.")

        return when (fileType) {
            "Flipper RFID key" -> parseLf(fields, version, sourceLabel)
            "Flipper iButton key" -> parseIbutton(fields, version, sourceLabel)
            else -> invalid("Unsupported Flipper credential file type.")
        }
    }

    private fun parseLf(fields: Map<String, String>, version: Int, source: String): FlipperCredentialImportResult {
        if (version != 1) return invalid("LF RFID key files require version 1.")
        val protocol = fields["Key type"] ?: return invalid("Missing LF RFID Key type.")
        if (protocol !in lfProtocols) return invalid("Unsupported LF RFID protocol: $protocol.")
        val bytes = parseHex(fields["Data"] ?: return invalid("Missing LF RFID Data field."))
            ?: return invalid("LF RFID Data must contain space-separated hexadecimal bytes.")
        if (bytes.isEmpty() || bytes.size > 32) return invalid("LF RFID data length is outside supported bounds.")
        return imported("LF RFID", protocol, version, mapOf("Data" to bytes.size), source)
    }

    private fun parseIbutton(fields: Map<String, String>, version: Int, source: String): FlipperCredentialImportResult {
        val protocol = if (version == 1) {
            if (fields["Key type"] != "Dallas" && fields["Key type"] != "Cyfral" && fields["Key type"] != "Metakom") {
                return invalid("Unsupported legacy iButton Key type.")
            }
            when (fields["Key type"]) {
                "Dallas" -> "DSGeneric"
                else -> fields["Key type"]!!
            }
        } else {
            fields["Protocol"] ?: return invalid("Missing iButton Protocol field.")
        }
        if (protocol !in ibuttonProtocols) return invalid("Unsupported iButton protocol: $protocol.")

        val dataFields = linkedMapOf<String, Int>()
        if (version == 1) {
            val data = parseHex(fields["Data"] ?: return invalid("Missing legacy iButton Data field."))
                ?: return invalid("iButton Data must contain space-separated hexadecimal bytes.")
            if (data.isEmpty() || data.size > 64) return invalid("Legacy iButton data length is outside supported bounds.")
            dataFields["Data"] = data.size
        } else if (protocol in dallasProtocols) {
            val rom = parseHex(fields["Rom Data"] ?: return invalid("Dallas iButton files require Rom Data."))
                ?: return invalid("Rom Data must contain space-separated hexadecimal bytes.")
            if (rom.size != 8) return invalid("Dallas ROM data must be exactly 8 bytes.")
            dataFields["Rom Data"] = rom.size
            val optional = when (protocol) {
                "DS1992", "DS1996" -> "Sram Data"
                "DS1971" -> "Eeprom Data"
                else -> null
            }
            if (optional != null && fields[optional] != null) {
                val payload = parseHex(fields.getValue(optional))
                    ?: return invalid("$optional must contain space-separated hexadecimal bytes.")
                if (payload.isEmpty() || payload.size > MAX_DATA_BYTES) return invalid("$optional length is outside supported bounds.")
                dataFields[optional] = payload.size
            }
        } else {
            val data = parseHex(fields["Data"] ?: return invalid("$protocol files require Data."))
                ?: return invalid("iButton Data must contain space-separated hexadecimal bytes.")
            if (data.isEmpty() || data.size > 64) return invalid("iButton data length is outside supported bounds.")
            dataFields["Data"] = data.size
        }
        return imported("iButton", protocol, version, dataFields, source)
    }

    private fun parseHex(value: String): ByteArray? {
        val tokens = value.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty() || tokens.any { it.length != 2 || it.toIntOrNull(16) == null }) return null
        return ByteArray(tokens.size) { tokens[it].toInt(16).toByte() }
    }

    private fun imported(
        family: String, protocol: String, version: Int, data: Map<String, Int>, source: String
    ) = FlipperCredentialImportResult.Imported(FlipperCredentialSummary(family, protocol, version, data, source))

    private fun invalid(reason: String) = FlipperCredentialImportResult.Invalid(reason)
}

/** Protocol registry adapter for read-only Flipper credential file recognition. */
class FlipperCredentialFileProtocolParser : ProtocolParser {
    override val id = "flipper.credential-file"
    override val protocolId = "Flipper credential file"
    override val safetyClass = ParserSafetyClass.PASSIVE_DECODE

    override fun matchScore(evidence: Set<String>): Int =
        if (evidence.any { it.equals("flipper-rfid-file", true) || it.equals("flipper-ibutton-file", true) }) 95 else 0

    override fun verify(payload: ByteArray): ParserVerification {
        val parsed = FlipperCredentialFileParser.parse(payload.toString(Charsets.UTF_8))
        return when (parsed) {
            is FlipperCredentialImportResult.Imported ->
                ParserVerification(true, 1.0f, "Flipper credential structure validated.")
            is FlipperCredentialImportResult.Invalid ->
                ParserVerification(false, 0.0f, parsed.reason)
        }
    }

    override fun parse(payload: ByteArray): ProtocolParseResult? {
        val parsed = FlipperCredentialFileParser.parse(payload.toString(Charsets.UTF_8))
        if (parsed !is FlipperCredentialImportResult.Imported) return null
        val s = parsed.summary
        val fields = mutableListOf(
            ParsedField("family", s.family, "Flipper file header"),
            ParsedField("protocol", s.protocol, "Flipper file header"),
            ParsedField("version", s.version.toString(), "Flipper file header"),
            ParsedField("data_bytes", s.totalDataBytes.toString(), "Validated field lengths")
        )
        s.dataFields.forEach { (name, length) ->
            fields += ParsedField("${name.lowercase().replace(' ', '_')}_bytes", length.toString(), "Validated field length")
        }
        return ProtocolParseResult(
            parserId = id,
            protocolId = protocolId,
            fields = fields,
            warnings = listOf("Credential values are intentionally withheld from generic investigation output; this parser validates file structure only."),
            confidence = 1.0f
        )
    }
}


/** Default byte/file parser set used by Ghost Tap protocol investigation. */
object BuiltInProtocolParsers {
    fun createRegistry(): ProtocolParserRegistry =
        ProtocolParserRegistry(listOf(BerTlvProtocolParser(), NdefMessageProtocolParser(), NfcType2TlvProtocolParser(), FlipperCredentialFileProtocolParser(), FlipperInfraredFileProtocolParser()))
}
