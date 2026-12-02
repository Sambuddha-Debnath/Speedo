package com.speedo.car.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.BuildConfig
import com.speedo.car.Diagnostics
import com.speedo.car.GlanceState
import com.speedo.car.Health
import com.speedo.car.Launcher
import com.speedo.car.Prefs

@Composable
fun SettingsScreen(state: GlanceState, onRequestPermissions: () -> Unit) {
    val context = LocalContext.current
    var home by remember { mutableStateOf(Launcher.isHomeEnabled(context)) }
    var autostart by remember { mutableStateOf(Prefs.autostart(context)) }
    var openOnPower by remember { mutableStateOf(Prefs.openOnPower(context)) }
    var voice by remember { mutableStateOf(Prefs.voice(context)) }
    var dayNight by remember { mutableStateOf(Prefs.dayNight(context)) }
    Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                Label("Look")
                Text("Style", color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    for ((key, name) in Styles.names) {
                        val on = state.style == key
                        BigButton(key, if (on) Palette.accent else Palette.panel2, if (on) Palette.onAccent else Palette.text, Modifier.weight(1f)) {
                            Prefs.setStyle(context, key)
                            Health.applyLook(context)
                        }
                    }
                }
                Text(Styles.names.entries.joinToString(" · ") { "${it.key} ${it.value}" }, color = Palette.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                Text("Day and night (Auto follows sunset and sunrise)", color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    for ((key, name) in listOf("auto" to "Auto", "day" to "Day", "night" to "Night")) {
                        val on = dayNight == key
                        BigButton(name, if (on) Palette.accent else Palette.panel2, if (on) Palette.onAccent else Palette.text, Modifier.weight(1f)) {
                            dayNight = key
                            Prefs.setDayNight(context, key)
                            Health.applyLook(context)
                        }
                    }
                }
                Toggle("Use Speedo as the home screen", "The Home button then returns to Speedo. Pick Speedo in the list that opens.", home) {
                    home = it
                    Launcher.setHomeEnabled(context, it)
                }
            }
            Panel(Modifier.fillMaxWidth()) {
                Label("Driving")
                Toggle("Voice guidance", "Spoken turn instructions through the car speakers.", voice) {
                    voice = it
                    Prefs.setVoice(context, it)
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                Label("Zero-touch start")
                Toggle("Open when the car powers the phone", "Speedo comes to the front when charging starts.", openOnPower) {
                    openOnPower = it
                    Prefs.setOpenOnPower(context, it)
                }
                Toggle("Start with the phone", "Starts the iPhone link when the phone boots.", autostart) {
                    autostart = it
                    Prefs.setAutostart(context, it)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                    BigButton(if (Launcher.canDrawOverlays(context)) "Can open itself ✓" else "Allow opening itself") { Launcher.askDrawOverlays(context) }
                    BigButton(if (Launcher.ignoringBatteryOptimisation(context)) "Background ✓" else "Allow background") { Launcher.askBatteryExemption(context) }
                }
                BigButton("Grant permissions", modifier = Modifier.padding(top = 6.dp), onClick = onRequestPermissions)
            }
            Panel(Modifier.fillMaxWidth()) {
                Label("Diagnostics")
                Text("Battery ${state.batteryTempC?.let { "%.0f °C".format(it) } ?: "–"} · Speedo dims the screen above ${HOT_C.toInt()} °C.", color = Palette.muted, fontSize = 14.sp)
                BigButton("Share diagnostics report", modifier = Modifier.padding(top = 6.dp)) { Diagnostics.share(context) }
            }
            Panel(Modifier.fillMaxWidth()) {
                Label("About")
                Text("Speedo Car ${BuildConfig.VERSION_NAME}", color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(NOTICES, color = Palette.muted, fontSize = 12.sp)
                BigButton("App info", modifier = Modifier.padding(top = 6.dp)) { Launcher.openAppSettings(context) }
            }
        }
    }
}

/** Licence notices for everything Speedo builds on. */
const val NOTICES = """Speedo Car is free software: GPL-3.0-or-later.
• Widget board, launcher and service ideas adapted from DiPlay (GPL-3.0).
• Map © OpenStreetMap contributors (ODbL). Tiles by OpenFreeMap. Rendered with MapLibre Native (BSD-2-Clause).
• Routing: OSRM (BSD-2-Clause) on FOSSGIS and Project OSRM servers.
• Search: Photon by Komoot (Apache-2.0), OpenStreetMap data.
• Speed limits and cameras: OpenStreetMap via the Overpass API.
• AndroidX, Jetpack Compose and Kotlin (Apache-2.0).
• ANCS and AMS are Apple's published Bluetooth accessory services. Speedo does not use CarPlay."""

@Composable
private fun Toggle(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Palette.muted, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = Palette.accent))
    }
}
