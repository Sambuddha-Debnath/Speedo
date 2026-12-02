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
import kotlin.math.roundToInt

/** Screen 1: full map with Speedo's turn-by-turn, speed, limit and now playing. */
@Composable
fun HomeScreen(state: GlanceState) {
    val map = rememberMapHolder()
    val nav = state.nav
    Box(Modifier.fillMaxSize()) {
        MapPanel(map, state.destination, Modifier.fillMaxSize(), route = nav?.route?.geometry, guiding = nav != null, night = state.night)
        Column(Modifier.align(Alignment.TopStart).padding(12.dp).widthIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                nav != null -> TurnCard(nav)
                state.destination != null -> DestinationCard(state.destination, state.destinationNote, state)
                else -> BigButton("Where to?", Palette.accent, Palette.onAccent, Modifier.widthIn(min = 220.dp)) { Ui.openSearch() }
            }
        }
        Row(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (nav != null) BigButton("Search", Palette.panel) { Ui.openSearch() }
            BigButton("Recenter", Palette.panel) { map.recenter() }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CameraAlert(state)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpeedBadge(state.vehicle.speedKmh, state.speedLimitKmh)
                if (nav != null) EtaBar(nav, Modifier.widthIn(max = 300.dp), compact = true)
            }
        }
        NowPlayingCard(state.nowPlaying, state.link, Modifier.align(Alignment.BottomEnd).padding(12.dp).widthIn(max = 310.dp), compact = true)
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
