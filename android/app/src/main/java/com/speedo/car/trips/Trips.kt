package com.speedo.car.trips

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.speedo.car.Glance
import com.speedo.car.GpsFix
import com.speedo.core.DriverScore
import com.speedo.core.LatLon
import com.speedo.core.TripExport
import com.speedo.core.TripInsight
import com.speedo.core.TripInsights
import com.speedo.core.TripSample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** A saved drive, with the PWA's driver score (engine v2). */
data class TripSummary(
    val id: Long,
    val startMillis: Long,
    val endMillis: Long,
    val distanceKm: Double,
    val movingMin: Double,
    val maxKmh: Double,
    val avgKmh: Double,
    val safety: Int?,
    val safetyLabel: String,
    val control: Int?,
    val controlLabel: String,
    val harshBraking: Int,
    val harshAccel: Int,
    val corners: Int,
    val from: String?,
    val to: String?,
) {
    val title: String get() = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(startMillis))
}

/**
 * Records every drive and keeps it on the phone: a summary (JSON) and the track (one line per
 * GPS fix) in files/trips. Starts when the car moves, ends after 3 minutes standing still.
 */
object Trips {
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var dir: File
    private val samples = ArrayList<TripSample>()
    private var lastMoving = 0L
    private var recording = false
    private var from: String? = null

    private val _list = MutableStateFlow<List<TripSummary>>(emptyList())
    val list: StateFlow<List<TripSummary>> = _list.asStateFlow()

    /** Elevation of the current drive, for the Car screen's profile: (km, metres). */
    private val _elevation = MutableStateFlow<List<Pair<Double, Double>>>(emptyList())
    val elevation: StateFlow<List<Pair<Double, Double>>> = _elevation.asStateFlow()

    /** Peaks of the current drive for the Car screen, like the PWA's peak markers. */
    data class Peaks(val accel: Double = 0.0, val brake: Double = 0.0, val altMin: Double? = null, val altMax: Double? = null)

    private val _peaks = MutableStateFlow(Peaks())
    val peaks: StateFlow<Peaks> = _peaks.asStateFlow()

    /** What happened in each saved drive (traffic, hard brakes, places), by trip id. */
    private val _insights = MutableStateFlow<Map<Long, TripInsight>>(emptyMap())
    val insights: StateFlow<Map<Long, TripInsight>> = _insights.asStateFlow()

    fun init(context: Context) {
        dir = File(context.filesDir, "trips").apply { mkdirs() }
        io.execute {
            _list.value = loadAll()
            computeInsights()
        }
    }

    /** Recomputes insights, e.g. after the hard-brake or traffic setting changed. */
    fun refreshInsights() = io.execute { computeInsights() }

    private fun computeInsights() {
        _insights.value = _list.value.associate { it.id to insightFor(track(it.id)) }
    }

    private fun insightFor(s: List<TripSample>) =
        TripInsights.insight(s, TripSetup.trafficKmh.toDouble(), TripSetup.hardBrakeKmhPerS.toDouble())

    /** The track as stored, cleaned of GPS jumps when that setting is on. */
    fun cleanTrack(id: Long): List<TripSample> = track(id).let { if (TripSetup.ignoreJumps) TripInsights.clean(it) else it }

    fun onFix(fix: GpsFix, limitKmh: Int?) {
        val speed = fix.speedKmh?.toDouble() ?: 0.0
        val now = fix.timeMillis
        if (!recording) {
            if (speed < 8) return
            recording = true
            samples.clear()
            _elevation.value = emptyList()
            _peaks.value = Peaks()
            Glance.log("Trip started")
        }
        if (speed >= 3) lastMoving = now
        val a = Glance.state.value.vehicle.accelMps2 ?: 0.0
        val p = _peaks.value
        _peaks.value = p.copy(
            accel = maxOf(p.accel, a),
            brake = maxOf(p.brake, -a),
            altMin = fix.altitude?.let { alt -> p.altMin?.let { minOf(it, alt) } ?: alt } ?: p.altMin,
            altMax = fix.altitude?.let { alt -> p.altMax?.let { maxOf(it, alt) } ?: alt } ?: p.altMax,
        )
        if (TripSetup.autoRecord) samples += TripSample(now, fix.lat, fix.lon, fix.speedKmh?.toDouble(), fix.bearing?.toDouble(), fix.accuracy?.toDouble(), fix.altitude, limitKmh?.toDouble())
        fix.altitude?.let { alt ->
            val km = Glance.state.value.vehicle.trip.distanceKm
            val e = _elevation.value
            if (e.isEmpty() || km - e.last().first >= 0.05) _elevation.value = (e + (km to alt)).takeLast(600)
        }
        if (now - lastMoving > 180_000) finish()
    }

    /** Ends and saves the current drive (also used by "New trip"). */
    fun finish() {
        if (!recording) return
        recording = false
        val copy = ArrayList(samples)
        samples.clear()
        val to = Glance.state.value.destination?.label()
        io.execute { save(copy, to) }
    }

