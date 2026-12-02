package com.speedo.car.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.nav.NavPhase
import com.speedo.car.nav.NavState
import com.speedo.core.Instructions
import com.speedo.core.ManeuverKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** A big arrow for the next manoeuvre, drawn rather than loaded so it follows the colours. */
@Composable
fun ManeuverArrow(kind: ManeuverKind, color: Color, size: Dp = 64.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun head(tip: Offset, angleDeg: Double) {
            val a = Math.toRadians(angleDeg)
            val len = w * 0.22f
            val p = Path()
            p.moveTo(tip.x, tip.y)
            p.lineTo((tip.x - len * cos(a - 0.6)).toFloat(), (tip.y - len * sin(a - 0.6)).toFloat())
            p.moveTo(tip.x, tip.y)
            p.lineTo((tip.x - len * cos(a + 0.6)).toFloat(), (tip.y - len * sin(a + 0.6)).toFloat())
            drawPath(p, color, style = stroke)
        }
        fun turn(dir: Float, sharpness: Float) {
            // Stem up from the bottom, then bend left (dir=-1) or right (dir=1).
            val bendY = h * 0.5f
            val endX = w / 2 + dir * w * 0.36f
            val endY = bendY - h * 0.28f * (1 - sharpness) + h * 0.2f * sharpness
            val p = Path()
            p.moveTo(w / 2, h * 0.92f)
            p.lineTo(w / 2, bendY)
            p.quadraticTo(w / 2, bendY - h * 0.14f, endX, endY)
            drawPath(p, color, style = stroke)
            val angle = Math.toDegrees(kotlin.math.atan2((endY - (bendY - h * 0.14f)).toDouble(), (endX - w / 2).toDouble()))
            head(Offset(endX, endY), angle)
        }
        when (kind) {
            ManeuverKind.STRAIGHT, ManeuverKind.DEPART -> {
                drawLine(color, Offset(w / 2, h * 0.92f), Offset(w / 2, h * 0.12f), stroke.width, StrokeCap.Round)
                head(Offset(w / 2, h * 0.12f), -90.0)
            }
            ManeuverKind.SLIGHT_LEFT -> {
                drawLine(color, Offset(w * 0.6f, h * 0.92f), Offset(w * 0.6f, h * 0.55f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.6f, h * 0.55f), Offset(w * 0.3f, h * 0.15f), stroke.width, StrokeCap.Round)
                head(Offset(w * 0.3f, h * 0.15f), -127.0)
            }
            ManeuverKind.SLIGHT_RIGHT -> {
                drawLine(color, Offset(w * 0.4f, h * 0.92f), Offset(w * 0.4f, h * 0.55f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.4f, h * 0.55f), Offset(w * 0.7f, h * 0.15f), stroke.width, StrokeCap.Round)
                head(Offset(w * 0.7f, h * 0.15f), -53.0)
            }
            ManeuverKind.LEFT -> turn(-1f, 0f)
            ManeuverKind.RIGHT -> turn(1f, 0f)
            ManeuverKind.SHARP_LEFT -> turn(-1f, 1f)
            ManeuverKind.SHARP_RIGHT -> turn(1f, 1f)
            ManeuverKind.UTURN -> {
                val p = Path()
                p.moveTo(w * 0.65f, h * 0.92f)
                p.lineTo(w * 0.65f, h * 0.4f)
                p.cubicTo(w * 0.65f, h * 0.05f, w * 0.25f, h * 0.05f, w * 0.25f, h * 0.4f)
                p.lineTo(w * 0.25f, h * 0.62f)
                drawPath(p, color, style = stroke)
                head(Offset(w * 0.25f, h * 0.66f), 90.0)
            }
            ManeuverKind.ROUNDABOUT -> {
                drawCircle(color, w * 0.2f, Offset(w / 2, h * 0.42f), style = stroke)
                drawLine(color, Offset(w / 2, h * 0.92f), Offset(w / 2, h * 0.62f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.66f, h * 0.3f), Offset(w * 0.88f, h * 0.12f), stroke.width, StrokeCap.Round)
                head(Offset(w * 0.88f, h * 0.12f), -40.0)
            }
            ManeuverKind.ARRIVE -> {
                drawCircle(color, w * 0.3f, Offset(w / 2, h * 0.38f), style = stroke)
                drawCircle(color, w * 0.08f, Offset(w / 2, h * 0.38f))
                drawLine(color, Offset(w / 2, h * 0.68f), Offset(w / 2, h * 0.92f), stroke.width, StrokeCap.Round)
            }
        }
    }
}

