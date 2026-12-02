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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Glance
import com.speedo.car.WidgetBoard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Screen(val label: String) { HOME("Home"), CAR("Car"), DASH("Dash"), IPHONE("iPhone"), SETTINGS("Settings") }

@Composable
fun SpeedoRoot(widgets: WidgetBoard, onRequestPermissions: () -> Unit) {
    val state by Glance.state.collectAsState()
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    Row(Modifier.fillMaxSize().background(Palette.bg)) {
        Rail(screen, state.link.let(::linkColor)) { screen = it }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            when (screen) {
                Screen.HOME -> HomeScreen(state)
                Screen.CAR -> CarScreen(state)
                Screen.DASH -> DashScreen(state, widgets)
                Screen.IPHONE -> IphoneScreen(state, onRequestPermissions)
                Screen.SETTINGS -> SettingsScreen(onRequestPermissions)
            }
            val call = state.call
            val banner = state.banner
            if (call != null) {
                CallBanner(call, Modifier.align(Alignment.TopCenter).padding(12.dp))
            } else if (banner != null) {
                NotificationBanner(banner, Modifier.align(Alignment.TopCenter).padding(12.dp))
            }
        }
    }
}

@Composable
private fun Rail(current: Screen, linkDot: androidx.compose.ui.graphics.Color, onSelect: (Screen) -> Unit) {
    val now = rememberNow(10_000)
    Column(
        Modifier.width(96.dp).fillMaxHeight().background(Palette.bg).padding(vertical = 10.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)), color = Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        for (s in Screen.entries) {
            val selected = s == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) Palette.panel2 else Palette.bg)
                    .clickable { onSelect(s) }
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(s.label, color = if (selected) Palette.text else Palette.muted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (s == Screen.IPHONE) {
                    Spacer(Modifier.width(5.dp))
                    StatusDot(linkDot, 8.dp)
                }
            }
        }
    }
}
