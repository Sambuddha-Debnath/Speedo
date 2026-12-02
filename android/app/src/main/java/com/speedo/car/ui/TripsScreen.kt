package com.speedo.car.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.GlanceState
import com.speedo.car.trips.TripSummary
import com.speedo.car.trips.Trips
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

fun scoreColor(score: Int?): Color = when {
    score == null -> Palette.muted
    score >= 80 -> Palette.good
    score >= 60 -> Palette.warn
    else -> Palette.bad
}

/** Saved drives: list on the left, the chosen one replayed on the map with its score. */
@Composable
fun TripsScreen(state: GlanceState) {
    val trips by Trips.list.collectAsState()
    var selected by remember { mutableStateOf<TripSummary?>(null) }
    val chosen = selected ?: trips.firstOrNull()
    val map = rememberMapHolder()
    val context = LocalContext.current
    Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(0.9f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label("Trips (${trips.size})")
            if (trips.isEmpty()) {
                Panel(Modifier.fillMaxWidth()) {
                    Text("No trips yet", color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Speedo records every drive by itself and scores it when you stop for 3 minutes or tap New trip on the Car screen.", color = Palette.muted, fontSize = 14.sp)
                }
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(trips, key = { it.id }) { t ->
                    val on = t.id == chosen?.id
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(if (on) Palette.panel2 else Palette.panel)
                            .clickable { selected = t }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(t.title, color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(String.format(Locale.US, "%.1f km · %.0f min", t.distanceKm, t.movingMin) + (t.to?.let { " · to $it" } ?: ""), color = Palette.muted, fontSize = 13.sp, maxLines = 1)
                        }
                        Text(t.safety?.toString() ?: "–", color = scoreColor(t.safety), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Column(Modifier.weight(1.6f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp))) {
                MapPanel(map, null, Modifier.fillMaxSize(), night = state.night)
            }
            LaunchedEffect(chosen?.id) {
                val pts = chosen?.let { withContext(Dispatchers.IO) { Trips.trackPoints(it.id) } }
                map.showTrack(pts)
            }
            if (chosen != null) TripDetail(chosen, onShare = { Trips.share(context, chosen, it) }, onDelete = { Trips.delete(chosen.id); selected = null })
        }
    }
}

@Composable
private fun TripDetail(t: TripSummary, onShare: (String) -> Unit, onDelete: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), padding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Driver score")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(t.safety?.toString() ?: "–", color = scoreColor(t.safety), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text(t.safetyLabel, color = Palette.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Label("Control")
                Text(t.control?.toString() ?: "–", color = scoreColor(t.control), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1.4f)) {
                Text(String.format(Locale.US, "%.1f km, avg %.0f, top %.0f km/h", t.distanceKm, t.avgKmh, t.maxKmh), color = Palette.text, fontSize = 14.sp)
                Text("Braking ${t.harshBraking} · Accel ${t.harshAccel} · Corners ${t.corners}", color = Palette.muted, fontSize = 13.sp)
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BigButton("GPX") { onShare("gpx") }
            BigButton("CSV") { onShare("csv") }
            BigButton("CSV, places blurred") { onShare("csv-blurred") }
            Spacer(Modifier.weight(1f))
            BigButton("Delete", Palette.panel2, Palette.bad, onClick = onDelete)
        }
    }
}