/** Lane arrows for the next junction: lit lanes are the ones to be in. */
@Composable
fun LaneRow(lanes: List<Pair<List<String>, Boolean>>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((dirs, valid) in lanes) {
            val kind = when {
                dirs.any { it.contains("sharp left") } -> ManeuverKind.SHARP_LEFT
                dirs.any { it == "left" } -> ManeuverKind.LEFT
                dirs.any { it.contains("slight left") } -> ManeuverKind.SLIGHT_LEFT
                dirs.any { it.contains("sharp right") } -> ManeuverKind.SHARP_RIGHT
                dirs.any { it == "right" } -> ManeuverKind.RIGHT
                dirs.any { it.contains("slight right") } -> ManeuverKind.SLIGHT_RIGHT
                dirs.any { it == "uturn" } -> ManeuverKind.UTURN
                else -> ManeuverKind.STRAIGHT
            }
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(if (valid) Palette.panel2 else Palette.panel).padding(4.dp),
            ) { ManeuverArrow(kind, if (valid) Palette.text else Palette.line, 28.dp) }
        }
    }
}

/** The next turn: arrow, distance, road, then the turn after it. */
@Composable
fun TurnCard(nav: NavState, modifier: Modifier = Modifier, compact: Boolean = false) {
    val route = nav.route
    val p = nav.progress
    val step = if (route != null && p != null) route.steps.getOrNull(p.nextStep) else route?.steps?.getOrNull(1)
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(Palette.accent).padding(if (compact) 10.dp else 14.dp),
    ) {
        if (step == null || nav.phase != NavPhase.GUIDING && nav.phase != NavPhase.ARRIVED && nav.phase != NavPhase.REROUTING) {
            Label(nav.destination.label(), Palette.onAccent)
            Text(nav.message ?: "Finding a route…", color = Palette.onAccent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ManeuverArrow(if (nav.phase == NavPhase.ARRIVED) ManeuverKind.ARRIVE else step.kind, Palette.onAccent, if (compact) 52.dp else 72.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val dist = p?.distanceToNextM ?: step.distanceM
                Text(
                    if (nav.phase == NavPhase.ARRIVED) "Arrived" else Instructions.shortDistance(dist),
                    color = Palette.onAccent, fontSize = if (compact) 30.sp else 40.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    if (nav.phase == NavPhase.REROUTING) "Rerouting…" else step.instruction,
                    color = Palette.onAccent, fontSize = if (compact) 16.sp else 20.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val lanes = p?.let { nav.lanes[it.nextStep] }
        if (!lanes.isNullOrEmpty() && lanes.size > 1) {
            Spacer(Modifier.padding(top = 6.dp))
            LaneRow(lanes)
        }
        val then = if (route != null && p != null) route.steps.getOrNull(p.nextStep + 1) else null
        if (!compact && then != null && step.distanceM < 400) {
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Then", color = Palette.onAccent, fontSize = 15.sp)
                Spacer(Modifier.width(6.dp))
                ManeuverArrow(then.kind, Palette.onAccent, 22.dp)
            }
        }
    }
}

/** Arrival time, distance and minutes left, with mute and stop. */
@Composable
fun EtaBar(nav: NavState, modifier: Modifier = Modifier, compact: Boolean = false) {
    val p = nav.progress
    val remainingM = p?.remainingM ?: nav.route?.distanceM
    val remainingS = p?.remainingS ?: nav.route?.durationS
    val arrival = nav.arrivalAtMillis ?: remainingS?.let { System.currentTimeMillis() + (it * 1000).toLong() }
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                arrival?.let { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it)) } ?: "–",
                color = Palette.good, fontSize = if (compact) 22.sp else 26.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                listOfNotNull(
                    remainingS?.let { "${(it / 60).toInt().coerceAtLeast(1)} min" },
                    remainingM?.let { Instructions.shortDistance(it) },
                ).joinToString(" · "),
                color = Palette.muted, fontSize = 14.sp,
            )
        }
        BigButton(if (nav.muted) "Voice off" else "Voice on", modifier = Modifier.padding(end = 6.dp)) { Controls.setVoiceMuted(!nav.muted) }
        BigButton("End", Palette.bad, Color.White) { Controls.stopNavigation() }
    }
}
