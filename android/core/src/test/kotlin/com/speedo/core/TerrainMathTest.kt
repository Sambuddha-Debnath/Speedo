package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerrainMathTest {
    @Test fun bands() {
        assertEquals(TerrainMath.Band.FLAT, TerrainMath.band(2.0))
        assertEquals(TerrainMath.Band.MODERATE, TerrainMath.band(-4.5))
        assertEquals(TerrainMath.Band.STEEP, TerrainMath.band(7.0))
    }

    @Test fun samplesEvery100mAlongALine() {
        val a = LatLon(13.0, 77.6)
        val b = TerrainMath.ahead(a, 90.0, 1_000.0)
        val pts = TerrainMath.sampleAlong(listOf(a, b), 200.0, 100.0, 5)
        assertEquals(5, pts.size)
        assertEquals(200.0, RouteTracker.distanceM(a, pts[0]), 1.0)
        assertEquals(600.0, RouteTracker.distanceM(a, pts[4]), 1.0)
    }

    @Test fun sampleStopsAtTheEnd() {
        val a = LatLon(13.0, 77.6)
        val b = TerrainMath.ahead(a, 0.0, 250.0)
        val pts = TerrainMath.sampleAlong(listOf(a, b), 0.0, 100.0, 10)
        assertEquals(4, pts.size) // 0, 100, 200 and the end
    }

    @Test fun climbAndDescentIgnoreNoise() {
        val (up, down) = TerrainMath.climbDescent(listOf(900.0, 901.0, 900.5, 905.0, 910.0, 904.0, 903.5))
        assertEquals(10.0, up, 0.01)
        assertEquals(6.0, down, 0.6)
    }

    @Test fun findsTheNextRealClimb() {
        // Flat for 300 m, then +40 m over 800 m (5 %), then flat.
        val alts = listOf(900.0, 900.0, 900.0, 900.0, 905.0, 910.0, 915.0, 920.0, 925.0, 930.0, 935.0, 940.0, 940.0, 940.0)
        val c = TerrainMath.nextClimb(alts, 100.0)
        assertNotNull(c)
        assertEquals(300.0, c!!.startM, 0.1)
        assertEquals(800.0, c.lengthM, 0.1)
        assertEquals(40.0, c.gainM, 0.1)
        assertEquals(5.0, c.maxGradePct, 0.1)
    }

    @Test fun gentleRiseIsNotAClimb() {
        val alts = (0..20).map { 900.0 + it * 0.5 }
        assertNull(TerrainMath.nextClimb(alts, 100.0))
    }

    @Test fun blendKeepsGroundAndAllowsFlyovers() {
        assertEquals(902.5, TerrainMath.blend(910.0, 900.0)!!, 0.01)
        assertEquals(903.75, TerrainMath.blend(960.0, 900.0)!!, 0.01) // GPS spike capped
        assertEquals(910.0, TerrainMath.blend(910.0, null)!!, 0.01)
    }

    @Test fun weatherCodes() {
        assertEquals(Sky.CLEAR, Sky.fromWmo(0))
        assertTrue(Sky.fromWmo(63).wet)
        assertEquals(Sky.STORM, Sky.fromWmo(95))
        assertEquals("Moderate", AirQuality.word(62))
    }
}
