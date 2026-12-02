package com.speedo.core

import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

enum class ManeuverKind {
    DEPART, ARRIVE, STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, UTURN, ROUNDABOUT,
}

data class RouteStep(
    val kind: ManeuverKind,
    val type: String,
    val modifier: String?,
    val road: String,
    val exit: Int?,
    val distanceM: Double,
    val durationS: Double,
    val location: LatLon,
    val instruction: String,
)

data class Route(
    val geometry: List<LatLon>,
    val distanceM: Double,
    val durationS: Double,
    val steps: List<RouteStep>,
)

/** Decodes Google/OSRM encoded polylines (precision 5 or 6). */
object Polyline {
    fun decode(encoded: String, precision: Int = 6): List<LatLon> {
        val factor = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<LatLon>()
        var index = 0
        var lat = 0L
        var lon = 0L
        while (index < encoded.length) {
            var result = 0L
            var shift = 0
            var b: Int
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
            } while (b >= 0x20 && index < encoded.length)
            lat += if (result and 1L != 0L) (result shr 1).inv() else (result shr 1)
            result = 0
            shift = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
            } while (b >= 0x20 && index < encoded.length)
            lon += if (result and 1L != 0L) (result shr 1).inv() else (result shr 1)
            out += LatLon(lat / factor, lon / factor)
        }
        return out
    }
}

/** Spoken and written instructions from OSRM maneuver types and modifiers. */
object Instructions {
    fun kind(type: String, modifier: String?): ManeuverKind = when {
        type == "depart" -> ManeuverKind.DEPART
        type == "arrive" -> ManeuverKind.ARRIVE
        type in setOf("roundabout", "rotary", "roundabout turn") -> ManeuverKind.ROUNDABOUT
        else -> when (modifier) {
            "uturn" -> ManeuverKind.UTURN
            "sharp left" -> ManeuverKind.SHARP_LEFT
            "left" -> ManeuverKind.LEFT
            "slight left" -> ManeuverKind.SLIGHT_LEFT
            "sharp right" -> ManeuverKind.SHARP_RIGHT
            "right" -> ManeuverKind.RIGHT
            "slight right" -> ManeuverKind.SLIGHT_RIGHT
            else -> ManeuverKind.STRAIGHT
        }
    }

    private fun ordinal(n: Int): String = when {
        n % 100 in 11..13 -> "${n}th"
        n % 10 == 1 -> "${n}st"
        n % 10 == 2 -> "${n}nd"
        n % 10 == 3 -> "${n}rd"
        else -> "${n}th"
    }

    private fun side(modifier: String?) = if (modifier?.contains("left") == true) "left" else "right"

    fun text(type: String, modifier: String?, road: String, exit: Int?): String {
        val onto = if (road.isNotBlank()) " onto $road" else ""
        val turn = when (modifier) {
            "uturn" -> "Make a U-turn"
            "sharp left" -> "Turn sharp left"
            "left" -> "Turn left"
            "slight left" -> "Bear left"
            "sharp right" -> "Turn sharp right"
            "right" -> "Turn right"
            "slight right" -> "Bear right"
            else -> "Continue straight"
        }
        return when (type) {
            "depart" -> if (road.isNotBlank()) "Head along $road" else "Start driving"
            "arrive" -> "You have arrived"
            "turn", "end of road" -> turn + onto
            "new name", "continue", "notification", "use lane" ->
                if (modifier != null && modifier != "straight") turn + onto else "Continue" + onto
            "merge" -> "Merge$onto"
            "on ramp" -> "Take the ramp on the ${side(modifier)}$onto"
            "off ramp" -> "Take the exit on the ${side(modifier)}$onto"
            "fork" -> "Keep ${side(modifier)} at the fork$onto"
            "roundabout", "rotary", "roundabout turn" ->
                if (exit != null && exit > 0) "At the roundabout, take the ${ordinal(exit)} exit$onto" else "Go through the roundabout$onto"
            "exit roundabout", "exit rotary" -> "Exit the roundabout$onto"
            else -> turn + onto
        }
    }

    /** "300 m", "1.2 km". */
    fun shortDistance(m: Double): String = when {
        m < 1_000 -> "${(m / 10).roundToInt() * 10} m"
        else -> String.format(Locale.US, "%.1f km", m / 1_000)
    }

    /** "300 metres", "1.5 kilometres", for the voice. */
    fun spokenDistance(m: Double): String = when {
        m < 1_000 -> "${maxOf(50, (m / 50).roundToInt() * 50)} metres"
        else -> String.format(Locale.US, "%.1f kilometres", m / 1_000).replace(".0 ", " ")
    }
}

data class RouteState(
    val alongM: Double,
    val offsetM: Double,
    val nextStep: Int,
    val distanceToNextM: Double,
    val remainingM: Double,
    val remainingS: Double,
    val offRoute: Boolean,
    val arrived: Boolean,
)

/**
 * Follows the car along a route: snaps each GPS fix to the route line, finds the next maneuver,
 * remaining distance and time, and notices when the car has left the route.
 */
