package com.speedo.core

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/**
 * Sunrise and sunset for a place and day (NOAA's simplified solar position), used to switch the
 * screens and map between day and night by themselves.
 */
object SunTimes {
    private const val DAY_MS = 86_400_000L
    private const val J1970 = 2440588.0
    private const val J2000 = 2451545.0
    private const val RAD = PI / 180

    private fun toJulian(ms: Long) = ms / DAY_MS.toDouble() - 0.5 + J1970
    private fun fromJulian(j: Double) = ((j + 0.5 - J1970) * DAY_MS).toLong()

    /** Sunrise and sunset in epoch millis for the solar day around [atMillis], or null at polar day/night. */
    fun riseSet(atMillis: Long, lat: Double, lon: Double): Pair<Long, Long>? {
        val lw = -lon * RAD
        val phi = lat * RAD
        val d = toJulian(atMillis) - J2000
        val n = Math.round(d - 0.0009 - lw / (2 * PI)).toDouble()
        val ds = 0.0009 + lw / (2 * PI) + n
        val m = RAD * (357.5291 + 0.98560028 * ds)
        val c = RAD * (1.9148 * sin(m) + 0.02 * sin(2 * m) + 0.0003 * sin(3 * m))
        val l = m + c + RAD * 102.9372 + PI
        val dec = asin(sin(l) * sin(RAD * 23.4397))
        val transit = J2000 + ds + 0.0053 * sin(m) - 0.0069 * sin(2 * l)
        val cosH = (sin(-0.833 * RAD) - sin(phi) * sin(dec)) / (cos(phi) * cos(dec))
        if (cosH < -1 || cosH > 1) return null
        val w = acos(cosH)
        val set = transit + w / (2 * PI)
        val rise = transit - (set - transit)
        return fromJulian(rise) to fromJulian(set)
    }

    /** True between sunset and sunrise. Falls back to 19:00–06:00 local when the sun can't be computed. */
    fun isNight(atMillis: Long, lat: Double, lon: Double, localHour: Int): Boolean {
        val rs = riseSet(atMillis, lat, lon) ?: return localHour >= 19 || localHour < 6
        return atMillis < rs.first || atMillis > rs.second
    }
}
