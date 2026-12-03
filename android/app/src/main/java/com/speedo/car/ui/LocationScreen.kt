package com.speedo.car.ui

import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.StrokeCap
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.GlanceState
import com.speedo.car.Prefs
import com.speedo.car.nav.NavPhase
import com.speedo.car.nav.NavState
import com.speedo.car.trips.Trips
import com.speedo.core.Instructions
import com.speedo.core.ManeuverKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Choices for the Location screen, set from Settings → Location; kept every drive. */
object LocationSetup {
    val scenes = listOf("Terrain", "Map", "Plain")
    val compassModes = listOf("Degrees", "Letters", "Off")

    var scene by mutableStateOf("Terrain")
    var compass by mutableStateOf("Degrees")
    var showCoords by mutableStateOf(true)
    var climbPct by mutableStateOf(3)
    var savePin by mutableStateOf(true)
    var doubleTapTurn by mutableStateOf(true)

    fun load(c: Context) {
        scene = Prefs.str(c, "loc_scene", "Terrain").takeIf { it in scenes } ?: "Terrain"
        compass = Prefs.str(c, "loc_compass", "Degrees").takeIf { it in compassModes } ?: "Degrees"
        showCoords = Prefs.bool(c, "loc_coords", true)
        climbPct = Prefs.int(c, "loc_climb", 3)
        savePin = Prefs.bool(c, "loc_save", true)
        doubleTapTurn = Prefs.bool(c, "loc_double_tap", true)
    }

    fun save(c: Context) {
        Prefs.setStr(c, "loc_scene", scene)
        Prefs.setStr(c, "loc_compass", compass)
        Prefs.setBool(c, "loc_coords", showCoords)
        Prefs.setInt(c, "loc_climb", climbPct)
        Prefs.setBool(c, "loc_save", savePin)
        Prefs.setBool(c, "loc_double_tap", doubleTapTurn)
    }

    fun reset() {
        scene = "Terrain"; compass = "Degrees"; showCoords = true; climbPct = 3; savePin = true; doubleTapTurn = true
    }
}

/**
 * Location: where you are, how high, which way. Left: the next turn (or the trip), speed against
 * the limit, music. Right: a compass strip over a terrain scene drawn from this drive's climb.
 */
@Composable
fun LocationScreen(state: GlanceState) {
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.width(340.dp).fillMaxHeight().padding(start = 4.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LocationHeader(state)
            val nav = state.nav
            if (nav != null) NavStrip(nav, Modifier.fillMaxWidth()) else TripStrip(state, Modifier.fillMaxWidth())
            SpeedCard(state, Modifier.fillMaxWidth().weight(1f))
            Ribbon(state.nowPlaying, state.link)
        }
        ScenePanel(state, Modifier.weight(1f).fillMaxHeight().padding(8.dp))
    }
}

@Composable
private fun LocationHeader(state: GlanceState) {
    val now = rememberNow(10_000)
    Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(Units.clock(now), color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(10.dp))
        Text("Location", color = Palette.muted, fontSize = 15.sp, modifier = Modifier.weight(1f))
        val acc = state.gps?.accuracy
        StatusDot(if (acc == null) Palette.bad else if (acc <= 15) Palette.good else Palette.warn, 8.dp)
        Spacer(Modifier.width(6.dp))
        Text(acc?.let { "GPS ±${it.roundToInt()} m" } ?: "No GPS", color = Palette.muted, fontSize = 13.sp)
    }
}

/** The next turn in one strip, with arrival and how much of the route is done. */
@Composable
private fun NavStrip(nav: NavState, modifier: Modifier) {
    val route = nav.route
    val p = nav.progress
    val step = if (route != null && p != null) route.steps.getOrNull(p.nextStep) else route?.steps?.getOrNull(1)
    val remainingM = p?.remainingM ?: route?.distanceM
    val remainingS = p?.remainingS ?: route?.durationS
    val arrival = nav.arrivalAtMillis ?: remainingS?.let { System.currentTimeMillis() + (it * 1000).toLong() }
    val done = if (route != null && remainingM != null && route.distanceM > 0) (1 - remainingM / route.distanceM).toFloat().coerceIn(0f, 1f) else 0f
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Palette.panel)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (LocationSetup.doubleTapTurn) { Ui.fullMap = true; Ui.screen = Screen.HOME }
                })
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val guiding = step != null && (nav.phase == NavPhase.GUIDING || nav.phase == NavPhase.ARRIVED || nav.phase == NavPhase.REROUTING)
            if (guiding) {
                ManeuverArrow(if (nav.phase == NavPhase.ARRIVED) ManeuverKind.ARRIVE else step!!.kind, Palette.accent, 44.dp)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (!guiding) nav.destination.label() else if (nav.phase == NavPhase.ARRIVED) "Arrived" else Instructions.shortDistance(p?.distanceToNextM ?: step!!.distanceM),
                    color = Palette.text, fontSize = if (guiding) 30.sp else 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (!guiding) nav.message ?: "Finding a route…" else if (nav.phase == NavPhase.REROUTING) "Rerouting…" else step!!.instruction,
                    color = Palette.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(arrival?.let { Units.clock(it) } ?: "–", color = Palette.good, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(remainingM?.let { Instructions.shortDistance(it) } ?: "", color = Palette.muted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Palette.panel2)) {
            Box(Modifier.fillMaxWidth(done).fillMaxHeight().background(Palette.accent))
        }
    }
}

