package com.speedo.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** A climb or descent on the road ahead, in metres from where the car is now. */
data class Climb(val startM: Double, val lengthM: Double, val gainM: Double, val maxGradePct: Double)

/**
 * Height maths for the Location tab: points along a route, climb and descent totals, the next real
 * climb ahead, and how steep a stretch is. Heights come from terrain data (Open-Meteo elevation,
 * about 90 m resolution), so short bumps are smoothed away on purpose.
 */
object TerrainMath {
    /** How a stretch of road is coloured: flat (under 3 %), moderate (3–6 %), steep (over 6 %). */
    enum class Band { FLAT, MODERATE, STEEP }

    fun band(gradePct: Double): Band = when {
        abs(gradePct) < 3.0 -> Band.FLAT
        abs(gradePct) <= 6.0 -> Band.MODERATE
        else -> Band.STEEP
    }

    /** Points every [stepM] along [line], starting [fromM] in, at most [count] of them. */
    fun sampleAlong(line: List<LatLon>, fromM: Double, stepM: Double, count: Int): List<LatLon> {
        if (line.size < 2 || count <= 0) return emptyList()
        val out = ArrayList<LatLon>(count)
        var target = fromM.coerceAtLeast(0.0)
        var walked = 0.0
        for (i in 1 until line.size) {
            val a = line[i - 1]
            val b = line[i]
            val seg = RouteTracker.distanceM(a, b)
            while (seg > 0 && target <= walked + seg && out.size < count) {
                val t = (target - walked) / seg
                out += LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
                target += stepM
            }
            walked += seg
            if (out.size >= count) break
        }
        if (out.size < count && target - stepM < walked && out.lastOrNull() != line.last()) out += line.last()
        return out
    }

    /** Total climb and descent, ignoring wiggles under [noiseM] (a small hysteresis, like cycling apps). */
    fun climbDescent(alts: List<Double>, noiseM: Double = 2.0): Pair<Double, Double> {
        if (alts.size < 2) return 0.0 to 0.0
        var up = 0.0
        var down = 0.0
        var ref = alts[0]
        for (a in alts.drop(1)) {
            val d = a - ref
            if (d >= noiseM) { up += d; ref = a } else if (d <= -noiseM) { down += -d; ref = a }
        }
        return up to down
    }

    /**
     * The first stretch ahead that climbs at least [minGainM] at an average of [minGradePct] or
     * more. [alts] are heights every [stepM] metres, the first one where the car is.
     */
    fun nextClimb(alts: List<Double>, stepM: Double, minGainM: Double = 15.0, minGradePct: Double = 3.0): Climb? {
        var i = 0
        while (i < alts.size - 1) {
            if (alts[i + 1] > alts[i]) {
                var j = i
                var steepest = 0.0
                while (j < alts.size - 1 && alts[j + 1] >= alts[j] - 1.0) {
                    steepest = max(steepest, (alts[j + 1] - alts[j]) / stepM * 100)
                    j++
                }
                // Trim a flat tail so the length is the real climb.
                while (j > i && alts[j] - alts[j - 1] < 0.5) j--
                val gain = alts[j] - alts[i]
                val length = (j - i) * stepM
                if (length > 0 && gain >= minGainM && gain / length * 100 >= minGradePct) {
                    return Climb(i * stepM, length, gain, steepest)
                }
                i = maxOf(j, i + 1)
            } else {
                i++
            }
        }
        return null
    }

    /** A point [distanceM] from [from] towards [bearingDeg]. */
    fun ahead(from: LatLon, bearingDeg: Double, distanceM: Double): LatLon {
        val r = 6_371_000.0
        val d = distanceM / r
        val b = Text.toRadians(bearingDeg)
        val la = Text.toRadians(from.lat)
        val lo = Text.toRadians(from.lon)
        val la2 = kotlin.math.asin(sin(la) * cos(d) + cos(la) * sin(d) * cos(b))
        val lo2 = lo + atan2(sin(b) * sin(d) * cos(la), cos(d) - sin(la) * sin(la2))
        return LatLon(Text.toDegrees(la2), Text.toDegrees(lo2))
    }

    /**
     * Height to show: mostly the terrain height under the car (steady), nudged by GPS (which
     * catches flyovers but jumps by ±10 m on its own).
     */
    fun blend(gpsM: Double?, groundM: Double?): Double? = when {
        groundM == null -> gpsM
        gpsM == null -> groundM
        else -> groundM + (gpsM - groundM).coerceIn(-15.0, 15.0) * 0.25
    }
}

/** What the sky is doing, from a WMO weather code (what Open-Meteo returns). */
enum class Sky(val label: String) {
    CLEAR("Clear"), PARTLY("Partly cloudy"), CLOUDY("Cloudy"), FOG("Fog"), DRIZZLE("Drizzle"),
    RAIN("Rain"), HEAVY_RAIN("Heavy rain"), STORM("Thunderstorm");

    val wet get() = this == DRIZZLE || this == RAIN || this == HEAVY_RAIN || this == STORM

    companion object {
        fun fromWmo(code: Int): Sky = when (code) {
            0, 1 -> CLEAR
            2 -> PARTLY
            3 -> CLOUDY
            45, 48 -> FOG
            in 51..57 -> DRIZZLE
            61, 63, 66, 80, 81 -> RAIN
            65, 67, 82 -> HEAVY_RAIN
            in 95..99 -> STORM
            in 71..77, 85, 86 -> CLOUDY
            else -> CLOUDY
        }
    }
}

/** US air-quality index bands, as a word and a level 0 (good) to 3 (bad). */
object AirQuality {
    fun level(aqi: Int): Int = when {
        aqi <= 50 -> 0
        aqi <= 100 -> 1
        aqi <= 150 -> 2
        else -> 3
    }
    fun word(aqi: Int): String = listOf("Good", "Moderate", "Poor", "Unhealthy")[level(aqi)]
}
