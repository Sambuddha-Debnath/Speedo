package com.speedo.car

import android.app.Application
import org.maplibre.android.MapLibre

class SpeedoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        Glance.log("Speedo ${BuildConfig.VERSION_NAME} started")
    }
}
