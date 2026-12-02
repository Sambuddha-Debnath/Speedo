package com.speedo.car.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.GlanceState
import com.speedo.car.dest.DestinationIntake
import com.speedo.car.dest.DestinationResolver
import com.speedo.core.Destination
import com.speedo.core.GpsVehicleEstimator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/** Speed above which typing is locked, like CarPlay's keyboard lockout. */
const val TYPING_LOCK_KMH = 10.0

/** "Where to?": saved places one tap away, and Photon search on the Realme. */
@Composable
fun SearchPanel(state: GlanceState, initialQuery: String = "", onClose: () -> Unit) {
    var query by remember { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<Destination>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val moving = (state.vehicle.speedKmh ?: 0.0) > TYPING_LOCK_KMH
    val near = state.gps

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 3) {
            results = emptyList(); error = null
            return@LaunchedEffect
        }
        delay(450)
        busy = true
        val r = withContext(Dispatchers.IO) { runCatching { DestinationResolver.searchMany(q, near, 8) } }
        busy = false
        r.onSuccess { results = it; error = if (it.isEmpty()) "No places found" else null }
            .onFailure { error = "Search needs the internet (${it.message})" }
    }

    fun go(d: Destination) {
        DestinationIntake.start(d, "search")
        onClose()
    }

    Column(Modifier.fillMaxSize().background(Palette.bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Where to?", color = Palette.text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            BigButton("Close", onClick = onClose)
        }
        val places = state.places
        val chips = buildList {
            add(Triple("Home", places.home, true))
            add(Triple("Work", places.work, true))
            places.favourites.forEach { add(Triple("★ " + it.label(), it, false)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, d, fixed) in chips) {
                if (d == null && fixed) {
                    BigButton("$label: not set", Palette.panel, Palette.muted) {}
                } else if (d != null) {
                    BigButton(label, Palette.accent, Palette.onAccent) { go(d) }
                }
            }
        }
        if (moving) {
            Panel(Modifier.fillMaxWidth()) {
                Text("Typing is off while driving", color = Palette.warn, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Pick a saved or recent place, send one from the iPhone, or share one from Google Maps.", color = Palette.muted, fontSize = 15.sp)
            }
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search a place or address", color = Palette.muted, fontSize = 20.sp) },
                singleLine = true,
                textStyle = TextStyle(color = Palette.text, fontSize = 22.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { results.firstOrNull()?.let(::go) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Palette.accent, unfocusedBorderColor = Palette.line, cursorColor = Palette.accent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val list = if (query.trim().length >= 3 && !moving) results else places.recents
        Row {
            Label(if (list === places.recents) "Recent" else if (busy) "Searching…" else "Results")
            error?.takeIf { list !== places.recents }?.let { Spacer(Modifier.width(10.dp)); Label(it, Palette.warn) }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list) { d -> PlaceRow(d, state, onGo = { go(d) }) }
        }
    }
}

@Composable
fun PlaceRow(d: Destination, state: GlanceState, onGo: () -> Unit) {
    val fav = state.places.isFavourite(d)
    val km = state.gps?.let { GpsVehicleEstimator.haversineKm(it.lat, it.lon, d.lat, d.lon) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.panel)
            .clickable(onClick = onGo)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(d.label(), color = Palette.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            km?.let { Text(String.format(Locale.US, "%.1f km away", it), color = Palette.muted, fontSize = 13.sp) }
        }
        BigButton(if (fav) "★" else "☆", Palette.panel2, if (fav) Palette.warn else Palette.muted) { Controls.toggleFavourite(d) }
    }
}
