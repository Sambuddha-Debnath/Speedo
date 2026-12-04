package com.speedo.car.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Controls
import com.speedo.car.Glance
import com.speedo.car.GlanceState
import com.speedo.car.nav.NavState
import com.speedo.core.Destination
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Home: a dash column (clock, speed and limit, tiles or the next turn, music ribbon) beside a
 * map that nothing covers. Double-tap the map or the turn card for a full-screen map.
 */
@Composable
fun HomeScreen(state: GlanceState) {
    val map = rememberMapHolder()
    var toast by remember { mutableStateOf<String?>(null) }
    val toggleFull: () -> Unit = { if (HomeSetup.doubleTapMap) Ui.fullMap = !Ui.fullMap }
    LaunchedEffect(HomeSetup.doubleTapMap) { map.onDoubleTap(if (HomeSetup.doubleTapMap) toggleFull else null) }
    LaunchedEffect(toast) { if (toast != null) { kotlinx.coroutines.delay(2500); toast = null } }

    val mapArea: @Composable (Modifier) -> Unit = { m -> Box(
            (if (Ui.fullMap) m else m.padding(top = 8.dp, bottom = 8.dp, end = 8.dp))
                .clip(RoundedCornerShape(if (Ui.fullMap) 0.dp else 18.dp)),
        ) {
            val nav = state.nav
            MapPanel(map, state.destination, Modifier.fillMaxSize(), route = nav?.route?.geometry, guiding = nav != null, night = state.night,
                alternatives = nav?.takeIf { it.chosen >= 0 && (it.progress?.alongM ?: 0.0) < 1_500 }?.let { n -> n.options.filterIndexed { i, _ -> i != n.chosen }.map { it.route.geometry } })
            Column(Modifier.align(Alignment.TopStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (Ui.fullMap) MapPill("Back", Icon.CHEVRON_LEFT, { Ui.fullMap = false })
                if (nav == null) {
                    val d = state.destination
                    if (d == null) MapPill("Where to?", Icon.SEARCH, { Ui.openSearch() }) else DestinationPill(d)
                }
            }
            if (nav != null) MapGlassButton(Icon.CLOSE, { Controls.stopNavigation() }, Modifier.align(Alignment.TopEnd).padding(12.dp))
            Column(Modifier.align(Alignment.BottomEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (nav != null) MapGlassButton(Icon.OVERVIEW, { map.toggleOverview() })
                if (com.speedo.car.ai.AiSetup.enabled) MapGlassButton(Icon.MIC, { com.speedo.car.ai.Assistant.toggle() })
                MapGlassButton(Icon.LOCATE, { map.recenter() })
                if (HomeSetup.savePin) MapGlassButton(Icon.PIN_PLUS, {
                    toast = Controls.saveHere()?.let { "Saved: ${it.label()}" } ?: "No GPS fix yet"
                })
            }
            if (Ui.fullMap) FullMapSpeed(state, Modifier.align(Alignment.BottomStart).padding(12.dp))
            toast?.let {
                Text(
                    it, color = Palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(14.dp).widthIn(max = 360.dp)
                        .clip(RoundedCornerShape(20.dp)).background(Palette.panel).padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
            if (HomeSetup.editing) EditPanel(state, Modifier.fillMaxSize())
        } }
    SplitRow("home", showLeft = !Ui.fullMap,
        left = { m ->
            androidx.compose.foundation.layout.BoxWithConstraints(m.padding(start = 4.dp, top = 8.dp, bottom = 8.dp)) {
                if (maxWidth < 240.dp) EssentialsDash(state, Modifier.fillMaxSize(), toggleFull)
                else Dash(state, Modifier.fillMaxSize(), toggleFull)
            }
        },
        right = { m -> mapArea(m) },
    )
}

/**
 * The dash at its narrowest: only what matters at a glance. Navigating: the next turn, speed with
 * the limit, and arrival. Otherwise: speed, limit and the road. A ringing call still shows.
 */
@Composable
private fun EssentialsDash(state: GlanceState, modifier: Modifier, onDoubleTapTurn: () -> Unit) {
    val nav = state.nav
    val call = state.call?.takeIf { IphoneSetup.callsOnHome }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (call != null) { CallCard(call, Modifier.fillMaxWidth().weight(1f)); return@Column }
        val route = nav?.route
        val p = nav?.progress
        val step = if (route != null && p != null) route.steps.getOrNull(p.nextStep) else null
        if (nav != null && step != null) {
            Column(
                Modifier.fillMaxWidth().weight(1.3f).clip(RoundedCornerShape(20.dp)).background(Palette.accent)
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onDoubleTapTurn() }) }.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                ManeuverArrow(step.kind, Palette.onAccent, 52.dp)
                Text(com.speedo.core.Instructions.shortDistance(p?.distanceToNextM ?: step.distanceM), color = Palette.onAccent, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(step.instruction, color = Palette.onAccent, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)).background(Palette.panel).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text(Units.speed(state.vehicle.speedKmh), color = Palette.text, fontSize = 50.sp, fontWeight = FontWeight.Bold, lineHeight = 50.sp)
            Text(Units.speedUnit, color = Palette.muted, fontSize = 13.sp)
            state.speedLimitKmh?.let { Spacer(Modifier.height(6.dp)); LimitSign(Units.limit(it), 54.dp) }
        }
        if (nav != null) {
            val arrival = nav.arrivalAtMillis ?: nav.progress?.remainingS?.let { System.currentTimeMillis() + (it * 1000).toLong() }
            Row(
                Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp)).background(Palette.panel),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                Text(arrival?.let { Units.clock(it) } ?: "–", color = Palette.good, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                nav.progress?.remainingM?.let { Text("  " + com.speedo.core.Instructions.shortDistance(it), color = Palette.muted, fontSize = 13.sp) }
            }
        } else {
            state.roadName?.let { Text(it, color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp)) }
        }
    }
}

