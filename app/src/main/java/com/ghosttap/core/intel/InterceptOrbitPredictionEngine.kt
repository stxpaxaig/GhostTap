package com.ghosttap.core.intel

import com.ghosttap.core.intel.orbit.sgp4.Sgp4
import com.ghosttap.core.intel.orbit.sgp4.Tle
import com.ghosttap.core.vnic.EvidenceProvenance
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.WorldEvidenceIngestion
import com.ghosttap.core.vnic.WorldEncounter
import java.util.Date
import kotlin.math.*

data class SatelliteLookAngles(
    val atMs: Long,
    val azimuthDegrees: Double,
    val elevationDegrees: Double,
    val rangeKm: Double,
    val subpointLatitude: Double,
    val subpointLongitude: Double,
    val altitudeKm: Double
)

data class SatellitePass(
    val aosAtMs: Long,
    val tcaAtMs: Long,
    val losAtMs: Long,
    val aosAzimuthDegrees: Double,
    val tcaAzimuthDegrees: Double,
    val tcaElevationDegrees: Double,
    val losAzimuthDegrees: Double,
    val durationSeconds: Double,
    val trajectory: List<Pair<Double, Double>>,
    val groundTrack: List<Pair<Double, Double>>,
    val ongoingAtStart: Boolean = false,
    val ongoingAtEnd: Boolean = false
)

data class SatellitePassReport(
    val satellite: InterceptTleRecord,
    val generatedAtMs: Long,
    val observerLatitude: Double,
    val observerLongitude: Double,
    val observerAltitudeMeters: Double,
    val horizonHours: Int,
    val minimumElevationDegrees: Double,
    val passes: List<SatellitePass>
) {
    fun summary(): String = buildString {
        append("SGP4 satellite pass prediction for ").append(satellite.name)
            .append(" (NORAD ").append(satellite.noradId).append(").")
        append("\\nObserver: ").append("%.4f".format(observerLatitude))
            .append(", ").append("%.4f".format(observerLongitude))
        append("; horizon ").append(horizonHours).append(" h; minimum elevation ")
            .append("%.1f°".format(minimumElevationDegrees)).append(".")
        if (passes.isEmpty()) {
            append("\\nNo passes meet the elevation threshold in this prediction window.")
        } else {
            passes.take(12).forEachIndexed { index, pass ->
                append("\\n").append(index + 1).append(". AOS ")
                    .append(java.time.Instant.ofEpochMilli(pass.aosAtMs))
                    .append(" (az ").append("%.1f°".format(pass.aosAzimuthDegrees)).append(")")
                    .append(" → TCA ").append(java.time.Instant.ofEpochMilli(pass.tcaAtMs))
                    .append(" (").append("%.1f°".format(pass.tcaElevationDegrees)).append(" max)")
                    .append(" → LOS ").append(java.time.Instant.ofEpochMilli(pass.losAtMs))
                    .append(" (az ").append("%.1f°".format(pass.losAzimuthDegrees)).append(")")
                    .append("; ").append("%.1f min".format(pass.durationSeconds / 60.0))
                    .append(if (pass.ongoingAtStart) " [already above threshold]" else "")
                    .append(if (pass.ongoingAtEnd) " [continues beyond window]" else "")
            }
        }
        append("\\nComputed from public CelesTrak TLE elements using SGP4/SDP4; this is a model prediction, not a visual or radio observation.")
    }
}

/**
 * Vallado SGP4/SDP4 propagation and topocentric pass prediction.
 * TLEs remain remote REFERENCE evidence; this engine computes a model
 * prediction and never claims that a satellite was observed overhead.
 */
object InterceptOrbitPredictionEngine {
    private const val EARTH_A_KM = 6378.137
    private const val EARTH_E2 = 6.69437999014e-3
    private const val SAMPLE_STEP_MS = 30_000L
    private const val MAX_HORIZON_HOURS = 72

