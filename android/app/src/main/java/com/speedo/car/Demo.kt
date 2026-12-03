package com.speedo.car

import android.location.Location
import android.os.Handler
import android.os.Looper
import com.speedo.car.dest.DestinationIntake
import com.speedo.car.trips.Trips
import com.speedo.core.AncsCategory
import com.speedo.core.Destination
import com.speedo.core.GpsVehicleEstimator
import com.speedo.core.IncomingCall
import com.speedo.core.LatLon
import com.speedo.core.NowPlaying
import com.speedo.core.PhoneNotification
import com.speedo.core.PlaybackState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Demo drive: a simulated GPS that drives Speedo's real pipeline (routing, turn-by-turn, car
 * logic, trip recording and scoring) along the route, plus sample iPhone music, a message and a
 * call. Everything it shows is marked DEMO DATA. Used for screenshots and to try Speedo parked.
 */
object Demo {
    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var along = 0.0
    private var speedKmh = 0.0
    private var simTime = 0L
    private var ticks = 0

    /** MG Road metro to Lalbagh, Bengaluru. */
    private val START = LatLon(12.97560, 77.60600)
    private val END = Destination(12.95070, 77.58480, "Lalbagh Botanical Garden")

    val active: Boolean get() = running

    /**
     * Saves a few sample commutes (this week, Home ↔ Office) so the Trips screen can be checked
     * with more than one drive: traffic stretches, one hard brake and one short hop.
     */
    fun seedTrips() {
        val home = LatLon(13.0900, 77.6010)
        val work = LatLon(12.9840, 77.7380)
        Controls.setHome(Destination(home.lat, home.lon, "Home"))
        Controls.setWork(Destination(work.lat, work.lon, "Work"))
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        fun commute(start: Long, from: LatLon, to: LatLon, brakeAt: Int?, slow: Double, n: Int = 4200): List<com.speedo.core.TripSample> {
            val out = ArrayList<com.speedo.core.TripSample>(n)
            var v = 0.0
            for (i in 0 until n) {
                val f = i.toDouble() / (n - 1)
                val wobble = sin(f * 9 * PI) * 0.004
                val target = if (sin(i / 300.0) < slow) 8.0 else 55.0 + 20 * sin(i / 90.0)
                v += (target - v) * 0.05
                if (brakeAt != null && i in brakeAt until brakeAt + 4) v = 64.0 - (i - brakeAt) * 12.5
                out += com.speedo.core.TripSample(start + i * 1000L, from.lat + (to.lat - from.lat) * f + wobble, from.lon + (to.lon - from.lon) * f, v.coerceAtLeast(0.0), null, 6.0, 900.0 + 40 * sin(f * PI))
            }
            return out
        }
        Trips.saveNow(commute(now - 3 * day, home, work, null, 0.2), "Work")
        Trips.saveNow(commute(now - 2 * day, work, home, 2000, 0.0), "Home")
        Trips.saveNow(commute(now - day, home, work, null, -0.2), "Work")
        val gym = LatLon(12.9720, 77.7110)
        Trips.saveNow(commute(now - 3 * day + 10 * 3_600_000L, work, gym, null, -0.5, 900), null)
        Trips.saveNow(commute(now - day + 10 * 3_600_000L, work, gym, null, -0.5, 900), null)
        Trips.saveNow((0 until 60).map { i -> com.speedo.core.TripSample(now - day / 2 + i * 1000L, home.lat + i * 0.00003, home.lon, 12.0, null, 6.0, 900.0) }, null)
        Glance.log("Demo: sample trips saved")
    }

    fun start(fastFactor: Int = 4) {
        if (running) return
        running = true
        Glance.update { it.copy(demo = true) }
        Glance.log("Demo drive started (simulated GPS, sample iPhone data)")
        music()
        simTime = System.currentTimeMillis()
        along = 0.0
        speedKmh = 0.0
        ticks = 0
        inject(START, 0.0, 0.0)
        main.postDelayed({ DestinationIntake.start(END, "the demo") }, 500)
        val period = (1000L / fastFactor).coerceAtLeast(50)
        main.postDelayed(object : Runnable {
            override fun run() {
                if (!running) return
                step()
                main.postDelayed(this, period)
            }
        }, 2_500)
    }

