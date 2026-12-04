package com.speedo.car.weather

import com.speedo.car.Glance
import com.speedo.car.GpsFix
import com.speedo.core.AirQuality
import com.speedo.core.Climb
import com.speedo.core.GpsVehicleEstimator
import com.speedo.core.LatLon
import com.speedo.core.Route
import com.speedo.core.Sky
import com.speedo.core.TerrainMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/** The weather where the car is, from Open-Meteo (free, no key, no sign-up). */
data class Weather(
    val atMillis: Long,
    val lat: Double,
    val lon: Double,
    val tempC: Double,
    val feelsC: Double?,
    val sky: Sky,
    val cloudPct: Int,
    val windKmh: Double?,
    val windFromDeg: Double?,
    val rainChancePct: Int?,
    val aqi: Int?,
    val sunrise: Long?,
    val sunset: Long?,
    /** One short alert at most, e.g. "Rain in 20 min" or "Rain for 25 more min". */
    val alert: String?,
) {
    val airWord get() = aqi?.let { AirQuality.word(it) }
}

/** Heights of the road ahead on the route, every [stepM] metres from [fromAlongM]. */
data class AheadProfile(
    val routeKey: Int,
    val fromAlongM: Double,
    val stepM: Double,
    val alts: List<Double>,
    val climb: Climb?,
    val upToEndM: Double,
    val downToEndM: Double,
)

/**
 * Weather, air quality and terrain heights for the Location tab. Weather refreshes every 15 min or
 * 5 km; terrain heights are fetched in batches along the road ahead (about one call per 2–3 km)
 * and kept for the drive, so the altitude can lean on the ground height instead of jumpy GPS.
 */
object Outdoors {
    private val worker = Executors.newSingleThreadExecutor()
    private val weatherBusy = AtomicBoolean(false)
    private val groundBusy = AtomicBoolean(false)
    private val aheadBusy = AtomicBoolean(false)

    private val _weather = MutableStateFlow<Weather?>(null)
    val weather: StateFlow<Weather?> = _weather.asStateFlow()
    private val _ahead = MutableStateFlow<AheadProfile?>(null)
    val ahead: StateFlow<AheadProfile?> = _ahead.asStateFlow()

    private var weatherTry = 0L
    private var groundTry = 0L
    private var aheadTry = 0L
    private var failuresLogged = 0

    /** Terrain heights by ~110 m grid cell: the sampled point and its height. */
    private val ground = ConcurrentHashMap<Long, Triple<Double, Double, Double>>()

    private fun cell(lat: Double, lon: Double): Long = Math.round(lat * 1000) * 1_000_000L + Math.round(lon * 1000)

    /** Terrain height under [lat],[lon] if a sampled point lies within 150 m. */
    fun groundAt(lat: Double, lon: Double): Double? {
        val la = Math.round(lat * 1000)
        val lo = Math.round(lon * 1000)
        var best: Double? = null
        var bestD = 150.0
        for (dla in -1L..1L) for (dlo in -1L..1L) {
            val p = ground[(la + dla) * 1_000_000L + (lo + dlo)] ?: continue
            val d = GpsVehicleEstimator.haversineKm(lat, lon, p.first, p.second) * 1000
            if (d < bestD) { bestD = d; best = p.third }
        }
        return best
    }

