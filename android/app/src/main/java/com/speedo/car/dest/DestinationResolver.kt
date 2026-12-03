package com.speedo.car.dest

import com.speedo.car.GpsFix
import com.speedo.car.Here
import com.speedo.core.GpsVehicleEstimator
import com.speedo.core.LatLon
import com.speedo.core.Destination
import com.speedo.core.DestinationParser
import com.speedo.core.DestinationRequest
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Turns a destination request into coordinates: follows share links, searches with Photon. */
object DestinationResolver {
    private const val USER_AGENT = "SpeedoCar/0.1 (personal car display)"

    fun resolve(request: DestinationRequest, near: GpsFix?): Destination = when (request) {
        is DestinationRequest.Resolved -> request.destination
        is DestinationRequest.Search -> search(request.query, near)
        is DestinationRequest.FollowLink -> followLink(request, near)
    }

    private fun followLink(request: DestinationRequest.FollowLink, near: GpsFix?): Destination {
        val (finalUrl, page) = fetchFollowingRedirects(request.url)
        when (val again = DestinationParser.parseUrl(finalUrl, request.nameHint)) {
            is DestinationRequest.Resolved -> return again.destination
            is DestinationRequest.Search -> return search(again.query, near)
            else -> Unit
        }
        DestinationParser.findCoordinatesInPage(page, pageTitle(page) ?: request.nameHint)?.let { return it }
        request.nameHint?.let { return search(it, near) }
        error("Couldn't find a place in that link")
    }

    /** Photon (OpenStreetMap search by Komoot), biased towards where the car is. */
    fun search(query: String, near: GpsFix?): Destination {
        val d = searchMany(query, near, 5).firstOrNull() ?: error("No place called \"$query\" found near the car")
        if (Here.kmTo(d.lat, d.lon) > Here.MAX_TRIP_KM) error("Only found \"${d.label()}\", far from the car. Try adding the area, e.g. \"$query, Bengaluru\"")
        return d
    }

    /**
     * Places matching [query], nearest first. Looks within ~130 km of the car first (live GPS,
     * else the last place Speedo saw), and only further away when nothing nearby matches.
     */
    fun searchMany(query: String, near: GpsFix?, limit: Int = 8): List<Destination> {
        val c = near?.let { LatLon(it.lat, it.lon) } ?: Here.best()
        val q = URLEncoder.encode(query, "UTF-8")
        val bias = String.format(Locale.US, "&lat=%.4f&lon=%.4f&location_bias_scale=0.5", c.lat, c.lon)
        val box = String.format(Locale.US, "&bbox=%.4f,%.4f,%.4f,%.4f", c.lon - 1.2, c.lat - 1.2, c.lon + 1.2, c.lat + 1.2)
        fun fetch(extra: String): List<Destination> {
            val features = JSONObject(get("https://photon.komoot.io/api/?limit=$limit&q=$q$bias$extra")).optJSONArray("features") ?: return emptyList()
            return (0 until features.length()).map { feature(features.getJSONObject(it), query) }
        }
        val nearby = fetch(box)
        val found = nearby.ifEmpty { fetch("") }
        return found.sortedBy { GpsVehicleEstimator.haversineKm(c.lat, c.lon, it.lat, it.lon) }
    }

    /** A short area name for a spot ("Kadubeesanahalli"), from Photon's reverse lookup; null offline. */
    fun areaName(lat: Double, lon: Double): String? = runCatching {
        val f = JSONObject(get("https://photon.komoot.io/reverse?lat=$lat&lon=$lon&limit=1")).optJSONArray("features")?.optJSONObject(0)
            ?: return null
        val p = f.optJSONObject("properties") ?: return null
        listOf("locality", "district", "street", "name", "city").map { p.optString(it) }.firstOrNull { it.isNotBlank() }
    }.getOrNull()

    private fun feature(f: JSONObject, query: String): Destination {
        val coords = f.getJSONObject("geometry").getJSONArray("coordinates")
        val p = f.optJSONObject("properties") ?: JSONObject()
        val street = listOf(p.optString("street"), p.optString("housenumber")).filter { it.isNotBlank() }.joinToString(" ")
        val title = p.optString("name").ifBlank { street }.ifBlank { query }
        val area = listOf(p.optString("district"), p.optString("city")).firstOrNull { it.isNotBlank() && it != title }
        val name = listOfNotNull(title, area).joinToString(", ")
        return Destination(coords.getDouble(1), coords.getDouble(0), name)
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 10_000
        c.setRequestProperty("User-Agent", USER_AGENT)
        c.setRequestProperty("Accept-Language", "en")
        try {
            if (c.responseCode !in 200..299) error("Search failed (HTTP ${c.responseCode})")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun fetchFollowingRedirects(start: String): Pair<String, String> {
        var url = start
        repeat(6) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 8_000
            c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1")
            try {
                val code = c.responseCode
                val location = c.getHeaderField("Location")
                if (code in 300..399 && location != null) {
                    url = URL(URL(url), location).toString()
                    if (DestinationParser.parseUrl(url) is DestinationRequest.Resolved) return url to ""
                } else {
                    val page = runCatching {
                        c.inputStream.bufferedReader().use { r ->
                            val buf = CharArray(300_000)
                            val n = r.read(buf)
                            if (n > 0) String(buf, 0, n) else ""
                        }
                    }.getOrDefault("")
                    return url to page
                }
            } finally {
                c.disconnect()
            }
        }
        return url to ""
    }

    private fun pageTitle(page: String): String? =
        Regex("""<meta property="og:title" content="([^"]+)"""").find(page)?.groupValues?.get(1)
            ?.replace("&amp;", "&")?.takeIf { it.isNotBlank() }
}
