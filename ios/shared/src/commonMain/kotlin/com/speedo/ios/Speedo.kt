package com.speedo.ios

import com.speedo.core.Destination
import com.speedo.core.DriverScore
import com.speedo.core.GpsSample
import com.speedo.core.GpsVehicleEstimator
import com.speedo.core.Instructions
import com.speedo.core.LatLon
import com.speedo.core.Polyline
import com.speedo.core.RoadRules
import com.speedo.core.RoadWay
import com.speedo.core.Route
import com.speedo.core.RouteStep
import com.speedo.core.RouteTracker
import com.speedo.core.SavedPlaces
import com.speedo.core.Sky
import com.speedo.core.SpeedCamera
import com.speedo.core.SunTimes
import com.speedo.core.TerrainMath
import com.speedo.core.TripExport
import com.speedo.core.TripInsights
import com.speedo.core.TripSample
import com.speedo.core.VoiceAnnouncer

/*
 * Swift-friendly doors into Speedo's shared engine. Swift can't use Kotlin default arguments and
 * sees nullable numbers as boxed objects, so everything here takes and returns plain numbers:
 * a missing number is NaN (Double) or -1 (Int), a missing text is "".
 */

private fun Double.orNull(): Double? = if (isNaN()) null else this
private fun Double?.orNaN(): Double = this ?: Double.NaN

/** What the car logic says after one GPS fix. */
data class CarReading(
    val speedKmh: Double,
    val accelMps2: Double,
    val lateralMps2: Double,
    val headingDeg: Double,
    val altitudeM: Double,
    val gradePct: Double,
    val tripKm: Double,
    val movingSeconds: Double,
    val averageKmh: Double,
    val maxKmh: Double,
    val harshBraking: Int,
    val harshAcceleration: Int,
    val sharpCorners: Int,
    /** "HARSH_BRAKING", "HARSH_ACCELERATION", "SHARP_CORNER" or "". */
    val lastEvent: String,
    val lastEventAtMillis: Long,
    /** "FLAT", "MODERATE" or "STEEP" for the current gradient, "" when unknown. */
    val gradeBand: String,
)

/** Speed, acceleration, trip totals and driving events from GPS, the same logic as the Android app. */
class CarLogic {
    private val estimator = GpsVehicleEstimator()

    fun resetTrip() = estimator.resetTrip()

    fun feed(timeMillis: Long, lat: Double, lon: Double, speedKmh: Double, headingDeg: Double, altitudeM: Double, accuracyM: Double): CarReading {
        val s = estimator.feed(GpsSample(timeMillis, lat, lon, speedKmh.orNull(), headingDeg.orNull(), altitudeM.orNull(), accuracyM.orNull()))
        val t = s.trip
        return CarReading(
            speedKmh = s.speedKmh.orNaN(),
            accelMps2 = s.accelMps2.orNaN(),
            lateralMps2 = s.lateralMps2.orNaN(),
            headingDeg = s.headingDeg.orNaN(),
            altitudeM = s.altitudeM.orNaN(),
            gradePct = s.gradePct.orNaN(),
            tripKm = t.distanceKm,
            movingSeconds = t.movingSeconds,
            averageKmh = t.averageKmh,
            maxKmh = t.maxSpeedKmh,
            harshBraking = t.harshBraking,
            harshAcceleration = t.harshAcceleration,
            sharpCorners = t.sharpCorners,
            lastEvent = s.lastEvent?.type?.name ?: "",
            lastEventAtMillis = s.lastEvent?.atMillis ?: 0L,
            gradeBand = s.gradePct?.let { TerrainMath.band(it).name } ?: "",
        )
    }
}

/** Builds a [Route] from an OSRM answer that Swift has parsed. */
class RouteBuilder {
    private val steps = ArrayList<RouteStep>()

    fun addStep(type: String, modifier: String, road: String, exit: Int, distanceM: Double, durationS: Double, lat: Double, lon: Double) {
        val mod = modifier.ifBlank { null }
        val ex = if (exit >= 0) exit else null
        steps += RouteStep(
            kind = Instructions.kind(type, mod), type = type, modifier = mod, road = road, exit = ex,
            distanceM = distanceM, durationS = durationS, location = LatLon(lat, lon),
            instruction = Instructions.text(type, mod, road, ex),
        )
    }

    fun build(polyline6: String, distanceM: Double, durationS: Double): Route =
        Route(Polyline.decode(polyline6, 6), distanceM, durationS, steps.toList())
}

