package com.speedo.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/** A road from OpenStreetMap with its speed limit (km/h), or a highway type to guess from. */
data class RoadWay(val id: Long, val points: List<LatLon>, val maxspeedKmh: Int?, val highway: String?, val name: String? = null)

/** A speed camera from OpenStreetMap (highway=speed_camera). */
data class SpeedCamera(val at: LatLon, val maxspeedKmh: Int?)

data class RoadInfo(val limitKmh: Int?, val limitGuessed: Boolean, val cameraAheadM: Int?, val cameraLimitKmh: Int?, val roadName: String? = null)

/**
 * Speed limits and camera alerts from OpenStreetMap data (fetched around the car with Overpass),
 * as the Speedo PWA does: nearest matching road within 25 m, cameras within 600 m ahead.
 */
object RoadRules {
    /** "50", "50 km/h", "30 mph", "IN:urban" → km/h. */
    fun parseMaxspeed(raw: String?): Int? {
        val s = raw?.trim()?.lowercase() ?: return null
        if (s.isEmpty() || s == "none" || s == "signals" || s == "variable") return null
        Regex("""^(\d+(?:\.\d+)?)\s*(mph|km/h|kmh|kph)?""").find(s)?.let { m ->
            val v = m.groupValues[1].toDouble()
            return (if (m.groupValues[2] == "mph") v * 1.609344 else v).toInt()
        }
        return when {
            s.endsWith(":urban") -> 50
            s.endsWith(":rural") -> 80
            s.endsWith(":motorway") -> 120
            s.endsWith(":living_street") -> 20
            else -> null
        }
    }

    /** Typical Indian limits when a road has no maxspeed tag; shown as a guess. */
    fun guessForHighway(highway: String?): Int? = when (highway) {
        "motorway", "motorway_link" -> 100
        "trunk", "trunk_link" -> 80
        "primary", "primary_link" -> 60
        "secondary", "secondary_link", "tertiary", "tertiary_link" -> 50
        "residential", "unclassified" -> 30
        "living_street", "service" -> 20
        else -> null
    }

    private fun xy(origin: LatLon, p: LatLon): Pair<Double, Double> {
        val kx = cos(origin.lat * PI / 180) * 111_320.0
        return (p.lon - origin.lon) * kx to (p.lat - origin.lat) * 110_540.0
    }

    /** Distance in metres from [p] to the polyline, and the bearing of the nearest segment. */
    fun distanceToWay(p: LatLon, way: RoadWay): Pair<Double, Double>? {
        if (way.points.size < 2) return null
        var best = Double.MAX_VALUE
        var bearing = 0.0
        for (i in 0 until way.points.size - 1) {
            val (ax, ay) = xy(p, way.points[i])
            val (bx, by) = xy(p, way.points[i + 1])
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 > 0) (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val cx = ax + t * dx
            val cy = ay + t * dy
            val d = sqrt(cx * cx + cy * cy)
            if (d < best) {
                best = d
                bearing = (atan2(dx, dy) * 180 / PI + 360) % 360
            }
        }
        return best to bearing
    }

    private fun angleDiff(a: Double, b: Double) = abs(((a - b + 540.0) % 360.0) - 180.0)

    fun lookup(pos: LatLon, headingDeg: Double?, ways: List<RoadWay>, cameras: List<SpeedCamera>): RoadInfo {
        var bestWay: RoadWay? = null
        var bestScore = Double.MAX_VALUE
        for (w in ways) {
            val (d, b) = distanceToWay(pos, w) ?: continue
            if (d > 25) continue
            // Prefer roads that run the way the car is heading (either direction of travel).
            val turn = headingDeg?.let { minOf(angleDiff(it, b), angleDiff(it, (b + 180) % 360)) } ?: 0.0
            val score = d + turn * 0.5
            if (score < bestScore) {
                bestScore = score
                bestWay = w
            }
        }
        val tagged = bestWay?.maxspeedKmh
        val guess = if (tagged == null) guessForHighway(bestWay?.highway) else null
        var camM: Double? = null
        var camLimit: Int? = null
        for (c in cameras) {
            val (x, y) = xy(pos, c.at)
            val d = sqrt(x * x + y * y)
            if (d > 600) continue
            if (headingDeg != null && d > 30) {
                val toCam = (atan2(x, y) * 180 / PI + 360) % 360
                if (angleDiff(toCam, headingDeg) > 45) continue
            }
            if (camM == null || d < camM) {
                camM = d
                camLimit = c.maxspeedKmh
            }
        }
        return RoadInfo(tagged ?: guess, tagged == null && guess != null, camM?.toInt(), camLimit, bestWay?.name)
    }
}
