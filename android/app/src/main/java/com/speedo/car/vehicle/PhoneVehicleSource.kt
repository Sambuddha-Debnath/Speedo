package com.speedo.car.vehicle

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import com.speedo.car.Controls
import com.speedo.car.Demo
import com.speedo.car.Glance
import com.speedo.car.GpsFix
import com.speedo.car.Prefs
import com.speedo.car.SpeedoPermissions
import com.speedo.core.GpsSample
import com.speedo.core.GpsVehicleEstimator
import com.speedo.core.TiltReference
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlin.math.abs

/** Car data from the phone itself: GPS speed, acceleration, cornering, grade, trip and tilt. */
@SuppressLint("MissingPermission")
class PhoneVehicleSource(private val context: Context) : VehicleSource {
    private val locations = context.getSystemService(LocationManager::class.java)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val prefs = context.getSharedPreferences("tilt", Context.MODE_PRIVATE)
    private val estimator = GpsVehicleEstimator()
    private val tilt = TiltReference()
    private val gravity = DoubleArray(3)
    private var haveGravity = false
    private var lastFix: Location? = null
    private var lastTiltPublish = 0L
    private var lastSave = 0L
    private var started = false
    private var fused: FusedLocationProviderClient? = null
    private var usingManager = false
    private var gotFix = false
    private val handler = android.os.Handler(Looper.getMainLooper())

    init {
        val ref = prefs.getString("ref", null)?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.toDoubleArray()
        if (prefs.contains("dP")) {
            tilt.restore(
                prefs.getFloat("dP", 0f).toDouble(),
                prefs.getFloat("dR", 0f).toDouble(),
                prefs.getInt("sg", 1),
                prefs.getInt("n", 0),
                ref,
            )
        }
    }

    override fun start() {
        if (started) return
        if (!SpeedoPermissions.hasLocation(context)) {
            // The link service restarts this source once the permission is granted.
            Glance.log("Location permission missing: no GPS speed yet")
        } else {
            startLocation()
        }
        sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let {
            sensors.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
        }
        started = true
    }

