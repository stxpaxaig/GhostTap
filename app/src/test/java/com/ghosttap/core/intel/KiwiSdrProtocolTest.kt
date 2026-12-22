package com.ghosttap.core.intel

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class KiwiSdrProtocolTest {
    @Test fun buildsSupportedModeFiltersAndTuneCommands() {
        assertEquals("SET mod=am low_cut=300 high_cut=3000 freq=7200.000", KiwiSdrProtocol.tuneCommand(7200.0, "AM"))
        assertEquals("SET mod=usb low_cut=300 high_cut=3000 freq=7200.000", KiwiSdrProtocol.tuneCommand(7200.0, "USB"))
        assertEquals("SET mod=lsb low_cut=-3000 high_cut=-300 freq=7200.000", KiwiSdrProtocol.tuneCommand(7200.0, "LSB"))
        assertEquals("SET mod=cw low_cut=300 high_cut=800 freq=7000.000", KiwiSdrProtocol.tuneCommand(7000.0, "CW"))
    }

    @Test fun emitsExpectedKiwiHandshakeAndAudioRate() {
        val commands = KiwiSdrProtocol.initialCommands(7200.0, "am")
        assertEquals("SET auth t=kiwi p=", commands[0])
        assertEquals("SET compression=0", commands[1])
        assertTrue(commands[2].contains("agc=1"))
        assertTrue(commands[3].contains("freq=7200.000"))
        assertEquals("SET AR OK in=12000 out=44100", commands[4])
    }

    @Test fun buildsWebSocketPathFromDirectoryReceiver() {
        val receiver = receiver("http://rx.example:8073")
        assertEquals("ws://rx.example:8073/1700000000/SND", KiwiSdrProtocol.websocketUrl(receiver, "1700000000"))
        val secure = receiver("https://rx.example:8073")
        assertEquals("wss://rx.example:8073/1700000000/SND", KiwiSdrProtocol.websocketUrl(secure, "1700000000"))
    }

    @Test fun parsesSndHeaderAndSignedSmeter() {
        val bytes = ByteArray(14)
        bytes[0] = 'S'.code.toByte()
        bytes[1] = 'N'.code.toByte()
        bytes[2] = 'D'.code.toByte()
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putInt(4, 0x01020304)
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putShort(8, (-730).toShort())
        bytes[10] = 1
        bytes[11] = 2
        bytes[12] = 3
        bytes[13] = 4
        val frame = KiwiSdrProtocol.parseSndFrame(bytes)!!
        assertEquals(0x01020304, frame.sequence)
        assertEquals(-73.0, frame.smeterDbm, 0.0001)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), frame.pcm)
    }

    @Test fun rejectsMalformedFramesModesAndFrequency() {
        assertNull(KiwiSdrProtocol.parseSndFrame(byteArrayOf(1, 2, 3)))
        assertNull(KiwiSdrProtocol.parseSndFrame(ByteArray(10)))
        assertNotNull(runCatching { KiwiSdrProtocol.modeFilter("FM") }.exceptionOrNull())
        assertNotNull(runCatching { KiwiSdrProtocol.tuneCommand(40_000.0, "AM") }.exceptionOrNull())
    }

    private fun receiver(endpoint: String) = KiwiSdrReceiver(
        id = "remote:kiwisdr:rx.example:8073", name = "Test", endpoint = endpoint,
        host = "rx.example", port = 8073, location = "Test", latitude = null, longitude = null,
        antenna = "Test", users = 0, usersMax = 4, frequencyLowKhz = 0.0,
        frequencyHighKhz = 30_000.0, available = true
    )
}
