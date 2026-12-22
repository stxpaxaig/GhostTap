package com.ghosttap.core

import com.ghosttap.core.vnic.EvidenceProvenance
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.WorldEvidenceIngestion
import com.ghosttap.core.vnic.WorldEncounter
import java.security.MessageDigest

/** Publishes real phone-native Remote ID BLE receptions into Ghost Tap's shared world model. */
object InterceptRemoteIdIngestion {
    fun publishLocation(
        location: InterceptRemoteIdMessage.Location,
        uasId: String?,
        advertiserAddress: String,
        rssiDbm: Int,
        observedAtMs: Long = System.currentTimeMillis()
    ): WorldEncounter {
        require(advertiserAddress.isNotBlank())
        require(rssiDbm in -127..20)
        require(observedAtMs > 0L)
        val addressHash = MessageDigest.getInstance("SHA-256")
            .digest(advertiserAddress.uppercase().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(20)
        val identityKey = uasId?.trim()?.takeIf { it.isNotBlank() }?.take(64) ?: "anonymous-$addressHash"
        val candidate = uasId?.trim()?.takeIf { it.isNotBlank() }?.let { "Remote ID UAS $it" }
            ?: "Remote ID broadcaster"
        val evidence = WorldEvidence(
            channel = WorldChannel.BLE,
            grade = WorldEvidenceGrade.OBSERVED,
            sourceId = "android.ble.remote-id",
            summary = buildString {
                append("Android BLE received an ASTM F3411 Remote ID location message")
                uasId?.takeIf { it.isNotBlank() }?.let { append(" for UAS ID ").append(it.take(64)) }
                append(": ").append("%.6f".format(location.latitude)).append(", ")
                    .append("%.6f".format(location.longitude))
                append("; altitude ").append("%.1f m".format(location.altitudeMeters))
                append("; speed ").append("%.2f m/s".format(location.speedMetersPerSecond))
                append("; heading ").append("%.1f°".format(location.headingDegrees))
                append("; RSSI ").append(rssiDbm).append(" dBm.")
            },
            fingerprint = "astm-f3411:$identityKey",
            observedAt = observedAtMs,
            confidence = if (uasId.isNullOrBlank()) 0.78 else 0.9,
            metadata = buildMap {
                put("protocol", "ASTM F3411 Open Drone ID")
                put("transport", "BLE")
                put("uas_id", uasId?.take(64).orEmpty())
                put("latitude", location.latitude.toString())
                put("longitude", location.longitude.toString())
                put("altitude_m", location.altitudeMeters.toString())
                put("speed_mps", location.speedMetersPerSecond.toString())
                put("heading_degrees", location.headingDegrees.toString())
                put("rssi_dbm", rssiDbm.toString())
                put("advertiser_address_sha256_prefix", addressHash)
            }
        )
        return WorldEvidenceIngestion.publish(
            targetId = "remote-id:$identityKey",
            domain = WorldDomain.VEHICLE,
            evidence = evidence,
            provenance = EvidenceProvenance(
                sourceFamily = "android.bluetooth.remote-id",
                acquisition = "phone-native-ble-advertisement",
                sourceRevision = "d1a655e41123ee25d5b2179d7706be90cbd568b7",
                sourceObservedAtMs = observedAtMs,
                retrievedAtMs = observedAtMs
            ),
            candidateLabel = candidate,
            candidateConfidence = if (uasId.isNullOrBlank()) 0.78 else 0.9,
            candidateRationale = "Valid ASTM F3411 location fields were decoded from a BLE service-data advertisement. The broadcast is an observed Remote ID signal; it does not independently verify the aircraft's physical identity or operator."
        )
    }
}
