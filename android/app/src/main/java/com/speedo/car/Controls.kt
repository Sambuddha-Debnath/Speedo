package com.speedo.car

import android.annotation.SuppressLint
import android.content.Context
import com.speedo.car.link.IphoneLink
import com.speedo.car.nav.Navigator
import com.speedo.car.trips.Trips
import com.speedo.car.vehicle.PhoneVehicleSource
import com.speedo.core.AmsCommand
import com.speedo.core.Destination

/** What the screens can ask the rest of Speedo to do. */
@SuppressLint("StaticFieldLeak")
object Controls {
    /** Application context, set by [SpeedoApp]. */
    lateinit var app: Context

    @Volatile
    var link: IphoneLink? = null

    @Volatile
    var vehicle: PhoneVehicleSource? = null

    val navigator: Navigator by lazy { Navigator(app) }

    fun media(command: AmsCommand) {
        link?.media(command) ?: Glance.log("Music control ignored: the iPhone is not linked")
    }

    /** Reads an iPhone message aloud: who, which app, and the text. */
    fun readAloud(n: com.speedo.core.PhoneNotification) {
        val text = listOf(n.title.ifBlank { n.appName }, "on ${n.appName}", n.message).filter { it.isNotBlank() }.joinToString(". ")
        navigator.readAloud(text)
    }

    /** Dismisses an iPhone notification (ANCS negative action, e.g. clear a reminder). */
    fun dismissNotification(uid: Long) {
        link?.notificationAction(uid, positive = false)
        Glance.update { s -> s.copy(notifications = s.notifications.filterNot { it.uid == uid }, banner = if (s.banner?.uid == uid) null else s.banner) }
    }

    fun answerCall(uid: Long) = link?.notificationAction(uid, positive = true)

    fun declineCall(uid: Long) = link?.notificationAction(uid, positive = false)

    fun levelHere() = vehicle?.levelHere()

    fun resetTrip() {
        Trips.finish()
        vehicle?.resetTrip()
    }

    /** Starts Speedo's own turn-by-turn to [d] and remembers it as a recent place. */
    fun navigateTo(d: Destination) {
        updatePlaces { it.withRecent(d) }
        navigator.start(d)
    }

    /** Other per-fix work (speed limits, day/night) registers here. */
    val fixListeners = mutableListOf<(GpsFix) -> Unit>()

    fun onFix(fix: GpsFix) = fixListeners.forEach { it(fix) }

    fun stopNavigation() = navigator.stop()

    fun setVoiceMuted(muted: Boolean) = navigator.setMuted(muted)

    fun setHome(d: Destination) = updatePlaces { it.copy(home = d.copy(name = d.name ?: "Home")) }

    fun setWork(d: Destination) = updatePlaces { it.copy(work = d.copy(name = d.name ?: "Work")) }

    fun toggleFavourite(d: Destination) = updatePlaces { it.toggleFavourite(d) }

    /** Saves where the car is now as a favourite; null when there is no GPS fix yet. */
    fun saveHere(): Destination? {
        val st = Glance.state.value
        val fix = st.gps ?: return null.also { Glance.log("Save spot ignored: no GPS fix yet") }
        val time = java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        val d = Destination(fix.lat, fix.lon, st.roadName?.let { "Near $it" } ?: "Saved spot $time")
        updatePlaces { if (it.isFavourite(d)) it else it.toggleFavourite(d) }
        return d
    }

    fun updatePlaces(change: (com.speedo.core.SavedPlaces) -> com.speedo.core.SavedPlaces) {
        Glance.update { it.copy(places = change(it.places)) }
        Prefs.savePlaces(app, Glance.state.value.places)
    }
}
