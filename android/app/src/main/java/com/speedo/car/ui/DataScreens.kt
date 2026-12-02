package com.speedo.car.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.GlanceState
import com.speedo.car.trips.Trips
import com.speedo.core.DrivingEventType
import com.speedo.core.VehicleDataSource
import com.speedo.core.VehicleSnapshot
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private fun f(v: Double?, digits: Int = 0): String = if (v == null) "–" else String.format(Locale.US, "%.${digits}f", v)

private fun compass(deg: Double?): String {
    if (deg == null) return "–"
    val names = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    return names[((deg + 22.5) / 45).toInt().mod(8)]
}

/**
 * Location tab: everything Speedo's dashboard shows from GPS. Dial with the speed limit and
 * cameras, altitude with the elevation profile and grade, heading and the trip.
 */
@Composable
fun LocationScreen(state: GlanceState) {
    val v = state.vehicle
    val elevation by Trips.elevation.collectAsState()
    val peaks by Trips.peaks.collectAsState()
    Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.weight(1f).fillMaxHeight(), padding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Speed")
                Spacer(Modifier.weight(1f))
                state.speedLimitKmh?.let { LimitSign(it, 52.dp) }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                SpeedDial(v.speedKmh, state.speedLimitKmh, Modifier.fillMaxHeight().aspectRatio(1f))
            }
            CameraAlert(state)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Stat("Top", "${f(v.trip.maxSpeedKmh)} km/h", Modifier.weight(1f))
                Stat("Average", "${f(v.trip.averageKmh)} km/h", Modifier.weight(1f))
            }
        }
        Column(Modifier.weight(1.3f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel(Modifier.weight(1.3f).fillMaxWidth(), padding = 14.dp) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column {
                        Label("Altitude")
                        Text("${f(v.altitudeM)} m", color = Palette.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Label("Grade")
                        val g = v.gradePct
                        Text(
                            g?.let { (if (it >= 0.5) "▲ " else if (it <= -0.5) "▼ " else "") + f(abs(it), 1) + " %" } ?: "– %",
                            color = if ((g?.let(::abs) ?: 0.0) >= 6) Palette.warn else Palette.text, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                }
                ElevationProfile(elevation, Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp))
                Text("Low ${f(peaks.altMin)} m · High ${f(peaks.altMax)} m", color = Palette.muted, fontSize = 13.sp)
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigTile("Heading", compass(v.headingDeg), "${f(v.headingDeg)}°", Modifier.weight(1f))
                BigTile("Trip", f(v.trip.distanceKm, 1), "km · ${(v.trip.movingSeconds / 60).roundToInt()} min moving", Modifier.weight(1.3f))
                BigTile("GPS", state.gps?.accuracy?.let { "±${it.roundToInt()}" } ?: "–", "metres", Modifier.weight(0.9f))
            }
        }
    }
}

/**
 * OBD tab: the car's own data. Until the ELM327 adapter is set up it uses the phone's sensors:
 * acceleration, braking and cornering forces, pitch and roll, and harsh-driving counts.
 */
