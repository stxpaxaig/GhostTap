package com.ghosttap.core

/**
 * Lossless timing-oriented capture for IR and Sub-GHz adapters.
 * Durations are retained exactly as acquired; this model does not assume
 * a modulation, protocol, frequency, or device identity.
 */
class RawSignalCapture(
    durationsMicros: LongArray,
    val source: String,
    val signalKind: SignalKind,
    val capturedAtMillis: Long = System.currentTimeMillis(),
    val carrierFrequencyHz: Long? = null,
    val modulation: String? = null,
    val protocolHint: String? = null
) {
    enum class SignalKind { INFRARED, SUB_GHZ, UNKNOWN }

    private val durations = durationsMicros.copyOf()

    init {
        require(source.isNotBlank())
        require(durations.isNotEmpty()) { "Signal capture must contain at least one duration" }
        require(durations.size <= MAX_PULSES) { "Signal capture exceeds pulse limit" }
        require(durations.all { it > 0L }) { "Pulse durations must be positive" }
        require(capturedAtMillis >= 0L)
        require(carrierFrequencyHz == null || carrierFrequencyHz in 1L..10_000_000_000L)
        require(modulation == null || modulation.length <= 64)
        require(protocolHint == null || protocolHint.length <= 128)
    }

    val pulseCount: Int get() = durations.size
    fun durationsMicros(): LongArray = durations.copyOf()
    fun totalDurationMicros(): Long = durations.sum()

    /** Stable text export; no pulse is rounded or omitted. */
    fun timingText(): String = durations.joinToString(separator = " ") { it.toString() }

    companion object {
        const val MAX_PULSES = 200_000
    }
}
