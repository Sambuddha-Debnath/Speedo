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
    /** The car's position snapped onto the route line (for the map puck), or null when not on it. */
    val snapped: LatLon? = null,
    /** Direction of the route at the car, in degrees from north. */
    val routeBearing: Double? = null,
    /** False until the car first reaches the route (from a car park or a side road). */
    val joined: Boolean = true,
    /** "left" or "right": which side of the road the destination is on, near the end. */
    val arrivalSide: String? = null,
    /** How much slower than the router's estimate this drive is going (1.0 = as estimated). */
    val paceFactor: Double = 1.0,
)

/**
 * Follows the car along a route, the way phone navigation apps do:
 * - snaps each fix to the route, preferring segments that point the way the car is heading,
 *   so a parallel service road or the opposite carriageway doesn't steal the match;
 * - waits until the car has actually joined the route before it can be "off" it (starting in a
 *   car park far from the road used to trigger a reroute every 15 s);
 * - calls the car off-route only when it is moving, the fix is good, and it has stayed away
 *   for several seconds;
 * - learns from the drive so far how much slower than the router's estimate traffic is, and
 *   scales the remaining time by that.
 */
class RouteTracker(val route: Route) {
    private val points = route.geometry
    private val cumulative = DoubleArray(points.size)
    private val stepAt: DoubleArray
    private var lastIndex = 0
    private var offSince: Long? = null
    private var offFixes = 0
    private var joined = false
    private var startedAt: Long? = null
    private var startAlong = 0.0
    private var pace = 1.0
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

    /**
     * A traffic-aware estimate of the time left (from a traffic service) sets the pace directly;
     * the drive's own pace keeps adjusting it afterwards.
     */
    fun useTrafficEstimate(remainingS: Double, remainingM: Double) {
        if (totalM <= 0 || remainingM <= 0) return
        val routerS = route.durationS * remainingM / totalM
        if (routerS > 0) pace = (remainingS / routerS).coerceIn(0.8, 4.0)
    }

    /** For a route that is being replaced after a reroute: the new one starts on the road the car is on. */
    fun markJoined() { joined = true }

    fun update(
        pos: LatLon,
        accuracyM: Double? = null,
        speedKmh: Double? = null,
        headingDeg: Double? = null,
        timeMillis: Long = System.currentTimeMillis(),
    ): RouteState {
        val moving = (speedKmh ?: 0.0) >= 8.0
        val heading = if (moving) headingDeg else null
        var (index, along, offset) = snap(pos, maxOf(0, lastIndex - 5), minOf(points.size - 2, lastIndex + 300), heading)
        if (offset > 60) {
            val wide = snap(pos, 0, points.size - 2, heading)
            if (wide.third < offset) { index = wide.first; along = wide.second; offset = wide.third }
        }
        lastIndex = index
        val acc = accuracyM ?: 10.0
        if (!joined && offset <= maxOf(25.0, acc)) joined = true

        // Off route: joined, moving, a usable fix, clearly away from the line, for 5 s and 3 fixes.
        val limit = maxOf(45.0, acc * 2)
        val away = joined && moving && acc <= 50 && offset > limit
        if (away) {
            if (offSince == null) offSince = timeMillis
            offFixes++
        } else {
            offSince = null
            offFixes = 0
        }
        val offRoute = away && offFixes >= 3 && timeMillis - (offSince ?: timeMillis) >= 5_000

        var next = stepAt.indices.firstOrNull { it > 0 && stepAt[it] > along + 5 } ?: (route.steps.size - 1)
        if (next < 0) next = 0
        val toNext = ((stepAt.getOrElse(next) { totalM }) - along).coerceAtLeast(0.0)
        val remaining = (totalM - along).coerceAtLeast(0.0)

        // Pace: actual time for the distance covered so far against the router's time for it.
        if (joined && startedAt == null) { startedAt = timeMillis; startAlong = along }
        startedAt?.let { t0 ->
            val coveredM = along - startAlong
            val elapsedS = (timeMillis - t0) / 1000.0
            if (coveredM > 500 && elapsedS > 120 && totalM > 0) {
                val expectedS = route.durationS * coveredM / totalM
                val raw = (elapsedS / expectedS).coerceIn(0.8, 4.0)
                pace += (raw - pace) * 0.05
            }
        }
        val remainingS = if (totalM > 0) route.durationS * remaining / totalM * pace else 0.0

        val segBearing = if (points.size >= 2) bearing(points[index], points[minOf(index + 1, points.size - 1)]) else null
        val onLine = joined && offset <= maxOf(30.0, acc)
        val snappedPoint = if (onLine) pointAt(index, along) else null
        val side = if (remaining < 500) arrivalSide() else null
        return RouteState(
            alongM = along,
            offsetM = offset,
            nextStep = next,
            distanceToNextM = toNext,
            remainingM = remaining,
            remainingS = remainingS,
            offRoute = offRoute,
            arrived = remaining < 30 && offset < 60,
            snapped = snappedPoint,
            routeBearing = segBearing,
            joined = joined,
            arrivalSide = side,
            paceFactor = pace,
        )
    }

