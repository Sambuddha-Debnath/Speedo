package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TripInsightsTest {
    private fun drive(speeds: List<Double>, start: Long = 1_000_000L): List<TripSample> {
        var lat = 12.97
        return speeds.mapIndexed { i, v ->
            lat += v / 3.6 / 110_540.0
            TripSample(start + i * 1000L, lat, 77.6, v, 0.0, 8.0, 900.0)
        }
    }

    @Test
    fun loneSpeedSpikeIsDropped() {
        val s = drive(listOf(30.0, 31.0, 250.0, 32.0, 33.0))
        val c = TripInsights.clean(s)
        assertEquals(4, c.size)
        assertTrue(c.none { (it.speedKmh ?: 0.0) > 100 })
    }

    @Test
    fun realBrakingSurvivesCleaning() {
        val s = drive(listOf(60.0, 60.0, 45.0, 30.0, 15.0, 5.0, 0.0))
        assertEquals(s.size, TripInsights.clean(s).size)
    }

    @Test
    fun oneLongStopCountsAsOneHardBrake() {
        val s = drive(listOf(64.0, 64.0, 50.0, 37.0, 27.0, 20.0, 18.0, 18.0, 18.0, 18.0))
        val b = TripInsights.hardBrakes(s)
        assertEquals(1, b.size)
        assertEquals(64.0, b[0].fromKmh, 0.1)
        assertTrue(b[0].toKmh <= 27.0)
    }

    @Test
    fun twoBrakesCloseTogetherMerge() {
        val s = drive(listOf(60.0, 45.0, 30.0, 30.0, 30.0, 30.0, 50.0, 35.0, 20.0, 20.0))
        assertEquals(1, TripInsights.hardBrakes(s).size)
    }

    @Test
    fun gentleSlowingIsNotAHardBrake() {
        val s = drive((0 until 20).map { 60.0 - it * 3 })
        assertEquals(0, TripInsights.hardBrakes(s).size)
    }

    @Test
    fun trafficCountsTimeUnderCrawlSpeed() {
        val s = drive(List(60) { 8.0 } + List(60) { 40.0 })
        assertEquals(1.0, TripInsights.trafficMinutes(s, 15.0), 0.05)
    }

    @Test
    fun headlineAndUsual() {
        assertEquals("Calm drive, heavy traffic", TripInsights.headline(84, 40.0, 80.0))
        val (diff, usual) = TripInsights.versusUsual(80.0, listOf(70.0, 71.0, 75.0))!!
        assertEquals(71.0, usual, 0.01)
        assertEquals(9.0, diff, 0.01)
    }

    @Test
    fun placeNamesMatchSavedPlaces() {
        val places = SavedPlaces(home = Destination(13.090, 77.601, "Home"), work = Destination(12.984, 77.738, "Work"))
        assertEquals("Home", TripInsights.placeName(LatLon(13.0905, 77.6012), places))
        assertEquals("Office", TripInsights.placeName(LatLon(12.9841, 77.7381), places))
        assertEquals(null, TripInsights.placeName(LatLon(12.5, 77.0), places))
    }

    /** Set SPEEDO_TRIP_LOG to a PWA trip-log CSV to print what the Trips screen would show. */
    @Test
    fun pwaLogIfGiven() {
        val path = System.getenv("SPEEDO_TRIP_LOG") ?: return
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        val rows = File(path).readLines().drop(1).map { it.split(',') }.filter { it.size >= 9 && it[8].trim() != "true" && it[8].trim() != "1" }
        val trips = rows.groupBy { it[2] }
        for ((start, r) in trips) {
            val s = r.mapNotNull { c ->
                runCatching {
                    TripSample(fmt.parse("${c[0]} ${c[1]}").time, c[3].toDouble(), c[4].toDouble(), c[6].toDoubleOrNull(), null, c[7].toDoubleOrNull(), c[5].toDoubleOrNull())
                }.getOrNull()
            }
            val km = DriverScore.distanceM(TripInsights.clean(s)) / 1000
            val raw = s.count { (it.speedKmh ?: 0.0) > 150 }
            val i = TripInsights.insight(s)
            println(String.format(java.util.Locale.US, "%s  %5.1f km  %4.0f min  traffic %3.0f min  brakes %d  top %3.0f (raw >150: %d)  %s",
                start, km, i.totalMin, i.trafficMin, i.hardBrakes.size, i.topKmh, raw, if (km < 0.5) "HIDDEN" else ""))
        }
    }
}

class PlaceFinderTest {
    private val hour: (Long) -> Int = { ((it / 3_600_000L) % 24).toInt() }

    @Test
    fun repeatedUnsavedSpotIsFound() {
        val gym = LatLon(12.9720, 77.7110)
        val home = LatLon(13.0900, 77.6010)
        val stops = listOf(
            Stop(LatLon(12.97205, 77.71102), 18 * 3_600_000L, ended = true),
            Stop(LatLon(12.97195, 77.71095), 42 * 3_600_000L, ended = false),
            Stop(LatLon(13.09001, 77.60101), 19 * 3_600_000L, ended = true),
            Stop(LatLon(13.09002, 77.60099), 43 * 3_600_000L, ended = true),
            Stop(LatLon(12.5, 77.2), 10 * 3_600_000L, ended = true),
        )
        val found = PlaceFinder.find(stops, known = listOf(home), hourOf = hour)
        assertEquals(1, found.size)
        assertEquals(2, found[0].visits)
        assertTrue(PlaceFinder.distanceKm(found[0].at, gym) < 0.05)
        assertEquals("evenings", found[0].partOfDay)
    }
}
