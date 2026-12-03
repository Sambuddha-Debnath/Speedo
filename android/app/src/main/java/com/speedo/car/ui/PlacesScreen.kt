package com.speedo.car.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.GlanceState
import com.speedo.car.Prefs
import com.speedo.car.dest.DestinationIntake
import com.speedo.car.dest.DestinationResolver
import com.speedo.car.trips.TripSummary
import com.speedo.car.trips.Trips
import com.speedo.core.Destination
import com.speedo.core.FoundPlace
import com.speedo.core.LatLon
import com.speedo.core.PlaceFinder
import com.speedo.core.Stop
import com.speedo.core.TripInsight
import com.speedo.core.TripInsights
import com.speedo.core.TripSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

/** Places choices from Settings → Places; kept every drive. */
object PlacesSetup {
    val sorts = listOf("Often", "Near", "A–Z")
    var suggest by mutableStateOf(true)
    var findAfter by mutableStateOf(2)
    var sortBy by mutableStateOf("Often")
    /** A place sent from the iPhone waits for Go (true) or starts the route at once. */
    var askFirst by mutableStateOf(true)
    /** Spots found from trips that you said are not a place. */
    var dismissed by mutableStateOf<List<LatLon>>(emptyList())

    fun load(c: Context) {
        suggest = Prefs.bool(c, "places_suggest", true)
        findAfter = Prefs.int(c, "places_find_after", 2)
        sortBy = Prefs.str(c, "places_sort", "Often").takeIf { it in sorts } ?: "Often"
        askFirst = Prefs.bool(c, "places_ask_first", true)
        dismissed = Prefs.str(c, "places_dismissed", "").split(';').mapNotNull { p ->
            val (a, b) = p.split(',').takeIf { it.size == 2 } ?: return@mapNotNull null
            LatLon(a.toDoubleOrNull() ?: return@mapNotNull null, b.toDoubleOrNull() ?: return@mapNotNull null)
        }
    }

    fun save(c: Context) {
        Prefs.setBool(c, "places_suggest", suggest)
        Prefs.setInt(c, "places_find_after", findAfter)
        Prefs.setStr(c, "places_sort", sortBy)
        Prefs.setBool(c, "places_ask_first", askFirst)
        Prefs.setStr(c, "places_dismissed", dismissed.joinToString(";") { "${it.lat},${it.lon}" })
    }

    fun reset() {
        suggest = true; findAfter = 2; sortBy = "Often"; askFirst = true
    }
}

private object PlacesUi {
    var picked by mutableStateOf<FoundPlace?>(null)
    /** Area names for found spots, looked up once each. */
    val areas = mutableStateMapOf<String, String>()
}

private fun key(p: LatLon) = String.format(Locale.US, "%.3f,%.3f", p.lat, p.lon)

private fun hourOf(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY)

/** Every start and end of the saved drives. */
private fun stopsOf(trips: List<TripSummary>, insights: Map<Long, TripInsight>): List<Stop> = trips.flatMap { t ->
    val i = insights[t.id] ?: return@flatMap emptyList()
    listOfNotNull(i.start?.let { Stop(it, t.startMillis, ended = false) }, i.end?.let { Stop(it, t.endMillis, ended = true) })
}

/** "You usually leave Work now": where drives from here, around this hour, usually go. */
private data class Suggestion(val from: String, val to: Destination, val minutes: Double?)

private fun suggestion(state: GlanceState, trips: List<TripSummary>, insights: Map<Long, TripInsight>): Suggestion? {
    val gps = state.gps ?: return null
    val here = TripInsights.placeName(LatLon(gps.lat, gps.lon), state.places) ?: return null
    val now = hourOf(System.currentTimeMillis())
    val matches = trips.mapNotNull { t ->
        val i = insights[t.id] ?: return@mapNotNull null
        val from = TripInsights.placeName(i.start, state.places)
        val to = TripInsights.placeName(i.end, state.places)
        val dh = abs(hourOf(t.startMillis) - now).let { minOf(it, 24 - it) }
        if (from == here && to != null && to != here && dh <= 2) to to i.totalMin else null
    }
    val best = matches.groupBy { it.first }.maxByOrNull { it.value.size } ?: return null
    val p = state.places
    val dest = when (best.key) {
        "Home" -> p.home
        "Office" -> p.work
        else -> p.favourites.firstOrNull { it.label() == best.key }
    } ?: return null
    val mins = best.value.map { it.second }.sorted()
    return Suggestion(here, dest, mins[mins.size / 2])
}

