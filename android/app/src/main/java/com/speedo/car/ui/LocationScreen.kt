package com.speedo.car.ui

import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.StrokeCap
import android.content.Context
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.widthIn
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


/** Choices for the Location screen, set from Settings and the scene switch; kept every drive. */
object LocationSetup {
    val scenes = listOf("Terrain", "Map", "Plain")
    val compassModes = listOf("Degrees", "Letters", "Off")

    var scene by mutableStateOf("Terrain")
    var compass by mutableStateOf("Degrees")
    var climbPct by mutableStateOf(3)
    var savePin by mutableStateOf(true)
    var doubleTapTurn by mutableStateOf(true)

    fun load(c: Context) {
        scene = Prefs.str(c, "loc_scene", "Terrain").takeIf { it in scenes } ?: "Terrain"
        compass = Prefs.str(c, "loc_compass", "Degrees").takeIf { it in compassModes } ?: "Degrees"
        climbPct = Prefs.int(c, "loc_climb", 3)
        savePin = Prefs.bool(c, "loc_save", true)
        doubleTapTurn = Prefs.bool(c, "loc_double_tap", true)
    }

    fun save(c: Context) {
        Prefs.setStr(c, "loc_scene", scene)
        Prefs.setStr(c, "loc_compass", compass)
        Prefs.setInt(c, "loc_climb", climbPct)
        Prefs.setBool(c, "loc_save", savePin)
        Prefs.setBool(c, "loc_double_tap", doubleTapTurn)
    }

    fun reset() {
        scene = "Terrain"; compass = "Degrees"; climbPct = 3; savePin = true; doubleTapTurn = true
    }
}


/**
 * Location: the scene fills the screen. Speed and limit top left; altitude and the weather
 * stacked top right; music as a see-through block bottom left; the scene switch bottom right.
 * While navigating, the next turn sits in the centre like a head-up display, and a glimpse of the
 * roads around the turn fades in when it is 50 m away.
 */
