package com.speedo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One recorded GPS sample of a trip (about one per second). */
data class TripSample(
    val timeMillis: Long,
    val lat: Double,
    val lon: Double,
    val speedKmh: Double?,
    val headingDeg: Double?,
    val accuracyM: Double?,
    val altitudeM: Double? = null,
    val speedLimitKmh: Double? = null,
) {
    val gpsValid: Boolean get() = lat in -90.0..90.0 && lon in -180.0..180.0 && accuracyM != null && accuracyM in 0.0..40.0
    val speedValid: Boolean get() = speedKmh != null && speedKmh in 0.0..250.0
}

data class TripEvent(val type: String, val timeMillis: Long, val high: Boolean, val value: Double)

data class SafetyScore(
    val score: Int?,
    val label: String,
    val coverage: Int,
    val components: Map<String, Double?>,
    val distanceKm: Double,
    val speedAssessed: Boolean,
    val comparable: Boolean,
    val confidence: String,
    val notes: List<String>,
)

data class ControlScore(val score: Int?, val label: String, val components: Map<String, Int>)

/**
 * The Speedo PWA's driver score, engine v2 (js/ai/data-processor.js, event-detector.js and
 * scoring-engine.js), ported 1:1 so trips score the same in the app as in the PWA.
 */
object DriverScore {
    const val VERSION = 2
    val MAX_POINTS = linkedMapOf("speedDiscipline" to 35.0, "braking" to 25.0, "acceleration" to 20.0, "cornering" to 10.0, "consistency" to 10.0)
    private val SCALE = mapOf("braking" to 50.0, "acceleration" to 50.0, "cornering" to 80.0)
    private const val RMS_FREE = 0.35
    private const val RMS_ZERO = 1.75
    private const val OVER_SHARE_ZERO = 0.25
    private const val MIN_LIMIT_COVERAGE = 0.5

    data class Feature(
        val timeMillis: Long,
        val speedKmh: Double?,
        val filteredSpeedKmh: Double?,
        val accel: Double?,
        val lateral: Double?,
        val accuracy: Double?,
        val valid: Boolean,
        val dt: Double?,
    )

    private fun angleDiff(a: Double, b: Double) = abs(((a - b + 540.0) % 360.0) - 180.0)

    fun features(samples: List<TripSample>): List<Feature> {
        val filtered = samples.mapIndexed { i, s ->
            val p = samples.getOrNull(i - 1)
            val n = samples.getOrNull(i + 1)
            if (p != null && n != null && s.speedValid && p.speedValid && n.speedValid &&
                s.timeMillis - p.timeMillis in 1..3000 && n.timeMillis - s.timeMillis in 1..3000
            ) {
                listOf(p.speedKmh!!, s.speedKmh!!, n.speedKmh!!).sorted()[1]
            } else {
                s.speedKmh
            }
        }
        return samples.mapIndexed { i, s ->
            val p = samples.getOrNull(i - 1)
            val dt = p?.let { (s.timeMillis - it.timeMillis) / 1000.0 }
            val accel = if (p != null && dt != null && dt > 0 && dt <= 3 && p.speedValid && s.speedValid) {
                ((filtered[i]!! - filtered[i - 1]!!) / 3.6) / dt
            } else null
            val q = samples.getOrNull(i - 2)
            val span = q?.let { (s.timeMillis - it.timeMillis) / 1000.0 }
            val lateral = if (q != null && span != null && span > 0 && span <= 4.5 && s.speedValid && q.speedValid &&
                s.headingDeg != null && q.headingDeg != null && (filtered[i] ?: 0.0) >= 15 && (filtered[i - 2] ?: 0.0) >= 15
            ) {
                (filtered[i]!! / 3.6) * (angleDiff(s.headingDeg, q.headingDeg) * PI / 180) / span
            } else null
            Feature(s.timeMillis, s.speedKmh, filtered[i], accel, lateral, s.accuracyM, s.gpsValid && s.speedValid, dt)
        }
    }