/** Where the car is along the route, and anything to say aloud now. */
data class GuideState(
    val alongM: Double,
    val offsetM: Double,
    val nextStep: Int,
    val distanceToNextM: Double,
    val remainingM: Double,
    val remainingS: Double,
    val offRoute: Boolean,
    val arrived: Boolean,
    val snappedLat: Double,
    val snappedLon: Double,
    val routeBearing: Double,
    /** A spoken prompt due now, or "". */
    val say: String,
    val nextInstruction: String,
    /** ManeuverKind name: LEFT, RIGHT, STRAIGHT, ROUNDABOUT, ARRIVE... */
    val nextKind: String,
    val nextRoad: String,
    val distanceText: String,
    val thenInstruction: String,
    val thenKind: String,
)

/** Follows the car along one route: snapping, off-route detection, voice prompts. */
class Guide(val route: Route) {
    private val tracker = RouteTracker(route)
    private val announcer = VoiceAnnouncer()

    fun markJoined() = tracker.markJoined()
    fun resetVoice() = announcer.reset()
    fun useTrafficEstimate(remainingS: Double, remainingM: Double) = tracker.useTrafficEstimate(remainingS, remainingM)

    fun update(lat: Double, lon: Double, accuracyM: Double, speedKmh: Double, headingDeg: Double, timeMillis: Long): GuideState {
        val st = tracker.update(LatLon(lat, lon), accuracyM.orNull(), speedKmh.orNull(), headingDeg.orNull(), timeMillis)
        val say = announcer.next(route, st, speedKmh.orNull()) ?: ""
        val next = route.steps.getOrNull(st.nextStep)
        val then = route.steps.getOrNull(st.nextStep + 1)
        return GuideState(
            alongM = st.alongM, offsetM = st.offsetM, nextStep = st.nextStep, distanceToNextM = st.distanceToNextM,
            remainingM = st.remainingM, remainingS = st.remainingS, offRoute = st.offRoute, arrived = st.arrived,
            snappedLat = st.snapped?.lat.orNaN(), snappedLon = st.snapped?.lon.orNaN(), routeBearing = st.routeBearing.orNaN(),
            say = say,
            nextInstruction = next?.instruction ?: "", nextKind = next?.kind?.name ?: "", nextRoad = next?.road ?: "",
            distanceText = Instructions.shortDistance(st.distanceToNextM),
            thenInstruction = then?.instruction ?: "", thenKind = then?.kind?.name ?: "",
        )
    }

    fun firstInstruction(): String = route.steps.getOrNull(1)?.instruction ?: ""
}

/** A finished drive, scored. */
data class TripSummary(
    /** Safety score 0–100, or -1 when there wasn't enough good data. */
    val score: Int,
    val scoreLabel: String,
    val distanceKm: Double,
    val totalMin: Double,
    val trafficMin: Double,
    val topKmh: Double,
    val hardBrakes: Int,
    val headline: String,
    val altMinM: Double,
    val altMaxM: Double,
    val startName: String,
    val endName: String,
    /** Smoothness (control) score 0–100, or -1. */
    val controlScore: Int,
    val movingMin: Double,
    val avgKmh: Double,
    val sampleCount: Int,
)

/** Collects a drive's samples and scores it with the same engine as the Android app. */
class TripLog {
    private val samples = ArrayList<TripSample>()

    val size: Int get() = samples.size

    fun add(timeMillis: Long, lat: Double, lon: Double, speedKmh: Double, headingDeg: Double, accuracyM: Double, altitudeM: Double, limitKmh: Double) {
        samples += TripSample(timeMillis, lat, lon, speedKmh.orNull(), headingDeg.orNull(), accuracyM.orNull(), altitudeM.orNull(), limitKmh.orNull())
    }

    fun clear() = samples.clear()

