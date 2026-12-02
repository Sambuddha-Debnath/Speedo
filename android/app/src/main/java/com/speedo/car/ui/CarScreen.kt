package com.speedo.car.ui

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.GlanceState
import com.speedo.core.DrivingEventType
import com.speedo.core.VehicleDataSource
import com.speedo.core.VehicleSnapshot
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private fun f(v: Double?, digits: Int = 0): String = if (v == null) "–" else String.format(Locale.US, "%.${digits}f", v)

/** Screen 2: car data. Today from GPS and sensors; the same tiles take OBD values later. */
@Composable
fun CarScreen(state: GlanceState) {
    val v = state.vehicle
    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Panel(Modifier.weight(1.1f).fillMaxHeight()) {
                Label("Speed")
                Text(v.speedKmh?.roundToInt()?.toString() ?: "–", color = Palette.text, fontSize = 72.sp, fontWeight = FontWeight.Bold)
                Text("km/h", color = Palette.muted, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                AccelBar(v.accelMps2)
            }
            Column(Modifier.weight(1.6f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile("Cornering", f(v.lateralMps2, 1), "m/s² sideways", Modifier.weight(1f), warn = (v.lateralMps2 ?: 0.0) >= 3)
                    Tile("Grade", v.gradePct?.let { (if (it >= 0.05) "▲ " else if (it <= -0.05) "▼ " else "") + f(abs(it), 1) } ?: "–", "%", Modifier.weight(1f))
                    Tile("Altitude", f(v.altitudeM), "m", Modifier.weight(1f))
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile("RPM", f(v.rpm), "OBD later", Modifier.weight(1f), dim = v.rpm == null)
                    Tile("Coolant", f(v.coolantC), "°C · OBD later", Modifier.weight(1f), dim = v.coolantC == null)
                    Tile("Battery", f(v.batteryV, 1), "V · OBD later", Modifier.weight(1f), dim = v.batteryV == null)
                }
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Panel(Modifier.weight(1.1f).fillMaxHeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Tilt")
                    Spacer(Modifier.weight(1f))
                    if (!v.tiltConfident) Label("estimating", Palette.warn, 11.sp)
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TiltCar(v.pitchDeg, side = true, label = "Pitch ${f(v.pitchDeg, 1)}°", modifier = Modifier.weight(1f))
                    TiltCar(v.rollDeg, side = false, label = "Roll ${f(v.rollDeg, 1)}°", modifier = Modifier.weight(1f))
                }
                BigButton("Level here", modifier = Modifier.fillMaxWidth()) { Controls.levelHere() }
            }
            TripPanel(v, Modifier.weight(1.6f).fillMaxHeight())
        }
        Text(
            if (v.source == VehicleDataSource.GPS) "Source: phone GPS and sensors (Speedo's current logic). The ELM327 will replace this later." else "Source: OBD",
            color = Palette.muted, fontSize = 12.sp,
        )
    }
}

@Composable
private fun Tile(title: String, value: String, unit: String, modifier: Modifier, warn: Boolean = false, dim: Boolean = false) {
    Panel(modifier.fillMaxHeight()) {
        Label(title)
        Spacer(Modifier.weight(1f))
        Text(value, color = if (warn) Palette.warn else if (dim) Palette.muted else Palette.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Text(unit, color = Palette.muted, fontSize = 12.sp)
    }
}

@Composable
private fun AccelBar(accel: Double?) {
    val a = accel ?: 0.0
    val color = when {
        a < -3 -> Palette.bad
        a > 2.5 -> Palette.warn
        else -> Palette.accent
    }
    Label(if (a < 0) "Braking" else "Accelerating")
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        val mid = size.width / 2
        drawRoundRect(Palette.panel2, size = size, cornerRadius = CornerRadius(9f, 9f))
        val w = (abs(a) / 5.0).coerceAtMost(1.0).toFloat() * mid
        val left = if (a < 0) mid - w else mid
        drawRect(color, Offset(left, 0f), Size(w, size.height))
        drawLine(Palette.text, Offset(mid, 0f), Offset(mid, size.height), 2f)
    }
    Text("${f(accel, 1)} m/s²", color = Palette.muted, fontSize = 13.sp)
}

