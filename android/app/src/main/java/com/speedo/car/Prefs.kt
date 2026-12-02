package com.speedo.car

import android.content.Context

object Prefs {
    private const val FILE = "speedo"

    fun autostart(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("autostart", true)

    fun setAutostart(context: Context, on: Boolean) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("autostart", on).apply()
}
