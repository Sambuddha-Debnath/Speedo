package com.speedo.car.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.GlanceState
import com.speedo.car.dest.DestinationIntake
import com.speedo.core.Destination

/** Home, Work, favourites and recent places: one tap to go, one tap to save. */
@Composable
fun PlacesScreen(state: GlanceState) {
    val p = state.places
    val current = state.destination
    Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SavedSlot("Home", p.home, current, onSet = { Controls.setHome(it) })
            SavedSlot("Work", p.work, current, onSet = { Controls.setWork(it) })
            Panel(Modifier.fillMaxWidth()) {
                Label("Saying it")
                Text("From the iPhone: \"Hey Siri, take me home\" or the Send to Speedo share button. On the Realme: Where to?, or share a place from Google Maps.", color = Palette.muted, fontSize = 14.sp)
            }
            BigButton("Where to?", Palette.accent, Palette.onAccent, Modifier.fillMaxWidth()) { Ui.openSearch() }
        }
        Column(Modifier.weight(1.3f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label("Favourites (${p.favourites.size})")
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (p.favourites.isEmpty()) item { Text("Tap ☆ on any place to keep it here.", color = Palette.muted, fontSize = 15.sp) }
                items(p.favourites) { d -> PlaceRow(d, state) { DestinationIntake.start(d, "Places") } }
                item { Label("Recent", modifier = Modifier.padding(top = 8.dp)) }
                items(p.recents) { d -> PlaceRow(d, state) { DestinationIntake.start(d, "Places") } }
            }
        }
    }
}

@Composable
private fun SavedSlot(name: String, d: Destination?, current: Destination?, onSet: (Destination) -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(name)
                Text(d?.label() ?: "Not set", color = if (d == null) Palette.muted else Palette.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (d != null) BigButton("Go", Palette.accent, Palette.onAccent) { DestinationIntake.start(d, name) }
        }
        if (current != null) {
            BigButton("Set to ${current.label()}", modifier = Modifier.padding(top = 6.dp).fillMaxWidth()) { onSet(current) }
        }
    }
}
