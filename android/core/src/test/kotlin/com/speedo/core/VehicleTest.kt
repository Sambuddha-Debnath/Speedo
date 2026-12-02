package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class VehicleTest {
    private fun sample(t: Int, speed: Double, heading: Double = 0.0, lat: Double = 12.97 + t * 1e-4) =
        GpsSample(t * 1000L, lat, 77.59, speed, heading, 900.0, 5.0)

    @Test fun harshBrakingIsDetectedOnce() {
        val e = GpsVehicleEstimator()
        val speeds = listOf(60.0, 60.0, 60.0, 45.0, 30.0, 15.0, 5.0)
        var last: VehicleSnapshot? = null
        speeds.forEachIndexed { i, v -> last = e.feed(sample(i, v)) }
        assertEquals(1, last!!.trip.harshBraking)
        assertEquals(DrivingEventType.HARSH_BRAKING, last!!.lastEvent!!.type)
    }

    @Test fun gentleDrivingHasNoEvents() {
        val e = GpsVehicleEstimator()
        var last: VehicleSnapshot? = null
        for (i in 0 until 30) last = e.feed(sample(i, 30.0 + i * 0.5))
        assertEquals(0, last!!.trip.harshBraking + last!!.trip.harshAcceleration + last!!.trip.sharpCorners)
        assertTrue(last!!.trip.distanceKm > 0.2)
    }

    @Test fun singleGlitchIsFiltered() {
        val e = GpsVehicleEstimator()
        val speeds = listOf(40.0, 40.0, 40.0, 90.0, 40.0, 40.0)
        var last: VehicleSnapshot? = null
        speeds.forEachIndexed { i, v -> last = e.feed(sample(i, v)) }
        assertEquals(0, last!!.trip.harshAcceleration)
        assertEquals(0, last!!.trip.harshBraking)
    }

    @Test fun sharpCornerFromTurnRate() {
        val e = GpsVehicleEstimator()
        var last: VehicleSnapshot? = null
        for (i in 0 until 6) last = e.feed(sample(i, 40.0, heading = i * 30.0))
        assertTrue(last!!.trip.sharpCorners >= 1)
    }

    @Test fun inaccurateFixIsIgnored() {
        val e = GpsVehicleEstimator()
        val snap = e.feed(GpsSample(0, 12.0, 77.0, 50.0, 0.0, null, 80.0))
        assertNull(snap.speedKmh)
    }

    @Test fun tiltIsZeroAtReferenceAndFollowsPitch() {
        val t = TiltReference()
        val (p0, r0) = t.measure(doubleArrayOf(0.0, 0.0, 9.81))!!
        assertEquals(0.0, p0, 1e-6)
        assertEquals(0.0, r0, 1e-6)
        val a = Math.toRadians(5.0)
        val (p, r) = t.measure(doubleArrayOf(0.0, 9.81 * sin(a), 9.81 * cos(a)))!!
        assertEquals(5.0, kotlin.math.abs(p), 1e-6)
        assertEquals(0.0, r, 1e-6)
        val (p2, r2) = t.measure(doubleArrayOf(9.81 * sin(a), 0.0, 9.81 * cos(a)))!!
        assertEquals(0.0, p2, 1e-6)
        assertEquals(5.0, kotlin.math.abs(r2), 1e-6)
    }

    @Test fun gpsLearnsPitchOffsetOnSlope() {
        val t = TiltReference()
        repeat(60) { t.update(pitch = 3.0, roll = 0.0, speedMps = 10.0, yawRateDps = 0.0, accel = 0.0, dt = 1.0, gradeDeg = 3.0) }
        val (pitch, _) = t.apply(3.0, 0.0)
        assertEquals(3.0, pitch, 0.5)
        assertTrue(t.confident)
    }

    @Test fun learnsInvertedMount() {
        val t = TiltReference()
        var flipped = false
        for (i in 0 until 200) {
            val g = 4.0 * sin(i / 5.0)
            if (t.update(pitch = -g, roll = 0.0, speedMps = 10.0, yawRateDps = 0.0, accel = 0.0, dt = 1.0, gradeDeg = g)) flipped = true
        }
        assertTrue(flipped)
        assertEquals(-1, t.sg)
        assertNotNull(t)
    }
}
