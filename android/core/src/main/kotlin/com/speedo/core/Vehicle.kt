package com.speedo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sqrt

/** Where the car numbers come from. GPS and phone sensors today; the ELM327 replaces them later. */
enum class VehicleDataSource { GPS, OBD }

/**
 * Everything the Car screen shows, whatever the source. GPS fills the motion fields now; the
 * engine fields stay null until the OBD source exists, and then the same screen shows them.
 */
data class VehicleSnapshot(
    val source: VehicleDataSource = VehicleDataSource.GPS,
    val speedKmh: Double? = null,
    val accelMps2: Double? = null,
    val lateralMps2: Double? = null,
    val headingDeg: Double? = null,
    val altitudeM: Double? = null,
    val gradePct: Double? = null,
    val pitchDeg: Double? = null,
    val rollDeg: Double? = null,
    val tiltConfident: Boolean = false,
    val trip: TripStats = TripStats(),
    val lastEvent: DrivingEvent? = null,
    // Engine values: filled by the OBD source later.
    val rpm: Double? = null,
    val coolantC: Double? = null,
    val batteryV: Double? = null,
    val engineLoadPct: Double? = null,
    val throttlePct: Double? = null,
    val intakeC: Double? = null,
)

data class TripStats(
    val startedAtMillis: Long? = null,
    val movingSeconds: Double = 0.0,
    val distanceKm: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val harshBraking: Int = 0,
    val harshAcceleration: Int = 0,
    val sharpCorners: Int = 0,
) {
    val averageKmh: Double get() = if (movingSeconds > 0) distanceKm / (movingSeconds / 3600.0) else 0.0
}

enum class DrivingEventType { HARSH_BRAKING, HARSH_ACCELERATION, SHARP_CORNER }

data class DrivingEvent(val type: DrivingEventType, val atMillis: Long, val value: Double, val high: Boolean)

data class GpsSample(
    val timeMillis: Long,
    val lat: Double,
    val lon: Double,
    val speedKmh: Double?,
    val headingDeg: Double?,
    val altitudeM: Double?,
    val accuracyM: Double?,
)

private fun angleDiff(a: Double, b: Double): Double = abs(((a - b + 540.0) % 360.0) - 180.0)

private fun median3(a: Double, b: Double, c: Double): Double = listOf(a, b, c).sorted()[1]

/**
 * Speedo's GPS logic, ported from the PWA (data-processor.js, event-detector.js and the elevation
 * profile in main.js): median-of-3 speed, acceleration, sideways force from speed x turn rate,
 * smoothed altitude and road grade, trip totals and harsh-driving events with the same thresholds.
 */
class GpsVehicleEstimator {
    private val samples = ArrayDeque<GpsSample>()
    private val filtered = ArrayDeque<Double>()
    private val rawAltitudes = ArrayDeque<Double>()
    private var smoothAltitude: Double? = null
    private var grade: Double? = null
    private val altitudeTrail = ArrayDeque<Pair<Double, Double>>() // distance km, smoothed altitude
    private var trip = TripStats()
    private var lastEvent: DrivingEvent? = null
    private val lastEventAt = HashMap<DrivingEventType, Long>()

    fun resetTrip() {
        trip = TripStats()
        lastEvent = null
        lastEventAt.clear()
    }

    fun feed(s: GpsSample): VehicleSnapshot {
        val valid = s.accuracyM != null && s.accuracyM <= 40 && s.speedKmh != null && s.speedKmh in 0.0..250.0
        val previous = samples.lastOrNull()
        if (!valid) {
            return snapshot(s, null, null, null)
        }
        samples.addLast(s)
        while (samples.size > 3) samples.removeFirst()

        // Median of the last three speeds (needs them within 3 s of each other).
        val speed = s.speedKmh!!
        val smoothed = if (samples.size == 3 && samples[2].timeMillis - samples[0].timeMillis <= 6_000) {
            median3(samples[0].speedKmh!!, samples[1].speedKmh!!, speed)
        } else {
            speed
        }
        filtered.addLast(smoothed)
        while (filtered.size > 3) filtered.removeFirst()

        var accel: Double? = null
        if (previous != null && filtered.size >= 2) {
            val dt = (s.timeMillis - previous.timeMillis) / 1000.0
            if (dt > 0 && dt <= 3) accel = ((filtered[filtered.size - 1] - filtered[filtered.size - 2]) / 3.6) / dt
        }

        var lateral: Double? = null
        if (samples.size == 3 && filtered.size == 3) {
            val q = samples[0]
            val span = (s.timeMillis - q.timeMillis) / 1000.0
            val h1 = s.headingDeg
            val h0 = q.headingDeg
            if (span > 0 && span <= 4.5 && h1 != null && h0 != null && filtered[2] >= 15 && filtered[0] >= 15) {
                lateral = (filtered[2] / 3.6) * (angleDiff(h1, h0) * PI / 180.0) / span
            }
        }

        // Trip totals.
        if (previous != null) {
            val dt = (s.timeMillis - previous.timeMillis) / 1000.0
            if (dt > 0 && dt <= 10) {
                val stepKm = haversineKm(previous.lat, previous.lon, s.lat, s.lon)
                if (smoothed >= 3 && stepKm < 0.5) {
                    trip = trip.copy(
                        startedAtMillis = trip.startedAtMillis ?: s.timeMillis,
                        movingSeconds = trip.movingSeconds + dt,
                        distanceKm = trip.distanceKm + stepKm,
                    )
                }
            }
        }
        if (smoothed > trip.maxSpeedKmh) trip = trip.copy(maxSpeedKmh = smoothed)

        updateAltitude(s)
        detectEvents(s.timeMillis, accel, lateral, previous?.speedKmh ?: 0.0, smoothed)
        return snapshot(s, smoothed, accel, lateral)
    }

