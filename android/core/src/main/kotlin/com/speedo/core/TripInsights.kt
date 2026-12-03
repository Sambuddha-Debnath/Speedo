package com.speedo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/** One hard brake: speed fell by at least the threshold per second, merged while it lasted. */
data class HardBrake(val timeMillis: Long, val fromKmh: Double, val toKmh: Double, val seconds: Double, val lat: Double, val lon: Double)

/** What a drive was like, for the Trips screen. */
data class TripInsight(
    val totalMin: Double,
    val trafficMin: Double,
    val hardBrakes: List<HardBrake>,
    val topKmh: Double,
    val topAtMillis: Long?,
    val start: LatLon?,
    val end: LatLon?,
    val altMin: Double?,
    val altMax: Double?,
)

/**
 * Cleans recorded drives and reads what happened in them. Rules come from the PWA trip logs:
 * single-sample GPS spikes (a lone 250 km/h reading) are dropped, hard brakes are debounced so
 * one stop counts once, and "traffic" is time spent under a crawl speed.
 */
object TripInsights {
    /** A reading this far from both neighbours, in km/h, is a GPS spike. */
    const val SPIKE_KMH = 40.0

    /**
     * Drops lone GPS spikes: a sample whose speed is far above both neighbours, or whose position
     * would need an impossible speed to reach and leave. Real braking and accelerating survive.
     */
    fun clean(samples: List<TripSample>): List<TripSample> {
        if (samples.size < 3) return samples.filter { it.speedValid || it.speedKmh == null }
        val out = ArrayList<TripSample>(samples.size)
        for (i in samples.indices) {
            val s = samples[i]
            if (s.speedKmh != null && !s.speedValid) continue
            val prev = samples.getOrNull(i - 1)
            val next = samples.getOrNull(i + 1)
            if (prev != null && next != null) {
                val v = s.speedKmh
                val a = prev.speedKmh
                val b = next.speedKmh
                if (v != null && a != null && b != null && v - a > SPIKE_KMH && v - b > SPIKE_KMH) continue
                val jumpIn = impliedKmh(prev, s)
                val jumpOut = impliedKmh(s, next)
                val direct = impliedKmh(prev, next)
                if (jumpIn > 200 && jumpOut > 200 && direct < 200) continue
            }
            out += s
        }
        return out
    }

    private fun metres(a: TripSample, b: TripSample): Double {
        val kx = cos(a.lat * PI / 180) * 111_320.0
        val dx = (b.lon - a.lon) * kx
        val dy = (b.lat - a.lat) * 110_540.0
        return sqrt(dx * dx + dy * dy)
    }

    private fun impliedKmh(a: TripSample, b: TripSample): Double {
        val dt = (b.timeMillis - a.timeMillis) / 1000.0
        return if (dt <= 0) 0.0 else metres(a, b) / dt * 3.6
    }

    /** Minutes spent under [belowKmh] (stopped or crawling) between the first and last move. */
    fun trafficMinutes(samples: List<TripSample>, belowKmh: Double = 15.0): Double {
        var secs = 0.0
        for (i in 1 until samples.size) {
            val dt = (samples[i].timeMillis - samples[i - 1].timeMillis) / 1000.0
            if (dt <= 0 || dt > 30) continue
            val v = samples[i].speedKmh ?: continue
            if (v < belowKmh) secs += dt
        }
        return secs / 60
    }

