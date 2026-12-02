package com.speedo.car.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
    HOME("Home"), CAR("Car"), DASH("Dash"), TRIPS("Trips"), PLACES("Places"), IPHONE("iPhone"), SETTINGS("Settings")
}

/** Which screen is showing and whether "Where to?" is open. Intents can change these too. */
object Ui {
    var screen by mutableStateOf(Screen.HOME)
    var searchOpen by mutableStateOf(false)
    var searchQuery by mutableStateOf("")

    fun openSearch(query: String = "") {
        searchQuery = query
        searchOpen = true
    }
}

@Composable
fun SpeedoRoot(widgets: WidgetBoard, onRequestPermissions: () -> Unit) {
    val state by Glance.state.collectAsState()
    Row(Modifier.fillMaxSize().background(Palette.bg)) {
        Rail(Ui.screen, linkColor(state.link), state.demo) { Ui.screen = it; Ui.searchOpen = false }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Crossfade(Ui.screen, label = "screen") { screen ->
                when (screen) {
                    Screen.HOME -> HomeScreen(state)
                    Screen.CAR -> CarScreen(state)
                    Screen.DASH -> DashScreen(state, widgets)
                    Screen.TRIPS -> TripsScreen(state)
                    Screen.PLACES -> PlacesScreen(state)
                    Screen.IPHONE -> IphoneScreen(state, onRequestPermissions)
                    Screen.SETTINGS -> SettingsScreen(state, onRequestPermissions)
                }
            }
            AnimatedVisibility(Ui.searchOpen, enter = fadeIn() + slideInVertically { it / 6 }, exit = fadeOut() + slideOutVertically { it / 6 }) {
                SearchPanel(state, Ui.searchQuery) { Ui.searchOpen = false }
            }
            val call = state.call
            val banner = state.banner
            if (call != null) {
                CallBanner(call, Modifier.align(Alignment.TopCenter).padding(12.dp))
            } else if (banner != null) {
                NotificationBanner(banner, Modifier.align(Alignment.TopCenter).padding(12.dp))
            }
            state.batteryTempC?.takeIf { it >= HOT_C }?.let {
                Text(
                    "Phone is hot (${it.toInt()} °C): screen dimmed. Shade it or point the AC vent at it.",
                    color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp).clip(RoundedCornerShape(10.dp)).background(Palette.warn).padding(8.dp),
                )
            }
        }
    }
}

/** Battery temperature at which Speedo warns and dims. */
const val HOT_C = 45f

@Composable
private fun Rail(current: Screen, linkDot: Color, demo: Boolean, onSelect: (Screen) -> Unit) {
    val now = rememberNow(10_000)
    Column(
        Modifier.width(92.dp).fillMaxHeight().background(Palette.bg).padding(vertical = 6.dp, horizontal = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)), color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (demo) Text("DEMO DATA", color = Palette.warn, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        for (s in Screen.entries) {
            val selected = s == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Palette.panel2 else Palette.bg)
                    .clickable { onSelect(s) }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(s.label, color = if (selected) Palette.accent else Palette.muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (s == Screen.IPHONE) {
                    Spacer(Modifier.width(4.dp))
                    StatusDot(linkDot, 8.dp)
                }
            }
        }
    }
}
