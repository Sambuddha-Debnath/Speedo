package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The PWA's driver-score tests (tests/analytics-tests.html), ported with the same synthetic drivers. */
class DriverScoreTest {
    private fun sample(t: Long, speed: Double, heading: Double = 90.0, limit: Double? = null) =
        TripSample(t, 12.9716, 77.59 + t / 1000.0 * speed / 3.6 / 108_400.0, speed, heading, 5.0, 900.0, limit)

    @Test fun insufficientDataIsNotScored() {
        assertNull(DriverScore.safety(listOf(sample(1000, 20.0)), emptyList()).score)
    }

    @Test fun coveredTripIsScored() {
        val s = (0 until 40).map { sample(1000L + it * 1000, 40.0) }
        val r = DriverScore.safety(s, emptyList())
        assertNotNull(r.score)
        assertEquals(100, r.coverage)
    }

    @Test fun steadyBeatsVariableControl() {
        val steady = (0 until 60).map { sample(1000L + it * 1000, 40.0) }
        val variable = (0 until 60).map { sample(1000L + it * 1000, if (it % 2 == 1) 52.0 else 30.0, if (it % 3 != 0) 90.0 else 125.0) }
        assertTrue(DriverScore.control(steady).score!! > DriverScore.control(variable).score!!)
    }

    @Test fun eventSeverity() {
        fun types(a: Double, b: Double) = DriverScore.detectEvents(listOf(sample(1000, a), sample(2000, b)))
        assertFalse(types(60.0, 48.0).first { it.type == "possible_harsh_braking" }.high)
        assertTrue(types(60.0, 40.0).first { it.type == "possible_harsh_braking" }.high)
    }

    @Test fun prolongedOverspeed() {
        val s = (0 until 62).map { sample(1000L + it * 1000, 80.0, limit = 60.0) }
        assertTrue(DriverScore.detectEvents(s).any { it.type == "prolonged_overspeed" })
    }

    // ---- synthetic drivers, same generator and seeds as the PWA tests ----
    data class Style(
        val cruise: Double, val accel: Double, val decel: Double, val pace: Double, val stopEvery: Int, val turnEvery: Int,
        val turnDeg: Double, val turnSpeed: Double, val hardEvery: Int, val hardDecel: Double = 0.0, val hardAccel: Double = 0.0,
    )

    private val smooth = Style(13.0, 1.0, 1.2, 0.0, 120, 70, 90.0, 4.5, 0)
    private val typical = Style(15.0, 1.6, 2.0, 0.1, 100, 60, 90.0, 7.0, 300, 3.4, 2.7)
    private val aggressive = Style(18.0, 2.8, 3.4, 0.25, 80, 45, 90.0, 11.0, 60, 5.0, 3.6)

    private fun drive(style: Style, minutes: Int = 30, noise: Boolean = false, seed: Int = 1, limit: Double? = null): List<TripSample> {
        var state = seed.toLong() * 7919
        fun rnd(): Double { state = (state * 16807) % 2147483647; return state / 2147483647.0 }
        fun gauss(): Double { var u = 0.0; repeat(6) { u += rnd() }; return (u - 3) / sqrt(0.5) }
        val m = 111320.0
        val out = ArrayList<TripSample>()
        var x = 0.0; var y = 0.0; var hd = 90.0; var v = 0.0; var target = style.cruise
        for (i in 0 until minutes * 60) {
            if (i % 25 == 0) target = style.cruise * (0.55 + 0.45 * rnd()) * (1 + 0.1 * style.pace)
            if (style.turnEvery != 0 && (i % style.turnEvery >= style.turnEvery - 6 || i % style.turnEvery < 3)) target = min(target, style.turnSpeed)
            if (style.stopEvery != 0 && i % style.stopEvery == 0) target = 0.0
            if (style.stopEvery != 0 && i % style.stopEvery > 12 && i % style.stopEvery < 15) target = style.cruise
            var a = if (target > v) min(style.accel, target - v) else Math.max(-style.decel, target - v)
            if (style.hardEvery != 0 && i % style.hardEvery == 0 && v > 8) a = -style.hardDecel
            if (style.hardEvery != 0 && i % style.hardEvery == 3 && v < 8) a = style.hardAccel
            v = Math.max(0.0, v + a)
            val w = if (style.turnEvery != 0 && i % style.turnEvery < 3 && v > 3) (style.turnDeg / 3) * (if (rnd() > 0.5) 1 else -1) else 0.0
            hd = (hd + w + 360) % 360
            x += v * sin(hd * PI / 180); y += v * cos(hd * PI / 180)
            val np = if (noise) 3.5 else 0.0
            val ns = if (noise) 0.25 else 0.0
            val nh = if (noise) 3.0 else 0.0
            val lat = 12.9716 + y / m + np * gauss() / m
            val lon = 77.59 + x / (m * 0.974) + np * gauss() / m
            val acc = if (noise) 6 + 4 * rnd() else 5.0
            val speed = Math.max(0.0, (v + ns * gauss()) * 3.6)
            val heading = if (v > 1) (hd + nh * gauss() + 360) % 360 else null
            out += TripSample(1_700_000_000_000L + i * 1000L, lat, lon, speed, heading, acc, 900.0, limit)
        }
        return out
    }

    private data class Assessed(val events: List<TripEvent>, val safety: SafetyScore, val control: ControlScore)

    private fun assess(style: Style, minutes: Int = 30, noise: Boolean = false, seed: Int = 1, limit: Double? = null): Assessed {
        val s = drive(style, minutes, noise, seed, limit)
        val e = DriverScore.detectEvents(s)
        return Assessed(e, DriverScore.safety(s, e), DriverScore.control(s))
    }

    @Test fun smoothBeatsTypicalBeatsAggressive() {
        for (noise in listOf(false, true)) {
            val s = assess(smooth, noise = noise)
            val t = assess(typical, noise = noise)
            val a = assess(aggressive, noise = noise)
            assertTrue("safety ${s.safety.score}/${t.safety.score}/${a.safety.score}", s.safety.score!! - t.safety.score!! >= 8 && t.safety.score - a.safety.score!! >= 25)
            assertTrue("control ${s.control.score}/${t.control.score}/${a.control.score}", s.control.score!! - t.control.score!! >= 3 && t.control.score - a.control.score!! >= 10)
        }
    }

    @Test fun smoothDriverHasNoFalseEvents() {
        val events = assess(smooth, noise = true, seed = 3).events.filter { it.type.startsWith("possible_") }
        assertTrue(events.map { it.type }.toString(), events.isEmpty())
    }

    @Test fun noiseMovesScoreByFiveOrLess() {
        for (style in listOf(smooth, typical, aggressive)) {
            val c = assess(style, seed = 2)
            val n = assess(style, noise = true, seed = 2)
            assertTrue(abs(c.safety.score!! - n.safety.score!!) <= 5 && abs(c.control.score!! - n.control.score!!) <= 5)
        }
    }

    @Test fun noLimitsMeansNoFreePoints() {
        val r = assess(aggressive).safety
        assertFalse(r.speedAssessed)
        assertNull(r.components["speedDiscipline"])
        assertTrue("aggressive scored ${r.score}", r.score!! <= 25)
        val withLimits = assess(smooth, limit = 50.0).safety
        assertTrue(withLimits.speedAssessed)
        assertEquals(35.0, withLimits.components["speedDiscipline"]!!, 0.0)
    }

    @Test fun shortTripsAreNotComparable() {
        assertFalse(assess(smooth, minutes = 6).safety.comparable)
        assertTrue(assess(smooth, minutes = 30).safety.comparable)
    }
}
