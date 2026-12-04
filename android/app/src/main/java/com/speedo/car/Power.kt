package com.speedo.car

import android.content.Context
import android.os.PowerManager

/**
 * Battery saving that never slows the drive: full frame rate while moving, a calmer map and
 * scene once parked for a minute, and a light mode when a phone battery is low or Android's
 * battery saver is on. GPS, alerts and the link are never throttled.
 */
object Power {
    enum class Mode { DRIVING, PARKED, SAVER }

    @Volatile private var stillSince: Long? = null
    @Volatile private var systemSaver = false
    private var lastLogged: Mode? = null

    fun onFix(context: Context, fix: GpsFix) {
        val now = System.currentTimeMillis()
        stillSince = if ((fix.speedKmh ?: 0f) < 3f) stillSince ?: now else null
        systemSaver = runCatching { (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode }.getOrDefault(false)
        val m = mode(Glance.state.value)
        if (m != lastLogged) { lastLogged = m; Glance.log("Power: ${m.name.lowercase()}") }
    }

    fun mode(s: GlanceState, now: Long = System.currentTimeMillis()): Mode {
        val low = !s.phoneCharging && (s.phoneBattery ?: 100) <= 20
        if (low || systemSaver) return Mode.SAVER
        val still = stillSince
        return if (still != null && now - still > 60_000 && s.nav == null) Mode.PARKED else Mode.DRIVING
    }

    /** Map frames per second for the mode: smooth while driving, calm when parked. */
    fun mapFps(m: Mode) = when (m) { Mode.DRIVING -> 60; Mode.PARKED -> 20; Mode.SAVER -> 30 }

    /** Whether decorative motion (clouds, rain) should run. */
    fun animate(m: Mode) = m == Mode.DRIVING
}
