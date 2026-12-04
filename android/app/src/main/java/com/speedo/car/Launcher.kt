package com.speedo.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import com.speedo.core.Destination
import java.util.Locale

object Launcher {
    private fun alias(context: Context) = ComponentName(context, "com.speedo.car.HomeAlias")

    fun isHomeEnabled(context: Context): Boolean =
        context.packageManager.getComponentEnabledSetting(alias(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    /** Lets Speedo be picked as the home screen, then opens the phone's home-app chooser. */
    fun setHomeEnabled(context: Context, on: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            alias(context),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        if (on) open(context, Intent(Settings.ACTION_HOME_SETTINGS))
    }

    fun ignoringBatteryOptimisation(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    fun askBatteryExemption(context: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        if (!open(context, direct)) open(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    /** Hands the trip to Google Maps until Speedo's own turn-by-turn lands. */
    fun navigateWithGoogleMaps(context: Context, d: Destination) {
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse(String.format(Locale.US, "google.navigation:q=%.6f,%.6f&mode=d", d.lat, d.lon)))
            .setPackage("com.google.android.apps.maps")
        if (open(context, nav)) return
        val label = Uri.encode(d.label())
        open(context, Intent(Intent.ACTION_VIEW, Uri.parse(String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", d.lat, d.lon, d.lat, d.lon, label))))
    }

    fun openBluetoothSettings(context: Context) = open(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    fun openWifiSettings(context: Context) = open(context, Intent(Settings.ACTION_WIFI_SETTINGS))

    fun openLocationSettings(context: Context) = open(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

    /** "Display over other apps": lets Speedo open itself when the car powers the phone. */
    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun askDrawOverlays(context: Context) = open(
        context,
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}")),
    )

    fun openAppSettings(context: Context) =
        open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))

    private fun open(context: Context, intent: Intent): Boolean = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}
