package com.speedo.car

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A plain-text report (state, log, last crash) to share with whoever is fixing Speedo. */
object Diagnostics {
    fun report(context: Context): String {
        val s = Glance.state.value
        val gps = s.gps?.let { String.format(Locale.US, "%.2f, %.2f (rounded) ±%.0f m", it.lat, it.lon, it.accuracy ?: -1f) } ?: "no fix"
        return buildString {
            appendLine("Speedo Car ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Report ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine()
            appendLine("iPhone link: ${s.link.phase} – ${s.link.detail} (ANCS ${s.link.ancs}, AMS ${s.link.ams})")
            appendLine("Network: wifi=${s.network.wifi} internet=${s.network.internet} address=${s.network.address}")
            appendLine("GPS: $gps")
            appendLine("Speed: ${s.vehicle.speedKmh} km/h, limit ${s.speedLimitKmh}, camera ${s.cameraAheadM}")
            appendLine("Navigation: ${s.nav?.phase} ${s.nav?.message ?: ""}")
            appendLine("Battery: ${s.batteryTempC} °C")
            appendLine("Style: ${s.style}, night=${s.night}")
            appendLine()
            appendLine("Last crash:")
            appendLine(CrashLog.read(context) ?: "none")
            appendLine()
            appendLine("Log (newest first):")
            Glance.log.value.forEach { appendLine(it) }
        }
    }

    fun share(context: Context) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "speedo-diagnostics.txt").apply { writeText(report(context)) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Speedo diagnostics")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share diagnostics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
