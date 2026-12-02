package com.ghosttap.core

data class SonySircDecode(
    val bitCount: Int,
    val command: Int,
    val address: Int,
    val extendedAddress: Int?,
    val confidence: Float,
    val explanation: String
) {
    val commandHex: String get() = "%02X".format(command)
    val addressHex: String get() = "%02X".format(address)
    val extendedAddressHex: String? get() = extendedAddress?.let { "%02X".format(it) }
}

/**
 * Passive Sony SIRC timing decoder for 12-, 15-, and 20-bit frames.
 * Pulse timings are validated before fields are exposed; the original capture
 * remains untouched and available to callers.
 */
fun decodeSonySirc(capture: RawSignalCapture): SonySircDecode? {
    if (capture.signalKind != RawSignalCapture.SignalKind.INFRARED) return null
    val p = capture.durationsMicros()
    if (p.size < 27) return null

    fun near(value: Long, target: Long, tolerance: Double = 0.28): Boolean =
        value in (target * (1.0 - tolerance)).toLong()..(target * (1.0 + tolerance)).toLong()

    if (!near(p[0], 2400L) || !near(p[1], 600L)) return null

    val availableBits = (p.size - 2) / 2
    val bitCount = when {
        availableBits >= 20 -> 20
        availableBits >= 15 -> 15
        availableBits >= 12 -> 12
        else -> return null
    }

    var value = 0
    for (bit in 0 until bitCount) {
        val mark = p[2 + bit * 2]
        val space = p[3 + bit * 2]
        if (!near(space, 600L)) return null
        val one = when {
            near(mark, 600L) -> false
            near(mark, 1200L) -> true
            else -> return null
        }
        if (one) value = value or (1 shl bit)
    }

    val command = value and 0x7F
    val address = when (bitCount) {
        12 -> (value shr 7) and 0x1F
        15 -> (value shr 7) and 0xFF
        else -> (value shr 7) and 0x1F
    }
    val extended = if (bitCount == 20) (value shr 12) and 0xFF else null

    return SonySircDecode(
        bitCount, command, address, extended, 0.96f,
        "Sony SIRC $bitCount-bit frame validated against leader and every data pulse."
    )
}
