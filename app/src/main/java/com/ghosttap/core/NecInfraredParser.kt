package com.ghosttap.core

data class NecInfraredDecode(
    val address: Int,
    val command: Int,
    val extendedAddress: Boolean,
    val repeatFrame: Boolean,
    val confidence: Float,
    val explanation: String
) {
    val addressHex: String get() = if (extendedAddress) "%04X".format(address) else "%02X".format(address)
    val commandHex: String get() = "%02X".format(command)
}

/**
 * Passive NEC-family decoder for timing captures that begin with a mark.
 * It validates inverse bytes before reporting a standard 32-bit frame.
 * No IR hardware is opened and no signal is transmitted.
 */
fun decodeNecInfrared(capture: RawSignalCapture): NecInfraredDecode? {
    if (capture.signalKind != RawSignalCapture.SignalKind.INFRARED) return null
    val p = capture.durationsMicros()
    if (p.size < 3) return null

    fun near(value: Long, target: Long, tolerance: Double = 0.25): Boolean =
        value in (target * (1.0 - tolerance)).toLong()..(target * (1.0 + tolerance)).toLong()

    if (!near(p[0], 9000L) || !near(p[1], 4500L)) {
        if (near(p[0], 9000L) && near(p[1], 2250L) && near(p[2], 560L)) {
            return NecInfraredDecode(0, 0, false, true, 0.9f, "NEC repeat-frame timing pattern; no address or command bytes are present.")
        }
        return null
    }

    // Each bit is a 560us mark followed by a 560us (0) or 1690us (1) space.
    if (p.size < 67) return null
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

    val address = (value and 0xFF).toInt()
    val addressInverse = ((value shr 8) and 0xFF).toInt()
    val command = ((value shr 16) and 0xFF).toInt()
    val commandInverse = ((value shr 24) and 0xFF).toInt()
    if ((address xor addressInverse) != 0xFF) return null
    if ((command xor commandInverse) != 0xFF) return null

    return NecInfraredDecode(
        address = address,
        command = command,
        extendedAddress = false,
        repeatFrame = false,
        confidence = 0.98f,
        explanation = "NEC frame validated: address and command inverse bytes both match."
    )
}
