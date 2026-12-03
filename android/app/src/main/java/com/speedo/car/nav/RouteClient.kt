package com.speedo.car.nav

import com.speedo.core.Instructions
import com.speedo.core.LatLon
import com.speedo.core.Polyline
import com.speedo.core.Route
import com.speedo.core.RouteStep
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Driving routes from OSRM on OpenStreetMap data: FOSSGIS's public server first, the OSRM
 * project's demo server as a fallback. Both are free and keyless; keep requests to a minimum.
 */
object RouteClient {
    private val servers = listOf(
        "https://routing.openstreetmap.de/routed-car/route/v1/driving/",
        "https://router.project-osrm.org/route/v1/driving/",
    )

    /** Lanes per step for the turn card, when OSRM gives them: "left", "straight", "right"... */
    data class Lanes(val stepIndex: Int, val lanes: List<Pair<List<String>, Boolean>>)

    data class Result(val route: Route, val lanes: Map<Int, List<Pair<List<String>, Boolean>>>, val tolls: Boolean = false)

    /** Where the last route is kept, so a dead zone at the start of a drive still has guidance. */
    @Volatile var cacheFile: java.io.File? = null

    fun fetch(from: LatLon, to: LatLon, bearing: Double? = null): Result = fetchAll(from, to, bearing, alternatives = false).first()

    /** The best route and up to two alternatives, each marked when it uses a toll road. */
    fun fetchAll(from: LatLon, to: LatLon, bearing: Double? = null, alternatives: Boolean = true): List<Result> {
        var last: Exception? = null
        for (base in servers) {
            try {
                val body = get(url(base, from, to, bearing, alternatives))
                val result = parseAll(body)
                runCatching { cacheFile?.writeText(JSONObject().put("lat", to.lat).put("lon", to.lon).put("body", body).toString()) }
                return result
            } catch (e: Exception) {
                last = e
            }
        }
        cached(to)?.let {
            com.speedo.car.Glance.log("No internet for routing: using the saved route")
            return listOf(it)
        }
        throw last ?: IllegalStateException("No route")
    }

    private fun cached(to: LatLon): Result? = runCatching {
        val j = JSONObject(cacheFile?.readText() ?: return null)
        val d = com.speedo.core.GpsVehicleEstimator.haversineKm(j.getDouble("lat"), j.getDouble("lon"), to.lat, to.lon)
        if (d > 0.1) null else parse(j.getString("body"))
    }.getOrNull()

    private fun url(base: String, from: LatLon, to: LatLon, bearing: Double?, alternatives: Boolean): String {
        val coords = String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", from.lon, from.lat, to.lon, to.lat)
        val b = bearing?.let { String.format(Locale.US, "&bearings=%d,45;", it.toInt().mod(360)) } ?: ""
        return "$base$coords?overview=full&geometries=polyline6&steps=true&alternatives=${if (alternatives) "3" else "false"}$b"
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "SpeedoCar/0.2 (personal car display)")
        try {
            if (c.responseCode !in 200..299) error("Routing failed (HTTP ${c.responseCode})")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun parse(body: String): Result = parseAll(body).first()

    fun parseAll(body: String): List<Result> {
        val json = JSONObject(body)
        if (json.optString("code") != "Ok") error(json.optString("message", "No route found"))
        val routes = json.getJSONArray("routes")
        return (0 until minOf(3, routes.length())).map { parseRoute(routes.getJSONObject(it)) }
    }

    private fun parseRoute(r: JSONObject): Result {
        var tolls = false
        val geometry = Polyline.decode(r.getString("geometry"), 6)
        val steps = ArrayList<RouteStep>()
        val lanes = HashMap<Int, List<Pair<List<String>, Boolean>>>()
        val legs = r.getJSONArray("legs")
        for (l in 0 until legs.length()) {
            val arr = legs.getJSONObject(l).getJSONArray("steps")
            for (i in 0 until arr.length()) {
                val s = arr.getJSONObject(i)
                val m = s.getJSONObject("maneuver")
                val type = m.optString("type")
                val modifier = m.optString("modifier").ifBlank { null }
                val road = s.optString("name").ifBlank { s.optString("ref") }
                val exit = if (m.has("exit")) m.optInt("exit") else null
                val loc = m.getJSONArray("location")
                steps += RouteStep(
                    kind = Instructions.kind(type, modifier),
                    type = type,
                    modifier = modifier,
                    road = road,
                    exit = exit,
                    distanceM = s.optDouble("distance", 0.0),
                    durationS = s.optDouble("duration", 0.0),
                    location = LatLon(loc.getDouble(1), loc.getDouble(0)),
                    instruction = Instructions.text(type, modifier, road, exit),
                )
                // Lanes are given at the intersection where the maneuver happens.
                val inters = s.optJSONArray("intersections")
                if (!tolls && inters != null) {
                    for (k in 0 until inters.length()) {
                        val cls = inters.optJSONObject(k)?.optJSONArray("classes") ?: continue
                        if ((0 until cls.length()).any { cls.optString(it) == "toll" }) { tolls = true; break }
                    }
                }
                val first = inters?.optJSONObject(0)?.optJSONArray("lanes")
                if (first != null && first.length() > 1) {
                    lanes[steps.size - 1] = (0 until first.length()).map { k ->
                        val lane = first.getJSONObject(k)
                        val ind = lane.optJSONArray("indications")
                        val list = if (ind == null) emptyList() else (0 until ind.length()).map { ind.getString(it) }
                        list to lane.optBoolean("valid", false)
                    }
                }
            }
        }
        return Result(Route(geometry, r.optDouble("distance"), r.optDouble("duration"), steps), lanes, tolls)
    }
}