/** Home, Work, favourites, places sent from the iPhone and spots found from your drives. */
@Composable
fun PlacesScreen(state: GlanceState) {
    val trips by Trips.list.collectAsState()
    val insights by Trips.insights.collectAsState()
    val p = state.places
    val stops = remember(trips, insights) { stopsOf(trips, insights) }
    val known = remember(p, PlacesSetup.dismissed) {
        listOfNotNull(p.home, p.work).map { LatLon(it.lat, it.lon) } + p.favourites.map { LatLon(it.lat, it.lon) } + PlacesSetup.dismissed
    }
    val found = remember(stops, known, PlacesSetup.findAfter) { PlaceFinder.find(stops, known, PlacesSetup.findAfter, hourOf = ::hourOf) }
    LaunchedEffect(found) {
        for (f in found.take(6)) {
            val k = key(f.at)
            if (PlacesUi.areas[k] == null) withContext(Dispatchers.IO) { DestinationResolver.areaName(f.at.lat, f.at.lon) }?.let { PlacesUi.areas[k] = it }
        }
    }
    val here = state.gps?.let { LatLon(it.lat, it.lon) }
    val picked = PlacesUi.picked?.takeIf { pk -> found.any { key(it.at) == key(pk.at) } }

    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.width(340.dp).fillMaxHeight().padding(start = 4.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (HomeSetup.ribbonTop) Ribbon(state.nowPlaying, state.link)
            if (PlacesSetup.suggest) suggestion(state, trips, insights)?.let { SuggestionCard(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SlotCard("Home", Icon.HOUSE, Palette.good, p.home, here, Modifier.weight(1f))
                SlotCard("Work", Icon.BRIEFCASE, Palette.warn, p.work, here, Modifier.weight(1f))
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        SectionLabel("FAVOURITES", Modifier.weight(1f))
                        Segmented(PlacesSetup.sorts, PlacesSetup.sortBy, { PlacesSetup.sortBy = it })
                    }
                }
                val favs = when (PlacesSetup.sortBy) {
                    "Near" -> p.favourites.sortedBy { d -> here?.let { PlaceFinder.distanceKm(it, LatLon(d.lat, d.lon)) } ?: 0.0 }
                    "A–Z" -> p.favourites.sortedBy { it.label().lowercase() }
                    else -> p.favourites.sortedByDescending { PlaceFinder.visits(LatLon(it.lat, it.lon), stops) }
                }
                if (favs.isEmpty()) item { Hint("Save a spot with the pin on Home, or name a place found from your drives.") }
                items(favs, key = { "f" + key(LatLon(it.lat, it.lon)) }) { d -> SavedRow(d, here, Icon.STAR) }
                val recents = p.recents.filterNot { r -> p.isFavourite(r) }.take(4)
                if (recents.isNotEmpty()) {
                    item { SectionLabel("RECENT AND FROM YOUR IPHONE", Modifier.padding(top = 6.dp)) }
                    items(recents, key = { "r" + key(LatLon(it.lat, it.lon)) }) { d -> SavedRow(d, here, Icon.CLOCK) }
                }
                if (found.isNotEmpty()) {
                    item { SectionLabel("FOUND FROM YOUR TRIPS · NAME THEM", Modifier.padding(top = 6.dp)) }
                    items(found.take(6), key = { "x" + key(it.at) }) { f -> FoundRow(f, picked?.let { key(it.at) == key(f.at) } == true) }
                }
            }
            if (!HomeSetup.ribbonTop) Ribbon(state.nowPlaying, state.link)
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (picked != null) {
                FoundDetail(picked, state, here, Modifier.fillMaxWidth().weight(1f))
            } else {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(Palette.panel)) {
                    PlacesOverview(state, trips, found, here, Modifier.fillMaxSize())
                    MapPill("Where to?", Icon.SEARCH, { Ui.openSearch() }, Modifier.align(Alignment.TopStart).padding(12.dp))
                    Row(
                        Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(12.dp)).background(Palette.bg.copy(alpha = 0.85f)).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(Palette.text))
                        Text("Saved", color = Palette.text, fontSize = 12.sp)
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(10.dp).clip(CircleShape).border(1.5.dp, Palette.text, CircleShape))
                        Text("Found from your trips", color = Palette.text, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text, color = Palette.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = modifier.padding(start = 6.dp))

@Composable
private fun Hint(text: String) = Text(text, color = Palette.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))

private fun away(here: LatLon?, d: Destination): String? = here?.let {
    val km = PlaceFinder.distanceKm(it, LatLon(d.lat, d.lon))
    if (km < 0.4) "You're here" else "%.1f km away".format(Locale.US, km)
}

