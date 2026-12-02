package com.speedo.car

import android.app.Application
import org.maplibre.android.MapLibre

class SpeedoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Controls.app = this
        CrashLog.install(this)
        MapLibre.getInstance(this)
        Glance.update { it.copy(places = Prefs.places(this), style = Prefs.style(this)) }
        Glance.log("Speedo ${BuildConfig.VERSION_NAME} started")
    }
}
