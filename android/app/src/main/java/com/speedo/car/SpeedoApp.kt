package com.speedo.car

import android.app.Application
import com.speedo.car.roads.RoadWatcher
import com.speedo.car.trips.Trips
import com.speedo.car.nav.RouteClient
import org.maplibre.android.MapLibre
import org.maplibre.android.offline.OfflineManager

class SpeedoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Controls.app = this
        CrashLog.install(this)
        LogFiles.init(this)
        MapLibre.getInstance(this)
        // Drop places saved from a wrong match on another continent.
        val places = Prefs.places(this).let { p -> p.copy(recents = p.recents.filter { Here.kmTo(it.lat, it.lon) < Here.MAX_TRIP_KM }) }
        Glance.update { it.copy(places = places, style = Prefs.style(this)) }
        RouteClient.cacheFile = java.io.File(filesDir, "last-route.json")
        RoadWatcher.cacheDir = java.io.File(filesDir, "roads")
        // A bigger map tile cache (200 MB) so roads already seen still draw in dead zones.
        runCatching {
            OfflineManager.getInstance(this).setMaximumAmbientCacheSize(200L * 1024 * 1024, null)
        }.onFailure { Glance.log("Map cache size not set: ${it.message}") }
        com.speedo.car.ui.loadAllSetup(this)
        com.speedo.car.audio.AudioRoutes.init(this)
        com.speedo.car.ai.AiSetup.load(this)
        com.speedo.car.ai.Assistant.init(this)
        Health.applyLook(this)
        Health.start(this)
        Trips.init(this)
        Controls.fixListeners += { fix -> RoadWatcher.onFix(fix) }
        Controls.fixListeners += { fix -> com.speedo.car.weather.Outdoors.onFix(fix) }
        Controls.fixListeners += { fix -> Trips.onFix(fix, Glance.state.value.speedLimitKmh) }
        Controls.fixListeners += { fix -> Health.onFix(this, fix) }
        Controls.fixListeners += { fix -> Power.onFix(this, fix) }
        Controls.fixListeners += { fix -> com.speedo.car.ui.AlertSetup.onFix(fix) }
        Connections.start()
        Glance.log("Speedo ${BuildConfig.VERSION_NAME} started")
    }
}
