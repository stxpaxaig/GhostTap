package com.ghosttap.core

data class PrincetonSubGhzDecode(
    val bitCount: Int,
    val key: Long,
    val shortPulseMicros: Long,
    val longPulseMicros: Long,
    val confidence: Float,
    val explanation: String
) {
    val keyHex: String get() = "%06X".format(key)
}

/**
 * Passive decoder for the common 24-bit Princeton/OOK pulse-pair format in
 * Flipper RAW captures. Signed durations are retained as imported: positive
 * values are marks and negative values are spaces. This does not transmit,
 * replay, or infer a receiver identity.
 */
fun decodePrincetonSubGhz(capture: SubGhzRawFileCapture): PrincetonSubGhzDecode? {
    val pulses = capture.timings()
    if (pulses.size < 50 || pulses.size > 200_000) return null

    // Princeton frames commonly start with a short positive mark and a
    // substantially longer negative sync space.
    val syncMark = pulses[0]
    val syncSpace = pulses[1]
    if (syncMark <= 0L || syncSpace >= 0L) return null
    val short = syncMark
    val long = -syncSpace
    if (long < short * 6L || short !in 100L..5000L || long > 100_000L) return null

    val pairs = pulses.drop(2).take(48)
    if (pairs.size != 48) return null
    var key = 0L
    var shortCount = 0
    var longCount = 0
    for (bit in 0 until 24) {
        val mark = pairs[bit * 2]
        val space = pairs[bit * 2 + 1]
        if (mark <= 0L || space >= 0L) return null
        val markUs = mark
        val spaceUs = -space
        val markIsShort = markUs in (short * 0.55).toLong()..(short * 1.65).toLong()
        val spaceIsShort = spaceUs in (short * 0.55).toLong()..(short * 1.65).toLong()
        val markIsLong = markUs in (short * 2.0).toLong()..(short * 4.2).toLong()
        val spaceIsLong = spaceUs in (short * 2.0).toLong()..(short * 4.2).toLong()

        val one = when {
            markIsShort && spaceIsLong -> { shortCount++; longCount++; false }
            markIsLong && spaceIsShort -> { shortCount++; longCount++; true }
            else -> return null
        }
        key = (key shl 1) or if (one) 1L else 0L
    }

    return PrincetonSubGhzDecode(
        bitCount = 24,
        key = key,
        shortPulseMicros = short,
        longPulseMicros = long,
        confidence = 0.94f,
        explanation = "24 pulse pairs validated with alternating short/long Princeton timing and a long sync space."
    )
}
