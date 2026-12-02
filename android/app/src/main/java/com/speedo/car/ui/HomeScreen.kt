package com.speedo.car.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.Glance
import com.speedo.car.GlanceState
import com.speedo.core.Destination
import com.speedo.car.nav.NavState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import kotlin.math.roundToInt

/** Screen 1: the map. While navigating, a side panel holds the next turn, speed, arrival and End. */
@Composable
fun HomeScreen(state: GlanceState) {
    val map = rememberMapHolder()
    val nav = state.nav
    Row(Modifier.fillMaxSize()) {
        if (nav != null) NavPanel(nav, state, Modifier.width(350.dp).fillMaxHeight().padding(10.dp))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            MapPanel(map, state.destination, Modifier.fillMaxSize(), route = nav?.route?.geometry, guiding = nav != null, night = state.night)
            if (nav == null) {
                Column(Modifier.align(Alignment.TopStart).padding(14.dp).widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.destination != null) {
                        DestinationCard(state.destination, state.destinationNote, state)
                    } else {
                        BigButton("Where to?", Palette.accent, Palette.onAccent, Modifier.width(260.dp)) { Ui.openSearch() }
                    }
                }
                Column(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CameraAlert(state)
                    SpeedBadge(state.vehicle.speedKmh, state.speedLimitKmh)
                }
                NowPlayingCard(state.nowPlaying, state.link, Modifier.align(Alignment.BottomEnd).padding(14.dp).widthIn(max = 340.dp), compact = true)
            } else {
                MiniPlayer(state, Modifier.align(Alignment.BottomEnd).padding(12.dp).widthIn(max = 330.dp))
            }
            BigButton("Recenter", Palette.panel, modifier = Modifier.align(Alignment.TopEnd).padding(14.dp)) { map.recenter() }
        }
    }
}

/** Everything for the drive in one column, with room to read it at a glance. */
@Composable
private fun NavPanel(nav: NavState, state: GlanceState, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TurnCard(nav, Modifier.fillMaxWidth())
        CameraAlert(state)
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val p = nav.progress
            val remainingM = p?.remainingM ?: nav.route?.distanceM
            val remainingS = p?.remainingS ?: nav.route?.durationS
            val arrival = nav.arrivalAtMillis ?: remainingS?.let { System.currentTimeMillis() + (it * 1000).toLong() }
            Column(Modifier.weight(1f)) {
                Text(arrival?.let { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it)) } ?: "–", color = Palette.good, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(
                    listOfNotNull(remainingS?.let { "${(it / 60).toInt().coerceAtLeast(1)} min" }, remainingM?.let { com.speedo.core.Instructions.shortDistance(it) }).joinToString(" · "),
                    color = Palette.muted, fontSize = 16.sp,
                )
            }
            Text(state.vehicle.speedKmh?.roundToInt()?.toString() ?: "–", color = Palette.text, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Text(" km/h", color = Palette.muted, fontSize = 13.sp)
            state.speedLimitKmh?.let { Spacer(Modifier.width(8.dp)); LimitSign(it, 48.dp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton(if (nav.muted) "🔇" else "🔊", Palette.panel) { Controls.setVoiceMuted(!nav.muted) }
            BigButton("End route", Palette.bad, Color.White, Modifier.weight(1f)) { Controls.stopNavigation() }
        }
    }
}

/** One-line music control for when the map needs the room. */
@Composable
fun MiniPlayer(state: GlanceState, modifier: Modifier = Modifier) {
    val np = state.nowPlaying
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(np?.title?.ifBlank { null } ?: "Music", color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(np?.artist?.ifBlank { null } ?: if (state.link.ams) "Nothing playing" else "iPhone not linked", color = Palette.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MediaButtons(np?.playing == true)
    }
}

@Composable
fun DestinationCard(d: Destination, note: String?, state: GlanceState, modifier: Modifier = Modifier) {
    Panel(modifier) {
        Label("Destination")
        Text(d.label(), color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        note?.let { Text(it, color = Palette.muted, fontSize = 13.sp) }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Go", Palette.accent, Palette.onAccent) { Controls.navigateTo(d) }
            BigButton(if (state.places.isFavourite(d)) "★" else "☆") { Controls.toggleFavourite(d) }
            BigButton("Clear") { Glance.setDestination(null, null) }
        }
    }
}

/** Speed with the road's limit beside it; turns red when over. */
@Composable
fun SpeedBadge(speedKmh: Double?, limitKmh: Int?, modifier: Modifier = Modifier, big: Dp = 0.dp) {
    val over = limitKmh != null && speedKmh != null && speedKmh > limitKmh + 3
    Row(
        modifier.clip(RoundedCornerShape(18.dp)).background(if (over) Palette.bad else Palette.panel).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(speedKmh?.roundToInt()?.toString() ?: "–", color = if (over) Color.White else Palette.text, fontSize = 46.sp, fontWeight = FontWeight.Bold)
            Text("km/h", color = if (over) Color.White else Palette.muted, fontSize = 13.sp)
        }
        if (limitKmh != null) {
            Spacer(Modifier.width(10.dp))
            LimitSign(limitKmh)
        }
    }
}

/** A round speed-limit sign. */
@Composable
fun LimitSign(limitKmh: Int, size: Dp = 56.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Color.White).border(size * 0.1f, Color(0xFFD32F2F), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(limitKmh.toString(), color = Color.Black, fontSize = (size.value * 0.38f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun CameraAlert(state: GlanceState, modifier: Modifier = Modifier) {
    val m = state.cameraAheadM ?: return
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(Palette.warn).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(22.dp)) {
            drawRoundRect(Color.Black, size = this.size.copy(height = this.size.height * 0.7f))
            drawCircle(Color.White, this.size.minDimension * 0.2f, center.copy(y = this.size.height * 0.35f))
        }
        Spacer(Modifier.width(8.dp))
        Text("Speed camera in ${(m / 10) * 10} m", color = Color.Black, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}
