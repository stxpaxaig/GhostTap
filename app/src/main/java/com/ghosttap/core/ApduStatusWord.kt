package com.ghosttap.core

/**
 * Structured, passive APDU response analysis. This class never sends APDUs;
 * it only interprets a response already captured by an explicit transport.
 */
data class ApduStatusWord(
    val sw1: Int,
    val sw2: Int,
    val statusHex: String,
    val category: Category,
    val retryCounter: Int?,
    val meaning: String
) {
    enum class Category { SUCCESS, WARNING, SECURITY, LENGTH, UNSUPPORTED, ERROR, UNKNOWN }
}

fun decodeApduStatusWord(sw1: Int, sw2: Int): ApduStatusWord {
    require(sw1 in 0..0xFF && sw2 in 0..0xFF) { "Status bytes must be unsigned bytes" }
    val category = when {
        sw1 == 0x90 || sw1 == 0x61 -> ApduStatusWord.Category.SUCCESS
        sw1 == 0x62 || sw1 == 0x63 -> ApduStatusWord.Category.WARNING
        sw1 == 0x69 && sw2 == 0x82 -> ApduStatusWord.Category.SECURITY
        sw1 == 0x67 -> ApduStatusWord.Category.LENGTH
        sw1 == 0x68 || sw1 == 0x6D || sw1 == 0x6E || (sw1 == 0x6A && sw2 == 0x81) ->
            ApduStatusWord.Category.UNSUPPORTED
        sw1 in setOf(0x64, 0x65, 0x69, 0x6A, 0x6B, 0x6F) -> ApduStatusWord.Category.ERROR
        else -> ApduStatusWord.Category.UNKNOWN
    }
    val retries = if (sw1 == 0x63 && sw2 and 0xF0 == 0xC0) sw2 and 0x0F else null
    return ApduStatusWord(
        sw1 = sw1,
        sw2 = sw2,
        statusHex = "%02X %02X".format(sw1, sw2),
        category = category,
        retryCounter = retries,
        meaning = decodeApduStatus(sw1, sw2)
    )
}

/** Split an already-received response into data and trailing SW1/SW2. */
fun inspectApduResponse(response: ByteArray): ApduResponseInspection {
    require(response.size >= 2) { "An APDU response must contain SW1 and SW2" }
    val data = response.copyOfRange(0, response.size - 2)
    val sw1 = response[response.size - 2].toInt() and 0xFF
    val sw2 = response[response.size - 1].toInt() and 0xFF
    return ApduResponseInspection(
        raw = RawProtocolCapture(response, source = "APDU response", protocolId = "iso7816"),
        data = data,
        status = decodeApduStatusWord(sw1, sw2)
    )
}

data class ApduResponseInspection(
    val raw: RawProtocolCapture,
    val data: ByteArray,
    val status: ApduStatusWord
)