/** When not navigating: this drive so far and the road you're on. */
@Composable
private fun TripStrip(state: GlanceState, modifier: Modifier) {
    val t = state.vehicle.trip
    Row(
        modifier.height(64.dp).clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(state.roadName ?: "This drive", color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${"%.1f".format(Locale.US, t.distanceKm)} km · ${(t.movingSeconds / 60).roundToInt()} min moving", color = Palette.muted, fontSize = 13.sp)
        }
        Text(
            "Where to?", color = Palette.onAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(Palette.accent).clickable { Ui.screen = Screen.HOME; Ui.openSearch() }.padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

/** Big speed beside the limit sign, with a bar showing how close to the limit you are. */
@Composable
private fun SpeedCard(state: GlanceState, modifier: Modifier) {
    val v = state.vehicle
    val speed = v.speedKmh
    val limit = state.speedLimitKmh
    val over = if (speed != null && limit != null) speed - limit else null
    val alert = AlertSetup.over(speed, limit)
    val color = when {
        alert == null -> Palette.text
        alert > 10 -> Palette.bad
        else -> Palette.warn
    }
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Units.speed(speed), color = color, fontSize = 64.sp, fontWeight = FontWeight.Bold, lineHeight = 64.sp)
            Text(" " + Units.speedUnit, color = Palette.muted, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(top = 18.dp))
            limit?.let { LimitSign(Units.limit(it), 62.dp) }
        }
        Spacer(Modifier.height(8.dp))
        val top = maxOf((limit ?: 60) * 1.3, (speed ?: 0.0) + 5)
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val h = 6.dp.toPx()
            val y = (size.height - h) / 2
            drawRoundRect(Palette.colors.panel2, Offset(0f, y), androidx.compose.ui.geometry.Size(size.width, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
            val sx = ((speed ?: 0.0) / top).toFloat().coerceIn(0f, 1f) * size.width
            drawRoundRect(if (color == Palette.colors.text) Palette.colors.accent else color, Offset(0f, y), androidx.compose.ui.geometry.Size(sx, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
            limit?.let {
                val lx = (it / top).toFloat() * size.width
                drawRect(Palette.colors.text, Offset(lx - 1.5.dp.toPx(), 0f), androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row {
            Text(
                when {
                    over == null -> if (state.roadName != null) "No limit in map data" else "Limit unknown here"
                    over > 0.5 -> "${over.roundToInt()} over the limit"
                    else -> "${(-over).roundToInt()} below the limit"
                },
                color = if (alert != null) color else Palette.muted, fontSize = 13.sp, modifier = Modifier.weight(1f),
            )
            val t = v.trip
            Text(
                "Top ${t.maxSpeedKmh.roundToInt()} · Avg ${if (t.movingSeconds > 30) t.averageKmh.roundToInt().toString() else "–"}",
                color = Palette.muted, fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun ScenePanel(state: GlanceState, modifier: Modifier) {
    val v = state.vehicle
    val night = Palette.colors.dark
    val elevation by Trips.elevation.collectAsState()
    val peaks by Trips.peaks.collectAsState()
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) { if (toast != null) { kotlinx.coroutines.delay(2500); toast = null } }
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Palette.panel)) {
        if (LocationSetup.compass != "Off") CompassStrip(v.headingDeg, LocationSetup.compass == "Letters", Modifier.fillMaxWidth().height(44.dp))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (LocationSetup.scene) {
                "Map" -> {
                    val map = rememberMapHolder()
                    MapPanel(map, state.destination, Modifier.fillMaxSize(), route = state.nav?.route?.geometry, guiding = state.nav != null, night = state.night)
                }
                "Terrain" -> Terrain(elevation, night, Modifier.fillMaxSize(), v.gradePct)
                else -> Unit
            }
            val sceneText = if (LocationSetup.scene == "Map") Palette.text else if (night) Color.White else Color(0xFF0E1113)
            Column(
                Modifier.align(Alignment.TopStart).padding(16.dp)
                    .then(if (LocationSetup.scene == "Map") Modifier.clip(RoundedCornerShape(14.dp)).background(Palette.panel.copy(alpha = 0.85f)).padding(10.dp) else Modifier),
            ) {
                Text("Altitude", color = sceneText.copy(alpha = 0.75f), fontSize = 13.sp)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(Units.altitude(v.altitudeM), color = sceneText, fontSize = 52.sp, fontWeight = FontWeight.Bold, lineHeight = 52.sp)
                    Text(" " + Units.altitudeUnit, color = sceneText.copy(alpha = 0.75f), fontSize = 18.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
                val g = v.gradePct
                if (g != null && abs(g) >= LocationSetup.climbPct) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${if (g > 0) "+" else "−"}${abs(g).roundToInt()}% ${if (g > 0) "climbing" else "descending"}",
                        color = sceneText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(sceneText.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val chipBg = if (night) Color(0xCC0F1418) else Color(0xE6FFFFFF)
                val chipLine = if (night) Color(0x33FFFFFF) else Color(0x220E1113)
                val gps = state.gps
                if (LocationSetup.showCoords && gps != null) {
                    SceneChip(chipBg, chipLine, String.format(Locale.US, "%.4f° %s, %.4f° %s", abs(gps.lat), if (gps.lat >= 0) "N" else "S", abs(gps.lon), if (gps.lon >= 0) "E" else "W"))
                }
                val lo = peaks.altMin
                val hi = peaks.altMax
                if (lo != null && hi != null) SceneChip(chipBg, chipLine, "Trip ${lo.roundToInt()} – ${hi.roundToInt()} m")
                Spacer(Modifier.weight(1f))
                if (LocationSetup.savePin) {
                    Row(
                        Modifier.height(40.dp).clip(RoundedCornerShape(12.dp)).background(chipBg).border(1.dp, chipLine, RoundedCornerShape(12.dp))
                            .clickable { toast = Controls.saveHere()?.let { "Saved: ${it.label()}" } ?: "No GPS fix yet" }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SvgIcon(Icon.PIN_PLUS, Palette.text, 18.dp)
                        Text("Save this spot", color = Palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            toast?.let {
                Text(
                    it, color = Palette.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.TopEnd).padding(14.dp).clip(RoundedCornerShape(16.dp)).background(Palette.panel).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SceneChip(bg: Color, line: Color, text: String) = Text(
    text, color = Palette.text, fontSize = 13.sp, maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(bg).border(1.dp, line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
)

/** A strip of compass ticks that slides with the heading; the heading sits in the middle. */
@Composable
private fun CompassStrip(heading: Double?, letters: Boolean, modifier: Modifier) {
    val names = mapOf(0 to "N", 45 to "NE", 90 to "E", 135 to "SE", 180 to "S", 225 to "SW", 270 to "W", 315 to "NW")
    BoxWithConstraints(modifier.clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(Palette.panel)) {
        val h = heading ?: 0.0
        val span = 150.0 // degrees shown across the strip
        val pxPerDeg = maxWidth.value / span
        val start = ((h - span / 2) / 15).toInt() * 15 - 15
        var d = start
        while (d <= h + span / 2 + 15) {
            val norm = ((d % 360) + 360) % 360
            val x = ((d - h) * pxPerDeg + maxWidth.value / 2).toFloat()
            val label = names[norm] ?: if (!letters && norm % 30 == 0) norm.toString() else "·"
            if (abs(d - h) > 18) {
                Text(
                    label, color = if (names.containsKey(norm)) Palette.text else Palette.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.CenterStart).offset(x = (x - 10).dp).width(20.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1,
                )
            }
            d += 15
        }
        Text(
            heading?.let { "${HomeSetupCompass(it)} ${it.roundToInt()}°" } ?: "Heading –",
            color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.Center).background(Palette.panel).padding(horizontal = 8.dp),
        )
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(Palette.line))
    }
}

private fun HomeSetupCompass(deg: Double) = Tile.compass(deg)

/**
 * Sky, far ridges and, in front, the real climb of this drive (the last few km of altitude), with
 * the car as a dot at its end. Night gets a moon and stars, day a sun.
 */
@Composable
private fun Terrain(profile: List<Pair<Double, Double>>, night: Boolean, modifier: Modifier, gradePct: Double? = null) {
    // Each new 50 m point slides the hill left smoothly, so the climb you've driven scrolls past.
    val slide = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(profile.size) {
        slide.snapTo(1f)
        slide.animateTo(0f, androidx.compose.animation.core.tween(1_200, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
    }
    val tilt by androidx.compose.animation.core.animateFloatAsState(
        ((gradePct ?: 0.0) * 1.6).coerceIn(-25.0, 25.0).toFloat(), androidx.compose.animation.core.tween(800), label = "grade",
    )
    Canvas(modifier) {
        val w = size.width
        val hgt = size.height
        val sky = if (night) listOf(Color(0xFF151C24), Color(0xFF243040)) else listOf(Color(0xFFBFDDF5), Color(0xFFEAF4FB))
        drawRect(Brush.verticalGradient(sky))
        if (night) {
            val stars = listOf(0.42f to 0.12f, 0.6f to 0.3f, 0.78f to 0.1f, 0.93f to 0.42f, 0.25f to 0.36f, 0.68f to 0.06f, 0.52f to 0.2f)
            stars.forEach { (x, y) -> drawCircle(Color.White.copy(alpha = 0.8f), 1.6.dp.toPx(), Offset(w * x, hgt * y)) }
            val c = Offset(w * 0.84f, hgt * 0.2f)
            val r = hgt * 0.1f
            drawCircle(Color(0xFFE9EEF2), r, c)
            drawCircle(sky[0], r * 0.85f, Offset(c.x + r * 0.45f, c.y - r * 0.25f))
        } else {
            val c = Offset(w * 0.84f, hgt * 0.2f)
            drawCircle(Color(0xFFFFD36A).copy(alpha = 0.35f), hgt * 0.15f, c)
            drawCircle(Color(0xFFFFC23D), hgt * 0.09f, c)
        }
        fun ridge(points: List<Pair<Float, Float>>, color: Color) {
            val p = Path()
            p.moveTo(0f, hgt)
            points.forEach { (x, y) -> p.lineTo(w * x, hgt * y) }
            p.lineTo(w, hgt)
            p.close()
            drawPath(p, color)
        }
        ridge(
            listOf(0f to 0.62f, 0.12f to 0.48f, 0.24f to 0.56f, 0.38f to 0.38f, 0.52f to 0.52f, 0.66f to 0.36f, 0.8f to 0.5f, 0.92f to 0.42f, 1f to 0.5f),
            if (night) Color(0xFF2B3644) else Color(0xFFA9C3D6),
        )
        ridge(
            listOf(0f to 0.72f, 0.18f to 0.6f, 0.34f to 0.68f, 0.5f to 0.58f, 0.7f to 0.66f, 0.86f to 0.56f, 1f to 0.64f),
            if (night) Color(0xFF344252) else Color(0xFF8FB09A),
        )
        // Front hill: the drive's own altitude (last ~3 km), newest at 78% across, then the road ahead at the current grade.
        val front = if (night) Color(0xFF3F4F60) else Color(0xFF6E9A72)
        val trail = if (night) Color(0xFF8FB8FF) else Color(0xFF2E5FA8)
        val pts = profile.takeLast(60)
        val carX = w * 0.78f
        val p = Path()
        val road = Path()
        val car: Offset
        if (pts.size >= 2) {
            val lo = pts.minOf { it.second }
            val hi = pts.maxOf { it.second }.let { if (it - lo < 8) lo + 8 else it }
            fun y(alt: Double) = (hgt * 0.9f - ((alt - lo) / (hi - lo)).toFloat() * hgt * 0.38f)
            val step = carX / (pts.size - 1)
            val shift = slide.value * step
            fun x(i: Int) = step * i + shift
            p.moveTo(0f, hgt)
            p.lineTo(0f, y(pts.first().second))
            pts.forEachIndexed { i, (_, alt) -> p.lineTo(x(i), y(alt)); if (i == 0) road.moveTo(x(i), y(alt)) else road.lineTo(x(i), y(alt)) }
            val last = y(pts.last().second)
            val ahead = (w - carX) * kotlin.math.tan(Math.toRadians(tilt.toDouble())).toFloat()
            p.lineTo(w, last - ahead)
            p.lineTo(w, hgt)
            p.close()
            car = Offset(carX, last)
        } else {
            p.moveTo(0f, hgt)
            p.lineTo(0f, hgt * 0.84f)
            p.cubicTo(w * 0.3f, hgt * 0.78f, w * 0.6f, hgt * 0.8f, w, hgt * 0.74f)
            p.lineTo(w, hgt)
            p.close()
            car = Offset(carX, hgt * 0.775f)
        }
        drawPath(p, front)
        // The road already driven, drawn as a line that grows with the drive.
        drawPath(road, trail, style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        // The car, tilted to the current grade.
        rotate(-tilt, car) {
            drawRoundRect(if (night) Color.White else Color(0xFF0E1113), Offset(car.x - 14.dp.toPx(), car.y - 11.dp.toPx()), androidx.compose.ui.geometry.Size(28.dp.toPx(), 9.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
            drawCircle(if (night) Color.White else Color(0xFF0E1113), 3.5.dp.toPx(), Offset(car.x - 8.dp.toPx(), car.y - 2.dp.toPx()))
            drawCircle(if (night) Color.White else Color(0xFF0E1113), 3.5.dp.toPx(), Offset(car.x + 8.dp.toPx(), car.y - 2.dp.toPx()))
        }
    }
}
