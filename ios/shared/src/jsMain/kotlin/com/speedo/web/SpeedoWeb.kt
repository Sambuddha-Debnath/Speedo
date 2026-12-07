@file:OptIn(ExperimentalJsExport::class)

package com.speedo.web

import com.speedo.ios.CarLogic
import com.speedo.ios.Guide
import com.speedo.ios.PlaceBook
import com.speedo.ios.RoadBook
import com.speedo.ios.RouteBuilder
import com.speedo.ios.SpeedoKit
import com.speedo.ios.TripLog

/*
 * The Speedo engine for the web app (iPhone Safari): JavaScript-friendly wrappers over the same
 * facade the Swift app uses. Times are milliseconds as Double; a missing number is NaN, a missing
 * whole number -1, a missing text "".
 */

@JsExport
class CarOut(
    val speedKmh: Double, val accelMps2: Double, val altitudeM: Double, val gradePct: Double, val gradeBand: String,
    val tripKm: Double, val movingSeconds: Double, val averageKmh: Double, val maxKmh: Double,
    val harshBraking: Int, val harshAcceleration: Int, val sharpCorners: Int, val lastEvent: String,
)

@JsExport
class WebCar {
    private val car = CarLogic()
    fun resetTrip() = car.resetTrip()
    fun feed(timeMs: Double, lat: Double, lon: Double, speedKmh: Double, headingDeg: Double, altitudeM: Double, accuracyM: Double): CarOut {
        val r = car.feed(timeMs.toLong(), lat, lon, speedKmh, headingDeg, altitudeM, accuracyM)
        return CarOut(r.speedKmh, r.accelMps2, r.altitudeM, r.gradePct, r.gradeBand, r.tripKm, r.movingSeconds, r.averageKmh,
            r.maxKmh, r.harshBraking, r.harshAcceleration, r.sharpCorners, r.lastEvent)
    }
}

@JsExport
class GuideOut(
    val distanceToNextM: Double, val remainingM: Double, val remainingS: Double, val offRoute: Boolean, val arrived: Boolean,
    val offsetM: Double, val say: String, val nextInstruction: String, val nextKind: String, val distanceText: String,
    val thenInstruction: String, val thenKind: String,
)

@JsExport
class WebGuide internal constructor(private val guide: Guide) {
    val distanceM: Double get() = guide.route.distanceM
    val durationS: Double get() = guide.route.durationS
    /** The route line as lat, lon, lat, lon, ... */
    val line: Array<Double> get() = guide.route.geometry.flatMap { listOf(it.lat, it.lon) }.toTypedArray()

    fun markJoined() = guide.markJoined()
    fun firstInstruction(): String = guide.firstInstruction()

    fun update(lat: Double, lon: Double, accuracyM: Double, speedKmh: Double, headingDeg: Double, timeMs: Double): GuideOut {
        val s = guide.update(lat, lon, accuracyM, speedKmh, headingDeg, timeMs.toLong())
        return GuideOut(s.distanceToNextM, s.remainingM, s.remainingS, s.offRoute, s.arrived, s.offsetM, s.say,
            s.nextInstruction, s.nextKind, s.distanceText, s.thenInstruction, s.thenKind)
    }
}

/** Build a route from an OSRM answer parsed in JavaScript, then follow it with [WebGuide]. */
@JsExport
class WebRouteBuilder {
    private val b = RouteBuilder()
    fun addStep(type: String, modifier: String, road: String, exit: Int, distanceM: Double, durationS: Double, lat: Double, lon: Double) =
        b.addStep(type, modifier, road, exit, distanceM, durationS, lat, lon)
    fun build(polyline6: String, distanceM: Double, durationS: Double): WebGuide = WebGuide(Guide(b.build(polyline6, distanceM, durationS)))
}

@JsExport
class WebPlaces {
    internal val book = PlaceBook()
    fun clear() = book.clear()
    fun setHome(lat: Double, lon: Double, name: String) = book.setHome(lat, lon, name)
    fun setWork(lat: Double, lon: Double, name: String) = book.setWork(lat, lon, name)
    fun addFavourite(lat: Double, lon: Double, name: String) = book.addFavourite(lat, lon, name)
}

@JsExport
class TripOut(
    val score: Int, val scoreLabel: String, val control: Int, val distanceKm: Double, val totalMin: Double, val movingMin: Double,
    val trafficMin: Double, val avgKmh: Double, val topKmh: Double, val hardBrakes: Int, val headline: String,
    val startName: String, val endName: String, val sampleCount: Int,
)

@JsExport
class WebTrip {
    private val log = TripLog()
    fun add(timeMs: Double, lat: Double, lon: Double, speedKmh: Double, headingDeg: Double, accuracyM: Double, altitudeM: Double, limitKmh: Double) =
        log.add(timeMs.toLong(), lat, lon, speedKmh, headingDeg, accuracyM, altitudeM, limitKmh)
    fun summary(places: WebPlaces): TripOut {
        val s = log.summary(places.book)
        return TripOut(s.score, s.scoreLabel, s.controlScore, s.distanceKm, s.totalMin, s.movingMin, s.trafficMin, s.avgKmh,
            s.topKmh, s.hardBrakes, s.headline, s.startName, s.endName, s.sampleCount)
    }
    fun gpx(name: String): String = log.gpx(name)
}

@JsExport
class RoadOut(val limitKmh: Int, val limitGuessed: Boolean, val cameraAheadM: Int, val roadName: String)

@JsExport
class WebRoads {
    private val book = RoadBook()
    fun begin() = book.begin()
    fun beginWay(id: Double, maxspeed: String, highway: String, name: String) = book.beginWay(id.toLong(), maxspeed, highway, name)
    fun point(lat: Double, lon: Double) = book.point(lat, lon)
    fun endWay() = book.endWay()
    fun camera(lat: Double, lon: Double, maxspeed: String) = book.camera(lat, lon, maxspeed)
    fun commit() = book.commit()
    fun lookup(lat: Double, lon: Double, headingDeg: Double): RoadOut {
        val r = book.lookup(lat, lon, headingDeg)
        return RoadOut(r.limitKmh, r.limitGuessed, r.cameraAheadM, r.roadName)
    }
}

@JsExport
object Kit {
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double = SpeedoKit.distanceM(lat1, lon1, lat2, lon2)
    fun isNight(atMs: Double, lat: Double, lon: Double, localHour: Int): Boolean = SpeedoKit.isNight(atMs.toLong(), lat, lon, localHour)
    /** [sunrise, sunset] in ms, or an empty array. */
    fun sunTimes(atMs: Double, lat: Double, lon: Double): Array<Double> = SpeedoKit.sunTimes(atMs.toLong(), lat, lon).map { it.toDouble() }.toTypedArray()
    fun skyLabel(code: Int): String = SpeedoKit.skyLabel(code)
    fun skyWet(code: Int): Boolean = SpeedoKit.skyWet(code)
    fun gradeBand(gradePct: Double): String = SpeedoKit.gradeBand(gradePct)
    fun shortDistance(m: Double): String = SpeedoKit.shortDistance(m)
}
