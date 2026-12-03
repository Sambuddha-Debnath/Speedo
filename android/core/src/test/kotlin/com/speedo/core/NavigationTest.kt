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

    @Test fun detectsOffRouteOnlyWhenMovingForFiveSeconds() {
        val t = RouteTracker(lRoute())
        t.update(LatLon(12.902, 77.6), 8.0, 40.0, 0.0, 0)
        val away = LatLon(12.902, 77.603) // ~325 m off the line
        assertFalse(t.update(away, 8.0, 40.0, 90.0, 1_000).offRoute)
        assertFalse(t.update(away, 8.0, 40.0, 90.0, 2_000).offRoute)
        assertFalse(t.update(away, 8.0, 40.0, 90.0, 3_000).offRoute) // 3 fixes but only 2 s
        assertTrue(t.update(away, 8.0, 40.0, 90.0, 7_000).offRoute)
    }

    @Test fun parkedFarFromTheRoadNeverReroutes() {
        // The drive log: starting in an office car park ~80 m from the road rerouted every 15 s.
        val t = RouteTracker(lRoute())
        val carPark = LatLon(12.9005, 77.6008)
        for (i in 0..30) {
            val s = t.update(carPark, 20.0, null, null, i * 1_000L)
            assertFalse(s.offRoute)
            assertFalse(s.joined)
        }
        // Creeping out of the car park slowly, with a poor fix: still not off-route.
        assertFalse(t.update(LatLon(12.9006, 77.6006), 20.0, 6.0, 0.0, 40_000).offRoute)
        // Reaching the road joins the route.
        assertTrue(t.update(LatLon(12.9008, 77.6), 8.0, 15.0, 0.0, 50_000).joined)
    }

    @Test fun standingStillWithGpsDriftIsNotOffRoute() {
        val t = RouteTracker(lRoute())
        t.update(LatLon(12.902, 77.6), 5.0, 30.0, 0.0, 0)
        for (i in 1..20) assertFalse(t.update(LatLon(12.902, 77.6006), 25.0, 0.0, null, i * 1_000L).offRoute)
    }

    @Test fun snapsPuckOntoTheRoad() {
        val t = RouteTracker(lRoute())
        val s = t.update(LatLon(12.902, 77.60008), 8.0, 40.0, 0.0, 0) // ~9 m east of the road
        assertNotNull(s.snapped)
        assertEquals(77.6, s.snapped!!.lon, 1e-6)
        assertEquals(0.0, s.routeBearing!!, 1.0)
    }

    @Test fun learnsSlowTrafficForTheArrivalTime() {
        val t = RouteTracker(lRoute()) // router says 240 s for 2 km
        var last = t.update(LatLon(12.9, 77.6), 5.0, 20.0, 0.0, 0)
        // Crawl 1 km in 6 minutes: three times slower than the router's 2 minutes.
        for (i in 1..36) last = t.update(LatLon(12.9 + i * 0.00025, 77.6), 5.0, 10.0, 0.0, i * 10_000L)
        assertTrue("pace ${last.paceFactor}", last.paceFactor > 1.5)
        assertTrue(last.remainingS > 120 * 1.5)
    }

    @Test fun saysWhichSideTheDestinationIsOn() {
        val base = lRoute()
        // Destination pin a little south of the end of the eastbound road = on the right.
        val pin = LatLon(12.90885, 77.6 + 100 * 0.0000922)
        val route = base.copy(steps = base.steps.dropLast(1) + base.steps.last().copy(location = pin))
        val t = RouteTracker(route)
        t.update(LatLon(12.905, 77.6))
        val s = t.update(LatLon(12.909, 77.6 + 97 * 0.0000922))
        assertEquals("right", s.arrivalSide)
    }

    @Test fun headingPicksTheRightCarriageway() {
        // Two parallel lines 20 m apart: the route goes north on the west one and comes back south on the east one.
        val up = (0..50).map { LatLon(12.9 + it * 0.00009, 77.6) }
        val down = (0..50).map { LatLon(12.9 + (50 - it) * 0.00009, 77.60018) }
        val route = Route(up + down, 1_000.0, 120.0, listOf(
            RouteStep(ManeuverKind.DEPART, "depart", null, "", null, 500.0, 60.0, up.first(), "Start driving"),
            RouteStep(ManeuverKind.UTURN, "turn", "uturn", "", null, 500.0, 60.0, up.last(), "Make a U-turn"),
            RouteStep(ManeuverKind.ARRIVE, "arrive", null, "", null, 0.0, 0.0, down.last(), "You have arrived"),
        ))
        val t = RouteTracker(route)
        // Halfway between the two, heading north: belongs to the northbound part.
        val s = t.update(LatLon(12.9 + 20 * 0.00009, 77.60010), 5.0, 40.0, 0.0, 0)
        assertTrue("along ${s.alongM}", s.alongM < 500)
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
