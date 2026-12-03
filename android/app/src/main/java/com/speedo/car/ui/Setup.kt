package com.speedo.car.ui

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.speedo.car.Controls
import com.speedo.car.Glance
import com.speedo.car.GpsFix
import com.speedo.car.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Settings → Display and units. Day/night and the accent colour live in [Prefs]. */
object DisplaySetup {
    /** 0.1–1.0, or -1 to follow the phone. */
    var brightness by mutableStateOf(-1f)
    var mph by mutableStateOf(false)
    var feet by mutableStateOf(false)
    var clock24 by mutableStateOf(true)
    var largeText by mutableStateOf(false)

    fun load(c: Context) {
        brightness = Prefs.str(c, "disp_brightness", "-1").toFloatOrNull() ?: -1f
        mph = Prefs.bool(c, "disp_mph", false)
        feet = Prefs.bool(c, "disp_feet", false)
        clock24 = Prefs.bool(c, "disp_24h", true)
        largeText = Prefs.bool(c, "disp_large", false)
    }

    fun save(c: Context) {
        Prefs.setStr(c, "disp_brightness", brightness.toString())
        Prefs.setBool(c, "disp_mph", mph)
        Prefs.setBool(c, "disp_feet", feet)
        Prefs.setBool(c, "disp_24h", clock24)
        Prefs.setBool(c, "disp_large", largeText)
    }

    fun reset(c: Context) {
        brightness = -1f; mph = false; feet = false; clock24 = true; largeText = false
        Prefs.setDayNight(c, "auto")
    }
}

/** Speed and distance in the chosen units, and the clock in 24 or 12 hours. */
object Units {
    fun speed(kmh: Double?): String = kmh?.let { (if (DisplaySetup.mph) it / 1.609344 else it).roundToInt().toString() } ?: "–"
    fun limit(kmh: Int): Int = if (DisplaySetup.mph) (kmh / 1.609344).roundToInt() else kmh
    val speedUnit: String get() = if (DisplaySetup.mph) "mph" else "km/h"
    fun distance(km: Double): String = "%.1f".format(Locale.US, if (DisplaySetup.mph) km / 1.609344 else km)
    val distanceUnit: String get() = if (DisplaySetup.mph) "mi" else "km"
    fun altitude(m: Double?): String = m?.let { (if (DisplaySetup.feet) it * 3.28084 else it).roundToInt().toString() } ?: "–"
    val altitudeUnit: String get() = if (DisplaySetup.feet) "ft" else "m"
    fun temp(c: Double?): String = c?.let { (if (DisplaySetup.feet) it * 9 / 5 + 32 else it).roundToInt().toString() } ?: "–"
    val tempUnit: String get() = if (DisplaySetup.feet) "°F" else "°C"
    fun clock(ms: Long): String = SimpleDateFormat(if (DisplaySetup.clock24) "HH:mm" else "h:mm", Locale.getDefault()).format(Date(ms))
}

/** Settings → Speed alerts, and the alert itself. */
object AlertSetup {
    val modes = listOf("Chime", "Voice", "Colour")
    var enabled by mutableStateOf(true)
    var margin by mutableStateOf(5)
    var how by mutableStateOf("Chime")
    /** Your own top speed in km/h; 0 is off. */
    var ownTop by mutableStateOf(80)
    var cameras by mutableStateOf(true)
    var onlyKnown by mutableStateOf(true)

    fun load(c: Context) {
        enabled = Prefs.bool(c, "alert_on", true)
        margin = Prefs.int(c, "alert_margin", 5)
        how = Prefs.str(c, "alert_how", "Chime").takeIf { it in modes } ?: "Chime"
        ownTop = Prefs.int(c, "alert_own_top", 80)
        cameras = Prefs.bool(c, "alert_cameras", true)
        onlyKnown = Prefs.bool(c, "alert_only_known", true)
    }

    fun save(c: Context) {
        Prefs.setBool(c, "alert_on", enabled)
        Prefs.setInt(c, "alert_margin", margin)
        Prefs.setStr(c, "alert_how", how)
        Prefs.setInt(c, "alert_own_top", ownTop)
        Prefs.setBool(c, "alert_cameras", cameras)
        Prefs.setBool(c, "alert_only_known", onlyKnown)
    }

    fun reset() {
        enabled = true; margin = 5; how = "Chime"; ownTop = 80; cameras = true; onlyKnown = true
    }

    /** km/h over the limit (or own top) that counts as speeding, or null when not speeding. */
    fun over(speedKmh: Double?, limitKmh: Int?): Double? {
        if (!enabled || speedKmh == null) return null
        val byLimit = limitKmh?.let { speedKmh - (it + margin) }?.takeIf { it > 0 }
        val byOwn = if (ownTop > 0 && (!onlyKnown || limitKmh == null)) (speedKmh - ownTop).takeIf { it > 0 } else null
        return byLimit ?: byOwn
    }

    private var alerted = false
    private var cameraWarned = false
    private var tone: ToneGenerator? = null