    fun onFix(fix: GpsFix) {
        val st = Glance.state.value
        if (!st.network.internet) return
        val now = System.currentTimeMillis()
        val w = _weather.value
        val moved = w == null || GpsVehicleEstimator.haversineKm(w.lat, w.lon, fix.lat, fix.lon) > 5
        if ((moved || now - w!!.atMillis > 15 * 60_000L) && now - weatherTry > 60_000L && weatherBusy.compareAndSet(false, true)) {
            weatherTry = now
            worker.execute { try { fetchWeather(fix.lat, fix.lon) } catch (e: Exception) { note("Weather unavailable: ${e.message}") } finally { weatherBusy.set(false) } }
        }
        val nav = st.nav
        val route = nav?.route
        val along = nav?.progress?.alongM
        if (route != null && along != null) {
            val key = System.identityHashCode(route)
            val a = _ahead.value
            if ((a == null || a.routeKey != key || along - a.fromAlongM > 1_500) && now - aheadTry > 20_000L && aheadBusy.compareAndSet(false, true)) {
                aheadTry = now
                worker.execute { try { fetchAhead(route, key, along) } catch (e: Exception) { note("Road heights unavailable: ${e.message}") } finally { aheadBusy.set(false) } }
            }
        } else if (_ahead.value != null) {
            _ahead.value = null
        }
        if (groundAt(fix.lat, fix.lon) == null && now - groundTry > 8_000L && groundBusy.compareAndSet(false, true)) {
            groundTry = now
            val here = LatLon(fix.lat, fix.lon)
            val pts = if (route != null && along != null) {
                TerrainMath.sampleAlong(route.geometry, (along - 100).coerceAtLeast(0.0), 100.0, 30)
            } else {
                val b = fix.bearing?.toDouble()?.takeIf { (fix.speedKmh ?: 0f) > 5f }
                listOf(here) + if (b != null) (1..24).map { TerrainMath.ahead(here, b, it * 100.0) } else emptyList()
            }
            worker.execute { try { fetchHeights(listOf(here) + pts) } catch (e: Exception) { note("Terrain heights unavailable: ${e.message}") } finally { groundBusy.set(false) } }
        }
    }

