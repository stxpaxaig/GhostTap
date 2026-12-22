package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

class InterceptRemoteIdParserTest {
    private fun locationPayload(
        latitude: Double = 51.5,
        longitude: Double = -0.1,
        altitudeMeters: Double = 50.0,
        speedMetersPerSecond: Double = 5.0,
        headingDegrees: Double = 90.0
    ): ByteArray {
        val bytes = ByteArray(15)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        bytes[0] = 0x01
        bytes[1] = 0x00
        buffer.putInt(2, (latitude * 1e7).toInt())
        buffer.putInt(6, (longitude * 1e7).toInt())
        buffer.putShort(10, ((altitudeMeters + 1000.0) / 0.5).toInt().toShort())
        bytes[12] = (speedMetersPerSecond / 0.25).toInt().toByte()
        buffer.putShort(13, (headingDegrees / 0.01).toInt().toShort())
        return bytes
    }

    @Test fun recognizesAssignedBleServiceUuid() {
        assertTrue(InterceptRemoteIdParser.isRemoteIdService(InterceptRemoteIdParser.SERVICE_UUID))
        assertFalse(InterceptRemoteIdParser.isRemoteIdService(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")))
    }

    @Test fun parsesBasicIdSerialFromServiceData() {
        val serial = "SN-TESTSERIAL".toByteArray(Charsets.US_ASCII).copyOf(20)
        val payload = byteArrayOf(0x00, 0x01) + serial
        val parsed = InterceptRemoteIdParser.parseServiceData(payload) as InterceptRemoteIdMessage.BasicId
        assertEquals(1, parsed.idType)
        assertEquals("SN-TESTSERIAL", parsed.uasId)
    }

    @Test fun parsesLocationCoordinatesAndTelemetry() {
        val parsed = InterceptRemoteIdParser.parseServiceData(locationPayload()) as InterceptRemoteIdMessage.Location
        assertEquals(51.5, parsed.latitude, 0.0001)
        assertEquals(-0.1, parsed.longitude, 0.0001)
        assertEquals(50.0, parsed.altitudeMeters, 0.5)
        assertEquals(5.0, parsed.speedMetersPerSecond, 0.25)
        assertEquals(90.0, parsed.headingDegrees, 0.01)
    }

    @Test fun rejectsShortMalformedAndOutOfRangeMessages() {
        assertNull(InterceptRemoteIdParser.parseServiceData(byteArrayOf(0x01, 0x00)))
        assertNull(InterceptRemoteIdParser.parseServiceData(locationPayload(latitude = 91.0)))
        assertNull(InterceptRemoteIdParser.parseServiceData(locationPayload(longitude = 181.0)))
        assertNull(InterceptRemoteIdParser.parseServiceData(byteArrayOf(0x02, 0x00) + ByteArray(32)))
    }
}