class RouteTracker(val route: Route) {
    private val points = route.geometry
    private val cumulative = DoubleArray(points.size)
    private val stepAt: DoubleArray
    private var lastIndex = 0
    private var offCount = 0
    val totalM: Double

    init {
        for (i in 1 until points.size) cumulative[i] = cumulative[i - 1] + distanceM(points[i - 1], points[i])
        totalM = cumulative.lastOrNull() ?: 0.0
        var searchFrom = 0
        stepAt = DoubleArray(route.steps.size) { k ->
            val loc = route.steps[k].location
            var best = searchFrom
            var bestD = Double.MAX_VALUE
            for (i in searchFrom until points.size) {
                val d = distanceM(points[i], loc)
                if (d < bestD) { bestD = d; best = i }
                if (bestD < 1 && i > best + 3) break
            }
            searchFrom = best
            cumulative.getOrElse(best) { 0.0 }
        }
    }

    fun update(pos: LatLon, accuracyM: Double? = null): RouteState {
        var (index, along, offset) = snap(pos, maxOf(0, lastIndex - 5), minOf(points.size - 2, lastIndex + 300))
        if (offset > 60) {
            val wide = snap(pos, 0, points.size - 2)
            if (wide.third < offset) { index = wide.first; along = wide.second; offset = wide.third }
        }
        lastIndex = index
        val limit = maxOf(40.0, (accuracyM ?: 0.0) * 1.5)
        offCount = if (offset > limit) offCount + 1 else 0
        var next = stepAt.indices.firstOrNull { it > 0 && stepAt[it] > along + 5 } ?: (route.steps.size - 1)
        if (next < 0) next = 0
        val toNext = ((stepAt.getOrElse(next) { totalM }) - along).coerceAtLeast(0.0)
        val remaining = (totalM - along).coerceAtLeast(0.0)
        val remainingS = if (totalM > 0) route.durationS * remaining / totalM else 0.0
        return RouteState(
            alongM = along,
            offsetM = offset,
            nextStep = next,
            distanceToNextM = toNext,
            remainingM = remaining,
            remainingS = remainingS,
            offRoute = offCount >= 3,
            arrived = remaining < 30 && offset < 60,
        )
    }

    private fun snap(p: LatLon, from: Int, to: Int): Triple<Int, Double, Double> {
        if (points.size < 2) return Triple(0, 0.0, if (points.isEmpty()) 0.0 else distanceM(points[0], p))
        var bestI = from
        var bestAlong = 0.0
        var bestD = Double.MAX_VALUE
        val kx = cos(p.lat * PI / 180) * 111_320.0
        val ky = 110_540.0
        for (i in from..maxOf(from, to)) {
            val a = points[i]
            val b = points[i + 1]
            val ax = (a.lon - p.lon) * kx
            val ay = (a.lat - p.lat) * ky
            val bx = (b.lon - p.lon) * kx
            val by = (b.lat - p.lat) * ky
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 > 0) (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val cx = ax + t * dx
            val cy = ay + t * dy
            val d = sqrt(cx * cx + cy * cy)
            if (d < bestD) {
                bestD = d
                bestI = i
                bestAlong = cumulative[i] + t * (cumulative[i + 1] - cumulative[i])
            }
        }
        return Triple(bestI, bestAlong, bestD)
    }

    companion object {
        fun distanceM(a: LatLon, b: LatLon): Double = GpsVehicleEstimator.haversineKm(a.lat, a.lon, b.lat, b.lon) * 1000.0
    }
}

/** Decides what to say and when: once far ahead, once close, once at the turn. */
class VoiceAnnouncer {
    private val said = HashSet<Long>()

    fun reset() = said.clear()

    fun next(route: Route, state: RouteState, speedKmh: Double?): String? {
        if (state.arrived) return once(route.steps.size - 1, 2, "You have arrived")
        val step = route.steps.getOrNull(state.nextStep) ?: return null
        val fast = (speedKmh ?: 0.0) > 60
        val far = if (fast) 1_500.0 else 600.0
        val near = if (fast) 400.0 else 150.0
        val now = if (fast) 120.0 else 50.0
        val d = state.distanceToNextM
        return when {
            d <= now -> once(state.nextStep, 2, step.instruction).also { mark(state.nextStep, 1); mark(state.nextStep, 0) }
            d <= near -> once(state.nextStep, 1, "In ${Instructions.spokenDistance(d)}, ${lower(step.instruction)}").also { mark(state.nextStep, 0) }
            d <= far && d > near + 100 -> once(state.nextStep, 0, "In ${Instructions.spokenDistance(d)}, ${lower(step.instruction)}")
            else -> null
        }
    }

    private fun key(step: Int, tier: Int) = step.toLong() * 10 + tier

    private fun mark(step: Int, tier: Int) { said += key(step, tier) }

    private fun once(step: Int, tier: Int, text: String): String? = if (said.add(key(step, tier))) text else null

    private fun lower(s: String) = s.replaceFirstChar { it.lowercaseChar() }
}

