package com.speedo.car

import android.annotation.SuppressLint
import android.location.LocationManager
import com.speedo.core.GpsVehicleEstimator
import com.speedo.core.LatLon

/**
 * Where the car is, as well as Speedo knows: the live GPS fix, else the last fix it saved, else
 * Android's last known location, else Bengaluru. Search and the iPhone use it so a place name
 * always resolves near the car, never on another continent.
 */
object Here {
    private val BENGALURU = LatLon(12.9716, 77.5946)

    /** Routes longer than this are refused as a wrong match (Bengaluru to Delhi is about 1,750 km by road). */
    const val MAX_TRIP_KM = 1_000.0

    @SuppressLint("MissingPermission")
    fun best(): LatLon {
        Glance.state.value.gps?.let { return LatLon(it.lat, it.lon) }
        runCatching { Prefs.lastFix(Controls.app) }.getOrNull()?.let { return it }
        runCatching {
            val lm = Controls.app.getSystemService(LocationManager::class.java)
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
                lm?.getLastKnownLocation(p)?.let { return LatLon(it.latitude, it.longitude) }
            }
        }
        return BENGALURU
    }

    fun kmTo(lat: Double, lon: Double): Double = best().let { GpsVehicleEstimator.haversineKm(it.lat, it.lon, lat, lon) }
}