    /**
     * Google's fused location (the same engine Google Maps uses: GPS plus Wi-Fi, cell towers and
     * motion sensors) when Play services is there; else Android's own GPS and network providers.
     */
    private fun startLocation() {
        gotFix = false
        val play = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        }.getOrDefault(false)
        if (play) {
            runCatching {
                val client = LocationServices.getFusedLocationProviderClient(context)
                val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
                    .setMinUpdateIntervalMillis(500L)
                    .setWaitForAccurateLocation(false)
                    .build()
                client.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
                fused = client
                Glance.log("Location: Google fused location (GPS, Wi-Fi, cell)")
            }.onFailure { Glance.log("Fused location failed (${it.message}); using the GPS chip directly") }
        }
        if (fused == null) {
            usingManager = true
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                runCatching {
                    if (locations?.isProviderEnabled(p) == true) locations.requestLocationUpdates(p, 1_000L, 0f, listener, Looper.getMainLooper())
                }.onFailure { Glance.log("$p location unavailable: ${it.message}") }
            }
            Glance.log("Location: Android GPS and network providers")
        }
        // GPS altitude is above the ellipsoid, about 86 m below sea-level height around Bengaluru.
        // The GPS chip's own NMEA sentences carry the geoid separation, so heights read like a map.
        runCatching { locations?.addNmeaListener(nmea, handler) }
        if (locations != null && !androidx.core.location.LocationManagerCompat.isLocationEnabled(locations)) Glance.log("Location is off in the phone's quick settings: turn it on for speed and the map")
        handler.postDelayed(noFixCheck, 30_000L)
    }

    @Volatile private var geoidSepM: Double? = null

    private val nmea = android.location.OnNmeaMessageListener { message, _ ->
        // $GPGGA,time,lat,N,lon,E,fix,sats,hdop,alt,M,sep,M,...
        if (message.length > 6 && message.substring(3, 6) == "GGA") {
            val f = message.split(',')
            f.getOrNull(11)?.toDoubleOrNull()?.let { if (it in -120.0..120.0) geoidSepM = it }
        }
    }

    /** Height above sea level: Android's own value on 14+, else GPS height minus the geoid separation. */
    private fun seaLevelAltitude(l: Location): Double? {
        if (!l.hasAltitude()) return null
        if (android.os.Build.VERSION.SDK_INT >= 34 && l.hasMslAltitude()) return l.mslAltitudeMeters
        val sep = geoidSepM ?: return l.altitude
        return l.altitude - sep
    }

    private val noFixCheck = Runnable {
        if (!gotFix && started) Glance.log("No location fix after 30 s. Check Location is on, and that the phone can see the sky.")
    }

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            if (Demo.active) return
            result.lastLocation?.let(::onLocation)
        }
    }

    /** Network fixes only fill in while the GPS has nothing fresher, so speed comes from the GPS chip. */
    private fun onLocation(l: Location) {
        val last = lastFix
        if (usingManager && l.provider == LocationManager.NETWORK_PROVIDER && last != null &&
            last.provider == LocationManager.GPS_PROVIDER && l.time - last.time < 10_000L
        ) return
        if (last != null && l.time <= last.time) return
        gotFix = true
        onFix(l)
    }

    override fun stop() {
        if (!started) return
        handler.removeCallbacks(noFixCheck)
        runCatching { fused?.removeLocationUpdates(fusedCallback) }
        runCatching { locations?.removeNmeaListener(nmea) }
        fused = null
        usingManager = false
        runCatching { locations?.removeUpdates(listener) }
        sensors?.unregisterListener(sensorListener)
        saveTilt()
        started = false
    }

    override fun resetTrip() = estimator.resetTrip()

    /** "This ground is level" from the Car screen. */
    fun levelHere() {
        if (!haveGravity) return
        tilt.trust(gravity.copyOf())
        saveTilt()
        Glance.log("Tilt reference set: this position is level")
    }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (Demo.active) return // the demo drive owns the position
            onLocation(location)
        }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {
            Glance.log("GPS is off")
        }

        @Deprecated("Deprecated in Android")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    /** A simulated fix from the demo drive, through exactly the same logic as real GPS. */
    fun inject(l: Location) = onFix(l)

    private fun onFix(l: Location) {
        val speedKmh = if (l.hasSpeed()) l.speed * 3.6 else null
        val bearing = if (l.hasBearing()) l.bearing.toDouble() else null
        val sample = GpsSample(
            timeMillis = l.time,
            lat = l.latitude,
            lon = l.longitude,
            speedKmh = speedKmh,
            headingDeg = bearing,
            // Terrain height under the car (steady) nudged by GPS height (catches flyovers).
            altitudeM = com.speedo.core.TerrainMath.blend(seaLevelAltitude(l), com.speedo.car.weather.Outdoors.groundAt(l.latitude, l.longitude)),
            accuracyM = if (l.hasAccuracy()) l.accuracy.toDouble() else null,
        )
        var snap = estimator.feed(sample)
        val previous = lastFix
        lastFix = l
        if (haveGravity) {
            tilt.measure(gravity)?.let { (pm, rm) ->
                if (previous != null) {
                    val dt = (l.time - previous.time) / 1000.0
                    val yawRate = if (dt > 0 && l.hasBearing() && previous.hasBearing()) {
                        val d = abs(((l.bearing - previous.bearing + 540f) % 360f) - 180f)
                        d / dt
                    } else {
                        99.0
                    }
                    if (tilt.update(pm, rm, l.speed.toDouble(), yawRate.toDouble(), snap.accelMps2 ?: 99.0, dt, estimator.gradeDeg())) {
                        Glance.log("Tilt: learned that the phone is mounted the other way up")
                    }
                }
                val (p, r) = tilt.apply(pm, rm)
                snap = snap.copy(pitchDeg = p, rollDeg = r, tiltConfident = tilt.confident)
            }
        }
        val fix = GpsFix(
            lat = l.latitude,
            lon = l.longitude,
            speedKmh = snap.speedKmh?.toFloat() ?: speedKmh?.toFloat(),
            bearing = bearing?.toFloat(),
            altitude = snap.altitudeM,
            accuracy = if (l.hasAccuracy()) l.accuracy else null,
            timeMillis = l.time,
        )
        Glance.update { it.copy(gps = fix, vehicle = snap) }
        Controls.navigator.onFix(fix)
        Controls.onFix(fix)
        val now = System.currentTimeMillis()
        if (now - lastSave > 30_000) {
            saveTilt()
            if (!Demo.active) Prefs.setLastFix(context, l.latitude, l.longitude)
        }
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            for (i in 0..2) gravity[i] = if (haveGravity) gravity[i] + 0.2 * (event.values[i] - gravity[i]) else event.values[i].toDouble()
            haveGravity = true
            val now = System.currentTimeMillis()
            if (now - lastTiltPublish < 200) return
            lastTiltPublish = now
            val (pm, rm) = tilt.measure(gravity) ?: return
            val (p, r) = tilt.apply(pm, rm)
            Glance.update { it.copy(vehicle = it.vehicle.copy(pitchDeg = p, rollDeg = r, tiltConfident = tilt.confident)) }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun saveTilt() {
        lastSave = System.currentTimeMillis()
        prefs.edit()
            .putFloat("dP", tilt.dP.toFloat())
            .putFloat("dR", tilt.dR.toFloat())
            .putInt("sg", tilt.sg)
            .putInt("n", tilt.n.coerceAtMost(999))
            .putString("ref", tilt.referenceGravity()?.joinToString(","))
            .apply()
    }
}