@Composable
fun LocationScreen(state: GlanceState) {
    val v = state.vehicle
    val elevation by Trips.elevation.collectAsState()
    val weather by com.speedo.car.weather.Outdoors.weather.collectAsState()
    val ahead by com.speedo.car.weather.Outdoors.ahead.collectAsState()
    val aheadShift = ahead?.let { a -> (state.nav?.progress?.alongM ?: a.fromAlongM) - a.fromAlongM } ?: 0.0
    val themeDark = Palette.colors.dark
    val w = weather
    val now = System.currentTimeMillis()
    val skyDark = if (LocationSetup.scene == "Map") themeDark
        else if (w?.sunrise != null && w.sunset != null) now !in w.sunrise..w.sunset else themeDark
    val ink = if (LocationSetup.scene == "Map") Palette.text else if (skyDark) Color.White else Color(0xFF0E1113)
    val glass = if (skyDark) Color(0x8C111416) else Color(0xB8FFFFFF)
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) { if (toast != null) { kotlinx.coroutines.delay(2500); toast = null } }

    Box(Modifier.fillMaxSize().background(if (skyDark) Color(0xFF0B1118) else Color(0xFFBFE0F5))) {
        when (LocationSetup.scene) {
            "Map" -> {
                val map = rememberMapHolder()
                MapPanel(map, state.destination, Modifier.fillMaxSize(), route = state.nav?.route?.geometry, guiding = state.nav != null, night = state.night)
            }
            "Plain" -> Landscape(emptyList(), w, null, 0.0, skyDark, null, Modifier.fillMaxSize(), road = false)
            else -> Landscape(elevation, w, ahead, aheadShift, skyDark, v.gradePct, Modifier.fillMaxSize())
        }

        // Top left: speed against the limit, and the heading.
        SpeedBlock(state, glass, ink, Modifier.align(Alignment.TopStart).padding(start = 36.dp, top = 12.dp))

        // Top right: altitude, then the weather, staggered as short lines.
        AltitudeWeather(state, elevation, w, ink, Modifier.align(Alignment.TopEnd).padding(end = 18.dp, top = 12.dp))

        // Centre: the next turn, head-up style.
        state.nav?.let { HudTurn(it, state, skyDark, Modifier.align(Alignment.Center)) }

        // Bottom left: music as a see-through block.
        MusicBlock(state.nowPlaying, state.link, Modifier.align(Alignment.BottomStart).padding(start = 36.dp, bottom = 12.dp).width(240.dp), glass = glass, ink = ink)

        // Bottom centre: arrival while navigating, else this trip's climb; then the next climb ahead.
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val climb = ahead?.climb?.takeIf { it.startM + it.lengthM > aheadShift && it.startM - aheadShift < 3_000 }
            if (climb != null && LocationSetup.scene == "Terrain") {
                val inM = (climb.startM - aheadShift).coerceAtLeast(0.0)
                GlassChip(
                    (if (inM < 50) "Climbing now: " else "Climb in ${Units.distance(inM / 1000)} ${Units.distanceUnit}: ") +
                        "+${climb.gainM.roundToInt()} m, up to ${climb.maxGradePct.roundToInt()}%",
                    glass, if (skyDark) Color(0xFFF5B400) else Color(0xFF7A5300),
                )
            }
            val nav = state.nav
            val a = ahead
            if (nav != null) {
                val p = nav.progress
                val arrival = nav.arrivalAtMillis ?: p?.remainingS?.let { now + (it * 1000).toLong() }
                GlassChip(
                    listOfNotNull(
                        arrival?.let { Units.clock(it) },
                        p?.remainingS?.let { "${(it / 60).roundToInt()} min" },
                        p?.remainingM?.let { Instructions.shortDistance(it) },
                        a?.let { "↑ ${it.upToEndM.roundToInt()} m ↓ ${it.downToEndM.roundToInt()} m" },
                    ).joinToString(" · "),
                    glass, ink,
                )
            } else if (elevation.size > 2 && LocationSetup.scene != "Plain") {
                val (up, down) = remember(elevation.size) { com.speedo.core.TerrainMath.climbDescent(elevation.map { it.second }, 2.0) }
                GlassChip("This trip ↑ ${up.roundToInt()} m · ↓ ${down.roundToInt()} m", glass, ink)
            }
        }

        // Bottom right: switch the scene; save this spot.
        Row(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (com.speedo.car.ai.AiSetup.enabled) {
                Box(
                    Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(glass).clickable { com.speedo.car.ai.Assistant.toggle() },
                    contentAlignment = Alignment.Center,
                ) { SvgIcon(Icon.MIC, ink, 22.dp) }
            }
            if (LocationSetup.savePin) {
                Box(
                    Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(glass)
                        .clickable { toast = Controls.saveHere()?.let { "Saved: ${it.label()}" } ?: "No GPS fix yet" },
                    contentAlignment = Alignment.Center,
                ) { SvgIcon(Icon.PIN_PLUS, ink, 22.dp) }
            }
            val c = androidx.compose.ui.platform.LocalContext.current
            Row(Modifier.clip(RoundedCornerShape(16.dp)).background(glass).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                LocationSetup.scenes.forEach { s ->
                    val on = s == LocationSetup.scene
                    Text(
                        if (s == "Plain") "Sky" else s, color = if (on) (if (skyDark || LocationSetup.scene == "Map" && themeDark) Color(0xFF0E1113) else Color.White) else ink,
                        fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.height(44.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (on) (if (skyDark || LocationSetup.scene == "Map" && themeDark) Color(0xFFF2F4F5) else Color(0xFF0E1113)) else Color.Transparent)
                            .clickable { LocationSetup.scene = s; LocationSetup.save(c) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                    )
                }
            }
        }
        toast?.let {
            Text(
                it, color = Palette.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 76.dp).clip(RoundedCornerShape(16.dp)).background(Palette.panel).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun GlassChip(text: String, glass: Color, ink: Color) = Text(
    text, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
    modifier = Modifier.widthIn(max = 380.dp).clip(RoundedCornerShape(12.dp)).background(glass).padding(horizontal = 12.dp, vertical = 8.dp),
)

/** Speed beside the limit sign, coloured when over; the heading underneath. */
@Composable
private fun SpeedBlock(state: GlanceState, glass: Color, ink: Color, modifier: Modifier) {
    val v = state.vehicle
    val speed = v.speedKmh
    val limit = state.speedLimitKmh
    val alert = AlertSetup.over(speed, limit)
    val color = when { alert == null -> ink; alert > 10 -> Palette.bad; else -> Palette.warn }
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(glass).padding(start = 18.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(Units.speed(speed), color = color, fontSize = 64.sp, fontWeight = FontWeight.Bold, lineHeight = 62.sp)
                Text(Units.speedUnit, color = ink.copy(alpha = 0.75f), fontSize = 14.sp)
            }
            limit?.let { Spacer(Modifier.width(14.dp)); LimitSign(Units.limit(it), 60.dp) }
        }
        if (LocationSetup.compass != "Off") v.headingDeg?.let { h ->
            Text(
                if (LocationSetup.compass == "Letters") Tile.compass(h) else "${Tile.compass(h)} ${h.roundToInt()}°",
                color = ink.copy(alpha = 0.85f), fontSize = 15.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** Altitude, gain since setting off and grade; then temperature and the weather in short lines. */
@Composable
private fun AltitudeWeather(state: GlanceState, elevation: List<Pair<Double, Double>>, w: com.speedo.car.weather.Weather?, ink: Color, modifier: Modifier) {
    val v = state.vehicle
    val soft = ink.copy(alpha = 0.8f)
    val shadow = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(if (ink == Color.White) Color(0x99000000) else Color(0x66FFFFFF), Offset(0f, 1f), 6f))
    Column(modifier, horizontalAlignment = Alignment.End) {
        Text("Altitude", color = soft, fontSize = 13.sp, style = shadow)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(Units.altitude(v.altitudeM), color = ink, fontSize = 46.sp, fontWeight = FontWeight.Bold, lineHeight = 46.sp, style = shadow)
            Text(" " + Units.altitudeUnit, color = soft, fontSize = 17.sp, modifier = Modifier.padding(bottom = 5.dp), style = shadow)
        }
        val start = elevation.firstOrNull()?.second
        val alt = v.altitudeM
        if (start != null && alt != null && elevation.size > 2) {
            val d = (alt - start).roundToInt()
            Text("${if (d >= 0) "+" else "−"}${abs(d)} m since you set off", color = soft, fontSize = 14.sp, style = shadow)
        }
        val g = v.gradePct
        if (g != null && abs(g) >= LocationSetup.climbPct) {
            Spacer(Modifier.height(4.dp))
            Text(
                "${if (g > 0) "+" else "−"}${abs(g).roundToInt()}% ${if (g > 0) "climbing" else "descending"}",
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(gradeColor(g, false)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        if (w != null) {
            Spacer(Modifier.height(10.dp))
            Text("${Units.temp(w.tempC)}°", color = ink, fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp, style = shadow)
            Text(w.sky.label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, style = shadow)
            w.alert?.let {
                Text(it, color = Color(0xFF1F1600), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFF5B400)).padding(horizontal = 8.dp, vertical = 3.dp))
            }
            listOfNotNull(
                listOfNotNull(w.feelsC?.let { "Feels ${Units.temp(it)}°" }, w.rainChancePct?.takeIf { w.alert == null }?.let { "Rain $it%" }).joinToString(" · ").ifBlank { null },
                listOfNotNull(w.windKmh?.let { "Wind ${it.roundToInt()}" }, w.aqi?.let { "Air $it ${w.airWord?.lowercase() ?: ""}".trim() }).joinToString(" · ").ifBlank { null },
                listOfNotNull(w.sunrise?.let { "Sunrise" to it }, w.sunset?.let { "Sunset" to it }).filter { it.second > System.currentTimeMillis() }
                    .minByOrNull { it.second }?.let { "${it.first} ${Units.clock(it.second)}" },
            ).forEach { Text(it, color = soft, fontSize = 14.sp, style = shadow) }
        }
    }
}

/** Where the map glimpse appears: this close to the turn. */
private const val HUD_MAP_M = 50.0

/**
 * The next turn in the middle of the scene, translucent like a car's head-up display. From
 * [HUD_MAP_M] before the turn until it is done, the roads around the turn fade in behind it.
 */
@Composable
private fun HudTurn(nav: NavState, state: GlanceState, dark: Boolean, modifier: Modifier) {
    val route = nav.route ?: return
    val p = nav.progress ?: return
    val step = route.steps.getOrNull(p.nextStep) ?: return
    if (nav.phase != NavPhase.GUIDING && nav.phase != NavPhase.ARRIVED && nav.phase != NavPhase.REROUTING) return
    val dist = p.distanceToNextM
    val near = dist <= HUD_MAP_M
    val glimpse by androidx.compose.animation.core.animateFloatAsState(if (near) 1f else 0f, androidx.compose.animation.core.tween(500), label = "glimpse")
    val bg = if (dark) Color(0x6B0C121A) else Color(0x80FFFFFF)
    val ink = if (dark) Color.White else Color(0xFF0E1113)
    Box(
        modifier.size(width = 380.dp, height = if (glimpse > 0f) 230.dp else 120.dp)
            .clip(RoundedCornerShape(28.dp)).background(bg)
            .border(1.dp, if (dark) Color(0x29FFFFFF) else Color(0x220E1113), RoundedCornerShape(28.dp)),
    ) {
        if (glimpse > 0f) {
            val ways = com.speedo.car.roads.RoadWatcher.nearbyWays
            val here = state.gps?.let { com.speedo.core.LatLon(it.lat, it.lon) }
            val accent = Palette.accent
            Canvas(Modifier.fillMaxSize().alpha(0.75f * glimpse)) {
                val center = step.location
                val heading = p.routeBearing ?: 0.0
                val mPerPx = 220.0 / size.width // about 220 m across
                val cosLat = kotlin.math.cos(Math.toRadians(center.lat))
                val rot = Math.toRadians(-heading)
                fun pt(ll: com.speedo.core.LatLon): Offset {
                    val dx = (ll.lon - center.lon) * 111_320.0 * cosLat
                    val dy = (ll.lat - center.lat) * 110_540.0
                    val rx = dx * kotlin.math.cos(rot) - dy * kotlin.math.sin(rot)
                    val ry = dx * kotlin.math.sin(rot) + dy * kotlin.math.cos(rot)
                    return Offset((size.width / 2 + rx / mPerPx).toFloat(), (size.height * 0.45f - ry / mPerPx).toFloat())
                }
                val road = if (dark) Color(0xFF8FA3B8) else Color(0xFF5A646B)
                ways.forEach { way ->
                    if (way.points.size < 2) return@forEach
                    val wide = way.highway in setOf("primary", "secondary", "trunk", "motorway", "tertiary")
                    val path = Path()
                    way.points.forEachIndexed { i, ll -> val o = pt(ll); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                    drawPath(path, road.copy(alpha = 0.7f), style = Stroke(if (wide) 12.dp.toPx() else 6.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                }
                val g = route.geometry
                val along = com.speedo.core.TerrainMath.sampleAlong(g, (p.alongM - 150).coerceAtLeast(0.0), 15.0, 30)
                if (along.size >= 2) {
                    val path = Path()
                    along.forEachIndexed { i, ll -> val o = pt(ll); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                    drawPath(path, accent, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                }
                (p.snapped ?: here)?.let { car ->
                    val o = pt(car)
                    val s = 9.dp.toPx()
                    val arrow = Path().apply { moveTo(o.x, o.y - s * 1.3f); lineTo(o.x + s, o.y + s); lineTo(o.x, o.y + s * 0.5f); lineTo(o.x - s, o.y + s); close() }
                    drawPath(arrow, Color.White)
                }
            }
        }
        Row(Modifier.align(Alignment.TopStart).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ManeuverArrow(if (nav.phase == NavPhase.ARRIVED) ManeuverKind.ARRIVE else step.kind, ink, 60.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                val textShadow = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(if (dark) Color(0x99000000) else Color(0x99FFFFFF), Offset(0f, 1f), 8f))
                Text(if (nav.phase == NavPhase.ARRIVED) "Arrived" else Instructions.shortDistance(dist), color = ink, fontSize = 44.sp, fontWeight = FontWeight.Bold, lineHeight = 44.sp, style = textShadow)
                Text(if (nav.phase == NavPhase.REROUTING) "Rerouting…" else step.instruction, color = ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, style = textShadow)
            }
        }
    }
}