    fun predictPasses(
        satellite: InterceptTleRecord,
        observerLatitude: Double,
        observerLongitude: Double,
        observerAltitudeMeters: Double = 0.0,
        horizonHours: Int = 24,
        minimumElevationDegrees: Double = 10.0,
        startAtMs: Long = System.currentTimeMillis()
    ): SatellitePassReport {
        require(observerLatitude.isFinite() && observerLatitude in -90.0..90.0)
        require(observerLongitude.isFinite() && observerLongitude in -180.0..180.0)
        require(observerAltitudeMeters.isFinite() && observerAltitudeMeters in -500.0..20_000.0)
        require(horizonHours in 1..MAX_HORIZON_HOURS)
        require(minimumElevationDegrees.isFinite() && minimumElevationDegrees in 0.0..90.0)

        val tle = Tle(satellite.line1, satellite.line2)
        require(tle.getParseErrors().isNullOrBlank()) { "SGP4 rejected the TLE: ${tle.getParseErrors()}" }
        val epoch = tle.getEpoch() ?: throw IllegalArgumentException("SGP4 could not parse the TLE epoch.")
        val observer = geodeticToEcef(
            observerLatitude,
            observerLongitude,
            observerAltitudeMeters / 1000.0
        )
        val endAtMs = startAtMs + horizonHours * 3_600_000L
        val samples = ArrayList<SatelliteLookAngles>()
        var time = startAtMs
        while (time <= endAtMs) {
            samples += lookAt(tle, epoch, observer, observerLatitude, observerLongitude, time)
            time += SAMPLE_STEP_MS
        }
        if (samples.lastOrNull()?.atMs != endAtMs) {
            samples += lookAt(tle, epoch, observer, observerLatitude, observerLongitude, endAtMs)
        }

        val passes = ArrayList<SatellitePass>()
        var passStart: Long? = null
        var ongoingAtStart = false
        var segmentStartIndex = 0
        if (samples.first().elevationDegrees >= minimumElevationDegrees) {
            passStart = startAtMs
            ongoingAtStart = true
        }
        for (index in 1 until samples.size) {
            val previous = samples[index - 1]
            val current = samples[index]
            if (passStart == null &&
                previous.elevationDegrees < minimumElevationDegrees &&
                current.elevationDegrees >= minimumElevationDegrees
            ) {
                passStart = crossingTime(tle, epoch, observer, observerLatitude, observerLongitude,
                    previous.atMs, current.atMs, minimumElevationDegrees, rising = true)
                segmentStartIndex = index - 1
                ongoingAtStart = false
            } else if (passStart != null &&
                previous.elevationDegrees >= minimumElevationDegrees &&
                current.elevationDegrees < minimumElevationDegrees
            ) {
                val passEnd = crossingTime(tle, epoch, observer, observerLatitude, observerLongitude,
                    previous.atMs, current.atMs, minimumElevationDegrees, rising = false)
                val segment = samples.subList(segmentStartIndex, index + 1)
                passes += buildPass(
                    tle, epoch, observer, observerLatitude, observerLongitude,
                    passStart, passEnd, segment, ongoingAtStart, ongoingAtEnd = false
                )
                passStart = null
                ongoingAtStart = false
            }
        }
        if (passStart != null) {
            val segment = samples.subList(segmentStartIndex.coerceIn(0, samples.lastIndex), samples.size)
            passes += buildPass(
                tle, epoch, observer, observerLatitude, observerLongitude,
                passStart, endAtMs, segment, ongoingAtStart, ongoingAtEnd = true
            )
        }
        return SatellitePassReport(
            satellite = satellite,
            generatedAtMs = System.currentTimeMillis(),
            observerLatitude = observerLatitude,
            observerLongitude = observerLongitude,
            observerAltitudeMeters = observerAltitudeMeters,
            horizonHours = horizonHours,
            minimumElevationDegrees = minimumElevationDegrees,
            passes = passes
        )
    }