    /** event-detector.js: harsh braking, acceleration, sharp corners and overspeed. */
    fun detectEvents(samples: List<TripSample>): List<TripEvent> {
        val f = features(samples)
        val out = ArrayList<TripEvent>()
        val last = HashMap<String, Long>()
        fun ok(type: String, t: Long, gap: Long) = t - (last[type] ?: Long.MIN_VALUE / 2) > gap
        var overStart: Long? = null
        var prolongedReported = false
        for (i in 1 until f.size) {
            val x = f[i]
            val s = samples[i]
            val dt = x.dt ?: continue
            if (dt <= 0) continue
            if (x.accuracy == null || x.accuracy > 40 || dt > 10 || !x.valid || dt > 3 || x.accuracy > 25) {
                overStart = null; prolongedReported = false; continue
            }
            val a = x.accel
            if (a != null && a < -3 && (samples[i - 1].speedKmh ?: 0.0) > 20 && ok("braking", s.timeMillis, 5000)) {
                out += TripEvent("possible_harsh_braking", s.timeMillis, abs(a) > 4.5, a); last["braking"] = s.timeMillis
            }
            if (a != null && a > 2.5 && (x.speedKmh ?: 0.0) > 15 && ok("acceleration", s.timeMillis, 5000)) {
                out += TripEvent("possible_harsh_acceleration", s.timeMillis, a > 3.5, a); last["acceleration"] = s.timeMillis
            }
            val lat = x.lateral
            if (lat != null && lat >= 3 && (x.speedKmh ?: 0.0) > 15 && ok("cornering", s.timeMillis, 5000)) {
                out += TripEvent("possible_sharp_corner", s.timeMillis, lat >= 4.5, lat); last["cornering"] = s.timeMillis
            }
            val limit = s.speedLimitKmh
            val v = x.speedKmh ?: 0.0
            if (limit != null && limit > 0 && v > limit + 5) {
                if (overStart == null) overStart = s.timeMillis
                if (ok("overspeed", s.timeMillis, 30000)) {
                    out += TripEvent("overspeed", s.timeMillis, v > limit + 20, v - limit); last["overspeed"] = s.timeMillis
                }
                if (!prolongedReported && s.timeMillis - overStart >= 60000) {
                    out += TripEvent("prolonged_overspeed", s.timeMillis, true, 60.0); prolongedReported = true
                }
            } else {
                overStart = null; prolongedReported = false
            }
        }
        return out
    }

    private fun distanceM(a: TripSample, b: TripSample): Double {
        val r = 6_371_000.0
        val p = PI / 180
        val dLat = (b.lat - a.lat) * p
        val dLon = (b.lon - a.lon) * p
        val h = sin(dLat / 2).let { it * it } + cos(a.lat * p) * cos(b.lat * p) * sin(dLon / 2).let { it * it }
        return 2 * r * asin(sqrt(h))
    }

    fun distanceM(samples: List<TripSample>): Double {
        val valid = samples.filter { it.gpsValid && it.speedValid }
        var d = 0.0
        for (i in 1 until valid.size) {
            val a = valid[i - 1]
            val b = valid[i]
            val dt = (b.timeMillis - a.timeMillis) / 1000.0
            if (dt > 0 && dt <= 5 && (b.accuracyM ?: 99.0) <= 40) {
                val m = distanceM(a, b)
                if (m / dt < 70) d += m
            }
        }
        return d
    }

    private fun label(score: Int) = when {
        score >= 90 -> "Very consistent"
        score >= 80 -> "Consistent"
        score >= 65 -> "Developing"
        else -> "Needs review"
    }

    private fun r1(x: Double) = (x * 10).roundToInt() / 10.0

