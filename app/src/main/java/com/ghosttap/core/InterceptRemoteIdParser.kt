package com.ghosttap.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.UUID

/** ASTM F3411 Open Drone ID BLE Service Data parser (location + basic ID messages). */
sealed interface InterceptRemoteIdMessage {
    data class BasicId(val idType: Int, val uasId: String) : InterceptRemoteIdMessage
    data class Location(
        val latitude: Double,
        val longitude: Double,
        val altitudeMeters: Double,
        val speedMetersPerSecond: Double,
        val headingDegrees: Double
    ) : InterceptRemoteIdMessage
}

object InterceptRemoteIdParser {
    val SERVICE_UUID: UUID = UUID.fromString("0000fffa-0000-1000-8000-00805f9b34fb")
    private val ASCII: Charset = Charsets.US_ASCII

    fun isRemoteIdService(uuid: UUID): Boolean = uuid == SERVICE_UUID

    /** Android ScanRecord.serviceData supplies bytes after the 16-bit UUID. */
    fun parseServiceData(payload: ByteArray): InterceptRemoteIdMessage? {
        if (payload.size < 2) return null
        return when (payload[0].toInt() and 0x0f) {
            0x00 -> parseBasicId(payload)
            0x01 -> parseLocation(payload)
            else -> null
        }
    }

    private fun parseBasicId(payload: ByteArray): InterceptRemoteIdMessage.BasicId? {
        if (payload.size < 22) return null
        val idType = payload[1].toInt() and 0xff
        val uasId = payload.copyOfRange(2, 22).toString(ASCII).trim().trim('\u0000', ' ')
        if (uasId.isBlank() || uasId.any { it.isISOControl() }) return null
        return InterceptRemoteIdMessage.BasicId(idType, uasId)
    }

    private fun parseLocation(payload: ByteArray): InterceptRemoteIdMessage.Location? {
        // ASTM F3411 Location message: header/status, lat/lon, altitude,
        // speed and heading. All multibyte fields are little-endian.
        if (payload.size < 15) return null
        val buffer = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val latitude = buffer.getInt(2) * 1e-7
        val longitude = buffer.getInt(6) * 1e-7
        val altitude = (buffer.getShort(10).toInt() and 0xffff) * 0.5 - 1000.0
        val speed = (payload[12].toInt() and 0xff) * 0.25
        val heading = (buffer.getShort(13).toInt() and 0xffff) * 0.01
        if (!latitude.isFinite() || latitude !in -90.0..90.0 ||
            !longitude.isFinite() || longitude !in -180.0..180.0 ||
            !altitude.isFinite() || altitude !in -1000.0..32_000.0 ||
            speed !in 0.0..63.75 || heading !in 0.0..360.0
        ) return null
        return InterceptRemoteIdMessage.Location(latitude, longitude, altitude, speed, heading)
    }
}
