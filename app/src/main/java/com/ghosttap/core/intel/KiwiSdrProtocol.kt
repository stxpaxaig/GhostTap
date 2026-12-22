package com.ghosttap.core.intel

import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

data class KiwiSdrModeFilter(val mode: String, val lowCutHz: Int, val highCutHz: Int)
data class KiwiSdrSndFrame(val sequence: Int, val smeterDbm: Double, val pcm: ByteArray)

object KiwiSdrProtocol {
    private val filters = mapOf(
        "am" to KiwiSdrModeFilter("am", 300, 3000),
        "usb" to KiwiSdrModeFilter("usb", 300, 3000),
        "lsb" to KiwiSdrModeFilter("lsb", -3000, -300),
        "cw" to KiwiSdrModeFilter("cw", 300, 800)
    )

    fun modeFilter(mode: String): KiwiSdrModeFilter =
        filters[mode.trim().lowercase(Locale.ROOT)]
            ?: throw IllegalArgumentException("KiwiSDR mode must be AM, USB, LSB or CW.")

    fun tuneCommand(frequencyKhz: Double, mode: String): String {
        require(frequencyKhz.isFinite() && frequencyKhz in 0.01..30_000.0) {
            "KiwiSDR frequency must be between 0.01 and 30000 kHz."
        }
        val filter = modeFilter(mode)
        return "SET mod=" + filter.mode + " low_cut=" + filter.lowCutHz +
            " high_cut=" + filter.highCutHz + " freq=" + String.format(Locale.US, "%.3f", frequencyKhz)
    }

    fun initialCommands(frequencyKhz: Double, mode: String): List<String> = listOf(
        "SET auth t=kiwi p=",
        "SET compression=0",
        "SET agc=1 hang=0 thresh=-100 slope=6 decay=1000 manGain=50",
        tuneCommand(frequencyKhz, mode),
        "SET AR OK in=12000 out=44100"
    )

    fun websocketUrl(receiver: KiwiSdrReceiver, sessionPath: String): String {
        require(sessionPath.matches(Regex("[0-9]{6,20}"))) { "KiwiSDR session path must be numeric." }
        val uri = URI(receiver.endpoint)
        val scheme = when (uri.scheme?.lowercase(Locale.ROOT)) {
            "http" -> "ws"
            "https" -> "wss"
            else -> throw IllegalArgumentException("KiwiSDR directory endpoint must use HTTP or HTTPS.")
        }
        val host = uri.host?.takeIf { it.isNotBlank() } ?: receiver.host
        require(host.isNotBlank() && receiver.port in 1..65535) { "KiwiSDR receiver host/port is invalid." }
        val formattedHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return scheme + "://" + formattedHost + ":" + receiver.port + "/" + sessionPath + "/SND"
    }

    fun parseSndFrame(bytes: ByteArray): KiwiSdrSndFrame? {
        if (bytes.size < 10 || bytes.size > 64 * 1024 ||
            bytes[0] != 'S'.code.toByte() || bytes[1] != 'N'.code.toByte() || bytes[2] != 'D'.code.toByte()
        ) return null
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        header.position(4)
        val sequence = header.int
        val smeterTenthsDbm = header.short.toInt()
        return KiwiSdrSndFrame(sequence, smeterTenthsDbm / 10.0, bytes.copyOfRange(10, bytes.size))
    }
}