    /** scoring-engine.js calculateScore(): the safety score out of 100. */
    fun safety(samples: List<TripSample>, events: List<TripEvent>): SafetyScore {
        val valid = samples.filter { it.gpsValid && it.speedValid }
        val coverage = if (samples.isNotEmpty()) valid.size.toDouble() / samples.size else 0.0
        if (valid.size < 30 || coverage < 0.6) {
            return SafetyScore(null, "Insufficient data", (coverage * 100).roundToInt(), emptyMap(), 0.0, false, false, "limited",
                listOf("At least 30 reliable samples and 60% valid data coverage are required."))
        }
        val f = features(samples)
        val distance = distanceM(valid)
        val km = max(1.0, distance / 1000)
        var moving = 0.0
        var known = 0.0
        var over = 0.0
        val accels = ArrayList<Double>()
        for (i in 1 until samples.size) {
            val x = f[i]
            val s = samples[i]
            val dt = x.dt ?: continue
            if (!x.valid || dt <= 0 || dt > 5 || (x.accuracy ?: 99.0) > 40) continue
            val v = s.speedKmh ?: 0.0
            if (v > 8) {
                moving += dt
                val limit = s.speedLimitKmh
                if (limit != null && limit > 0) {
                    known += dt
                    if (v > limit + 5 && v > limit * 1.1) over += dt
                }
            }
            if (x.accel != null && dt <= 3 && (x.filteredSpeedKmh ?: 0.0) > 15) accels += x.accel
        }
        fun weighted(type: String) = events.filter { it.type == type }.sumOf { if (it.high) 1.5 else 1.0 } / km * 100
        val rates = mapOf(
            "braking" to weighted("possible_harsh_braking"),
            "acceleration" to weighted("possible_harsh_acceleration"),
            "cornering" to weighted("possible_sharp_corner"),
        )
        val limitCoverage = if (moving > 0) known / moving else 0.0
        val speedAssessed = limitCoverage >= MIN_LIMIT_COVERAGE && known >= 60
        val overShare = if (speedAssessed) over / known else null
        val rms = sqrt(accels.sumOf { it * it } / max(1, accels.size))
        val components = linkedMapOf<String, Double?>(
            "speedDiscipline" to overShare?.let { r1(35 * (1 - it / OVER_SHARE_ZERO).coerceIn(0.0, 1.0)) },
            "braking" to r1(25 * exp(-rates["braking"]!! / SCALE["braking"]!!)),
            "acceleration" to r1(20 * exp(-rates["acceleration"]!! / SCALE["acceleration"]!!)),
            "cornering" to r1(10 * exp(-rates["cornering"]!! / SCALE["cornering"]!!)),
            "consistency" to if (accels.size >= 20) r1(10 * (1 - (rms - RMS_FREE) / (RMS_ZERO - RMS_FREE)).coerceIn(0.0, 1.0)) else null,
        )
        var earned = 0.0
        var available = 0.0
        for ((k, v) in components) if (v != null) { earned += v; available += MAX_POINTS[k]!! }
        val score = Math.round(earned / available * 100).toInt()
        val distanceKm = Math.round(distance / 10.0) / 100.0
        val good = coverage >= 0.85
        val notes = buildList {
            if (!speedAssessed) add("Speed limits were not available for most of this trip, so speed discipline is not assessed and the other components are rescaled to 100.")
            if (distanceKm < 10) add("Trips under 10 km are scored but not used to compare drivers.")
        }
        return SafetyScore(
            score, label(score), (coverage * 100).roundToInt(), components, distanceKm, speedAssessed,
            comparable = good && distanceKm >= 10 && available >= 65,
            confidence = if (good && distanceKm >= 5) "good" else "limited",
            notes = notes,
        )
    }

    private fun percentile(values: List<Double>, q: Double): Double {
        val s = values.sorted()
        return if (s.isEmpty()) 0.0 else s[min(s.size - 1, floor(q * s.size).toInt())]
    }

    private fun sd(a: List<Double>): Double {
        if (a.size < 2) return 0.0
        val m = a.average()
        return sqrt(a.sumOf { (it - m) * (it - m) } / a.size)
    }

    /** scoring-engine.js calculateControlScore(): smoothness, not lap times. */
    fun control(samples: List<TripSample>): ControlScore {
        val valid = samples.filter { it.gpsValid && it.speedValid }
        val coverage = if (samples.isNotEmpty()) valid.size.toDouble() / samples.size else 0.0
        if (valid.size < 30 || coverage < 0.6) return ControlScore(null, "Insufficient data", emptyMap())
        val accels = ArrayList<Double>()
        val jerks = ArrayList<Double>()
        val laterals = ArrayList<Double>()
        var previous: Double? = null
        for (x in features(samples)) {
            val dt = x.dt
            if (!x.valid || x.accuracy == null || x.accuracy > 25 || dt == null || dt <= 0 || dt > 3) { previous = null; continue }
            if (x.accel != null && (x.filteredSpeedKmh ?: 0.0) > 15) {
                accels += x.accel
                previous?.let { jerks += abs(x.accel - it) / dt }
                previous = x.accel
            } else {
                previous = null
            }
            x.lateral?.let { laterals += it }
        }
        val comps = LinkedHashMap<String, Double>()
        val weights = LinkedHashMap<String, Double>()
        if (jerks.size >= 10) { comps["longitudinalSmoothness"] = (40 * (1 - max(0.0, percentile(jerks, 0.9) - 0.7) / 4.5)).coerceIn(0.0, 40.0); weights["longitudinalSmoothness"] = 0.4 }
        if (laterals.size >= 10) { comps["corneringSmoothness"] = (35 * (1 - max(0.0, percentile(laterals, 0.9) - 0.6) / 4.5)).coerceIn(0.0, 35.0); weights["corneringSmoothness"] = 0.35 }
        if (accels.size >= 20) { comps["accelerationConsistency"] = (25 * (1 - sd(accels) / 1.8)).coerceIn(0.0, 25.0); weights["accelerationConsistency"] = 0.25 }
        val available = weights.values.sum()
        if (available == 0.0) return ControlScore(null, "Insufficient dynamics", emptyMap())
        val maxima = mapOf("longitudinalSmoothness" to 40.0, "corneringSmoothness" to 35.0, "accelerationConsistency" to 25.0)
        val score = Math.round(comps.entries.sumOf { (k, v) -> v / maxima[k]!! * weights[k]!! } / available * 100).toInt()
        return ControlScore(score, label(score), comps.mapValues { Math.round(it.value).toInt() })
    }
}