    /** Scores the drive (GPS jumps removed first, as on Android). */
    fun summary(places: PlaceBook): TripSummary {
        val s = TripInsights.clean(samples)
        val events = DriverScore.detectEvents(s)
        val safety = DriverScore.safety(s, events)
        val control = DriverScore.control(s)
        val insight = TripInsights.insight(s, 15.0, 12.0)
        val distanceKm = DriverScore.distanceM(s) / 1000.0
        val moving = TripExport.movingSeconds(s)
        return TripSummary(
            score = safety.score ?: -1,
            scoreLabel = safety.label,
            distanceKm = distanceKm,
            totalMin = insight.totalMin,
            trafficMin = insight.trafficMin,
            topKmh = insight.topKmh,
            hardBrakes = insight.hardBrakes.size,
            headline = TripInsights.headline(safety.score, insight.trafficMin, insight.totalMin),
            altMinM = insight.altMin.orNaN(),
            altMaxM = insight.altMax.orNaN(),
            startName = TripInsights.placeName(insight.start, places.saved, 400.0) ?: "",
            endName = TripInsights.placeName(insight.end, places.saved, 400.0) ?: "",
            controlScore = control.score ?: -1,
            movingMin = moving / 60.0,
            avgKmh = if (moving > 0) distanceKm / (moving / 3600.0) else 0.0,
            sampleCount = s.size,
        )
    }

    fun gpx(name: String): String = TripExport.gpx(name, samples)
}

/** Home, Work and favourites, for naming trip ends. */
class PlaceBook {
    var saved = SavedPlaces()
        private set

    fun setHome(lat: Double, lon: Double, name: String) { saved = saved.copy(home = Destination(lat, lon, name)) }
    fun setWork(lat: Double, lon: Double, name: String) { saved = saved.copy(work = Destination(lat, lon, name)) }
    fun addFavourite(lat: Double, lon: Double, name: String) { saved = saved.copy(favourites = saved.favourites + Destination(lat, lon, name)) }
    fun clear() { saved = SavedPlaces() }
}

/** Speed limit and camera ahead. */
data class RoadReading(val limitKmh: Int, val limitGuessed: Boolean, val cameraAheadM: Int, val cameraLimitKmh: Int, val roadName: String)

/** Roads and speed cameras around the car from OpenStreetMap (Overpass), looked up per fix. */
class RoadBook {
    private var ways: List<RoadWay> = emptyList()
    private var cameras: List<SpeedCamera> = emptyList()
    private val newWays = ArrayList<RoadWay>()
    private val newCameras = ArrayList<SpeedCamera>()
    private var points = ArrayList<LatLon>()
    private var wayId = 0L
    private var wayMax: String = ""
    private var wayHighway: String = ""
    private var wayName: String = ""

    fun begin() { newWays.clear(); newCameras.clear() }

    fun beginWay(id: Long, maxspeed: String, highway: String, name: String) {
        points = ArrayList(); wayId = id; wayMax = maxspeed; wayHighway = highway; wayName = name
    }

    fun point(lat: Double, lon: Double) { points += LatLon(lat, lon) }

    fun endWay() {
        if (points.size >= 2) newWays += RoadWay(wayId, points, RoadRules.parseMaxspeed(wayMax.ifBlank { null }), wayHighway.ifBlank { null }, wayName.ifBlank { null })
    }

    fun camera(lat: Double, lon: Double, maxspeed: String) { newCameras += SpeedCamera(LatLon(lat, lon), RoadRules.parseMaxspeed(maxspeed.ifBlank { null })) }

    /** Swaps in the roads read since [begin]. */
    fun commit() { ways = newWays.toList(); cameras = newCameras.toList() }

    val wayCount: Int get() = ways.size

    fun lookup(lat: Double, lon: Double, headingDeg: Double): RoadReading {
        val info = RoadRules.lookup(LatLon(lat, lon), headingDeg.orNull(), ways, cameras)
        return RoadReading(info.limitKmh ?: -1, info.limitGuessed, info.cameraAheadM ?: -1, info.cameraLimitKmh ?: -1, info.roadName ?: "")
    }
}

/** Small helpers. */
object SpeedoKit {
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double = GpsVehicleEstimator.haversineKm(lat1, lon1, lat2, lon2) * 1000.0

    fun shortDistance(m: Double): String = Instructions.shortDistance(m)

    /** Sunrise and sunset (ms), or an empty list in polar day/night. */
    fun sunTimes(atMillis: Long, lat: Double, lon: Double): List<Long> = SunTimes.riseSet(atMillis, lat, lon)?.toList() ?: emptyList()

    fun isNight(atMillis: Long, lat: Double, lon: Double, localHour: Int): Boolean = SunTimes.isNight(atMillis, lat, lon, localHour)

    fun gradeBand(gradePct: Double): String = TerrainMath.band(gradePct).name

    /** "Partly cloudy" for an Open-Meteo weather code. */
    fun skyLabel(wmoCode: Int): String = Sky.fromWmo(wmoCode).label

    fun skyWet(wmoCode: Int): Boolean = Sky.fromWmo(wmoCode).wet
}