    private fun note(text: String) {
        // The log gets the first few failures, not one every minute.
        if (failuresLogged++ < 5) Glance.log(text)
    }

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "SpeedoCar/0.5 (personal car display)")
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    private fun fetchHeights(points: List<LatLon>): List<Double> {
        if (points.isEmpty()) return emptyList()
        val out = ArrayList<Double>(points.size)
        points.chunked(100).forEach { chunk ->
            val lats = chunk.joinToString(",") { String.format(Locale.US, "%.5f", it.lat) }
            val lons = chunk.joinToString(",") { String.format(Locale.US, "%.5f", it.lon) }
            val arr = get("https://api.open-meteo.com/v1/elevation?latitude=$lats&longitude=$lons").getJSONArray("elevation")
            chunk.forEachIndexed { i, p ->
                val e = arr.optDouble(i)
                out += e
                if (!e.isNaN()) ground[cell(p.lat, p.lon)] = Triple(p.lat, p.lon, e)
            }
        }
        if (ground.size > 20_000) ground.clear()
        return out
    }

    private fun fetchAhead(route: Route, key: Int, along: Double) {
        val near = TerrainMath.sampleAlong(route.geometry, along, 100.0, 41)
        val nearAlts = fetchHeights(near).filter { !it.isNaN() }
        // The rest of the route, coarser, for climb and descent to the destination.
        val total = route.distanceM
        val left = (total - along).coerceAtLeast(0.0)
        val step = maxOf(100.0, left / 99)
        val far = if (left > 4_100) TerrainMath.sampleAlong(route.geometry, along, step, 100) else emptyList()
        val farAlts = if (far.isNotEmpty()) fetchHeights(far).filter { !it.isNaN() } else nearAlts
        val (up, down) = TerrainMath.climbDescent(farAlts, 3.0)
        val climb = TerrainMath.nextClimb(nearAlts, 100.0)
        _ahead.value = AheadProfile(key, along, 100.0, nearAlts, climb, up, down)
        climb?.let { Glance.log("Climb ahead in ${(it.startM / 100).roundToInt() / 10.0} km: +${it.gainM.roundToInt()} m over ${(it.lengthM / 100).roundToInt() / 10.0} km") }
    }

    private fun fetchWeather(lat: Double, lon: Double) {
        val ll = String.format(Locale.US, "latitude=%.3f&longitude=%.3f", lat, lon)
        val j = get(
            "https://api.open-meteo.com/v1/forecast?$ll" +
                "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,wind_direction_10m,cloud_cover,precipitation" +
                "&minutely_15=precipitation&forecast_minutely_15=8&hourly=precipitation_probability&forecast_hours=2" +
                "&daily=sunrise,sunset&forecast_days=1&timezone=auto&timeformat=unixtime",
        )
        val cur = j.getJSONObject("current")
        val sky = Sky.fromWmo(cur.optInt("weather_code", 3))
        val rainNow = sky.wet || cur.optDouble("precipitation", 0.0) > 0.05
        val nowS = System.currentTimeMillis() / 1000
        val alert = j.optJSONObject("minutely_15")?.let { m ->
            val t = m.optJSONArray("time")
            val p = m.optJSONArray("precipitation")
            if (t == null || p == null) return@let null
            val slots = (0 until minOf(t.length(), p.length())).map { t.getLong(it) to p.optDouble(it, 0.0) }.filter { it.first + 900 > nowS }
            if (rainNow) {
                slots.firstOrNull { it.second < 0.05 }?.let { dry -> "Rain for ${(((dry.first - nowS) / 60).coerceAtLeast(5) / 5 * 5)} more min" }
            } else {
                slots.firstOrNull { it.second >= 0.1 && it.first - nowS <= 30 * 60 }?.let { wet -> "Rain in ${(((wet.first - nowS) / 60).coerceAtLeast(5) / 5 * 5)} min" }
            }
        }
        val daily = j.optJSONObject("daily")
        val rainPct = j.optJSONObject("hourly")?.optJSONArray("precipitation_probability")?.let { if (it.length() > 0) it.optInt(0) else null }
        val aqi = runCatching {
            get("https://air-quality-api.open-meteo.com/v1/air-quality?$ll&current=us_aqi").getJSONObject("current").optInt("us_aqi", -1).takeIf { it >= 0 }
        }.getOrNull()
        val w = Weather(
            atMillis = System.currentTimeMillis(), lat = lat, lon = lon,
            tempC = cur.getDouble("temperature_2m"),
            feelsC = cur.optDouble("apparent_temperature").takeIf { !it.isNaN() },
            sky = sky,
            cloudPct = cur.optInt("cloud_cover", 0),
            windKmh = cur.optDouble("wind_speed_10m").takeIf { !it.isNaN() },
            windFromDeg = cur.optDouble("wind_direction_10m").takeIf { !it.isNaN() },
            rainChancePct = rainPct,
            aqi = aqi,
            sunrise = daily?.optJSONArray("sunrise")?.optLong(0)?.takeIf { it > 0 }?.times(1000),
            sunset = daily?.optJSONArray("sunset")?.optLong(0)?.takeIf { it > 0 }?.times(1000),
            alert = alert,
        )
        if (_weather.value == null) Glance.log("Weather: ${w.tempC.roundToInt()}°C, ${w.sky.label.lowercase()}${w.aqi?.let { ", air $it" } ?: ""}")
        _weather.value = w
    }

    /** For the emulator tour: fixed weather (rain or clear) without the network. */
    fun demo(rain: Boolean) {
        val now = System.currentTimeMillis()
        val g = Glance.state.value.gps
        _weather.value = Weather(
            now, g?.lat ?: 12.97, g?.lon ?: 77.6, if (rain) 22.0 else 27.0, if (rain) 23.0 else 29.0,
            if (rain) Sky.RAIN else Sky.PARTLY, if (rain) 90 else 35, if (rain) 14.0 else 9.0, if (rain) 270.0 else 45.0,
            if (rain) 90 else 10, if (rain) 28 else 62, now - 6 * 3_600_000L, now + 3 * 3_600_000L,
            if (rain) "Rain for 25 more min" else null,
        )
    }
}
