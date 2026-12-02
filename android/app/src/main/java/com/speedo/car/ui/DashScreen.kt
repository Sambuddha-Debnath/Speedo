package com.speedo.car.ui

import android.widget.ScrollView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.speedo.car.GlanceState
import com.speedo.car.WidgetBoard
import java.util.Locale
import kotlin.math.roundToInt

/** Screen 3: thirds. Map / key car numbers / widgets and music. */
@Composable
fun DashScreen(state: GlanceState, widgets: WidgetBoard) {
    val map = rememberMapHolder()
    var editing by remember { mutableStateOf(widgets.editing) }
    Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Third 1: map with the next turn and arrival time.
        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp))) {
            val nav = state.nav
            MapPanel(map, state.destination, Modifier.fillMaxSize(), route = nav?.route?.geometry, guiding = nav != null, night = state.night)
            if (nav != null) {
                TurnCard(nav, Modifier.align(Alignment.TopStart).padding(8.dp).fillMaxWidth(), compact = true)
                EtaBar(nav, Modifier.align(Alignment.BottomStart).padding(8.dp).fillMaxWidth(), compact = true)
            } else {
                state.destination?.let {
                    Panel(Modifier.align(Alignment.TopStart).padding(8.dp).widthIn(max = 260.dp), padding = 10.dp) {
                        Label("Going to")
                        Text(it.label(), color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                BigButton("Where to?", Palette.accent, Palette.onAccent, Modifier.align(Alignment.BottomStart).padding(8.dp)) { Ui.openSearch() }
            }
        }
        // Third 2: key car numbers (GPS now, OBD later).
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val v = state.vehicle
            Panel(Modifier.weight(1.4f).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Speed")
                    Spacer(Modifier.weight(1f))
                    state.speedLimitKmh?.let { LimitSign(it, 44.dp) }
                }
                Spacer(Modifier.weight(1f))
                val over = state.speedLimitKmh != null && (v.speedKmh ?: 0.0) > state.speedLimitKmh + 3
                Text(v.speedKmh?.roundToInt()?.toString() ?: "–", color = if (over) Palette.bad else Palette.text, fontSize = 64.sp, fontWeight = FontWeight.Bold)
                Text("km/h", color = Palette.muted, fontSize = 13.sp)
                CameraAlert(state)
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mini("Accel", v.accelMps2?.let { String.format(Locale.US, "%.1f", it) } ?: "–", "m/s²", Modifier.weight(1f))
                Mini("Grade", v.gradePct?.let { String.format(Locale.US, "%.1f", it) } ?: "–", "%", Modifier.weight(1f))
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mini("Trip", String.format(Locale.US, "%.1f", v.trip.distanceKm), "km", Modifier.weight(1f))
                Mini("Pitch/Roll", "${v.pitchDeg?.roundToInt() ?: "–"}°/${v.rollDeg?.roundToInt() ?: "–"}°", "", Modifier.weight(1f))
            }
        }
        // Third 3: music and any Android widgets (Spotify, weather...).
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NowPlayingCard(state.nowPlaying, state.link, Modifier.fillMaxWidth(), compact = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Widgets")
                Spacer(Modifier.weight(1f))
                BigButton(if (editing) "Done" else "Edit") {
                    widgets.editing = !widgets.editing
                    editing = widgets.editing
                }
                Spacer(Modifier.width(6.dp))
                BigButton("Add") { widgets.pick() }
            }
            AndroidView(
                factory = { ctx -> ScrollView(ctx).apply { addView(widgets.detach()) } },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun Mini(title: String, value: String, unit: String, modifier: Modifier) {
    Panel(modifier.fillMaxHeight(), padding = 10.dp) {
        Label(title, size = 11.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = Palette.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        if (unit.isNotEmpty()) Text(unit, color = Palette.muted, fontSize = 11.sp)
    }
}
