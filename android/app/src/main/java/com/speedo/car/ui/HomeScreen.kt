package com.speedo.car.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Glance
import com.speedo.car.GlanceState
import com.speedo.car.Launcher
import com.speedo.core.Destination
import kotlin.math.roundToInt

/** Screen 1: full map, destination, speed and now playing. */
@Composable
fun HomeScreen(state: GlanceState) {
    val map = rememberMapHolder()
    Box(Modifier.fillMaxSize()) {
        MapPanel(map, state.destination, Modifier.fillMaxSize())
        state.destination?.let { DestinationCard(it, state.destinationNote, Modifier.align(Alignment.TopStart).padding(12.dp).widthIn(max = 380.dp)) }
        BigButton("Recenter", Palette.panel, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) { map.recenter() }
        SpeedBadge(state.vehicle.speedKmh, Modifier.align(Alignment.BottomStart).padding(12.dp))
        NowPlayingCard(state.nowPlaying, state.link, Modifier.align(Alignment.BottomEnd).padding(12.dp).widthIn(max = 380.dp), compact = true)
    }
}

@Composable
fun DestinationCard(d: Destination, note: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Panel(modifier) {
        Label("Destination")
        Text(d.label(), color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        note?.let { Text(it, color = Palette.muted, fontSize = 13.sp) }
        Spacer(Modifier.height(10.dp))
        Row {
            BigButton("Navigate", Palette.accent, Color.White) { Launcher.navigateWithGoogleMaps(context, d) }
            Spacer(Modifier.width(8.dp))
            BigButton("Clear") { Glance.setDestination(null, null) }
        }
        Text("Turn-by-turn opens in Google Maps until Speedo's own lands.", color = Palette.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun SpeedBadge(speedKmh: Double?, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(speedKmh?.roundToInt()?.toString() ?: "–", color = Palette.text, fontSize = 48.sp, fontWeight = FontWeight.Bold)
        Text("km/h", color = Palette.muted, fontSize = 13.sp)
    }
}
