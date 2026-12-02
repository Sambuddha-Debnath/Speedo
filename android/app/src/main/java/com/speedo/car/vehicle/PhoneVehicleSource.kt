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
            Glance.log("Location permission missing: no GPS speed yet")
        } else {
            runCatching {
                locations?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
            }.onFailure { Glance.log("GPS unavailable: ${it.message}") }
        }
        sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let {
            sensors.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
        }
        started = true
    }

    override fun stop() {
        if (!started) return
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
            onFix(location)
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
            altitudeM = if (l.hasAltitude()) l.altitude else null,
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
