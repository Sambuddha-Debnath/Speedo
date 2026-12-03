package com.speedo.car.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.speedo.car.GlanceState
import com.speedo.car.Prefs
import kotlin.math.roundToInt

/** A reading that can sit in one of the Home dash tiles. */
enum class Tile(val label: String, val obd: Boolean = false) {
    TRIP("Trip"),
    AVERAGE("Average"),
    ALTITUDE("Altitude"),
    HEADING("Heading"),
    TOP_SPEED("Top speed"),
    TRIP_TIME("Trip time"),
    GRADE("Grade"),
    HARD_BRAKES("Hard brakes"),
    PHONE_TEMP("Phone temp"),
    CLOCK_ETA("Arrival"),
    RPM("RPM", obd = true),
    COOLANT("Coolant", obd = true);

    /** Value and unit for the tile, "–" when unknown. */
    fun value(s: GlanceState): Pair<String, String> {
        val v = s.vehicle
        val t = v.trip
        return when (this) {
            TRIP -> "%.1f".format(t.distanceKm) to "km"
            AVERAGE -> (if (t.movingSeconds > 30) t.averageKmh.roundToInt().toString() else "–") to "km/h"
            ALTITUDE -> (v.altitudeM?.roundToInt()?.toString() ?: "–") to "m"
            HEADING -> (v.headingDeg?.let { compass(it) } ?: "–") to (v.headingDeg?.let { "${it.roundToInt()}°" } ?: "")
            TOP_SPEED -> (if (t.maxSpeedKmh > 0) t.maxSpeedKmh.roundToInt().toString() else "–") to "km/h"
            TRIP_TIME -> (t.movingSeconds / 60).roundToInt().toString() to "min"
            GRADE -> (v.gradePct?.let { (if (it > 0) "+" else "") + it.roundToInt() } ?: "–") to "%"
            HARD_BRAKES -> t.harshBraking.toString() to ""
            PHONE_TEMP -> (s.batteryTempC?.roundToInt()?.toString() ?: "–") to "°C"
            CLOCK_ETA -> (s.nav?.arrivalAtMillis?.let { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it)) } ?: "–") to ""
            RPM -> (v.rpm?.roundToInt()?.toString() ?: "–") to "rpm"
            COOLANT -> (v.coolantC?.roundToInt()?.toString() ?: "–") to "°C"
        }
    }

    companion object {
        fun compass(deg: Double): String {
            val names = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
            return names[(((deg % 360) + 360) % 360 / 45.0).roundToInt() % 8]
        }
    }
}

/**
 * How the Home dash is laid out. Changed from the pencil on Home or from Settings → Home; both
 * write here, so the screen updates at once and the choice stays every drive.
 */
object HomeSetup {
    val defaultTiles = listOf(Tile.TRIP, Tile.AVERAGE, Tile.ALTITUDE, Tile.HEADING)

    var fourTiles by mutableStateOf(true)
    var tiles by mutableStateOf(defaultTiles)
    var circleSpeed by mutableStateOf(false)
    var ribbonTop by mutableStateOf(false)
    var savePin by mutableStateOf(true)
    var doubleTapMap by mutableStateOf(true)
    var cameraBanner by mutableStateOf(true)

    /** True while the dash is being edited from the pencil. */
    var editing by mutableStateOf(false)

    /** Which tile slot the picker fills while editing. */
    var editSlot by mutableStateOf(0)

    fun load(c: Context) {
        fourTiles = Prefs.bool(c, "home_four_tiles", true)
        tiles = Prefs.str(c, "home_tiles", "").split(',').mapNotNull { n -> Tile.entries.firstOrNull { it.name == n } }
            .let { if (it.size == 4) it else defaultTiles }
        circleSpeed = Prefs.bool(c, "home_circle_speed", false)
        ribbonTop = Prefs.bool(c, "home_ribbon_top", false)
        savePin = Prefs.bool(c, "home_save_pin", true)
        doubleTapMap = Prefs.bool(c, "home_double_tap", true)
        cameraBanner = Prefs.bool(c, "home_camera_banner", true)
    }

    fun save(c: Context) {
        Prefs.setBool(c, "home_four_tiles", fourTiles)
        Prefs.setStr(c, "home_tiles", tiles.joinToString(",") { it.name })
        Prefs.setBool(c, "home_circle_speed", circleSpeed)
        Prefs.setBool(c, "home_ribbon_top", ribbonTop)
        Prefs.setBool(c, "home_save_pin", savePin)
        Prefs.setBool(c, "home_double_tap", doubleTapMap)
        Prefs.setBool(c, "home_camera_banner", cameraBanner)
    }

    fun setTile(slot: Int, tile: Tile) {
        tiles = tiles.toMutableList().also { it[slot] = tile }
    }

    fun reset() {
        fourTiles = true
        tiles = defaultTiles
        circleSpeed = false
        ribbonTop = false
    }
}
