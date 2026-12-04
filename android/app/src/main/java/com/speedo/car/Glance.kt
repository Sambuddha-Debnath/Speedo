package com.speedo.car

import android.util.Log
import com.speedo.core.Destination
import com.speedo.core.IncomingCall
import com.speedo.core.NowPlaying
import com.speedo.car.nav.NavState
import com.speedo.core.PhoneNotification
import com.speedo.core.SavedPlaces
import com.speedo.core.VehicleSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LinkPhase { STARTING, OFF, ADVERTISING, CONNECTING, PAIRING, CONNECTED, ERROR }

data class LinkStatus(
    val phase: LinkPhase = LinkPhase.STARTING,
    val detail: String = "Starting the iPhone link…",
    val iphoneName: String? = null,
    val ancs: Boolean = false,
    val ams: Boolean = false,
)

data class GpsFix(
    val lat: Double,
    val lon: Double,
    val speedKmh: Float?,
    val bearing: Float?,
    val altitude: Double?,
    val accuracy: Float?,
    val timeMillis: Long,
)

data class NetworkStatus(
    val wifi: Boolean = false,
    val internet: Boolean = false,
    val address: String? = null,
) {
    /** iPhone Personal Hotspot hands out 172.20.10.x addresses. */
    val onIphoneHotspot: Boolean get() = address?.startsWith("172.20.10.") == true
}

/**
 * Everything Speedo's screens show, in one place: the iPhone link, music, calls, notifications,
 * destination, GPS and network. Sources write here; screens only read. (Same idea as DiPlay's
 * CarPlayGlance, which feeds every screen and widget from one snapshot.)
 */
data class GlanceState(
    val link: LinkStatus = LinkStatus(),
    val nowPlaying: NowPlaying? = null,
    val call: IncomingCall? = null,
    val notifications: List<PhoneNotification> = emptyList(),
    val banner: PhoneNotification? = null,
    val destination: Destination? = null,
    val destinationNote: String? = null,
    val gps: GpsFix? = null,
    val vehicle: VehicleSnapshot = VehicleSnapshot(),
    val network: NetworkStatus = NetworkStatus(),
    val nav: NavState? = null,
    val places: SavedPlaces = SavedPlaces(),
    val night: Boolean = true,
    val style: String = "blue",
    val batteryTempC: Float? = null,
    /** iPhone battery %, from its Bluetooth Battery Service. */
    val iphoneBattery: Int? = null,
    /** This phone's (the head unit's) battery % and whether it is charging. */
    val phoneBattery: Int? = null,
    val phoneCharging: Boolean = false,
    /** A short line shown over every screen for a few seconds: a connection lost or back, a low battery. */
    val notice: Notice? = null,
    val speedLimitKmh: Int? = null,
    val cameraAheadM: Int? = null,
    val roadName: String? = null,
    val demo: Boolean = false,
)

object Glance {
    private val _state = MutableStateFlow(GlanceState())
    val state: StateFlow<GlanceState> = _state.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    fun update(change: (GlanceState) -> GlanceState) = _state.update(change)

    fun log(message: String) {
        Log.i("Speedo", message)
        val line = "${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())}  $message"
        _log.update { (listOf(line) + it).take(300) }
        LogFiles.line(message)
    }

    fun clearBanner(uid: Long) = update { if (it.banner?.uid == uid) it.copy(banner = null) else it }

    fun setDestination(destination: Destination?, note: String?) =
        update { it.copy(destination = destination, destinationNote = note) }
}

/** A short status line: [good] is a shout-out (green), otherwise a warning (amber). */
data class Notice(val id: Long, val text: String, val good: Boolean)