    fun stop() {
        running = false
        Trips.finish()
        Glance.update { it.copy(demo = false, call = null, banner = null) }
    }

    fun music() = Glance.update {
        it.copy(
            nowPlaying = NowPlaying(
                player = "Spotify", title = "Kesariya", artist = "Arijit Singh", album = "Brahmastra",
                durationSec = 268.0, state = PlaybackState.PLAYING, elapsedSec = 74.0, elapsedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    fun message() = Glance.update {
        val n = PhoneNotification(
            uid = 900, category = AncsCategory.SOCIAL, appId = "net.whatsapp.WhatsApp", title = "Asha",
            subtitle = "", message = "Reached the café, take your time 🙂", positiveLabel = "", negativeLabel = "Clear",
            flags = 0, receivedAtMillis = System.currentTimeMillis(),
        )
        it.copy(notifications = listOf(n) + it.notifications.take(5), banner = n)
    }

    fun call(on: Boolean) = Glance.update { it.copy(call = if (on) IncomingCall(901, "Mum", canAnswer = true, canDecline = true) else null) }

    private fun step() {
        ticks++
        simTime += 1000
        val nav = Glance.state.value.nav
        val path = nav?.route?.geometry
        if (path == null || path.size < 2) {
            // Waiting for the route: idle at the start.
            inject(START, 0.0, 0.0)
            return
        }
        // Speed profile: up to ~45 km/h, slower near turns, one hard stop for the brake bar.
        val toTurn = nav.progress?.distanceToNextM ?: 500.0
        val target = when {
            ticks in 60..62 -> 0.0
            toTurn < 60 -> 22.0
            toTurn < 150 -> 32.0
            else -> 46.0 + 6 * sin(ticks / 9.0)
        }
        val maxUp = 2.0 * 3.6
        val maxDown = if (ticks in 60..62) 5.0 * 3.6 else 2.8 * 3.6
        speedKmh = (if (target > speedKmh) minOf(target, speedKmh + maxUp) else maxOf(target, speedKmh - maxDown)).coerceAtLeast(0.0)
        along += speedKmh / 3.6
        val (pos, bearing, done) = pointAlong(path, along)
        val alt = 905 + 14 * sin(along / 450.0) + 6 * sin(along / 130.0)
        inject(pos, speedKmh, bearing, alt)
        if (ticks == 25) message()
        if (ticks == 32) Glance.update { it.copy(banner = null) }
        if (done || Glance.state.value.nav == null) {
            Glance.log("Demo drive arrived")
            running = false
            main.postDelayed({ stop() }, 1_500)
        }
    }

    private fun inject(p: LatLon, kmh: Double, bearing: Double, alt: Double = 905.0) {
        val l = Location("demo").apply {
            latitude = p.lat
            longitude = p.lon
            speed = (kmh / 3.6).toFloat()
            this.bearing = bearing.toFloat()
            altitude = alt
            accuracy = 5f
            time = simTime
        }
        Controls.vehicle?.inject(l) ?: Glance.log("Demo: the car data source isn't running yet")
    }

    private fun pointAlong(path: List<LatLon>, distM: Double): Triple<LatLon, Double, Boolean> {
        var left = distM
        for (i in 0 until path.size - 1) {
            val a = path[i]
            val b = path[i + 1]
            val seg = GpsVehicleEstimator.haversineKm(a.lat, a.lon, b.lat, b.lon) * 1000
            if (left <= seg && seg > 0) {
                val t = left / seg
                val p = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
                return Triple(p, bearing(a, b), false)
            }
            left -= seg
        }
        val n = path.size
        return Triple(path.last(), bearing(path[n - 2], path[n - 1]), true)
    }

    private fun bearing(a: LatLon, b: LatLon): Double {
        val y = (b.lon - a.lon) * cos(a.lat * PI / 180)
        val x = b.lat - a.lat
        return (atan2(y, x) * 180 / PI + 360) % 360
    }
}