    private fun chime() {
        runCatching {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, 80).also { tone = it }
            t.startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
        }
    }

    /** Runs on every GPS fix: one chime (or a spoken limit) when you go over, again only after slowing down. */
    fun onFix(fix: GpsFix) {
        val st = Glance.state.value
        val speed = fix.speedKmh?.toDouble()
        val limit = st.speedLimitKmh
        val over = over(speed, limit)
        if (over != null && !alerted) {
            alerted = true
            when (how) {
                "Chime" -> chime()
                "Voice" -> Controls.navigator.readAloud(limit?.let { "Speed limit ${Units.limit(it)}" } ?: "Slow down")
                else -> Unit
            }
        } else if (over == null && alerted && (speed ?: 0.0) < (limit?.plus(margin) ?: ownTop) - 3) {
            alerted = false
        }
        val cam = st.cameraAheadM
        if (cameras && enabled && cam != null && cam <= 400 && !cameraWarned) {
            cameraWarned = true
            if (how == "Voice") Controls.navigator.readAloud("Speed camera ahead") else if (how == "Chime") chime()
        } else if (cam == null || cam > 600) {
            cameraWarned = false
        }
    }
}

/** Settings → Voice and maps. Spoken directions also sets the route voice on/off in [Prefs]. */
object VoiceSetup {
    val modes = listOf("Full", "Alerts only", "Off")
    val voices = listOf("English (India)", "English (UK)")
    var directions by mutableStateOf("Full")
    var voice by mutableStateOf("English (India)")

    fun load(c: Context) {
        directions = Prefs.str(c, "voice_directions", if (Prefs.voice(c)) "Full" else "Off").takeIf { it in modes } ?: "Full"
        voice = Prefs.str(c, "voice_voice", "English (India)").takeIf { it in voices } ?: "English (India)"
    }

    fun save(c: Context) {
        Prefs.setStr(c, "voice_directions", directions)
        Prefs.setStr(c, "voice_voice", voice)
        Prefs.setVoice(c, directions == "Full")
        Controls.setVoiceMuted(directions != "Full")
        Controls.navigator.setVoice(if (voice == "English (UK)") Locale.UK else Locale("en", "IN"))
    }

    fun reset() {
        directions = "Full"; voice = "English (India)"
    }
}

/** Settings → Start-up. Power-on and auto-connect live in [Prefs]. */
object StartSetup {
    val openModes = listOf("Home", "Location", "Last used")
    var openOn by mutableStateOf("Home")
    var keepScreenOn by mutableStateOf(true)
    var menuAlways by mutableStateOf(false)

    fun load(c: Context) {
        openOn = Prefs.str(c, "start_open_on", "Home").takeIf { it in openModes } ?: "Home"
        keepScreenOn = Prefs.bool(c, "start_keep_on", true)
        menuAlways = Prefs.bool(c, "start_menu_always", false)
    }

    fun save(c: Context) {
        Prefs.setStr(c, "start_open_on", openOn)
        Prefs.setBool(c, "start_keep_on", keepScreenOn)
        Prefs.setBool(c, "start_menu_always", menuAlways)
    }

    fun reset(c: Context) {
        openOn = "Home"; keepScreenOn = true; menuAlways = false
        Prefs.setOpenOnPower(c, true); Prefs.setAutostart(c, true)
    }

    /** The screen Speedo opens on. */
    fun firstScreen(c: Context): Screen = when (openOn) {
        "Location" -> Screen.LOCATION
        "Last used" -> Screen.entries.firstOrNull { it.name == Prefs.str(c, "start_last_screen", "HOME") } ?: Screen.HOME
        else -> Screen.HOME
    }
}

/** Settings → OBD. Kept for when the ELM327 adapter is set up; the OBD tab uses phone sensors until then. */
object ObdSetup {
    var pages by mutableStateOf(listOf("Drive", "Forces", "Eco"))
    var perSide by mutableStateOf(3)
    var redline by mutableStateOf(6000)
    var shiftHint by mutableStateOf(2500)
    var coolantWarn by mutableStateOf(105)
    /** Tenths of a volt. */
    var batteryWarn by mutableStateOf(120)

    fun load(c: Context) {
        pages = Prefs.str(c, "obd_pages", "Drive,Forces,Eco").split(',').filter { it.isNotBlank() }
        perSide = Prefs.int(c, "obd_per_side", 3)
        redline = Prefs.int(c, "obd_redline", 6000)
        shiftHint = Prefs.int(c, "obd_shift", 2500)
        coolantWarn = Prefs.int(c, "obd_coolant", 105)
        batteryWarn = Prefs.int(c, "obd_battery", 120)
    }

    fun save(c: Context) {
        Prefs.setStr(c, "obd_pages", pages.joinToString(","))
        Prefs.setInt(c, "obd_per_side", perSide)
        Prefs.setInt(c, "obd_redline", redline)
        Prefs.setInt(c, "obd_shift", shiftHint)
        Prefs.setInt(c, "obd_coolant", coolantWarn)
        Prefs.setInt(c, "obd_battery", batteryWarn)
    }

    fun reset() {
        pages = listOf("Drive", "Forces", "Eco"); perSide = 3; redline = 6000; shiftHint = 2500; coolantWarn = 105; batteryWarn = 120
    }
}

/** Loads every settings object at start-up. */
fun loadAllSetup(c: Context) {
    HomeSetup.load(c)
    LocationSetup.load(c)
    com.speedo.car.trips.TripSetup.load(c)
    PlacesSetup.load(c)
    IphoneSetup.load(c)
    DisplaySetup.load(c)
    AlertSetup.load(c)
    VoiceSetup.load(c)
    StartSetup.load(c)
    ObdSetup.load(c)
}
