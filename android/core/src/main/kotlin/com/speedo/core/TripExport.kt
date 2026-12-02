package com.speedo.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

/** Trip files to share: GPX for maps apps, CSV for spreadsheets (optionally with blurred places). */
object TripExport {
    private fun iso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Rounds to about 1 km so a shared log doesn't reveal home or work. */
    fun blur(v: Double): Double = (v * 100).roundToLong() / 100.0

    private fun n(v: Double?, digits: Int) = if (v == null) "" else String.format(Locale.US, "%.${digits}f", v)

    fun gpx(name: String, samples: List<TripSample>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<gpx version="1.1" creator="Speedo Car" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
        append("<trk><name>").append(esc(name)).append("</name><trkseg>\n")
        for (s in samples) {
            append("""<trkpt lat="${n(s.lat, 6)}" lon="${n(s.lon, 6)}">""")
            s.altitudeM?.let { append("<ele>").append(n(it, 1)).append("</ele>") }
            append("<time>").append(iso(s.timeMillis)).append("</time>")
            s.speedKmh?.let { append("<extensions><speed>").append(n(it / 3.6, 2)).append("</speed></extensions>") }
            append("</trkpt>\n")
        }
        append("</trkseg></trk></gpx>\n")
    }

    fun csv(samples: List<TripSample>, blurred: Boolean): String = buildString {
        append("time_utc,lat,lon,speed_kmh,heading_deg,accuracy_m,altitude_m,limit_kmh\n")
        for (s in samples) {
            val lat = if (blurred) blur(s.lat) else s.lat
            val lon = if (blurred) blur(s.lon) else s.lon
            append(iso(s.timeMillis)).append(',')
                .append(n(lat, if (blurred) 2 else 6)).append(',')
                .append(n(lon, if (blurred) 2 else 6)).append(',')
                .append(n(s.speedKmh, 1)).append(',')
                .append(n(s.headingDeg, 0)).append(',')
                .append(n(s.accuracyM, 0)).append(',')
                .append(n(s.altitudeM, 1)).append(',')
                .append(n(s.speedLimitKmh, 0)).append('\n')
        }
    }

    /**
     * Seconds the car was moving: gaps of up to 10 s where GPS speed is at least 3 km/h or the
     * position itself moved faster than 0.8 m/s (so a missing speed field doesn't lose time).
     */
    fun movingSeconds(samples: List<TripSample>): Double {
        var moving = 0.0
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val dt = (b.timeMillis - a.timeMillis) / 1000.0
            if (dt <= 0 || dt > 10) continue
            val m = GpsVehicleEstimator.haversineKm(a.lat, a.lon, b.lat, b.lon) * 1000
            if ((b.speedKmh ?: 0.0) >= 3 || m / dt >= 0.8) moving += dt
        }
        return moving
    }
}