/** The dash column. While navigating it holds the turn and arrival; otherwise the tiles. */
@Composable
private fun Dash(state: GlanceState, modifier: Modifier, onDoubleTapTurn: () -> Unit) {
    val nav = state.nav
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (HomeSetup.ribbonTop) Ribbon(state.nowPlaying, state.link)
        ClockRow(nav)
        val call = state.call?.takeIf { IphoneSetup.callsOnHome }
        val banner = state.banner?.takeIf { IphoneSetup.allowed(it) }
        val moving = (state.vehicle.speedKmh ?: 0.0) > 5
        if (nav != null) {
            TurnCard(nav, Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures(onDoubleTap = { onDoubleTapTurn() }) }, compact = true)
            // A ringing call needs the room for its buttons; speed and arrival come back after.
            if (call == null) NavSpeedRow(state, nav)
        } else {
            SpeedRow(state)
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                call != null -> CallCard(call, Modifier.fillMaxSize())
                banner != null -> NoticeCard(banner, moving, Modifier.fillMaxSize()) { Glance.clearBanner(banner.uid) }
                else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val camera = HomeSetup.cameraBanner && state.cameraAheadM != null
                    if (camera) CameraAlert(state, Modifier.fillMaxWidth())
                    // At the start of a route, the other routes to choose from (like the big apps); then the tiles.
                    val choosing = nav != null && nav.options.size > 1 && nav.chosen >= 0 && (nav.progress?.alongM ?: 0.0) < 1_500
                    if (choosing && !camera && nav != null) RouteChoices(nav)
                    // While navigating there is room for the camera alert or the tiles, not both.
                    else if (nav == null || !camera) TileGrid(state, if (nav != null) 2 else if (HomeSetup.fourTiles) 4 else 2)
                }
            }
        }
        if (!HomeSetup.ribbonTop) Ribbon(state.nowPlaying, state.link)
    }
}