@Composable
fun ObdScreen(state: GlanceState) {
    val v = state.vehicle
    val peaks by Trips.peaks.collectAsState()
    val t = v.trip
    Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.weight(1.1f).fillMaxHeight(), padding = 16.dp) {
            Label("Forces (m/s²)")
            Spacer(Modifier.height(10.dp))
            ForceBar("Acceleration", (v.accelMps2 ?: 0.0).coerceAtLeast(0.0), peaks.accel, 2.5, Palette.good)
            Spacer(Modifier.height(14.dp))
            ForceBar("Braking", (-(v.accelMps2 ?: 0.0)).coerceAtLeast(0.0), peaks.brake, 3.0, Palette.bad)
            Spacer(Modifier.height(14.dp))
            ForceBar("Cornering", v.lateralMps2 ?: 0.0, null, 3.0, Palette.warn)
            Spacer(Modifier.weight(1f))
            Label("Harsh this trip")
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Stat("Braking", t.harshBraking.toString(), Modifier.weight(1f))
                Stat("Accel", t.harshAcceleration.toString(), Modifier.weight(1f))
                Stat("Corners", t.sharpCorners.toString(), Modifier.weight(1f))
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                v.lastEvent?.let { e ->
                    val what = when (e.type) {
                        DrivingEventType.HARSH_BRAKING -> "Harsh braking"
                        DrivingEventType.HARSH_ACCELERATION -> "Harsh acceleration"
                        DrivingEventType.SHARP_CORNER -> "Sharp corner"
                    }
                    Text("Last: $what", color = if (e.high) Palette.bad else Palette.warn, fontSize = 14.sp, modifier = Modifier.weight(1f))
                } ?: Spacer(Modifier.weight(1f))
                BigButton("New trip") { Controls.resetTrip() }
            }
        }
        Panel(Modifier.weight(1f).fillMaxHeight(), padding = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Pitch and roll")
                Spacer(Modifier.weight(1f))
                if (!v.tiltConfident) Label("learning", Palette.warn, 11.sp)
            }
            TiltCar(v.pitchDeg, side = true, label = "Pitch ${f(v.pitchDeg, 1)}°", modifier = Modifier.weight(1f).fillMaxWidth())
            TiltCar(v.rollDeg, side = false, label = "Roll ${f(v.rollDeg, 1)}°", modifier = Modifier.weight(1f).fillMaxWidth())
            BigButton("Level here", modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Controls.levelHere() }
        }
        Panel(Modifier.weight(0.85f).fillMaxHeight(), padding = 16.dp) {
            Label("Engine")
            Spacer(Modifier.height(6.dp))
            EngineRow("RPM", v.rpm, 0, "")
            EngineRow("Coolant", v.coolantC, 0, "°C")
            EngineRow("Battery", v.batteryV, 1, "V")
            EngineRow("Load", v.engineLoadPct, 0, "%")
            EngineRow("Throttle", v.throttlePct, 0, "%")
            Spacer(Modifier.weight(1f))
            Text(
                if (v.source == VehicleDataSource.GPS) "Now: phone GPS and motion sensors. Engine values arrive when the ELM327 adapter is set up." else "Source: OBD adapter",
                color = Palette.muted, fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun EngineRow(name: String, value: Double?, digits: Int, unit: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
        Text(name, color = Palette.muted, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(if (value == null) "–" else f(value, digits) + (if (unit.isEmpty()) "" else " $unit"), color = if (value == null) Palette.muted else Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BigTile(title: String, value: String, unit: String, modifier: Modifier) {
    Panel(modifier.fillMaxHeight(), padding = 14.dp) {
        Label(title)
        Spacer(Modifier.weight(1f))
        Text(value, color = Palette.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(unit, color = Palette.muted, fontSize = 13.sp, maxLines = 1)
    }
}

/** The PWA's dial: 0–180 km/h over 240°, red zone above the limit, needle and digital speed. */
@Composable
fun SpeedDial(speedKmh: Double?, limitKmh: Int?, modifier: Modifier = Modifier) {
    val maxKmh = 180f
    val shown by animateFloatAsState((speedKmh ?: 0.0).toFloat().coerceIn(0f, maxKmh), tween(600), label = "needle")
    val over = limitKmh != null && speedKmh != null && speedKmh > limitKmh + 3
    val c = Palette.colors
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2 * 0.92f
            val ctr = center
            val start = 150f
            val sweep = 240f
            val arcSize = Size(r * 2, r * 2)
            val tl = Offset(ctr.x - r, ctr.y - r)
            drawArc(c.panel2, start, sweep, false, tl, arcSize, style = Stroke(r * 0.1f, cap = StrokeCap.Round))
            if (limitKmh != null) {
                val from = start + sweep * (limitKmh / maxKmh).coerceIn(0f, 1f)
                drawArc(c.bad.copy(alpha = 0.6f), from, start + sweep - from, false, tl, arcSize, style = Stroke(r * 0.1f))
            }
            drawArc(if (over) c.bad else c.accent, start, sweep * shown / maxKmh, false, tl, arcSize, style = Stroke(r * 0.1f, cap = StrokeCap.Round))
            for (k in 0..18) {
                val a = Math.toRadians((start + sweep * k / 18f).toDouble())
                val major = k % 2 == 0
                val r1 = r * (if (major) 0.74f else 0.79f)
                val r2 = r * 0.84f
                drawLine(
                    if (major) c.text else c.muted,
                    Offset(ctr.x + r1 * cos(a).toFloat(), ctr.y + r1 * sin(a).toFloat()),
                    Offset(ctr.x + r2 * cos(a).toFloat(), ctr.y + r2 * sin(a).toFloat()),
                    if (major) 4f else 2f,
                )
            }
            val na = Math.toRadians((start + sweep * shown / maxKmh).toDouble())
            drawLine(
                c.warn, ctr,
                Offset(ctr.x + r * 0.7f * cos(na).toFloat(), ctr.y + r * 0.7f * sin(na).toFloat()),
                r * 0.035f, StrokeCap.Round,
            )
            drawCircle(c.warn, r * 0.06f, ctr)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.align(Alignment.BottomCenter)) {
            Text(speedKmh?.roundToInt()?.toString() ?: "–", color = if (over) Palette.bad else Palette.text, fontSize = 52.sp, fontWeight = FontWeight.Bold)
            Text("km/h", color = Palette.muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ElevationProfile(points: List<Pair<Double, Double>>, modifier: Modifier) {
    val c = Palette.colors
    Canvas(modifier.padding(vertical = 4.dp)) {
        drawRoundRect(c.panel2, size = size, cornerRadius = CornerRadius(10f, 10f))
        if (points.size < 2) return@Canvas
        val x0 = points.first().first
        val x1 = points.last().first.takeIf { it > x0 } ?: (x0 + 0.1)
        val lo = points.minOf { it.second }
        val hi = points.maxOf { it.second }.let { if (it - lo < 10) lo + 10 else it }
        fun px(p: Pair<Double, Double>) = Offset(
            ((p.first - x0) / (x1 - x0) * size.width).toFloat(),
            (size.height - (p.second - lo) / (hi - lo) * size.height * 0.85 - size.height * 0.05).toFloat(),
        )
        val line = Path()
        val fill = Path()
        points.forEachIndexed { i, p ->
            val o = px(p)
            if (i == 0) { line.moveTo(o.x, o.y); fill.moveTo(o.x, size.height); fill.lineTo(o.x, o.y) } else { line.lineTo(o.x, o.y); fill.lineTo(o.x, o.y) }
        }
        fill.lineTo(px(points.last()).x, size.height)
        fill.close()
        drawPath(fill, c.accent.copy(alpha = 0.25f))
        drawPath(line, c.accent, style = Stroke(3f))
        drawCircle(c.warn, 6f, px(points.last()))
    }
}

/** A bar for a force in m/s², with a tick at the harsh threshold and a peak marker. */
@Composable
private fun ForceBar(title: String, value: Double, peak: Double?, harsh: Double, color: Color) {
    val c = Palette.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text(f(value, 1) + (peak?.let { "   peak ${f(it, 1)}" } ?: ""), color = Palette.muted, fontSize = 15.sp, maxLines = 1)
    }
    Canvas(Modifier.fillMaxWidth().height(22.dp).padding(top = 4.dp)) {
        val full = 6.0
        drawRoundRect(c.panel2, size = size, cornerRadius = CornerRadius(7f, 7f))
        val w = (value / full).coerceIn(0.0, 1.0).toFloat() * size.width
        drawRoundRect(if (value >= harsh) c.bad else color, size = Size(w, size.height), cornerRadius = CornerRadius(7f, 7f))
        val hx = (harsh / full).toFloat() * size.width
        drawLine(c.text, Offset(hx, 0f), Offset(hx, size.height), 2f)
        peak?.takeIf { it > 0.05 }?.let {
            val px = (it / full).coerceIn(0.0, 1.0).toFloat() * size.width
            drawLine(c.warn, Offset(px, 0f), Offset(px, size.height), 4f)
        }
    }
}

/** Line drawing of the car from the side (pitch) or from behind (roll), as in the PWA. */
@Composable
private fun TiltCar(angle: Double?, side: Boolean, label: String, modifier: Modifier) {
    val c = Palette.colors
    Column(modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(2f)) {
                val shown = ((angle ?: 0.0) * 2.2).coerceIn(-35.0, 35.0).toFloat() // exaggerated, like the PWA
                val w = size.width
                val h = size.height
                drawLine(c.line, Offset(0f, h * 0.85f), Offset(w, h * 0.85f), 2f)
                rotate(if (side) -shown else shown, Offset(w / 2, h * 0.7f)) {
                    val stroke = Stroke(width = 4f)
                    if (side) {
                        drawRoundRect(c.text, Offset(w * 0.12f, h * 0.42f), Size(w * 0.76f, h * 0.26f), CornerRadius(12f, 12f), style = stroke)
                        drawRoundRect(c.text, Offset(w * 0.3f, h * 0.2f), Size(w * 0.38f, h * 0.24f), CornerRadius(14f, 14f), style = stroke)
                        drawCircle(c.accent, h * 0.1f, Offset(w * 0.28f, h * 0.7f), style = stroke)
                        drawCircle(c.accent, h * 0.1f, Offset(w * 0.72f, h * 0.7f), style = stroke)
                    } else {
                        drawRoundRect(c.text, Offset(w * 0.25f, h * 0.38f), Size(w * 0.5f, h * 0.3f), CornerRadius(12f, 12f), style = stroke)
                        drawRoundRect(c.text, Offset(w * 0.32f, h * 0.16f), Size(w * 0.36f, h * 0.24f), CornerRadius(12f, 12f), style = stroke)
                        drawRect(c.accent, Offset(w * 0.27f, h * 0.68f), Size(w * 0.08f, h * 0.12f))
                        drawRect(c.accent, Offset(w * 0.65f, h * 0.68f), Size(w * 0.08f, h * 0.12f))
                    }
                }
            }
        }
        Text(label, color = Palette.text, fontSize = 13.sp)
    }
}

@Composable
private fun Stat(title: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(title, color = Palette.muted, fontSize = 12.sp)
        Text(value, color = Palette.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    }
}
