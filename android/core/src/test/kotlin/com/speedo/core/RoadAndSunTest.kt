package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RoadAndSunTest {
    private val ist = TimeZone.getTimeZone("Asia/Kolkata")

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long = Calendar.getInstance(ist).apply {
        clear(); set(y, mo - 1, d, h, mi)
    }.timeInMillis

    @Test
    fun bengaluruSunriseAndSunsetInDecember() {
        // Bengaluru, 2 Dec 2026: sunrise about 06:25, sunset about 17:54 IST.
        val (rise, set) = SunTimes.riseSet(ms(2026, 12, 2, 12, 0), 12.9716, 77.5946)!!
        val c = Calendar.getInstance(ist)
        c.timeInMillis = rise
        assertEquals(6, c.get(Calendar.HOUR_OF_DAY))
        assertTrue(c.get(Calendar.MINUTE) in 10..40)
        c.timeInMillis = set
        assertEquals(17, c.get(Calendar.HOUR_OF_DAY))
        assertTrue(c.get(Calendar.MINUTE) in 40..59)
    }

    @Test
    fun nightAndDay() {
        assertFalse(SunTimes.isNight(ms(2026, 12, 2, 12, 0), 12.97, 77.59, 12))
        assertTrue(SunTimes.isNight(ms(2026, 12, 2, 21, 0), 12.97, 77.59, 21))
        assertTrue(SunTimes.isNight(ms(2026, 12, 2, 5, 0), 12.97, 77.59, 5))
    }

    @Test
    fun maxspeedTags() {
        assertEquals(50, RoadRules.parseMaxspeed("50"))
        assertEquals(40, RoadRules.parseMaxspeed("40 km/h"))
        assertEquals(48, RoadRules.parseMaxspeed("30 mph"))
        assertEquals(50, RoadRules.parseMaxspeed("IN:urban"))
        assertNull(RoadRules.parseMaxspeed("none"))
        assertNull(RoadRules.parseMaxspeed(null))
    }

    @Test
    fun nearestRoadAndCameraAhead() {
        val here = LatLon(12.9716, 77.5946)
        // A north-south road through the car, limit 60; an east-west road 15 m away, limit 30.
        val ns = RoadWay(1, listOf(LatLon(12.9700, 77.5946), LatLon(12.9730, 77.5946)), 60, "primary")
        val ew = RoadWay(2, listOf(LatLon(12.97173, 77.5930), LatLon(12.97173, 77.5960)), 30, "residential")
        val cameraNorth = SpeedCamera(LatLon(12.9740, 77.5946), 60) // ~270 m north
        val cameraSouth = SpeedCamera(LatLon(12.9690, 77.5946), 60) // behind when heading north
        val north = RoadRules.lookup(here, 0.0, listOf(ns, ew), listOf(cameraNorth, cameraSouth))
        assertEquals(60, north.limitKmh)
        assertFalse(north.limitGuessed)
        assertNotNull(north.cameraAheadM)
        assertTrue(north.cameraAheadM!! in 240..300)
        val east = RoadRules.lookup(LatLon(12.97170, 77.5950), 90.0, listOf(ns, ew), emptyList())
        assertEquals(30, east.limitKmh)
        val untagged = RoadRules.lookup(here, 0.0, listOf(ns.copy(maxspeedKmh = null)), emptyList())
        assertEquals(60, untagged.limitKmh)
        assertTrue(untagged.limitGuessed)
    }
}

class TripExportTest {
    private val samples = listOf(
        TripSample(1_764_000_000_000, 12.971612, 77.594612, 30.0, 90.0, 5.0, 920.0, 50.0),
        TripSample(1_764_000_001_000, 12.971700, 77.594800, 32.0, 90.0, 5.0, null, null),
    )

    @Test
    fun gpxHasEveryPoint() {
        val g = TripExport.gpx("Drive <1>", samples)
        assertEquals(2, Regex("<trkpt ").findAll(g).count())
        assertTrue(g.contains("Drive &lt;1&gt;"))
        assertTrue(g.contains("<ele>920.0</ele>"))
        assertTrue(g.contains("2025-11-24T16:00:00Z"))
    }

    @Test
    fun movingTimeCountsDrivingNotStops() {
        // 120 s at ~36 km/h (10 m/s north), then 60 s parked, all at 1 Hz; half the speeds missing.
        val drive = (0 until 120).map { i -> TripSample(i * 1000L, 12.97 + i * 10 / 110_540.0, 77.59, if (i % 2 == 0) 36.0 else null, 0.0, 5.0) }
        val parked = (120 until 180).map { i -> TripSample(i * 1000L, drive.last().lat, 77.59, 0.0, 0.0, 5.0) }
        assertEquals(119.0, TripExport.movingSeconds(drive + parked), 1.5)
    }

    @Test
    fun csvBlursPlaces() {
        val c = TripExport.csv(samples, blurred = true).lines()
        assertEquals("time_utc,lat,lon,speed_kmh,heading_deg,accuracy_m,altitude_m,limit_kmh", c[0])
        assertTrue(c[1].startsWith("2025-11-24T16:00:00Z,12.97,77.59,30.0,90,5,920.0,50"))
        assertTrue(TripExport.csv(samples, blurred = false).contains("12.971612,77.594612"))
    }
}
