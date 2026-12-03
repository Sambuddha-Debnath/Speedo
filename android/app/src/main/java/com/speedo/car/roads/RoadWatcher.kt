package com.speedo.car.roads

import com.speedo.car.Glance
import com.speedo.car.GpsFix
import com.speedo.core.GpsVehicleEstimator
import com.speedo.core.LatLon
import com.speedo.core.RoadRules
import com.speedo.core.RoadWay
import com.speedo.core.SpeedCamera
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Speed limits and speed cameras around the car from OpenStreetMap (Overpass API), refreshed
 * when the car has moved 600 m from the last area fetched. Same data the Speedo PWA uses.
 */
object RoadWatcher {
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    @Volatile private var ways: List<RoadWay> = emptyList()
    @Volatile private var cameras: List<SpeedCamera> = emptyList()
    @Volatile private var center: LatLon? = null
    private var lastAttempt = 0L
    private var lastCameraM: Int? = null

    fun onFix(fix: GpsFix) {
        val here = LatLon(fix.lat, fix.lon)
        val c = center
        val far = c == null || GpsVehicleEstimator.haversineKm(c.lat, c.lon, here.lat, here.lon) > 0.6
        val now = System.currentTimeMillis()
        if (far && now - lastAttempt > 30_000 && busy.compareAndSet(false, true)) {
            lastAttempt = now
            worker.execute {
                try { fetch(here) } catch (e: Exception) { Glance.log("Speed limits unavailable: ${e.message}") } finally { busy.set(false) }
            }
        }
        val info = RoadRules.lookup(here, fix.bearing?.toDouble()?.takeIf { (fix.speedKmh ?: 0f) > 5 }, ways, cameras)
        if (info.cameraAheadM != null && lastCameraM == null) Glance.log("Speed camera ahead, ${info.cameraAheadM} m")
        lastCameraM = info.cameraAheadM
        Glance.update { it.copy(speedLimitKmh = info.limitKmh, cameraAheadM = info.cameraAheadM, roadName = info.roadName) }
    }

    /**
     * The main Overpass server is often busy; these serve the same data. The drive log showed the
     * busy server answering with an XML error page (not JSON), which used to stop the search
     * instead of trying the next server; maps.mail.ru no longer resolves, so it is gone.
     */
    private val SERVERS = listOf(
        "https://overpass-api.de/api/interpreter?data=",
        "https://lz4.overpass-api.de/api/interpreter?data=",
        "https://z.overpass-api.de/api/interpreter?data=",
        "https://overpass.kumi.systems/api/interpreter?data=",
        "https://overpass.private.coffee/api/interpreter?data=",
    )
    /** The server that answered last time goes first next time. */
    @Volatile private var preferred = 0

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "SpeedoCar/0.5 (personal car display)")
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun fetch(at: LatLon) {
        val q = String.format(
            Locale.US,
            "[out:json][timeout:15];(way(around:900,%.5f,%.5f)[highway][highway!~\"footway|path|cycleway|steps|pedestrian|track|bridleway|corridor\"];node(around:1500,%.5f,%.5f)[highway=speed_camera];);out tags geom;",
            at.lat, at.lon, at.lat, at.lon,
        )
        var body: String? = null
        var last: Exception? = null
        val order = SERVERS.indices.sortedBy { if (it == preferred) -1 else it }
        for (i in order) {
            try {
                val text = get(SERVERS[i] + URLEncoder.encode(q, "UTF-8"))
                if (!text.trimStart().startsWith("{")) error("busy (${SERVERS[i].substringAfter("//").substringBefore('/')})")
                body = text
                preferred = i
                break
            } catch (e: Exception) {
                last = e
            }
        }
        if (body == null) throw last ?: IllegalStateException("no server")
        val elements = JSONObject(body).optJSONArray("elements") ?: return
        val w = ArrayList<RoadWay>()
        val cams = ArrayList<SpeedCamera>()
        for (i in 0 until elements.length()) {
            val e = elements.getJSONObject(i)
            val tags = e.optJSONObject("tags") ?: JSONObject()
            when (e.optString("type")) {
                "way" -> {
                    val g = e.optJSONArray("geometry") ?: continue
                    val pts = (0 until g.length()).map { g.getJSONObject(it).let { p -> LatLon(p.getDouble("lat"), p.getDouble("lon")) } }
                    w += RoadWay(e.getLong("id"), pts, RoadRules.parseMaxspeed(tags.optString("maxspeed").ifBlank { null }), tags.optString("highway").ifBlank { null }, tags.optString("name").ifBlank { null })
                }
                "node" -> cams += SpeedCamera(LatLon(e.getDouble("lat"), e.getDouble("lon")), RoadRules.parseMaxspeed(tags.optString("maxspeed").ifBlank { null }))
            }
        }
        ways = w
        cameras = cams
        center = at
    }
}
