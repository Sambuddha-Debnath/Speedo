package com.speedo.car.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.weather.AheadProfile
import com.speedo.car.weather.Weather
import com.speedo.core.AirQuality
import com.speedo.core.Sky
import com.speedo.core.TerrainMath
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** Colours for flat / 3–6 % / steeper road, readable on both the day and night sky. */
fun gradeColor(pct: Double, night: Boolean): Color = when (TerrainMath.band(pct)) {
    TerrainMath.Band.FLAT -> if (night) Color(0xFF3DDC84) else Color(0xFF1B873F)
    TerrainMath.Band.MODERATE -> if (night) Color(0xFFF5B400) else Color(0xFFE0A000)
    TerrainMath.Band.STEEP -> if (night) Color(0xFFFF6B5E) else Color(0xFFD93025)
}

private fun compass8(deg: Double) = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((deg + 22.5) % 360) / 45).toInt().coerceIn(0, 7)]

/**
 * One glanceable weather line: big temperature, condition, then what fits (rain, wind, air,
 * sunset). One alert at most, as Google's car weather guidance asks.
 */
@Composable
fun WeatherStrip(w: Weather, night: Boolean, modifier: Modifier) {
    val bg = if (night) Color(0xC7111416) else Color(0xE0FFFFFF)
    val line = if (night) Color(0x332A3237) else Color(0x1A0E1113)
    val fg = if (night) Color(0xFFC9D0D4) else Color(0xFF3D464C)
    val strong = if (night) Color(0xFFF2F4F5) else Color(0xFF0E1113)
    BoxWithConstraints(modifier.height(46.dp).clip(RoundedCornerShape(16.dp)).background(bg).border(1.dp, line, RoundedCornerShape(16.dp))) {
        val room = maxWidth.value
        Row(Modifier.align(Alignment.CenterStart).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkyIcon(w.sky, isDay(w), Modifier.size(24.dp))
                Spacer(Modifier.width(6.dp))
                Text("${Units.temp(w.tempC)}°", color = strong, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            val alert = w.alert
            if (alert != null) {
                Text(alert, color = Color(0xFF1F1600), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFFF5B400)).padding(horizontal = 8.dp, vertical = 4.dp))
            } else {
                Text(w.sky.label, color = fg, fontSize = 14.sp, maxLines = 1)
            }
            if (room > 360) w.feelsC?.let { Text("Feels ${Units.temp(it)}°", color = fg, fontSize = 14.sp, maxLines = 1) }
            if (room > 430 && alert == null) w.rainChancePct?.let { Text("Rain $it%", color = fg, fontSize = 14.sp, maxLines = 1) }
            if (room > 480) w.windKmh?.let { Text("Wind ${it.roundToInt()}${w.windFromDeg?.let { d -> " " + compass8(d) } ?: ""}", color = fg, fontSize = 14.sp, maxLines = 1) }
            if (room > 400) w.aqi?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val c = listOf(Color(0xFF1B873F), Color(0xFFE0A000), Color(0xFFE8710A), Color(0xFFD93025))[AirQuality.level(it)]
                    Spacer(Modifier.size(9.dp).clip(CircleShape).background(c))
                    Spacer(Modifier.width(5.dp))
                    Text("Air $it", color = fg, fontSize = 14.sp, maxLines = 1)
                }
            }
            if (room > 560) {
                val now = System.currentTimeMillis()
                val next = listOfNotNull(w.sunrise?.let { "Sunrise" to it }, w.sunset?.let { "Sunset" to it }).filter { it.second > now }.minByOrNull { it.second }
                next?.let { Text("${it.first} ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it.second))}", color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Clip) }
            }
        }
    }
}

private fun isDay(w: Weather?): Boolean {
    val now = System.currentTimeMillis()
    val rise = w?.sunrise ?: return true
    val set = w.sunset ?: return true
    return now in rise..set
}

@Composable
private fun SkyIcon(sky: Sky, day: Boolean, modifier: Modifier) = Canvas(modifier) {
    val s = size.minDimension
    val sun = Color(0xFFF5B400)
    val cloud = Color(0xFF9AA3A9)
    if (sky == Sky.CLEAR || sky == Sky.PARTLY) {
        val c = if (sky == Sky.CLEAR) center else Offset(s * 0.38f, s * 0.38f)
        if (day) drawCircle(sun, s * 0.2f, c) else { drawCircle(Color(0xFFE9EEF2), s * 0.2f, c); drawCircle(Color(0xFF111416), s * 0.17f, Offset(c.x + s * 0.09f, c.y - s * 0.06f)) }
    }
    if (sky != Sky.CLEAR) {
        drawRoundRect(cloud, Offset(s * 0.18f, s * 0.42f), Size(s * 0.7f, s * 0.28f), CornerRadius(s * 0.14f))
        drawCircle(cloud, s * 0.17f, Offset(s * 0.5f, s * 0.44f))
    }
    if (sky.wet) for (i in 0..2) drawLine(Color(0xFF7FA6C9), Offset(s * (0.3f + i * 0.2f), s * 0.78f), Offset(s * (0.25f + i * 0.2f), s * 0.95f), s * 0.07f, StrokeCap.Round)
}

