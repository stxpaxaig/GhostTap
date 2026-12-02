package com.ghosttap.core

data class Samsung32Decode(
    val address: Int,
    val command: Int,
    val confidence: Float,
    val explanation: String
) {
    val addressHex: String get() = "%04X".format(address)
    val commandHex: String get() = "%02X".format(command)
}

/** Passive Samsung 32-bit pulse-distance decoder with command complement check. */
fun decodeSamsung32(capture: RawSignalCapture): Samsung32Decode? {
    if (capture.signalKind != RawSignalCapture.SignalKind.INFRARED) return null
    val p = capture.durationsMicros()
    if (p.size < 67) return null
    fun near(value: Long, target: Long, tolerance: Double = 0.25): Boolean =
        value in (target * (1.0 - tolerance)).toLong()..(target * (1.0 + tolerance)).toLong()

    if (!near(p[0], 4500L) || !near(p[1], 4500L)) return null
    var value = 0L
    for (bit in 0 until 32) {
        val mark = p[2 + bit * 2]
        val space = p[3 + bit * 2]
        if (!near(mark, 560L)) return null
        val one = when {
            near(space, 560L) -> false
            near(space, 1690L) -> true
            else -> return null
        }
        if (one) value = value or (1L shl bit)
    }
    val address = (value and 0xFFFF).toInt()
    val command = ((value shr 16) and 0xFF).toInt()
    val commandInverse = ((value shr 24) and 0xFF).toInt()
    if ((command xor commandInverse) != 0xFF) return null
    return Samsung32Decode(
        address, command, 0.97f,
        "Samsung 32-bit frame validated: leader, all data timings, and command complement match."
    )
}
