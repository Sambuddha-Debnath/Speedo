package com.speedo.car.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.GlanceState
import com.speedo.car.trips.TripSetup
import com.speedo.car.trips.TripSummary
import com.speedo.car.trips.Trips
import com.speedo.core.TripInsight
import com.speedo.core.TripInsights
import com.speedo.core.TripSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

fun scoreColor(score: Int?): Color = when {
    score == null -> Palette.muted
    score >= 80 -> Palette.good
    score >= 60 -> Palette.warn
    else -> Palette.bad
}

/** Which trips the list shows; the detail view is open when [openId] is set. */
object TripsUi {
    var range by mutableStateOf("Week")
    var selectedId by mutableStateOf<Long?>(null)
    var openId by mutableStateOf<Long?>(null)
}

private fun tripName(t: TripSummary, i: TripInsight?, state: GlanceState): String {
    val from = TripInsights.placeName(i?.start, state.places)
    val to = TripInsights.placeName(i?.end, state.places) ?: t.to
    return when {
        from != null && to != null -> "$from → $to"
        to != null -> "To $to"
        from != null -> "From $from"
        else -> "Drive"
    }
}

private fun hm(minutes: Double): String {
    val m = minutes.roundToInt()
    return "${m / 60}:${"%02d".format(m % 60)}"
}