/**
 * The Location scene. Sky follows the sun (dawn, day, dusk, night) and the weather (clouds drift,
 * rain falls, haze on bad-air days). In front, the road just driven, coloured by steepness, the
 * car tilted to the grade and, while navigating, the road ahead from terrain heights.
 */
@Composable
fun Landscape(
    profile: List<Pair<Double, Double>>,
    weather: Weather?,
    ahead: AheadProfile?,
    aheadShiftM: Double,
    darkTheme: Boolean,
    gradePct: Double?,
    modifier: Modifier,
    road: Boolean = true,
) {
    val slide = remember { Animatable(0f) }
    LaunchedEffect(profile.size) {
        slide.snapTo(1f)
        slide.animateTo(0f, tween(1_200, easing = LinearOutSlowInEasing))
    }
    val tilt by animateFloatAsState(((gradePct ?: 0.0) * 1.6).coerceIn(-25.0, 25.0).toFloat(), tween(800), label = "grade")
    // Clouds and rain move on a slow tick (1 s, or 12 frames a second while raining) rather than
    // every frame, so the scene doesn't keep the phone's GPU busy and warm.
    val wet = weather?.sky?.wet == true
    var tick by remember { mutableLongStateOf(0L) }
    val moving = com.speedo.car.Power.animate(com.speedo.car.Power.mode(com.speedo.car.Glance.state.value))
    LaunchedEffect(wet, moving) {
        while (moving) {
            delay(if (wet) 83L else 1_000L)
            tick++
        }
    }
    val drift = ((tick * (if (wet) 0.083f else 1f)) % 90f) / 90f
    val rain = if (wet) (tick % 9) / 9f else 0f
    val now = System.currentTimeMillis()
    // Where the sun is: 0 at sunrise, 1 at sunset; outside that it's night.
    val rise = weather?.sunrise
    val set = weather?.sunset
    val sunT = if (rise != null && set != null && set > rise) ((now - rise).toDouble() / (set - rise)).toFloat() else if (darkTheme) -1f else 0.5f
    val night = sunT !in -0.03f..1.03f
    val twilight = !night && (sunT < 0.08f || sunT > 0.92f)
    val sky = weather?.sky
    val grey = when { sky == null -> 0f; sky.wet || sky == Sky.FOG -> 0.6f; sky == Sky.CLOUDY -> 0.4f; else -> 0f }

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val skyTop = when { night -> Color(0xFF0B1118); twilight -> Color(0xFF4C5C8A); else -> Color(0xFF7DBDEB) }
        val skyLow = when { night -> Color(0xFF1B2633); twilight -> Color(0xFFF2A65A); else -> Color(0xFFDCEFFA) }
        val greyTop = if (night) Color(0xFF151A20) else Color(0xFF8E9AA3)
        val greyLow = if (night) Color(0xFF242B33) else Color(0xFFC9D0D4)
        drawRect(Brush.verticalGradient(listOf(lerp(skyTop, greyTop, grey), lerp(skyLow, greyLow, grey))))

        // Sun along its arc, or moon and stars.
        if (night) {
            if (grey < 0.5f) listOf(0.42f to 0.16f, 0.6f to 0.3f, 0.78f to 0.12f, 0.93f to 0.42f, 0.25f to 0.36f, 0.68f to 0.08f, 0.52f to 0.22f, 0.12f to 0.2f)
                .forEach { (x, y) -> drawCircle(Color.White.copy(alpha = 0.75f), 1.5.dp.toPx(), Offset(w * x, h * y)) }
            val c = Offset(w * 0.8f, h * 0.24f)
            val r = h * 0.07f
            drawCircle(Color(0xFFE9EEF2).copy(alpha = if (grey > 0.3f) 0.35f else 0.9f), r, c)
            drawCircle(lerp(skyTop, greyTop, grey), r * 0.85f, Offset(c.x + r * 0.45f, c.y - r * 0.25f))
        } else {
            val t = sunT.coerceIn(0f, 1f)
            val c = Offset(w * (0.08f + 0.84f * t), h * (0.52f - 0.36f * sin(PI * t).toFloat()))
            val a = if (grey > 0.3f) 0.35f else 1f
            drawCircle(Color(0xFFFFE9A6).copy(alpha = 0.5f * a), h * 0.13f, c)
            drawCircle((if (twilight) Color(0xFFFF9F43) else Color(0xFFFFD25A)).copy(alpha = a), h * 0.08f, c)
        }

        // Clouds: how many follows cloud cover; they drift slowly.
        val clouds = ((weather?.cloudPct ?: 0) / 22).coerceIn(0, 4)
        val cloudColor = if (night) Color(0xFF2C3846) else Color.White.copy(alpha = 0.92f)
        for (i in 0 until clouds) {
            val baseX = (0.15f + i * 0.27f + drift) % 1.2f - 0.1f
            cloud(Offset(w * baseX, h * (0.13f + (i % 2) * 0.08f)), h * (0.055f + (i % 3) * 0.012f), cloudColor)
        }

        ridge(w, h, listOf(0f to 0.6f, 0.12f to 0.5f, 0.24f to 0.56f, 0.38f to 0.42f, 0.52f to 0.53f, 0.66f to 0.4f, 0.8f to 0.52f, 0.92f to 0.45f, 1f to 0.5f), if (night) Color(0xFF1C242E) else lerp(Color(0xFFA9C8B8), Color(0xFFAAB4BA), grey))
        ridge(w, h, listOf(0f to 0.7f, 0.18f to 0.6f, 0.34f to 0.67f, 0.5f to 0.58f, 0.7f to 0.66f, 0.86f to 0.57f, 1f to 0.63f), if (night) Color(0xFF232D39) else lerp(Color(0xFF8FB59E), Color(0xFF94A0A6), grey))

        // ---- the road: driven part (left of the car) and road ahead (right) ----
        val navigating = ahead != null && ahead.alts.size >= 3
        val carX = w * if (navigating) 0.42f else 0.72f
        // A short moving average: 50 m GPS/terrain points zigzag, the road shouldn't.
        val raw = profile.takeLast(64)
        val driven = raw.indices.map { i ->
            val from = maxOf(0, i - 2)
            val to = minOf(raw.size - 1, i + 2)
            raw[i].first to (from..to).sumOf { raw[it].second } / (to - from + 1)
        }.drop(minOf(4, maxOf(0, raw.size - 60)))
        val behindM = if (driven.size >= 2) ((driven.last().first - driven.first().first) * 1000).coerceAtLeast(300.0) else 1_000.0
        val pxPerM = carX / behindM
        val aheadPts: List<Pair<Double, Double>> = if (navigating) {
            ahead!!.alts.mapIndexed { i, a -> (i * ahead.stepM - aheadShiftM) to a }.filter { it.first >= -ahead.stepM }
        } else emptyList()
        val visAhead = aheadPts.filter { it.first * pxPerM <= (w - carX) + 40 }
        val allAlts = driven.map { it.second } + visAhead.map { it.second }
        val front = if (night) Color(0xFF263241) else lerp(Color(0xFF6E9A80), Color(0xFF7D8A90), grey)
        val car: Offset
        val hill = Path()
        if (road && allAlts.size >= 2) {
            val lo = allAlts.min()
            val hi = allAlts.max().let { if (it - lo < 12) lo + 12 else it }
            fun y(alt: Double) = (h * 0.9f - ((alt - lo) / (hi - lo)).toFloat() * h * 0.36f)
            val lastKm = driven.lastOrNull()?.first
            val shift = if (driven.size >= 2) slide.value * (carX / (driven.size - 1)) else 0f
            val dPts = driven.map { (km, a) -> Offset(carX - ((lastKm!! - km) * 1000 * pxPerM).toFloat() + shift, y(a)) }
            val nowAlt = driven.lastOrNull()?.second ?: visAhead.firstOrNull()?.second ?: lo
            val nowY = y(nowAlt)
            val aData = listOf(0.0 to nowAlt) + visAhead.filter { it.first > 0 }
            val aPts = if (navigating) aData.map { (m, a) -> Offset(carX + (m * pxPerM).toFloat(), y(a)) }
                else {
                    val rise = (w - carX) * kotlin.math.tan(Math.toRadians(tilt.toDouble())).toFloat()
                    listOf(Offset(carX, nowY), Offset(w, nowY - rise))
                }
            val pts = dPts + aPts.drop(if (dPts.isEmpty()) 0 else 1)
            hill.moveTo(0f, h)
            hill.lineTo(minOf(0f, pts.first().x), pts.first().y)
            pts.forEach { hill.lineTo(it.x, it.y) }
            hill.lineTo(maxOf(w, pts.last().x), pts.last().y)
            hill.lineTo(maxOf(w, pts.last().x), h)
            hill.close()
            drawPath(hill, front)
            // Driven road coloured by grade, segment by segment (50 m points).
            for (i in 1 until dPts.size) {
                val run = (driven[i].first - driven[i - 1].first) * 1000
                val g = if (run > 1) (driven[i].second - driven[i - 1].second) / run * 100 else 0.0
                drawLine(gradeColor(g, night), dPts[i - 1], dPts[i], 5.dp.toPx(), StrokeCap.Round)
            }
            // Road ahead: dotted while just extrapolated, coloured by grade when from the route.
            if (navigating) {
                for (i in 1 until aPts.size) {
                    val run = aData[i].first - aData[i - 1].first
                    val g = if (run > 1) (aData[i].second - aData[i - 1].second) / run * 100 else 0.0
                    drawLine(gradeColor(g, night).copy(alpha = 0.6f), aPts[i - 1], aPts[i], 4.dp.toPx(), StrokeCap.Round)
                }
                ahead!!.climb?.let { c ->
                    listOf(c.startM, c.startM + c.lengthM).forEach { m ->
                        val x = carX + ((m - aheadShiftM) * pxPerM).toFloat()
                        if (x in carX..w) drawLine(Color(0xFFF5B400).copy(alpha = 0.8f), Offset(x, y(aheadPts.minByOrNull { abs(it.first - m) }?.second ?: lo)), Offset(x, h), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f)))
                    }
                }
            } else {
                drawLine(Color.White.copy(alpha = 0.8f), aPts[0], aPts[1], 3.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(3f, 14f)))
            }
            car = Offset(carX, nowY)
        } else {
            hill.moveTo(0f, h)
            hill.lineTo(0f, h * 0.84f)
            hill.cubicTo(w * 0.3f, h * 0.78f, w * 0.6f, h * 0.8f, w, h * 0.74f)
            hill.lineTo(w, h)
            hill.close()
            drawPath(hill, front)
            car = Offset(carX, h * 0.78f)
        }

        // Rain streaks over everything, falling; haze on bad-air days.
        if (sky?.wet == true) {
            val n = if (sky == Sky.HEAVY_RAIN || sky == Sky.STORM) 46 else if (sky == Sky.DRIZZLE) 16 else 30
            val streak = Color(0xFF7FA6C9).copy(alpha = if (night) 0.55f else 0.7f)
            for (i in 0 until n) {
                val x = ((i * 0.618f) % 1f) * w
                val y = (((i * 0.37f) % 1f) + rain) % 1f * h
                drawLine(streak, Offset(x, y), Offset(x - 5.dp.toPx(), y + 14.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
            }
        }
        weather?.aqi?.let { if (AirQuality.level(it) >= 2) drawRect(Color(0xFFB0A58A).copy(alpha = 0.12f * AirQuality.level(it))) }

        // The car, tilted to the current grade (not on the plain sky scene).
        val ink = if (night) Color.White else Color(0xFF0E1113)
        if (road) rotate(-tilt, car) {
            drawRoundRect(ink, Offset(car.x - 15.dp.toPx(), car.y - 13.dp.toPx()), Size(30.dp.toPx(), 9.dp.toPx()), CornerRadius(4.dp.toPx()))
            drawRoundRect(ink, Offset(car.x - 8.dp.toPx(), car.y - 19.dp.toPx()), Size(15.dp.toPx(), 7.dp.toPx()), CornerRadius(3.dp.toPx()))
            drawCircle(ink, 4.dp.toPx(), Offset(car.x - 8.dp.toPx(), car.y - 3.5.dp.toPx()))
            drawCircle(ink, 4.dp.toPx(), Offset(car.x + 8.dp.toPx(), car.y - 3.5.dp.toPx()))
        }
    }
}

private fun DrawScope.ridge(w: Float, h: Float, points: List<Pair<Float, Float>>, color: Color) {
    val p = Path()
    p.moveTo(0f, h)
    points.forEach { (x, y) -> p.lineTo(w * x, h * y) }
    p.lineTo(w, h)
    p.close()
    drawPath(p, color)
}

private fun DrawScope.cloud(c: Offset, r: Float, color: Color) {
    drawOval(color, Offset(c.x - r * 2.2f, c.y - r * 0.6f), Size(r * 4.4f, r * 1.4f))
    drawCircle(color, r * 0.9f, Offset(c.x + r * 0.5f, c.y - r * 0.4f))
    drawCircle(color, r * 0.6f, Offset(c.x - r * 0.9f, c.y - r * 0.2f))
}