    private fun save(raw: List<TripSample>, to: String?) {
        val s = if (TripSetup.ignoreJumps) TripInsights.clean(raw) else raw
        if (s.size < 30) return
        val km = DriverScore.distanceM(s) / 1000
        if (km < 0.3) return
        val events = DriverScore.detectEvents(s)
        val safety = DriverScore.safety(s, events)
        val control = DriverScore.control(s)
        val moving = TripExport.movingSeconds(s)
        val id = s.first().timeMillis
        val summary = TripSummary(
            id = id, startMillis = id, endMillis = s.last().timeMillis, distanceKm = km, movingMin = moving / 60,
            maxKmh = s.maxOf { it.speedKmh ?: 0.0 }, avgKmh = if (moving > 0) km / (moving / 3600) else 0.0,
            safety = safety.score, safetyLabel = safety.label, control = control.score, controlLabel = control.label,
            harshBraking = events.count { it.type == "possible_harsh_braking" }, harshAccel = events.count { it.type == "possible_harsh_acceleration" },
            corners = events.count { it.type == "possible_sharp_corner" }, from = from, to = to,
        )
        File(dir, "$id.json").writeText(toJson(summary).toString())
        File(dir, "$id.track").writeText(s.joinToString("\n") { t ->
            listOf(t.timeMillis, t.lat, t.lon, t.speedKmh ?: "", t.headingDeg ?: "", t.accuracyM ?: "", t.altitudeM ?: "", t.speedLimitKmh ?: "").joinToString(",")
        })
        _list.value = (listOf(summary) + _list.value).sortedByDescending { it.startMillis }
        _insights.value = _insights.value + (id to insightFor(s))
        Glance.log("Trip saved: ${"%.1f".format(km)} km, ${"%.1f".format(moving / 60)} min moving, ${s.size} fixes, score ${safety.score ?: "–"}")
    }

    /** Stores a finished trip directly (used for the demo and for imports). */
    fun saveNow(s: List<TripSample>, to: String?) = io.execute { save(s, to) }

    fun track(id: Long): List<TripSample> = runCatching {
        File(dir, "$id.track").readLines().mapNotNull { line ->
            val p = line.split(',')
            if (p.size < 8) null else TripSample(
                p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3].toDoubleOrNull(), p[4].toDoubleOrNull(),
                p[5].toDoubleOrNull(), p[6].toDoubleOrNull(), p[7].toDoubleOrNull(),
            )
        }
    }.getOrDefault(emptyList())

    fun trackPoints(id: Long): List<LatLon> = track(id).map { LatLon(it.lat, it.lon) }

    fun delete(id: Long) {
        File(dir, "$id.json").delete()
        File(dir, "$id.track").delete()
        _list.value = _list.value.filterNot { it.id == id }
        _insights.value = _insights.value - id
    }

    /** Shares the trip as GPX or CSV (blurred CSV hides exact places). */
    fun share(context: Context, t: TripSummary, format: String) {
        val s = track(t.id)
        val out = File(context.cacheDir, "share").apply { mkdirs() }
        val (file, mime) = when (format) {
            "gpx" -> File(out, "speedo-${t.id}.gpx").apply { writeText(TripExport.gpx("Speedo ${t.title}", s)) } to "application/gpx+xml"
            "csv-blurred" -> File(out, "speedo-${t.id}-blurred.csv").apply { writeText(TripExport.csv(s, blurred = true)) } to "text/csv"
            else -> File(out, "speedo-${t.id}.csv").apply { writeText(TripExport.csv(s, blurred = false)) } to "text/csv"
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Speedo trip ${t.title}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share trip").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun toJson(t: TripSummary) = JSONObject()
        .put("id", t.id).put("start", t.startMillis).put("end", t.endMillis).put("km", t.distanceKm)
        .put("movingMin", t.movingMin).put("max", t.maxKmh).put("avg", t.avgKmh)
        .put("safety", t.safety ?: JSONObject.NULL).put("safetyLabel", t.safetyLabel)
        .put("control", t.control ?: JSONObject.NULL).put("controlLabel", t.controlLabel)
        .put("hb", t.harshBraking).put("ha", t.harshAccel).put("hc", t.corners)
        .put("from", t.from ?: JSONObject.NULL).put("to", t.to ?: JSONObject.NULL)

    private fun fromJson(j: JSONObject) = TripSummary(
        id = j.getLong("id"), startMillis = j.getLong("start"), endMillis = j.getLong("end"), distanceKm = j.getDouble("km"),
        movingMin = j.getDouble("movingMin"), maxKmh = j.getDouble("max"), avgKmh = j.getDouble("avg"),
        safety = if (j.isNull("safety")) null else j.getInt("safety"), safetyLabel = j.optString("safetyLabel"),
        control = if (j.isNull("control")) null else j.getInt("control"), controlLabel = j.optString("controlLabel"),
        harshBraking = j.optInt("hb"), harshAccel = j.optInt("ha"), corners = j.optInt("hc"),
        from = if (j.isNull("from")) null else j.optString("from"), to = if (j.isNull("to")) null else j.optString("to"),
    )

    private fun loadAll(): List<TripSummary> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { runCatching { fromJson(JSONObject(it.readText())) }.getOrNull() }
            .sortedByDescending { it.startMillis }
}
