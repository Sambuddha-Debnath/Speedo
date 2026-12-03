package com.speedo.car.trips

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.speedo.car.Prefs

/** Trip choices from Settings → Trips; kept every drive. */
object TripSetup {
    val colourModes = listOf("Speed", "Smooth", "Height")

    var autoRecord by mutableStateOf(true)
    /** Recordings shorter than this (km) are hidden from the list, like moving the car in the lot. */
    var hideShortKm by mutableStateOf(0.5)
    var ignoreJumps by mutableStateOf(true)
    /** Speed lost per second (km/h) that counts as a hard brake. */
    var hardBrakeKmhPerS by mutableStateOf(12)
    /** Below this speed (km/h) time counts as traffic. */
    var trafficKmh by mutableStateOf(15)
    var colourBy by mutableStateOf("Speed")

    fun load(c: Context) {
        autoRecord = Prefs.bool(c, "trip_auto", true)
        hideShortKm = Prefs.str(c, "trip_hide_km", "0.5").toDoubleOrNull() ?: 0.5
        ignoreJumps = Prefs.bool(c, "trip_ignore_jumps", true)
        hardBrakeKmhPerS = Prefs.int(c, "trip_brake", 12)
        trafficKmh = Prefs.int(c, "trip_traffic", 15)
        colourBy = Prefs.str(c, "trip_colour", "Speed").takeIf { it in colourModes } ?: "Speed"
    }

    fun save(c: Context) {
        Prefs.setBool(c, "trip_auto", autoRecord)
        Prefs.setStr(c, "trip_hide_km", hideShortKm.toString())
        Prefs.setBool(c, "trip_ignore_jumps", ignoreJumps)
        Prefs.setInt(c, "trip_brake", hardBrakeKmhPerS)
        Prefs.setInt(c, "trip_traffic", trafficKmh)
        Prefs.setStr(c, "trip_colour", colourBy)
        Trips.refreshInsights()
    }

    fun reset() {
        autoRecord = true; hideShortKm = 0.5; ignoreJumps = true; hardBrakeKmhPerS = 12; trafficKmh = 15; colourBy = "Speed"
    }
}