    fun publishReport(report: SatellitePassReport, sourceUrl: String): List<WorldEncounter> {
        val targetId = "public:satellite:norad:${report.satellite.noradId}"
        val items = if (report.passes.isEmpty()) listOf<SatellitePass?>(null) else report.passes
        return items.mapIndexed { index, pass ->
            val summary = if (pass == null) {
                "SGP4 found no passes for ${report.satellite.name} above ${report.minimumElevationDegrees} degrees during the next ${report.horizonHours} hours at the supplied observer location."
            } else {
                "SGP4 predicts ${report.satellite.name} (NORAD ${report.satellite.noradId}) AOS ${java.time.Instant.ofEpochMilli(pass.aosAtMs)}, TCA ${java.time.Instant.ofEpochMilli(pass.tcaAtMs)} at ${"%.1f".format(pass.tcaElevationDegrees)} degrees, and LOS ${java.time.Instant.ofEpochMilli(pass.losAtMs)}."
            }
            val evidence = WorldEvidence(
                channel = WorldChannel.HTTP_API,
                grade = WorldEvidenceGrade.REFERENCE,
                sourceId = "sgp4.celestrak.pass-prediction",
                summary = summary,
                fingerprint = "sgp4:${report.satellite.noradId}:${pass?.aosAtMs ?: report.generatedAtMs}:$index",
                confidence = if (pass == null) 0.8 else 0.93,
                metadata = buildMap {
                    put("provider", "CelesTrak GP + Vallado SGP4/SDP4")
                    put("norad_id", report.satellite.noradId.toString())
                    put("tle_epoch_ms", report.satellite.epochMs.toString())
                    put("observer_latitude", report.observerLatitude.toString())
                    put("observer_longitude", report.observerLongitude.toString())
                    put("observer_altitude_m", report.observerAltitudeMeters.toString())
                    put("horizon_hours", report.horizonHours.toString())
                    put("minimum_elevation_degrees", report.minimumElevationDegrees.toString())
                    put("pass_count", report.passes.size.toString())
                    pass?.let {
                        put("aos_at_ms", it.aosAtMs.toString())
                        put("tca_at_ms", it.tcaAtMs.toString())
                        put("los_at_ms", it.losAtMs.toString())
                        put("aos_azimuth_degrees", it.aosAzimuthDegrees.toString())
                        put("tca_azimuth_degrees", it.tcaAzimuthDegrees.toString())
                        put("tca_elevation_degrees", it.tcaElevationDegrees.toString())
                        put("los_azimuth_degrees", it.losAzimuthDegrees.toString())
                        put("duration_seconds", it.durationSeconds.toString())
                        put("trajectory_points", it.trajectory.size.toString())
                        put("ground_track_points", it.groundTrack.size.toString())
                    }
                }
            )
            WorldEvidenceIngestion.publish(
                targetId = targetId,
                domain = WorldDomain.INFRASTRUCTURE,
                evidence = evidence,
                provenance = EvidenceProvenance(
                    sourceFamily = "celestrak.tle.sgP4-prediction",
                    acquisition = "derived-from-public-tle",
                    sourceUri = sourceUrl,
                    sourceRevision = "d1a655e41123ee25d5b2179d7706be90cbd568b7",
                    sourceObservedAtMs = report.satellite.epochMs,
                    retrievedAtMs = report.generatedAtMs
                ),
                candidateLabel = report.satellite.name,
                candidateConfidence = 0.93,
                candidateRationale = "The satellite name and NORAD catalog ID come from public TLE metadata. The pass timing is an SGP4 model prediction, not a current visual or radio observation."
            )
        }
    }

    private fun buildPass(
        tle: Tle,
        epoch: Date,
        observer: DoubleArray,
        observerLatitude: Double,
        observerLongitude: Double,
        aos: Long,
        los: Long,
        samples: List<SatelliteLookAngles>,
        ongoingAtStart: Boolean,
        ongoingAtEnd: Boolean
    ): SatellitePass {
        val best = samples.maxByOrNull { it.elevationDegrees }
            ?: lookAt(tle, epoch, observer, observerLatitude, observerLongitude, aos)
        var left = aos
        var right = los
        repeat(24) {
            val oneThird = left + (right - left) / 3
            val twoThirds = right - (right - left) / 3
            val e1 = lookAt(tle, epoch, observer, observerLatitude, observerLongitude, oneThird).elevationDegrees
            val e2 = lookAt(tle, epoch, observer, observerLatitude, observerLongitude, twoThirds).elevationDegrees
            if (e1 < e2) left = oneThird else right = twoThirds
        }
        val tca = lookAt(tle, epoch, observer, observerLatitude, observerLongitude, (left + right) / 2)
        val trajectory = (0..24).map { i ->
            val point = lookAt(tle, epoch, observer, observerLatitude, observerLongitude,
                aos + (los - aos) * i / 24)
            point.azimuthDegrees to point.elevationDegrees
        }
        val groundTrack = (0..48).map { i ->
            val point = lookAt(tle, epoch, observer, observerLatitude, observerLongitude,
                aos + (los - aos) * i / 48)
            point.subpointLatitude to point.subpointLongitude
        }
        return SatellitePass(
            aosAtMs = aos,
            tcaAtMs = tca.atMs,
            losAtMs = los,
            aosAzimuthDegrees = lookAt(tle, epoch, observer, observerLatitude, observerLongitude, aos).azimuthDegrees,
            tcaAzimuthDegrees = tca.azimuthDegrees,
            tcaElevationDegrees = tca.elevationDegrees,
            losAzimuthDegrees = lookAt(tle, epoch, observer, observerLatitude, observerLongitude, los).azimuthDegrees,
            durationSeconds = (los - aos) / 1000.0,
            trajectory = trajectory,
            groundTrack = groundTrack,
            ongoingAtStart = ongoingAtStart,
            ongoingAtEnd = ongoingAtEnd
        )
    }

