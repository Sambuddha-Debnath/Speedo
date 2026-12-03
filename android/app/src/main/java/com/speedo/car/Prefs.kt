package com.speedo.car

import android.content.Context
import com.speedo.core.Destination
import com.speedo.core.SavedPlaces
import org.json.JSONArray
import org.json.JSONObject

object Prefs {
    private const val FILE = "speedo"

    private fun p(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun autostart(context: Context): Boolean = p(context).getBoolean("autostart", true)
    fun setAutostart(context: Context, on: Boolean) = p(context).edit().putBoolean("autostart", on).apply()

    fun openOnPower(context: Context): Boolean = p(context).getBoolean("open_on_power", true)
    fun setOpenOnPower(context: Context, on: Boolean) = p(context).edit().putBoolean("open_on_power", on).apply()

    fun voice(context: Context): Boolean = p(context).getBoolean("voice", true)
    fun setVoice(context: Context, on: Boolean) = p(context).edit().putBoolean("voice", on).apply()

    fun style(context: Context): String = com.speedo.car.ui.Styles.key(p(context).getString("style", "blue") ?: "blue")
    fun setStyle(context: Context, style: String) = p(context).edit().putString("style", style).apply()

    /** "auto" (sunrise/sunset), "day" or "night". */
    fun dayNight(context: Context): String = p(context).getString("day_night", "auto") ?: "auto"
    fun setDayNight(context: Context, mode: String) = p(context).edit().putString("day_night", mode).apply()

    fun lastFix(context: Context): com.speedo.core.LatLon? {
        val p = p(context)
        if (!p.contains("last_lat")) return null
        return com.speedo.core.LatLon(p.getFloat("last_lat", 0f).toDouble(), p.getFloat("last_lon", 0f).toDouble())
    }

    fun setLastFix(context: Context, lat: Double, lon: Double) =
        p(context).edit().putFloat("last_lat", lat.toFloat()).putFloat("last_lon", lon.toFloat()).apply()

    fun places(context: Context): SavedPlaces = runCatching {
        val j = JSONObject(p(context).getString("places", "{}") ?: "{}")
        SavedPlaces(
            home = j.optJSONObject("home")?.let(::dest),
            work = j.optJSONObject("work")?.let(::dest),
            favourites = list(j.optJSONArray("favourites")),
            recents = list(j.optJSONArray("recents")),
        )
    }.getOrDefault(SavedPlaces())

    fun savePlaces(context: Context, places: SavedPlaces) {
        val j = JSONObject()
        places.home?.let { j.put("home", json(it)) }
        places.work?.let { j.put("work", json(it)) }
        j.put("favourites", JSONArray(places.favourites.map(::json)))
        j.put("recents", JSONArray(places.recents.map(::json)))
        p(context).edit().putString("places", j.toString()).apply()
    }

    private fun json(d: Destination) = JSONObject().put("lat", d.lat).put("lon", d.lon).put("name", d.name ?: "")
    private fun dest(j: JSONObject) = Destination(j.getDouble("lat"), j.getDouble("lon"), j.optString("name").ifBlank { null })
    private fun list(a: JSONArray?): List<Destination> =
        if (a == null) emptyList() else (0 until a.length()).mapNotNull { runCatching { dest(a.getJSONObject(it)) }.getOrNull() }

    fun str(context: Context, key: String, default: String): String = p(context).getString(key, default) ?: default
    fun setStr(context: Context, key: String, value: String) = p(context).edit().putString(key, value).apply()
    fun bool(context: Context, key: String, default: Boolean): Boolean = p(context).getBoolean(key, default)
    fun setBool(context: Context, key: String, value: Boolean) = p(context).edit().putBoolean(key, value).apply()
    fun int(context: Context, key: String, default: Int): Int = p(context).getInt(key, default)
    fun setInt(context: Context, key: String, value: Int) = p(context).edit().putInt(key, value).apply()
}