    private fun detectEvents(now: Long, accel: Double?, lateral: Double?, previousSpeed: Double, speed: Double) {
        fun fire(type: DrivingEventType, value: Double, high: Boolean) {
            val last = lastEventAt[type]
            if (last != null && now - last <= 5_000) return
            lastEventAt[type] = now
            lastEvent = DrivingEvent(type, now, value, high)
            trip = when (type) {
                DrivingEventType.HARSH_BRAKING -> trip.copy(harshBraking = trip.harshBraking + 1)
                DrivingEventType.HARSH_ACCELERATION -> trip.copy(harshAcceleration = trip.harshAcceleration + 1)
                DrivingEventType.SHARP_CORNER -> trip.copy(sharpCorners = trip.sharpCorners + 1)
            }
        }
        if (accel != null && accel < -3 && previousSpeed > 20) fire(DrivingEventType.HARSH_BRAKING, accel, abs(accel) > 4.5)
        if (accel != null && accel > 2.5 && speed > 15) fire(DrivingEventType.HARSH_ACCELERATION, accel, accel > 3.5)
        if (lateral != null && lateral >= 3 && speed > 15) fire(DrivingEventType.SHARP_CORNER, lateral, lateral >= 4.5)
    }

    /** Smoothed altitude and grade, as the PWA's elevation profile does it. */
    private fun updateAltitude(s: GpsSample) {
        val alt = s.altitudeM ?: return
        if ((s.accuracyM ?: 99.0) > 50) return
        rawAltitudes.addLast(alt)
        while (rawAltitudes.size > 5) rawAltitudes.removeFirst()
        val median = rawAltitudes.sorted()[rawAltitudes.size / 2]
        val sm = smoothAltitude?.let { it + 0.3 * (median - it) } ?: median
        smoothAltitude = sm
        val d = trip.distanceKm
        if (altitudeTrail.isEmpty() || d - altitudeTrail.last().first >= 0.01) altitudeTrail.addLast(d to sm)
        while (altitudeTrail.size > 1 && d - altitudeTrail[1].first >= 0.1) altitudeTrail.removeFirst()
        val ref = altitudeTrail.firstOrNull()
        if (ref != null && d - ref.first >= 0.05) {
            val g = ((sm - ref.second) / ((d - ref.first) * 1000.0) * 100.0).coerceIn(-40.0, 40.0)
            grade = grade?.let { it + 0.3 * (g - it) } ?: g
        }
    }

    private fun snapshot(s: GpsSample, speed: Double?, accel: Double?, lateral: Double?) = VehicleSnapshot(
        source = VehicleDataSource.GPS,
        speedKmh = speed,
        accelMps2 = accel,
        lateralMps2 = lateral,
        headingDeg = s.headingDeg,
        altitudeM = smoothAltitude ?: s.altitudeM,
        gradePct = grade,
        trip = trip,
        lastEvent = lastEvent,
    )

    /** Road grade in degrees, for the tilt reference. */
    fun gradeDeg(): Double? = grade?.let { atan(it / 100.0) * 180.0 / PI }