    private fun crossingTime(
        tle: Tle,
        epoch: Date,
        observer: DoubleArray,
        observerLatitude: Double,
        observerLongitude: Double,
        lowerMs: Long,
        upperMs: Long,
        threshold: Double,
        rising: Boolean
    ): Long {
        var low = lowerMs
        var high = upperMs
        repeat(24) {
            val mid = (low + high) / 2
            val above = lookAt(tle, epoch, observer, observerLatitude, observerLongitude, mid)
                .elevationDegrees >= threshold
            if (above == rising) high = mid else low = mid
        }
        return (low + high) / 2
    }

    private fun lookAt(
        tle: Tle,
        epoch: Date,
        observer: DoubleArray,
        observerLatitude: Double,
        observerLongitude: Double,
        atMs: Long
    ): SatelliteLookAngles {
        val minutes = (atMs - epoch.time) / 60_000.0
        val rv = tle.getRV(minutes)
        val error = tle.getSgp4Error()
        require(error == 0) { "SGP4 propagation failed with error $error at ${Date(atMs)}." }
        val r = rv[0]
        val jd = atMs / 86_400_000.0 + 2_440_587.5
        val gmst = Sgp4.gstime(jd)
        val cosG = cos(gmst)
        val sinG = sin(gmst)
        val ecefX = cosG * r[0] + sinG * r[1]
        val ecefY = -sinG * r[0] + cosG * r[1]
        val ecefZ = r[2]

        val dx = ecefX - observer[0]
        val dy = ecefY - observer[1]
        val dz = ecefZ - observer[2]
        val lat = Math.toRadians(observerLatitude)
        val lon = Math.toRadians(observerLongitude)
        val east = -sin(lon) * dx + cos(lon) * dy
        val north = -sin(lat) * cos(lon) * dx - sin(lat) * sin(lon) * dy + cos(lat) * dz
        val up = cos(lat) * cos(lon) * dx + cos(lat) * sin(lon) * dy + sin(lat) * dz
        val range = sqrt(east * east + north * north + up * up)
        val az = (Math.toDegrees(atan2(east, north)) + 360.0) % 360.0
        val el = Math.toDegrees(atan2(up, sqrt(east * east + north * north)))
        val subpoint = ecefToGeodetic(ecefX, ecefY, ecefZ)
        return SatelliteLookAngles(atMs, az, el, range, subpoint.first, subpoint.second, subpoint.third)
    }

    private fun geodeticToEcef(latitude: Double, longitude: Double, altitudeKm: Double): DoubleArray {
        val lat = Math.toRadians(latitude)
        val lon = Math.toRadians(longitude)
        val sinLat = sin(lat)
        val cosLat = cos(lat)
        val n = EARTH_A_KM / sqrt(1.0 - EARTH_E2 * sinLat * sinLat)
        return doubleArrayOf(
            (n + altitudeKm) * cosLat * cos(lon),
            (n + altitudeKm) * cosLat * sin(lon),
            (n * (1.0 - EARTH_E2) + altitudeKm) * sinLat
        )
    }

    private fun ecefToGeodetic(x: Double, y: Double, z: Double): Triple<Double, Double, Double> {
        val lon = atan2(y, x)
        val p = sqrt(x * x + y * y)
        var lat = atan2(z, p * (1.0 - EARTH_E2))
        var altitude = 0.0
        repeat(10) {
            val sinLat = sin(lat)
            val n = EARTH_A_KM / sqrt(1.0 - EARTH_E2 * sinLat * sinLat)
            altitude = p / max(1.0e-12, cos(lat)) - n
            lat = atan2(z, p * (1.0 - EARTH_E2 * n / (n + altitude)))
        }
        return Triple(Math.toDegrees(lat), Math.toDegrees(lon), altitude)
    }
}
