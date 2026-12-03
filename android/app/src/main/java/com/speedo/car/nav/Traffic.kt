package com.speedo.car.nav

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.speedo.car.Prefs
import com.speedo.core.LatLon
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Optional live traffic from TomTom, switched on by pasting your own free TomTom key
 * (developer.tomtom.com). With a key: traffic colours and incident icons (closures, roadworks,
 * accidents) on the map, and arrival times from TomTom's traffic-aware travel time.
 * Without one, Speedo uses only the free OpenStreetMap services. The key stays on this phone.
 */
object Traffic {
    var key by mutableStateOf("")
    var showOnMap by mutableStateOf(true)
    val enabled: Boolean get() = key.isNotBlank()

    fun load(c: Context) {
        key = Prefs.str(c, "traffic_key", "")
        showOnMap = Prefs.bool(c, "traffic_map", true)
    }

    fun save(c: Context) {
        Prefs.setStr(c, "traffic_key", key.trim())
        Prefs.setBool(c, "traffic_map", showOnMap)
    }

    fun flowTiles(): String = "https://api.tomtom.com/traffic/map/4/tile/flow/relative0/{z}/{x}/{y}.png?tileSize=256&key=${key.trim()}"
    fun incidentTiles(): String = "https://api.tomtom.com/traffic/map/4/tile/incidents/s3/{z}/{x}/{y}.png?tileSize=256&key=${key.trim()}"

    /** Travel time in seconds with today's traffic, or null when there is no key or no answer. */
    fun travelTimeS(from: LatLon, to: LatLon): Double? {
        if (!enabled) return null
        val url = String.format(
            Locale.US,
            "https://api.tomtom.com/routing/1/calculateRoute/%.6f,%.6f:%.6f,%.6f/json?traffic=true&routeRepresentation=summaryOnly&key=%s",
            from.lat, from.lon, to.lat, to.lon, key.trim(),
        )
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 12_000
        try {
            if (c.responseCode != 200) error("TomTom HTTP ${c.responseCode}")
            val body = c.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(body).getJSONArray("routes").getJSONObject(0).getJSONObject("summary").getDouble("travelTimeInSeconds")
        } finally {
            c.disconnect()
        }
    }
}
