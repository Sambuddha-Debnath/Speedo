package com.speedo.car.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Glance
import com.speedo.car.WidgetBoard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Screen(val label: String) {
    HOME("Home"), LOCATION("Location"), OBD("OBD"), TRIPS("Trips"), PLACES("Places"), IPHONE("Phone"), SETTINGS("Settings")
}

/** Which screen is showing and whether "Where to?" is open. Intents can change these too. */
object Ui {
    var screen by mutableStateOf(Screen.HOME)
    var searchOpen by mutableStateOf(false)
    var searchQuery by mutableStateOf("")

    /** The tab menu stays hidden behind the arrow on the left edge until asked for. */
    var menuOpen by mutableStateOf(false)

    /** Home's map fills the screen (double-tap); Back returns the dash. */
    var fullMap by mutableStateOf(false)

    fun openSearch(query: String = "") {
        searchQuery = query
        searchOpen = true
    }
}

@Composable
fun SpeedoRoot(widgets: WidgetBoard, onRequestPermissions: () -> Unit) {
    val state by Glance.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as? android.app.Activity
    val hot = (state.batteryTempC ?: 0f) >= HOT_C
    // Brightness: the Display setting, dimmed when the phone is hot.
    androidx.compose.runtime.LaunchedEffect(DisplaySetup.brightness, hot) {
        activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = if (hot) 0.25f else DisplaySetup.brightness } }
    }
    androidx.compose.runtime.LaunchedEffect(StartSetup.keepScreenOn) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        activity?.window?.let { if (StartSetup.keepScreenOn) it.addFlags(flag) else it.clearFlags(flag) }
    }
    androidx.compose.runtime.LaunchedEffect(Ui.screen) { com.speedo.car.Prefs.setStr(context, "start_last_screen", Ui.screen.name) }
    // The phone's own font size is ignored: a bigger system font cut off button labels on the Realme.
    // Speedo's Settings → Display → Large text is the one size control.
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, if (DisplaySetup.largeText) 1.15f else 1f),
    ) {
    Box(Modifier.fillMaxSize().background(Palette.bg)) {
    Row(Modifier.fillMaxSize()) {
        if (StartSetup.menuAlways) {
            Rail(Ui.screen, linkColor(state.link), state.demo) { Ui.screen = it; Ui.searchOpen = false }
        } else {
            MenuTab(linkColor(state.link)) { Ui.menuOpen = true }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Crossfade(Ui.screen, label = "screen") { screen ->
                when (screen) {
                    Screen.HOME -> HomeScreen(state)
                    Screen.LOCATION -> LocationScreen(state)
                    Screen.OBD -> ObdScreen(state)
                    Screen.TRIPS -> TripsScreen(state)
                    Screen.PLACES -> PlacesScreen(state)
                    Screen.IPHONE -> IphoneScreen(state, onRequestPermissions)
                    Screen.SETTINGS -> SettingsScreen(state, onRequestPermissions)
                }
            }
            androidx.compose.animation.AnimatedVisibility(visible = Ui.searchOpen, enter = fadeIn() + slideInVertically { it / 6 }, exit = fadeOut() + slideOutVertically { it / 6 }) {
                SearchPanel(state, Ui.searchQuery) { Ui.searchOpen = false }
            }
            val call = state.call
            val banner = state.banner?.takeIf { IphoneSetup.allowed(it) }
            androidx.compose.runtime.LaunchedEffect(banner?.uid) {
                if (banner != null && IphoneSetup.messageMode == "Read aloud") com.speedo.car.ai.Assistant.readIncoming(banner) { com.speedo.car.Controls.readAloud(banner) }
            }
            if (Ui.screen == Screen.HOME) {
                // Home shows calls and messages in its dash, never over the map.
            } else if (call != null) {
                CallBanner(call, Modifier.align(Alignment.TopCenter).padding(12.dp))
            } else if (banner != null && Ui.screen != Screen.IPHONE) {
                NotificationBanner(banner, Modifier.align(Alignment.TopCenter).padding(12.dp))
            }
            // Connection and battery notices: a short pill at the top, green when something came back.
            androidx.compose.animation.AnimatedVisibility(
                visible = state.notice != null,
                enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = if (call != null || (banner != null && Ui.screen != Screen.HOME)) 96.dp else 10.dp),
            ) {
                val n = state.notice ?: return@AnimatedVisibility
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(if (n.good) Color(0xFF1E8E4E) else Color(0xFF3A2A00))
                        .border(1.dp, if (n.good) Color(0xFF3DDC84) else Color(0xFFF5B400), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SvgIcon(if (n.good) Icon.CHECK else Icon.WARN, if (n.good) Color.White else Color(0xFFF5B400), 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(n.text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            AssistantOverlay(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp))
            state.batteryTempC?.takeIf { it >= HOT_C }?.let {
                Text(
                    "Phone is hot (${it.toInt()} °C): screen dimmed. Shade it or point the AC vent at it.",
                    color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp).clip(RoundedCornerShape(10.dp)).background(Palette.warn).padding(8.dp),
                )
            }
        }
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = Ui.menuOpen,
        enter = fadeIn() + androidx.compose.animation.slideInHorizontally { -it },
        exit = fadeOut() + androidx.compose.animation.slideOutHorizontally { -it },
    ) {
        Row(Modifier.fillMaxSize()) {
            Rail(Ui.screen, linkColor(state.link), state.demo) { Ui.screen = it; Ui.searchOpen = false; Ui.menuOpen = false }
            Box(Modifier.weight(1f).fillMaxHeight().background(Color(0x66000000)).clickable { Ui.menuOpen = false })
        }
    }
    }
    }
}

/** Battery temperature at which Speedo warns and dims. */
const val HOT_C = 45f

/** The arrow tab on the left edge that opens the tab menu. */
@Composable
private fun MenuTab(linkDot: Color, onOpen: () -> Unit) {
    Box(Modifier.width(28.dp).fillMaxHeight().clickable(onClick = onOpen), contentAlignment = Alignment.Center) {
        Box(
            Modifier.width(22.dp).height(64.dp).clip(RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp)).background(Palette.panel),
            contentAlignment = Alignment.Center,
        ) { SvgIcon(Icon.CHEVRON_RIGHT, Palette.muted, 16.dp, strokeWidth = 2.4f) }
        Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp)) { StatusDot(linkDot, 8.dp) }
    }
}

@Composable
private fun Rail(current: Screen, linkDot: Color, demo: Boolean, onSelect: (Screen) -> Unit) {
    val now = rememberNow(10_000)
    Column(
        Modifier.width(120.dp).fillMaxHeight().background(Palette.panel).padding(vertical = 8.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(Units.clock(now), color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (demo) Text("DEMO DATA", color = Palette.warn, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        for (s in Screen.entries) {
            val selected = s == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Palette.panel2 else Palette.panel)
                    .clickable { onSelect(s) }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(s.label, color = if (selected) Palette.accent else Palette.muted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (s == Screen.IPHONE) {
                    Spacer(Modifier.width(4.dp))
                    StatusDot(linkDot, 8.dp)
                }
            }
        }
    }
}
