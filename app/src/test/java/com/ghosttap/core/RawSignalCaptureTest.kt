package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class RawSignalCaptureTest {
    @Test fun retainsExactPulseDurations() {
        val input = longArrayOf(9000, 4500, 560, 560, 560, 1690)
        val capture = RawSignalCapture(input, "usb-ir", RawSignalCapture.SignalKind.INFRARED)
        input[0] = 1
        assertArrayEquals(longArrayOf(9000, 4500, 560, 560, 560, 1690), capture.durationsMicros())
        assertEquals("9000 4500 560 560 560 1690", capture.timingText())
        assertEquals(17370L, capture.totalDurationMicros())
    }

    @Test fun recordsFrequencyAndModulationWithoutInferringProtocol() {
        val capture = RawSignalCapture(
            longArrayOf(300, 600, 300),
            "cc1101-bridge",
            RawSignalCapture.SignalKind.SUB_GHZ,
            carrierFrequencyHz = 433_920_000,
            modulation = "OOK"
        )
        assertEquals(433_920_000L, capture.carrierFrequencyHz)
        assertNull(capture.protocolHint)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroDurations() {
        RawSignalCapture(longArrayOf(100, 0), "test", RawSignalCapture.SignalKind.UNKNOWN)
    }
}