/** Line drawing of the car from the side (pitch) or from behind (roll), as in the PWA. */
@Composable
private fun TiltCar(angle: Double?, side: Boolean, label: String, modifier: Modifier) {
    Column(modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(2f)) {
                val shown = ((angle ?: 0.0) * 2.2).coerceIn(-35.0, 35.0).toFloat() // exaggerated, like the PWA
                val w = size.width
                val h = size.height
                drawLine(Palette.line, Offset(0f, h * 0.85f), Offset(w, h * 0.85f), 2f)
                rotate(if (side) -shown else shown, Offset(w / 2, h * 0.7f)) {
                    val stroke = Stroke(width = 4f)
                    if (side) {
                        drawRoundRect(Palette.text, Offset(w * 0.12f, h * 0.42f), Size(w * 0.76f, h * 0.26f), CornerRadius(12f, 12f), style = stroke)
                        drawRoundRect(Palette.text, Offset(w * 0.3f, h * 0.2f), Size(w * 0.38f, h * 0.24f), CornerRadius(14f, 14f), style = stroke)
                        drawCircle(Palette.accent, h * 0.1f, Offset(w * 0.28f, h * 0.7f), style = stroke)
                        drawCircle(Palette.accent, h * 0.1f, Offset(w * 0.72f, h * 0.7f), style = stroke)
                    } else {
                        drawRoundRect(Palette.text, Offset(w * 0.25f, h * 0.38f), Size(w * 0.5f, h * 0.3f), CornerRadius(12f, 12f), style = stroke)
                        drawRoundRect(Palette.text, Offset(w * 0.32f, h * 0.16f), Size(w * 0.36f, h * 0.24f), CornerRadius(12f, 12f), style = stroke)
                        drawRect(Palette.accent, Offset(w * 0.27f, h * 0.68f), Size(w * 0.08f, h * 0.12f))
                        drawRect(Palette.accent, Offset(w * 0.65f, h * 0.68f), Size(w * 0.08f, h * 0.12f))
                    }
                }
            }
        }
        Text(label, color = Palette.text, fontSize = 14.sp)
    }
}

@Composable
private fun TripPanel(v: VehicleSnapshot, modifier: Modifier) {
    val t = v.trip
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("This trip")
            Spacer(Modifier.weight(1f))
            BigButton("New trip") { Controls.resetTrip() }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Stat("Distance", "${f(t.distanceKm, 1)} km", Modifier.weight(1f))
            Stat("Moving", "${(t.movingSeconds / 60).roundToInt()} min", Modifier.weight(1f))
            Stat("Average", "${f(t.averageKmh)} km/h", Modifier.weight(1f))
            Stat("Top", "${f(t.maxSpeedKmh)} km/h", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            Stat("Harsh braking", t.harshBraking.toString(), Modifier.weight(1f))
            Stat("Harsh accel", t.harshAcceleration.toString(), Modifier.weight(1f))
            Stat("Sharp corners", t.sharpCorners.toString(), Modifier.weight(1f))
        }
        v.lastEvent?.let { e ->
            val what = when (e.type) {
                DrivingEventType.HARSH_BRAKING -> "Harsh braking"
                DrivingEventType.HARSH_ACCELERATION -> "Harsh acceleration"
                DrivingEventType.SHARP_CORNER -> "Sharp corner"
            }
            Spacer(Modifier.height(8.dp))
            Text("Last: $what, ${f(abs(e.value), 1)} m/s²", color = if (e.high) Palette.bad else Palette.warn, fontSize = 14.sp)
        }
    }
}

@Composable
private fun Stat(title: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(title, color = Palette.muted, fontSize = 12.sp)
        Text(value, color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    }
}