    private fun pointAt(i: Int, along: Double): LatLon {
        if (points.size < 2) return points.firstOrNull() ?: LatLon(0.0, 0.0)
        val a = points[i]
        val b = points[minOf(i + 1, points.size - 1)]
        val len = cumulative[minOf(i + 1, points.size - 1)] - cumulative[i]
        val t = if (len > 0) ((along - cumulative[i]) / len).coerceIn(0.0, 1.0) else 0.0
        return LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    /** Which side the destination point sits on, relative to the last stretch of the route (India drives on the left). */
    private fun arrivalSide(): String? {
        val dest = route.steps.lastOrNull()?.location ?: return null
        if (points.size < 2) return null
        val end = points.last()
        // Walk back about 40 m to get the direction of travel at the end.
        var k = points.size - 2
        while (k > 0 && cumulative.last() - cumulative[k] < 40) k--
        val a = points[k]
        val kx = cos(end.lat * PI / 180) * 111_320.0
        val dx = (end.lon - a.lon) * kx
        val dy = (end.lat - a.lat) * 110_540.0
        val px = (dest.lon - a.lon) * kx
        val py = (dest.lat - a.lat) * 110_540.0
        val cross = dx * py - dy * px
        if (kotlin.math.abs(cross) / maxOf(1.0, sqrt(dx * dx + dy * dy)) < 3) return null
        return if (cross > 0) "left" else "right"
    }

    private fun snap(p: LatLon, from: Int, to: Int, heading: Double? = null): Triple<Int, Double, Double> {
        if (points.size < 2) return Triple(0, 0.0, if (points.isEmpty()) 0.0 else distanceM(points[0], p))
        var bestI = from
        var bestAlong = 0.0
        var bestD = Double.MAX_VALUE
        var bestScore = Double.MAX_VALUE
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
            // A segment pointing against the car's heading is a worse match (opposite lane, flyover above).
            val score = if (heading != null && len2 > 1) {
                val seg = (Math.toDegrees(kotlin.math.atan2(dx, dy)) + 360) % 360
                val diff = kotlin.math.abs(((seg - heading + 540) % 360) - 180)
                d + if (diff > 100) 40.0 else if (diff > 60) 15.0 else 0.0
            } else d
            if (score < bestScore) {
                bestScore = score
                bestD = d
                bestI = i
                bestAlong = cumulative[i] + t * (cumulative[i + 1] - cumulative[i])
            }
        }
        return Triple(bestI, bestAlong, bestD)
    }

    companion object {
        fun distanceM(a: LatLon, b: LatLon): Double = GpsVehicleEstimator.haversineKm(a.lat, a.lon, b.lat, b.lon) * 1000.0

        fun bearing(a: LatLon, b: LatLon): Double {
            val kx = cos(a.lat * PI / 180)
            return (Math.toDegrees(kotlin.math.atan2((b.lon - a.lon) * kx, b.lat - a.lat)) + 360) % 360
        }
    }
}

/** Decides what to say and when: once far ahead, once close, once at the turn. */
class VoiceAnnouncer {
    private val said = HashSet<Long>()

    fun reset() = said.clear()

    fun next(route: Route, state: RouteState, speedKmh: Double?): String? {
        if (state.arrived) return once(route.steps.size - 1, 2, "You have arrived" + (state.arrivalSide?.let { ". Your destination is on the $it" } ?: ""))
        val step = route.steps.getOrNull(state.nextStep) ?: return null
        val fast = (speedKmh ?: 0.0) > 60
        val far = if (fast) 1_500.0 else 600.0
        val near = if (fast) 400.0 else 150.0
        val now = if (fast) 120.0 else 50.0
        val d = state.distanceToNextM
        return when {
            d <= now -> once(state.nextStep, 2, step.instruction + then(route, state)).also { mark(state.nextStep, 1); mark(state.nextStep, 0) }
            d <= near -> once(state.nextStep, 1, "In ${Instructions.spokenDistance(d)}, ${lower(step.instruction)}" + then(route, state)).also { mark(state.nextStep, 0) }
            d <= far && d > near + 100 -> once(state.nextStep, 0, "In ${Instructions.spokenDistance(d)}, ${lower(step.instruction)}")
            else -> null
        }
    }

    /** ", then turn right" when the following turn comes within 250 m, like the big apps do. */
    private fun then(route: Route, state: RouteState): String {
        val after = route.steps.getOrNull(state.nextStep + 1) ?: return ""
        val gap = route.steps.getOrNull(state.nextStep)?.let { it.distanceM } ?: return ""
        if (gap > 250 || after.kind == ManeuverKind.STRAIGHT) return ""
        val text = if (after.kind == ManeuverKind.ARRIVE) "then you will arrive" else "then ${lower(after.instruction)}"
        return ", $text"
    }

    private fun key(step: Int, tier: Int) = step.toLong() * 10 + tier

    private fun mark(step: Int, tier: Int) { said += key(step, tier) }

    private fun once(step: Int, tier: Int, text: String): String? = if (said.add(key(step, tier))) text else null

    private fun lower(s: String) = s.replaceFirstChar { it.lowercaseChar() }
}

