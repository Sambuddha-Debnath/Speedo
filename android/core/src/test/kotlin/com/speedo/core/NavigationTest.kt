package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationTest {
    @Test fun decodesGooglePolylineExample() {
        val pts = Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", precision = 5)
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].lat, 1e-6)
        assertEquals(-120.2, pts[0].lon, 1e-6)
        assertEquals(43.252, pts[2].lat, 1e-6)
        assertEquals(-126.453, pts[2].lon, 1e-6)
    }

    @Test fun instructionTexts() {
        assertEquals("Turn left onto MG Road", Instructions.text("turn", "left", "MG Road", null))
        assertEquals("At the roundabout, take the 2nd exit onto Hosur Road", Instructions.text("roundabout", "right", "Hosur Road", 2))
        assertEquals("Keep right at the fork", Instructions.text("fork", "slight right", "", null))
        assertEquals(ManeuverKind.SHARP_RIGHT, Instructions.kind("turn", "sharp right"))
        assertEquals("300 m", Instructions.shortDistance(302.0))
        assertEquals("1.5 km", Instructions.shortDistance(1_500.0))
        assertEquals("1.2 kilometres", Instructions.spokenDistance(1_200.0))
    }

    // An L-shaped route: 1 km north, then 1 km east.
    private fun lRoute(): Route {
        val north = (0..100).map { LatLon(12.9 + it * 0.00009, 77.6) }
        val east = (1..100).map { LatLon(12.909, 77.6 + it * 0.0000922) }
        val corner = north.last()
        return Route(
            geometry = north + east,
            distanceM = 2_000.0,
            durationS = 240.0,
            steps = listOf(
                RouteStep(ManeuverKind.DEPART, "depart", null, "A Road", null, 1_000.0, 120.0, north.first(), "Head along A Road"),
                RouteStep(ManeuverKind.RIGHT, "turn", "right", "B Road", null, 1_000.0, 120.0, corner, "Turn right onto B Road"),
                RouteStep(ManeuverKind.ARRIVE, "arrive", null, "", null, 0.0, 0.0, east.last(), "You have arrived"),
            ),
        )
    }

    @Test fun tracksDistanceToTurn() {
        val t = RouteTracker(lRoute())
        val s = t.update(LatLon(12.9 + 50 * 0.00009, 77.6))
        assertEquals(1, s.nextStep)
        assertEquals(500.0, s.distanceToNextM, 25.0)
        assertEquals(1_500.0, s.remainingM, 50.0)
        assertFalse(s.offRoute)
        val after = t.update(LatLon(12.909, 77.6 + 30 * 0.0000922))
        assertEquals(2, after.nextStep)
        assertTrue(after.remainingM < 800)
    }

    @Test fun detectsOffRouteAfterThreeFixes() {
        val t = RouteTracker(lRoute())
        t.update(LatLon(12.902, 77.6))
        val away = LatLon(12.902, 77.603) // ~325 m west-east off the line
        assertFalse(t.update(away).offRoute)
        assertFalse(t.update(away).offRoute)
        assertTrue(t.update(away).offRoute)
    }

    @Test fun arrives() {
        val t = RouteTracker(lRoute())
        t.update(LatLon(12.905, 77.6))
        val s = t.update(LatLon(12.909, 77.6 + 99 * 0.0000922))
        assertTrue(s.arrived)
    }

    @Test fun voiceSpeaksEachPromptOnce() {
        val route = lRoute()
        val t = RouteTracker(route)
        val v = VoiceAnnouncer()
        val far = v.next(route, t.update(LatLon(12.9 + 45 * 0.00009, 77.6)), 40.0)
        assertNotNull(far)
        assertTrue(far!!.startsWith("In "))
        assertNull(v.next(route, t.update(LatLon(12.9 + 46 * 0.00009, 77.6)), 40.0))
        val near = v.next(route, t.update(LatLon(12.9 + 90 * 0.00009, 77.6)), 40.0)
        assertEquals("In 100 metres, turn right onto B Road", near)
        val now = v.next(route, t.update(LatLon(12.9 + 98 * 0.00009, 77.6)), 40.0)
        assertEquals("Turn right onto B Road", now)
    }
}