/** The routes offered at the start: time, distance and tolls; tap one to follow it. */
@Composable
private fun RouteChoices(nav: NavState) {
    val fastest = nav.options.first().route.durationS
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        nav.options.forEachIndexed { i, o ->
            val on = i == nav.chosen
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) Palette.accent else Palette.panel)
                    .clickable { Controls.navigator.choose(i) }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val fg = if (on) Palette.onAccent else Palette.text
                Text("${(o.route.durationS / 60).toInt()} min", color = fg, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(
                    listOfNotNull(
                        com.speedo.core.Instructions.shortDistance(o.route.distanceM),
                        if (i == 0) "fastest" else "+${((o.route.durationS - fastest) / 60).toInt().coerceAtLeast(0)} min",
                        if (o.tolls) "toll" else null,
                    ).joinToString(" · "),
                    color = if (on) Palette.onAccent else Palette.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ClockRow(nav: NavState?) {
    val now = rememberNow(10_000)
    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(Units.clock(now), color = Palette.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(now)), color = Palette.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (nav != null) {
            IconButton(if (nav.muted) Icon.SPEAKER_OFF else Icon.SPEAKER, { Controls.setVoiceMuted(!nav.muted) }, size = 40.dp, background = Palette.panel)
        } else {
            val ctx = LocalContext.current
            IconButton(if (HomeSetup.editing) Icon.CHECK else Icon.PENCIL, {
                if (HomeSetup.editing) HomeSetup.save(ctx)
                HomeSetup.editing = !HomeSetup.editing
            }, size = 40.dp, background = if (HomeSetup.editing) Palette.accent else Palette.panel, tint = if (HomeSetup.editing) Palette.onAccent else Palette.text)
        }
    }
}

/** Amber a little over the limit, red well over it. */
private fun speedColors(speed: Double?, limit: Int?): Pair<Color, Color> {
    val over = AlertSetup.over(speed, limit) ?: return Palette.panel to Palette.text
    return if (over > 10) Palette.bad to Color.White else Palette.warn to Color(0xFF1A1200)
}

@Composable
private fun SpeedBox(speed: Double?, limit: Int?, size: Dp) {
    val (bg, fg) = speedColors(speed, limit)
    val shape = if (HomeSetup.circleSpeed) CircleShape else RoundedCornerShape(size * 0.22f)
    Column(
        Modifier.size(size).clip(shape).background(bg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(Units.speed(speed), color = fg, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold, lineHeight = (size.value * 0.44f).sp)
        Text(Units.speedUnit, color = if (fg == Palette.text) Palette.muted else fg, fontSize = 12.sp)
    }
}

@Composable
private fun SpeedRow(state: GlanceState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SpeedBox(state.vehicle.speedKmh, state.speedLimitKmh, 92.dp)
        Spacer(Modifier.width(12.dp))
        state.speedLimitKmh?.let { LimitSign(Units.limit(it), 62.dp); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(
                state.roadName?.let { "On $it" } ?: if (state.speedLimitKmh == null) "Limit unknown here" else "Road limit",
                color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(if (state.speedLimitKmh == null) "Map data has none" else "From map data", color = Palette.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun NavSpeedRow(state: GlanceState, nav: NavState) {
    val p = nav.progress
    val remainingM = p?.remainingM ?: nav.route?.distanceM
    val remainingS = p?.remainingS ?: nav.route?.durationS
    val arrival = nav.arrivalAtMillis ?: remainingS?.let { System.currentTimeMillis() + (it * 1000).toLong() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SpeedBox(state.vehicle.speedKmh, state.speedLimitKmh, 70.dp)
        Spacer(Modifier.width(8.dp))
        state.speedLimitKmh?.let { LimitSign(Units.limit(it), 48.dp); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text(arrival?.let { Units.clock(it) } ?: "–", color = Palette.good, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(remainingS?.let { "${(it / 60).toInt().coerceAtLeast(1)} min" }, remainingM?.let { com.speedo.core.Instructions.shortDistance(it) }).joinToString(" · "),
                color = Palette.muted, fontSize = 13.sp,
            )
        }
    }
}

/** Two or four tiles; while editing, tapping a tile picks the slot to fill. */
@Composable
private fun ColumnScope.TileGrid(state: GlanceState, count: Int) {
    val tiles = HomeSetup.tiles
    val rows = if (count == 4) listOf(0 to 1, 2 to 3) else listOf(0 to 1)
    for ((a, b) in rows) {
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TileBox(tiles[a], state, a, Modifier.weight(1f).fillMaxHeight(), big = rows.size == 1)
            TileBox(tiles[b], state, b, Modifier.weight(1f).fillMaxHeight(), big = rows.size == 1)
        }
    }
}

@Composable
private fun TileBox(tile: Tile, state: GlanceState, slot: Int, modifier: Modifier, big: Boolean = false) {
    val editing = HomeSetup.editing
    val picked = editing && HomeSetup.editSlot == slot
    val (value, unit) = tile.value(state)
    // The value shrinks to the tile's height, so it is never cut off (it was, while navigating).
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
    val room = maxHeight.value - 16f - 18f
    val valueSize = minOf(if (big) 36f else 26f, room * 0.78f).coerceAtLeast(14f)
    Column(
        Modifier.fillMaxSize()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.panel)
            .then(if (editing) Modifier.border(2.dp, if (picked) Palette.accent else Palette.line, RoundedCornerShape(16.dp)) else Modifier)
            .then(if (editing) Modifier.clickable { HomeSetup.editSlot = slot } else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(tile.label, color = if (picked) Palette.accent else Palette.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = Palette.text, fontSize = valueSize.sp, lineHeight = (valueSize * 1.1f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (unit.isNotEmpty()) Text(" $unit", color = Palette.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp), maxLines = 1)
        }
    }
    }
}

@Composable
private fun EditChoice(label: String, options: List<String>, selected: String, modifier: Modifier, onSelect: (String) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Palette.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Segmented(options, selected, onSelect)
    }
}

/** A chosen but not started destination: its name, Go, and clear. */
@Composable
private fun DestinationPill(d: Destination) {
    Row(
        Modifier.widthIn(max = 380.dp).height(48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (Palette.colors.dark) Color(0xD9111416) else Color(0xEBFFFFFF)).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SvgIcon(Icon.PIN, Palette.accent, 18.dp)
        Text(d.label(), color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Text(
            "Go", color = Palette.onAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Palette.accent).clickable { Controls.navigateTo(d) }.padding(horizontal = 18.dp, vertical = 10.dp),
        )
        IconButton(Icon.CLOSE, { Glance.setDestination(null, null) }, size = 40.dp)
    }
}

/** Speed and limit on the full-screen map, since the dash is hidden. */
@Composable
private fun FullMapSpeed(state: GlanceState, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SpeedBox(state.vehicle.speedKmh, state.speedLimitKmh, 64.dp)
        state.speedLimitKmh?.let { LimitSign(Units.limit(it), 48.dp) }
    }
}

/** Edit mode: layout switches and the list of readings for the picked tile. Covers the map only while editing. */
@Composable
private fun EditPanel(state: GlanceState, modifier: Modifier) {
    val ctx = LocalContext.current
    Column(modifier.background(Palette.bg).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Edit Home", color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Tap a tile on the left, then pick what it shows", color = Palette.muted, fontSize = 13.sp)
            }
            Text("Reset", color = Palette.muted, fontSize = 15.sp, modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable { HomeSetup.reset() }.padding(12.dp))
            Text(
                "Done", color = Palette.onAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Palette.accent)
                    .clickable { HomeSetup.save(ctx); HomeSetup.editing = false }.padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EditChoice("Tiles", listOf("2", "4"), if (HomeSetup.fourTiles) "4" else "2", Modifier.weight(1f)) { HomeSetup.fourTiles = it == "4" }
            EditChoice("Speed", listOf("Square", "Circle"), if (HomeSetup.circleSpeed) "Circle" else "Square", Modifier.weight(1f)) { HomeSetup.circleSpeed = it == "Circle" }
            EditChoice("Music", listOf("Top", "Bottom"), if (HomeSetup.ribbonTop) "Top" else "Bottom", Modifier.weight(1f)) { HomeSetup.ribbonTop = it == "Top" }
        }
        val obd = state.vehicle.rpm != null || state.vehicle.coolantC != null
        for (row in Tile.entries.chunked(4)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in row) {
                    val current = HomeSetup.tiles.getOrNull(HomeSetup.editSlot) == t
                    val enabled = !t.obd || obd
                    Column(
                        Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (current) Palette.accent else Palette.panel)
                            .then(if (enabled) Modifier.clickable { HomeSetup.setTile(HomeSetup.editSlot, t) } else Modifier)
                            .padding(horizontal = 10.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(t.label, color = if (current) Palette.onAccent else if (enabled) Palette.text else Palette.muted, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        if (!enabled) Text("Needs OBD", color = Palette.muted, fontSize = 11.sp)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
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