    companion object {
        fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371.0
            val dLat = Text.toRadians(lat2 - lat1)
            val dLon = Text.toRadians(lon2 - lon1)
            val a = kotlin.math.sin(dLat / 2).let { it * it } +
                cos(Text.toRadians(lat1)) * cos(Text.toRadians(lat2)) * kotlin.math.sin(dLon / 2).let { it * it }
            return 2 * r * kotlin.math.atan2(sqrt(a), sqrt(1 - a))
        }
    }
}

/**
 * Car pitch and roll from the phone's gravity sensor, ported from the PWA's gps-reference.js.
 * The first reading is taken as the reference mount position; then GPS keeps correcting it
 * during straight, steady driving, and learns which way is "nose up" from the hills.
 */
class TiltReference {
    var dP = 0.0; private set
    var dR = 0.0; private set
    var sg = 1; private set
    var n = 0; private set
    private var gn = 0
    private var gmx = 0.0
    private var gmy = 0.0
    private var gxy = 0.0
    private var gxx = 0.0
    private var reference: DoubleArray? = null

    val confident: Boolean get() = n >= 20

    fun restore(dP: Double, dR: Double, sg: Int, n: Int, reference: DoubleArray?) {
        this.dP = dP; this.dR = dR; this.sg = if (sg == -1) -1 else 1; this.n = n
        this.reference = reference?.takeIf { it.size == 3 }
    }

    fun referenceGravity(): DoubleArray? = reference?.copyOf()

    /** "This ground is level": the current mount position becomes the reference. */
    fun trust(gravity: DoubleArray) {
        reference = normalise(gravity)
        dP = 0.0; dR = 0.0; sg = 1; n = 30
        gn = 0; gmx = 0.0; gmy = 0.0; gxy = 0.0; gxx = 0.0
    }

    /** Pitch and roll of the phone relative to its reference mount position, before GPS correction. */
    fun measure(gravity: DoubleArray): Pair<Double, Double>? {
        val g = normalise(gravity) ?: return null
        val ref = reference ?: g.also { reference = it }
        // Lateral axis: the phone's x axis, made perpendicular to the reference "down".
        val x = doubleArrayOf(1.0, 0.0, 0.0)
        val dot = x[0] * ref[0] + x[1] * ref[1] + x[2] * ref[2]
        val lateral = normalise(doubleArrayOf(x[0] - dot * ref[0], x[1] - dot * ref[1], x[2] - dot * ref[2])) ?: return null
        val forward = cross(ref, lateral)
        val pitch = asin((g[0] * forward[0] + g[1] * forward[1] + g[2] * forward[2]).coerceIn(-1.0, 1.0)) * 180.0 / PI
        val roll = asin((g[0] * lateral[0] + g[1] * lateral[1] + g[2] * lateral[2]).coerceIn(-1.0, 1.0)) * 180.0 / PI
        return pitch to roll
    }

    fun apply(pitch: Double, roll: Double): Pair<Double, Double> = (sg * pitch - dP) to (roll - dR)

    /** Same rule as updateGpsReference() in the PWA. Returns true when it flipped the pitch sign. */
    fun update(pitch: Double, roll: Double, speedMps: Double, yawRateDps: Double, accel: Double, dt: Double, gradeDeg: Double?): Boolean {
        val steady = speedMps >= 4 && dt >= 0.4 && dt <= 3 && yawRateDps <= 3 && abs(accel) <= 0.8
        if (!steady) return false
        if (speedMps >= 6) dR += 0.01 * (roll - dR).coerceIn(-4.0, 4.0)
        var flipped = false
        if (gradeDeg != null) {
            dP += (if (n < 20) 0.08 else 0.04) * (sg * pitch - dP - gradeDeg).coerceIn(-4.0, 4.0)
            if (n < 999) n += 1
            // Correlate grade with the pitch as currently signed. (The PWA used the raw pitch here,
            // which flipped the sign back again after every 20 hill samples.)
            val signed = sg * pitch
            gn += 1
            val dx = gradeDeg - gmx
            gmx += dx / gn
            gmy += (signed - gmy) / gn
            gxy += dx * (signed - gmy)
            gxx += dx * (gradeDeg - gmx)
            if (gn >= 20 && gxx / gn >= 1.2) {
                if (gxy / gxx < -0.4) {
                    sg = -sg
                    dP = sg * pitch - gradeDeg
                    flipped = true
                }
                gn = 0; gmx = 0.0; gmy = 0.0; gxy = 0.0; gxx = 0.0
            }
        }
        return flipped
    }

    private fun normalise(v: DoubleArray): DoubleArray? {
        val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        if (len < 1e-6) return null
        return doubleArrayOf(v[0] / len, v[1] / len, v[2] / len)
    }

    private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )
}