    /**
     * Hard brakes: speed falling at [dropKmhPerS] or more, measured over each one-to-three
     * second step. A brake that lasts several seconds, or a second one within [mergeSeconds],
     * counts once.
     */
    fun hardBrakes(samples: List<TripSample>, dropKmhPerS: Double = 12.0, mergeSeconds: Double = 8.0): List<HardBrake> {
        val out = ArrayList<HardBrake>()
        var startIdx = -1
        var endIdx = -1
        fun close() {
            if (startIdx < 0) return
            val a = samples[startIdx]
            val b = samples[endIdx]
            val brake = HardBrake(a.timeMillis, a.speedKmh ?: 0.0, b.speedKmh ?: 0.0, (b.timeMillis - a.timeMillis) / 1000.0, b.lat, b.lon)
            val last = out.lastOrNull()
            if (last != null && (a.timeMillis - (last.timeMillis + (last.seconds * 1000).toLong())) / 1000.0 < mergeSeconds) {
                out[out.size - 1] = last.copy(toKmh = brake.toKmh, seconds = (b.timeMillis - last.timeMillis) / 1000.0, lat = b.lat, lon = b.lon)
            } else {
                out += brake
            }
            startIdx = -1
        }
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val dt = (b.timeMillis - a.timeMillis) / 1000.0
            val va = a.speedKmh
            val vb = b.speedKmh
            if (va == null || vb == null || dt <= 0 || dt > 3) { close(); continue }
            val rate = (va - vb) / dt
            if (rate >= dropKmhPerS && va >= 20) {
                if (startIdx < 0) startIdx = i - 1
                endIdx = i
            } else if (startIdx >= 0 && rate > 2) {
                endIdx = i // still slowing: extend the brake to where it eases off
            } else {
                close()
            }
        }
        close()
        return out
    }

    fun insight(raw: List<TripSample>, trafficKmh: Double = 15.0, brakeKmhPerS: Double = 12.0): TripInsight {
        val s = clean(raw)
        val top = s.filter { it.speedKmh != null }.maxByOrNull { it.speedKmh!! }
        val alts = s.mapNotNull { it.altitudeM }
        return TripInsight(
            totalMin = if (s.size >= 2) (s.last().timeMillis - s.first().timeMillis) / 60_000.0 else 0.0,
            trafficMin = trafficMinutes(s, trafficKmh),
            hardBrakes = hardBrakes(s, brakeKmhPerS),
            topKmh = top?.speedKmh ?: 0.0,
            topAtMillis = top?.timeMillis,
            start = s.firstOrNull()?.let { LatLon(it.lat, it.lon) },
            end = s.lastOrNull()?.let { LatLon(it.lat, it.lon) },
            altMin = alts.minOrNull(),
            altMax = alts.maxOrNull(),
        )
    }

    /** A short name for a point: a saved place within [radiusM], else null. */
    fun placeName(p: LatLon?, places: SavedPlaces, radiusM: Double = 400.0): String? {
        p ?: return null
        val named = listOfNotNull(places.home?.let { it to "Home" }, places.work?.let { it to "Office" }) +
            places.favourites.map { it to it.label() }
        return named.minByOrNull { (d, _) -> metres(p, d) }?.takeIf { (d, _) -> metres(p, d) <= radiusM }?.second
    }

    private fun metres(a: LatLon, d: Destination): Double {
        val kx = cos(a.lat * PI / 180) * 111_320.0
        val dx = (d.lon - a.lon) * kx
        val dy = (d.lat - a.lat) * 110_540.0
        return sqrt(dx * dx + dy * dy)
    }

    /** "Calm drive, heavy traffic" from the score and the share of time in traffic. */
    fun headline(score: Int?, trafficMin: Double, totalMin: Double): String {
        val drive = when {
            score == null -> "Drive"
            score >= 80 -> "Calm drive"
            score >= 60 -> "Mostly smooth drive"
            else -> "Rough drive"
        }
        val share = if (totalMin > 0) trafficMin / totalMin else 0.0
        val road = when {
            share >= 0.4 -> "heavy traffic"
            share >= 0.2 -> "some traffic"
            else -> "clear roads"
        }
        return "$drive, $road"
    }

    /** Signed minutes against the usual time for the same route, or null with fewer than 2 others. */
    fun versusUsual(minutes: Double, others: List<Double>): Pair<Double, Double>? {
        if (others.size < 2) return null
        val usual = others.sorted()[others.size / 2]
        return (minutes - usual) to usual
    }

    @Suppress("unused")
    private fun absDiff(a: Double, b: Double) = abs(a - b)
}