private fun clock(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

/** Saved drives: a week (or month) at a glance with one drive on the right; Open trip for the story of one drive. */
@Composable
fun TripsScreen(state: GlanceState) {
    val all by Trips.list.collectAsState()
    val insights by Trips.insights.collectAsState()
    val open = all.firstOrNull { it.id == TripsUi.openId }
    if (open != null) TripDetail(open, insights[open.id], all, insights, state) else TripList(all, insights, state)
}

@Composable
private fun TripList(all: List<TripSummary>, insights: Map<Long, TripInsight>, state: GlanceState) {
    val now = System.currentTimeMillis()
    val cal = Calendar.getInstance().apply {
        firstDayOfWeek = Calendar.MONDAY
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val from = when (TripsUi.range) {
        "Week" -> cal.apply { set(Calendar.DAY_OF_WEEK, Calendar.MONDAY); if (timeInMillis > now) add(Calendar.WEEK_OF_YEAR, -1) }.timeInMillis
        "Month" -> cal.apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
        else -> 0L
    }
    val inRange = all.filter { it.startMillis >= from }
    val shown = inRange.filter { it.distanceKm >= TripSetup.hideShortKm }
    val hidden = inRange.size - shown.size
    val selected = shown.firstOrNull { it.id == TripsUi.selectedId } ?: shown.firstOrNull()

    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.width(340.dp).fillMaxHeight().padding(start = 4.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Trips", color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 6.dp))
                Segmented(listOf("Week", "Month", "All"), TripsUi.range, { TripsUi.range = it })
            }
            SummaryCard(shown, hidden, from, Modifier.fillMaxWidth())
            if (shown.isEmpty()) {
                Column(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)).background(Palette.panel).padding(14.dp)) {
                    Text(if (all.isEmpty()) "No trips yet" else "No drives in this ${TripsUi.range.lowercase()}", color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (TripSetup.autoRecord) "Speedo records every drive by itself and saves it when you park for 3 minutes."
                        else "Recording is off. Turn it on in Settings → Trips.",
                        color = Palette.muted, fontSize = 14.sp,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(shown, key = { it.id }) { t -> TripRow(t, insights[t.id], state, t.id == selected?.id) }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp)).background(Palette.panel)) {
                if (selected != null) {
                    val samples = rememberTrack(selected.id)
                    TrackView(samples, insights[selected.id], null, Modifier.fillMaxSize())
                    insights[selected.id]?.hardBrakes?.firstOrNull()?.let { b ->
                        Column(
                            Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(12.dp)).background(Palette.bg.copy(alpha = 0.9f)).padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text("Hard brake, ${clock(b.timeMillis)}", color = Palette.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("${b.fromKmh.roundToInt()} → ${b.toKmh.roundToInt()} km/h in ${b.seconds.roundToInt().coerceAtLeast(1)} s", color = Palette.text, fontSize = 13.sp)
                        }
                    }
                } else {
                    Text("Your drives will be drawn here", color = Palette.muted, fontSize = 15.sp, modifier = Modifier.align(Alignment.Center))
                }
                Segmented(TripSetup.colourModes, TripSetup.colourBy, { TripSetup.colourBy = it }, Modifier.align(Alignment.TopEnd).padding(10.dp))
            }
            if (selected != null) {
                val i = insights[selected.id]
                Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatBox("Distance", "%.1f".format(Locale.US, selected.distanceKm), "km", Modifier.weight(1f))
                    StatBox("Time", "${(i?.totalMin ?: selected.movingMin).roundToInt()}", "min", Modifier.weight(1f))
                    StatBox("In traffic", i?.trafficMin?.roundToInt()?.toString() ?: "–", "min", Modifier.weight(1f), Palette.warn)
                    StatBox("Top", "${(i?.topKmh ?: selected.maxKmh).roundToInt()}", "km/h", Modifier.weight(1f))
                    val parked = (state.vehicle.speedKmh ?: 0.0) < 5
                    Row(
                        Modifier.weight(1.3f).fillMaxHeight().clip(RoundedCornerShape(16.dp))
                            .background(if (parked) Palette.text else Palette.panel)
                            .clickable(enabled = parked) { TripsUi.openId = selected.id },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (parked) {
                            Text("Open trip", color = Palette.bg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            SvgIcon(Icon.CHEVRON_RIGHT, Palette.bg, 18.dp)
                        } else {
                            SvgIcon(Icon.LOCK, Palette.muted, 16.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("When parked", color = Palette.muted, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberTrack(id: Long): List<TripSample> {
    var samples by remember(id) { mutableStateOf<List<TripSample>>(emptyList()) }
    LaunchedEffect(id, TripSetup.ignoreJumps) { samples = withContext(Dispatchers.IO) { Trips.cleanTrack(id) } }
    return samples
}

@Composable
private fun SummaryCard(trips: List<TripSummary>, hidden: Int, from: Long, modifier: Modifier) {
    val km = trips.sumOf { it.distanceKm }
    val min = trips.sumOf { (it.endMillis - it.startMillis) / 60_000.0 }
    val label = when (TripsUi.range) {
        "Week" -> SimpleDateFormat("d", Locale.getDefault()).format(Date(from)) + "–" + SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(from + 6 * 86_400_000L))
        "Month" -> SimpleDateFormat("MMMM", Locale.getDefault()).format(Date(from))
        else -> "All trips"
    }
    Row(modifier.clip(RoundedCornerShape(16.dp)).background(Palette.panel).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label.uppercase(), color = Palette.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("%.0f".format(Locale.US, km), color = Palette.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(" km · ", color = Palette.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
                Text(hm(min), color = Palette.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(" h", color = Palette.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
            }
            Text(
                "${trips.size} drive${if (trips.size == 1) "" else "s"}" + if (hidden > 0) ", $hidden short hop${if (hidden == 1) "" else "s"} hidden" else "",
                color = Palette.good, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (TripsUi.range == "Week") {
            val days = DoubleArray(7)
            trips.forEach { t -> days[((t.startMillis - from) / 86_400_000L).toInt().coerceIn(0, 6)] += t.distanceKm }
            val max = days.maxOrNull()?.takeIf { it > 0 } ?: 1.0
            val today = ((System.currentTimeMillis() - from) / 86_400_000L).toInt()
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { d, name ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.width(9.dp).height(40.dp), contentAlignment = Alignment.BottomCenter) {
                            Box(
                                Modifier.width(9.dp).height((4 + 36 * days[d] / max).dp).clip(RoundedCornerShape(3.dp))
                                    .background(if (days[d] > 0) (if (d == today) Palette.accent else Palette.muted) else Palette.panel2),
                            )
                        }
                        Text(name, color = if (d == today) Palette.text else Palette.muted, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TripRow(t: TripSummary, i: TripInsight?, state: GlanceState, selected: Boolean) {
    val total = i?.totalMin ?: t.movingMin
    val detail = listOfNotNull(
        SimpleDateFormat("EEE HH:mm", Locale.getDefault()).format(Date(t.startMillis)),
        "${total.roundToInt()} min",
        i?.let {
            if (it.hardBrakes.isNotEmpty()) "${it.hardBrakes.size} hard brake${if (it.hardBrakes.size == 1) "" else "s"}"
            else "${it.trafficMin.roundToInt()} in traffic"
        },
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (selected) Palette.accent.copy(alpha = 0.16f) else Palette.panel)
            .then(if (selected) Modifier.border(1.dp, Palette.accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp)) else Modifier)
            .clickable { TripsUi.selectedId = t.id }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val sc = scoreColor(t.safety)
        Box(Modifier.size(36.dp).clip(CircleShape).background(sc.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Text(t.safety?.toString() ?: "–", color = sc, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(tripName(t, i, state), color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Palette.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("%.1f".format(Locale.US, t.distanceKm), color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(" km", color = Palette.muted, fontSize = 13.sp)
    }
}

@Composable
private fun StatBox(label: String, value: String, unit: String, modifier: Modifier, color: Color = Palette.text) {
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(Palette.panel).padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label.uppercase(), color = Palette.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = color, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(" $unit", color = Palette.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 3.dp))
        }
    }
}

/** At most this many points are drawn; long tracks are thinned evenly. */
private fun thin(s: List<TripSample>, max: Int = 1200): List<TripSample> =
    if (s.size <= max) s else s.filterIndexed { i, _ -> i % ((s.size + max - 1) / max) == 0 || i == s.size - 1 }

/**
 * The drive on a real street map (still, no gestures), coloured by speed, smoothness or height,
 * with start, end and hard brakes marked. [cursor] adds a dot at that sample.
 */
@Composable
private fun TrackView(all: List<TripSample>, insight: TripInsight?, cursor: TripSample?, modifier: Modifier) {
    val c = Palette.colors
    val mode = TripSetup.colourBy
    val traffic = TripSetup.trafficKmh
    val s = remember(all) { thin(all) }
    val pts = remember(s) { s.map { com.speedo.core.LatLon(it.lat, it.lon) } }
    BaseMap(pts, c.dark, modifier, pad = 44f) { fit ->
        Canvas(Modifier.fillMaxSize()) {
            if (fit == null || s.size < 2) return@Canvas
            fun pt(lat: Double, lon: Double) = fit.pt(lat, lon)
            val alt0 = s.mapNotNull { it.altitudeM }.minOrNull() ?: 0.0
            val alt1 = (s.mapNotNull { it.altitudeM }.maxOrNull() ?: 1.0).let { if (it - alt0 < 5) alt0 + 5 else it }
            val calm = Color(0xFF4DA3FF)
            // A dark casing first so the line reads over any street colours.
            val casing = Path()
            s.forEachIndexed { i, q -> val o = pt(q.lat, q.lon); if (i == 0) casing.moveTo(o.x, o.y) else casing.lineTo(o.x, o.y) }
            drawPath(casing, Color(0xCC0E1113), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            for (i in 1 until s.size) {
                val a = s[i - 1]; val b = s[i]
                val col = when (mode) {
                    "Smooth" -> {
                        val dt = ((b.timeMillis - a.timeMillis) / 1000.0).coerceAtLeast(0.5)
                        val acc = abs((b.speedKmh ?: 0.0) - (a.speedKmh ?: 0.0)) / dt
                        if (acc >= 8) c.bad else if (acc >= 4) c.warn else c.good
                    }
                    "Height" -> {
                        val f = (((b.altitudeM ?: alt0) - alt0) / (alt1 - alt0)).toFloat().coerceIn(0f, 1f)
                        androidx.compose.ui.graphics.lerp(Color(0xFF7FC4FF), Color(0xFFB86BFF), f)
                    }
                    else -> if ((b.speedKmh ?: 0.0) < traffic) c.warn else calm
                }
                drawLine(col, pt(a.lat, a.lon), pt(b.lat, b.lon), 5.dp.toPx(), StrokeCap.Round)
            }
            fun ring(o: Offset, fill: Color) {
                drawCircle(fill, 8.dp.toPx(), o)
                drawCircle(Color.White, 8.dp.toPx(), o, style = Stroke(3.dp.toPx()))
            }
            ring(pt(s.first().lat, s.first().lon), c.good)
            ring(pt(s.last().lat, s.last().lon), Color(0xFF0E1113))
            insight?.hardBrakes?.forEach { br ->
                val o = pt(br.lat, br.lon)
                drawCircle(c.bad.copy(alpha = 0.25f), 14.dp.toPx(), o)
                drawCircle(c.bad, 7.dp.toPx(), o)
                drawCircle(Color.White, 7.dp.toPx(), o, style = Stroke(2.dp.toPx()))
            }
            cursor?.let { cur ->
                val o = pt(cur.lat, cur.lon)
                drawCircle(c.accent.copy(alpha = 0.3f), 14.dp.toPx(), o)
                drawCircle(c.accent, 7.dp.toPx(), o)
            }
        }
    }
}

/** One drive's story: score and what happened on the left; the track and its speed graph on the right. */
@Composable
private fun TripDetail(t: TripSummary, i: TripInsight?, all: List<TripSummary>, insights: Map<Long, TripInsight>, state: GlanceState) {
    val samples = rememberTrack(t.id)
    var cursorAt by remember(t.id) { mutableStateOf<Long?>(i?.hardBrakes?.firstOrNull()?.timeMillis) }
    var menu by remember(t.id) { mutableStateOf(false) }
    var story by remember(t.id) { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
    val name = tripName(t, i, state)
    val total = i?.totalMin ?: t.movingMin
    val cursor = cursorAt?.let { at -> samples.minByOrNull { abs(it.timeMillis - at) } }

    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.width(340.dp).fillMaxHeight().padding(start = 4.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Score and how this drive compares with the usual one on the same route.
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ScoreRing(t.safety, Modifier.size(64.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(TripInsights.headline(t.safety, i?.trafficMin ?: 0.0, total), color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    val others = all.filter { it.id != t.id && it.distanceKm >= TripSetup.hideShortKm && tripName(it, insights[it.id], state) == name && name != "Drive" }
                        .mapNotNull { o -> insights[o.id]?.totalMin }
                    val vs = TripInsights.versusUsual(total, others)
                    if (vs != null) {
                        val (diff, usual) = vs
                        Text("vs your usual $name:", color = Palette.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (abs(diff) < 1) "About the usual ${usual.roundToInt()} min" else "${abs(diff).roundToInt()} min ${if (diff > 0) "slower" else "faster"} (usual ${usual.roundToInt()} min)",
                            color = if (diff > 1) Palette.warn else Palette.good, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        )
                    } else {
                        Text(t.safetyLabel.ifBlank { "Score from braking, speed and corners" }, color = Palette.muted, fontSize = 13.sp, maxLines = 2)
                    }
                }
            }
            Text("WHAT HAPPENED · TAP TO SEE ON THE MAP", color = Palette.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp))
            val brakes = i?.hardBrakes.orEmpty()
            val firstBrake = brakes.firstOrNull()
            val slowAt = samples.firstOrNull { (it.speedKmh ?: 99.0) < TripSetup.trafficKmh }?.timeMillis
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                EventRow(
                    if (brakes.size == 1) "Hard brake" else "Hard brakes",
                    firstBrake?.let { "${it.fromKmh.roundToInt()} → ${it.toKmh.roundToInt()} km/h in ${it.seconds.roundToInt().coerceAtLeast(1)} s, ${clock(it.timeMillis)}" } ?: "None this drive",
                    brakes.size.toString(), "", Icon.CLOSE, Palette.bad,
                    selected = firstBrake != null && cursorAt == firstBrake.timeMillis,
                ) { firstBrake?.let { cursorAt = it.timeMillis } }
                EventRow(
                    "Crawling in traffic",
                    "Under ${TripSetup.trafficKmh} km/h" + if (total > 0 && (i?.trafficMin ?: 0.0) / total >= 0.4) ", half the trip" else "",
                    (i?.trafficMin ?: 0.0).roundToInt().toString(), "min", Icon.CHEVRON_RIGHT, Palette.warn,
                    selected = slowAt != null && cursorAt == slowAt,
                ) { slowAt?.let { cursorAt = it } }
                EventRow(
                    "Top speed",
                    i?.topAtMillis?.let { "At ${clock(it)}, ${((it - t.startMillis) / 60_000).toInt()} min in" } ?: "",
                    (i?.topKmh ?: t.maxKmh).roundToInt().toString(), "", Icon.CHECK, Palette.good,
                    selected = i?.topAtMillis.let { it != null && cursorAt == it },
                ) { i?.topAtMillis?.let { cursorAt = it } }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.height(44.dp).clip(RoundedCornerShape(14.dp)).background(Palette.panel).clickable { TripsUi.openId = null }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SvgIcon(Icon.CHEVRON_LEFT, Palette.text, 18.dp)
                    Text("Trips", color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(t.startMillis)) + " " + clock(t.startMillis) + "–" + clock(t.endMillis) +
                            " · " + "%.1f".format(Locale.US, t.distanceKm) + " km · ${total.roundToInt()} min",
                        color = Palette.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(Icon.SHARE, { menu = !menu }, background = Palette.panel, tint = Palette.text)
            }
            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp)).background(Palette.panel)) {
                TrackView(samples, i, cursor, Modifier.fillMaxSize())
                if (menu) {
                    Column(
                        Modifier.align(Alignment.TopEnd).padding(8.dp).width(200.dp).clip(RoundedCornerShape(14.dp)).background(Palette.bg).border(1.dp, Palette.line, RoundedCornerShape(14.dp)).padding(6.dp),
                    ) {
                        val parked = (state.vehicle.speedKmh ?: 0.0) < 5
                        if (!parked) Text("When parked", color = Palette.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 6.dp))
                        if (com.speedo.car.ai.AiSetup.enabled && com.speedo.car.ai.Assistant.languageReady()) {
                            MenuItem("Tell me about this drive", parked) {
                                menu = false; story = "Writing…"
                                val facts = listOfNotNull(
                                    "Trip: $name, ${SimpleDateFormat("EEEE", Locale.ENGLISH).format(Date(t.startMillis))} ${clock(t.startMillis)} to ${clock(t.endMillis)}",
                                    "Distance: ${"%.1f".format(Locale.US, t.distanceKm)} km in ${total.roundToInt()} min",
                                    i?.let { "Time crawling in traffic: ${it.trafficMin.roundToInt()} min" },
                                    "Hard brakes: ${i?.hardBrakes?.size ?: 0}",
                                    "Top speed: ${(i?.topKmh ?: t.maxKmh).roundToInt()} km/h",
                                    t.safety?.let { "Smoothness score: $it out of 100" },
                                    i?.let { a -> if (a.altMin != null && a.altMax != null) "Altitude from ${a.altMin!!.roundToInt()} to ${a.altMax!!.roundToInt()} m" else null },
                                ).joinToString("\n")
                                scope.launch {
                                    story = com.speedo.car.ai.Assistant.write(
                                        "Describe this drive in two or three sentences, then give one practical tip for next time. Be kind and specific.", facts, 140,
                                    ) ?: "The language model isn't ready. Download it in Settings, Assistant."
                                }
                            }
                        }
                        MenuItem("Share as GPX", parked) { menu = false; Trips.share(context, t, "gpx") }
                        MenuItem("Share as CSV", parked) { menu = false; Trips.share(context, t, "csv") }
                        MenuItem("Share, places blurred", parked) { menu = false; Trips.share(context, t, "csv-blurred") }
                        MenuItem("Delete trip", parked, Palette.bad) { menu = false; Trips.delete(t.id); TripsUi.openId = null }
                    }
                }
            }
            story?.let {
                Text(
                    it, color = Palette.text, fontSize = 15.sp, maxLines = 5, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.panel).clickable { story = null }.padding(12.dp),
                )
            }
            SpeedGraph(samples, cursor, Modifier.fillMaxWidth().height(118.dp)) { cursorAt = it }
        }
    }
}

@Composable
private fun ScoreRing(score: Int?, modifier: Modifier) {
    val c = Palette.colors
    val col = scoreColor(score)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 7.dp.toPx()
            val inset = sw / 2
            drawArc(c.panel2, 0f, 360f, false, Offset(inset, inset), Size(size.width - sw, size.height - sw), style = Stroke(sw))
            drawArc(col, -90f, 360f * (score ?: 0) / 100f, false, Offset(inset, inset), Size(size.width - sw, size.height - sw), style = Stroke(sw, cap = StrokeCap.Round))
        }
        Text(score?.toString() ?: "–", color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EventRow(title: String, detail: String, value: String, unit: String, icon: String, tint: Color, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.panel)
            .then(if (selected) Modifier.border(2.dp, tint, RoundedCornerShape(14.dp)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            SvgIcon(icon, tint, 16.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (detail.isNotEmpty()) Text(detail, color = Palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(value, color = if (selected) tint else Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (unit.isNotEmpty()) Text(" $unit", color = Palette.muted, fontSize = 12.sp)
    }
}

/** Speed over the drive; drag or tap to move the cursor, which also moves the dot on the track. */
@Composable
private fun SpeedGraph(s: List<TripSample>, cursor: TripSample?, modifier: Modifier, onCursor: (Long) -> Unit) {
    val c = Palette.colors
    val traffic = TripSetup.trafficKmh
    val pts = remember(s) { thin(s, 600) }
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SPEED", color = Palette.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(10.dp))
            cursor?.let {
                Text(
                    "${clock(it.timeMillis)} · ${(it.speedKmh ?: 0.0).roundToInt()} km/h", color = Palette.bg, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Palette.text).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text("— $traffic km/h, traffic", color = Palette.warn, fontSize = 11.sp)
        }
        if (pts.size < 2) return@Column
        val t0 = pts.first().timeMillis
        val t1 = pts.last().timeMillis.coerceAtLeast(t0 + 1)
        fun timeAt(x: Float, width: Float) = t0 + ((x / width).coerceIn(0f, 1f) * (t1 - t0)).toLong()
        Canvas(
            Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp)
                .pointerInput(t0, t1) { detectTapGestures { o -> onCursor(timeAt(o.x, size.width.toFloat())) } }
                .pointerInput(t0, t1) { detectDragGestures { ch, _ -> onCursor(timeAt(ch.position.x, size.width.toFloat())) } },
        ) {
            val top = (pts.maxOf { it.speedKmh ?: 0.0 }).coerceAtLeast(40.0)
            fun x(t: Long) = ((t - t0).toFloat() / (t1 - t0)) * size.width
            fun y(v: Double) = size.height - (v / top).toFloat() * size.height
            val area = Path().apply {
                moveTo(0f, size.height)
                pts.forEach { lineTo(x(it.timeMillis), y(it.speedKmh ?: 0.0)) }
                lineTo(size.width, size.height); close()
            }
            drawPath(area, c.muted.copy(alpha = 0.35f))
            val ty = y(traffic.toDouble())
            drawLine(c.warn, Offset(0f, ty), Offset(size.width, ty), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
            cursor?.let { cur ->
                val cx = x(cur.timeMillis)
                drawLine(c.text, Offset(cx, 0f), Offset(cx, size.height), 2.dp.toPx())
                drawCircle(c.accent, 5.dp.toPx(), Offset(cx, y(cur.speedKmh ?: 0.0)))
            }
        }
        Row {
            Text(clock(t0), color = Palette.muted, fontSize = 11.sp)
            Text("Drag along the graph to check any moment", color = Palette.muted, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(clock(t1), color = Palette.muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun MenuItem(label: String, enabled: Boolean, color: Color = Palette.text, onClick: () -> Unit) = Text(
    label, color = if (enabled) color else Palette.muted, fontSize = 15.sp,
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).padding(12.dp),
)