@Composable
private fun SuggestionCard(s: Suggestion) {
    val arrive = s.minutes?.let { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(System.currentTimeMillis() + (it * 60_000).toLong())) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.text).clickable { DestinationIntake.start(s.to, "Places") }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("YOU USUALLY LEAVE ${s.from.uppercase()} NOW", color = Palette.bg.copy(alpha = 0.7f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(s.to.label() + (s.minutes?.let { " · ${it.roundToInt()} min" } ?: ""), color = Palette.bg, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            arrive?.let { Text("Usually arrive about $it", color = Palette.bg.copy(alpha = 0.7f), fontSize = 13.sp) }
        }
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Palette.bg.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            SvgIcon(Icon.NAV_ARROW, Palette.bg, 22.dp, fill = true)
        }
    }
}

@Composable
private fun SlotCard(name: String, icon: String, tint: Color, d: Destination?, here: LatLon?, modifier: Modifier) {
    Column(
        modifier.height(66.dp).clip(RoundedCornerShape(16.dp)).background(Palette.panel)
            .clickable(enabled = d != null) { d?.let { DestinationIntake.start(it, name) } }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SvgIcon(icon, tint, 18.dp)
            Spacer(Modifier.width(6.dp))
            Text(name, color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Text(if (d == null) "Set in Settings → Places" else away(here, d) ?: d.label(), color = Palette.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SavedRow(d: Destination, here: LatLon?, icon: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.panel).padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(Palette.panel2), contentAlignment = Alignment.Center) { SvgIcon(icon, Palette.text, 16.dp) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(d.label(), color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            away(here, d)?.let { Text(it, color = Palette.muted, fontSize = 12.sp) }
        }
        Text(
            "Go", color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Palette.panel2).clickable { DestinationIntake.start(d, "Places") }.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

private fun foundTitle(f: FoundPlace) = PlacesUi.areas[key(f.at)]?.let { "Near $it" } ?: String.format(Locale.US, "Spot at %.3f, %.3f", f.at.lat, f.at.lon)

private fun foundDetail(f: FoundPlace): String {
    val what = when {
        f.started > 0 && f.ended > 0 -> "${f.visits} drives started or ended here"
        f.started > 0 -> "${f.started} drive${if (f.started == 1) "" else "s"} started here"
        else -> "${f.ended} drive${if (f.ended == 1) "" else "s"} ended here"
    }
    return "$what, ${f.partOfDay}"
}

@Composable
private fun FoundRow(f: FoundPlace, selected: Boolean) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (selected) Palette.warn.copy(alpha = 0.12f) else Palette.panel)
            .then(if (selected) Modifier.border(2.dp, Palette.warn, RoundedCornerShape(16.dp)) else Modifier)
            .clickable { PlacesUi.picked = if (selected) null else f }
            .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(30.dp)) {
            drawCircle(Palette.colors.warn, size.minDimension / 2 - 2.dp.toPx(), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(foundTitle(f), color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(foundDetail(f), color = Palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            "Name it", color = Palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, Palette.line, RoundedCornerShape(12.dp)).clickable { PlacesUi.picked = f }.padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
}

/** A found spot on the real map, with quick names, Go now and Not a place. */
@Composable
private fun FoundDetail(f: FoundPlace, state: GlanceState, here: LatLon?, modifier: Modifier) {
    val context = LocalContext.current
    val map = rememberMapHolder()
    var typing by remember(f) { mutableStateOf(false) }
    var typed by remember(f) { mutableStateOf("") }
    val parked = (state.vehicle.speedKmh ?: 0.0) < 5
    val title = foundTitle(f)
    fun save(name: String) {
        val d = Destination(f.at.lat, f.at.lon, name)
        Controls.updatePlaces { if (it.isFavourite(d)) it else it.toggleFavourite(d) }
        PlacesUi.picked = null
    }
    Box(modifier.clip(RoundedCornerShape(18.dp))) {
        MapPanel(map, Destination(f.at.lat, f.at.lon, title), Modifier.fillMaxSize(), night = state.night)
        Column(Modifier.align(Alignment.TopStart).padding(12.dp).clip(RoundedCornerShape(14.dp)).background(Palette.panel.copy(alpha = 0.95f)).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(title, color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                String.format(Locale.US, "%.3f, %.3f", f.at.lat, f.at.lon) + (here?.let { " · %.1f km from here".format(Locale.US, PlaceFinder.distanceKm(it, f.at)) } ?: ""),
                color = Palette.muted, fontSize = 12.sp,
            )
        }
        MapGlassButton(Icon.CLOSE, { PlacesUi.picked = null }, Modifier.align(Alignment.TopEnd).padding(12.dp))
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Save as", color = Palette.text, fontSize = 15.sp, modifier = Modifier.padding(end = 4.dp))
            if (typing) {
                BasicTextField(
                    typed, { typed = it }, singleLine = true,
                    textStyle = TextStyle(color = Palette.text, fontSize = 16.sp), cursorBrush = SolidColor(Palette.accent),
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Palette.panel2).padding(12.dp),
                )
                Chip("Save", filled = true, enabled = typed.isNotBlank()) { save(typed.trim()) }
            } else {
                for (n in listOf("Gym", "Friend", "Shop")) Chip(n, filled = n == "Gym") { save(n) }
                Chip(if (parked) "Type" else "Type · when parked", enabled = parked, icon = Icon.PENCIL) { typing = true }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f))
            Chip("Go now") { DestinationIntake.start(Destination(f.at.lat, f.at.lon, title), "Places") }
            Chip("Not a place", muted = true) {
                PlacesSetup.dismissed = PlacesSetup.dismissed + f.at
                PlacesSetup.save(context)
                PlacesUi.picked = null
            }
        }
    }
}

@Composable
private fun Chip(text: String, filled: Boolean = false, enabled: Boolean = true, muted: Boolean = false, icon: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.height(44.dp).clip(RoundedCornerShape(22.dp))
            .background(if (filled) Palette.text else Color.Transparent)
            .border(1.dp, if (filled) Palette.text else Palette.line, RoundedCornerShape(22.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { SvgIcon(it, Palette.muted, 14.dp); Spacer(Modifier.width(6.dp)) }
        Text(text, color = if (filled) Palette.bg else if (muted || !enabled) Palette.muted else Palette.text, fontSize = 15.sp, fontWeight = if (filled) FontWeight.Bold else FontWeight.Medium)
    }
}

/** Saved places and found spots on a plain grid, with your latest drive as a faint line. */
@Composable
private fun PlacesOverview(state: GlanceState, trips: List<TripSummary>, found: List<FoundPlace>, here: LatLon?, modifier: Modifier) {
    val c = Palette.colors
    val p = state.places
    var track by remember { mutableStateOf<List<TripSample>>(emptyList()) }
    val latest = trips.firstOrNull()?.id
    LaunchedEffect(latest) { track = latest?.let { id -> withContext(Dispatchers.IO) { Trips.cleanTrack(id) } }.orEmpty() }
    Canvas(modifier) {
        val grid = c.line.copy(alpha = 0.5f)
        var gx = 0f
        while (gx < size.width) { drawLine(grid, Offset(gx, 0f), Offset(gx, size.height), 1f); gx += 48.dp.toPx() }
        var gy = 0f
        while (gy < size.height) { drawLine(grid, Offset(0f, gy), Offset(size.width, gy), 1f); gy += 48.dp.toPx() }
        val saved = listOfNotNull(p.home, p.work).map { LatLon(it.lat, it.lon) } + p.favourites.map { LatLon(it.lat, it.lon) }
        val all = saved + found.map { it.at } + listOfNotNull(here) + track.map { LatLon(it.lat, it.lon) }
        if (all.isEmpty()) return@Canvas
        val lat0 = all.minOf { it.lat }; val lat1 = all.maxOf { it.lat }
        val lon0 = all.minOf { it.lon }; val lon1 = all.maxOf { it.lon }
        val kx = cos(lat0 * PI / 180)
        val w = ((lon1 - lon0) * kx).coerceAtLeast(0.01)
        val h = (lat1 - lat0).coerceAtLeast(0.01)
        val pad = 56.dp.toPx()
        val scale = minOf((size.width - pad * 2) / w, (size.height - pad * 2) / h)
        val ox = (size.width - w * scale) / 2
        val oy = (size.height - h * scale) / 2
        fun pt(q: LatLon) = Offset((ox + (q.lon - lon0) * kx * scale).toFloat(), (size.height - oy - (q.lat - lat0) * scale).toFloat())
        for (i in 1 until track.size step 2) {
            val a = track[i - 1]; val b = track[i]
            drawLine(c.muted.copy(alpha = 0.35f), pt(LatLon(a.lat, a.lon)), pt(LatLon(b.lat, b.lon)), 8.dp.toPx(), StrokeCap.Round)
        }
        found.forEach { f ->
            drawCircle(c.text, 9.dp.toPx(), pt(f.at), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))))
        }
        p.favourites.forEach { d -> drawCircle(c.text, 8.dp.toPx(), pt(LatLon(d.lat, d.lon))) }
        p.home?.let { d -> drawCircle(c.good, 13.dp.toPx(), pt(LatLon(d.lat, d.lon))); drawCircle(c.bg, 5.dp.toPx(), pt(LatLon(d.lat, d.lon))) }
        p.work?.let { d -> drawCircle(c.warn, 13.dp.toPx(), pt(LatLon(d.lat, d.lon))); drawCircle(c.bg, 5.dp.toPx(), pt(LatLon(d.lat, d.lon))) }
        here?.let { drawCircle(c.accent.copy(alpha = 0.3f), 14.dp.toPx(), pt(it)); drawCircle(c.accent, 7.dp.toPx(), pt(it)) }
    }
}
