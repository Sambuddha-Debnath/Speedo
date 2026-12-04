package com.speedo.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.speedo.car.ui.Palette
import com.speedo.car.ui.Styles
import com.speedo.core.SunTimes
import java.util.Calendar

/** Day/night switching at sunset and sunrise, and the old phone's battery temperature. */
object Health {
    private var lastSunCheck = 0L
    private var hotLogged = false

    /** Applies the chosen style and day/night mode now. */
    fun applyLook(context: Context, fix: GpsFix? = Glance.state.value.gps) {
        val mode = Prefs.dayNight(context)
        val night = when (mode) {
            "day" -> false
            "night" -> true
            else -> {
                val now = System.currentTimeMillis()
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                if (fix != null) SunTimes.isNight(now, fix.lat, fix.lon, hour) else hour >= 18 || hour < 6
            }
        }
        val style = Prefs.style(context)
        Palette.colors = Styles.of(style, night)
        Glance.update { it.copy(night = night, style = style) }
    }

    fun onFix(context: Context, fix: GpsFix) {
        val now = System.currentTimeMillis()
        if (now - lastSunCheck < 60_000) return
        lastSunCheck = now
        applyLook(context, fix)
    }

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (level >= 0 && !Glance.state.value.demo) Glance.update { it.copy(phoneBattery = level * 100 / scale, phoneCharging = plugged) }
            val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            if (tenths == Int.MIN_VALUE) return
            val c = tenths / 10f
            if (Glance.state.value.demo && Glance.state.value.batteryTempC != null) return
            Glance.update { it.copy(batteryTempC = c) }
            if (c >= 45f && !hotLogged) Glance.log("Phone battery at ${c} °C: dimming the screen")
            hotLogged = c >= 45f
        }
    }

    fun start(context: Context) {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.registerReceiver(context, battery, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(battery, filter)
        }
    }
}
