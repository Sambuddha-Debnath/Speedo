package com.speedo.car.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.speedo.car.Launcher
import com.speedo.car.Prefs

@Composable
fun SettingsScreen(onRequestPermissions: () -> Unit) {
    val context = LocalContext.current
    var home by remember { mutableStateOf(Launcher.isHomeEnabled(context)) }
    var autostart by remember { mutableStateOf(Prefs.autostart(context)) }
    Column(
        Modifier.fillMaxSize().padding(10.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Panel(Modifier.fillMaxWidth()) {
            Label("Connection")
            Toggle("Start with the phone", "Starts the iPhone link when the phone boots.", autostart) {
                autostart = it
                Prefs.setAutostart(context, it)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                BigButton("Grant permissions", onClick = onRequestPermissions)
                BigButton(if (Launcher.ignoringBatteryOptimisation(context)) "Battery: unrestricted ✓" else "Allow running in background") {
                    Launcher.askBatteryExemption(context)
                }
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Label("Display")
            Toggle("Use Speedo as the home screen", "The Home button then returns to Speedo. Pick Speedo in the list that opens.", home) {
                home = it
                Launcher.setHomeEnabled(context, it)
            }
            Text("Style: neutral placeholder. Your chosen UI option (A, B or C) replaces it later.", color = Palette.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        }
        Panel(Modifier.fillMaxWidth()) {
            Label("About")
            Text("Speedo Car ${BuildConfig.VERSION_NAME}", color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("GPL-3.0-or-later. Launcher, widget board and service ideas adapted from DiPlay (GPL-3.0). Map © OpenStreetMap contributors, tiles by OpenFreeMap. Search by Photon.", color = Palette.muted, fontSize = 13.sp)
            Spacer(Modifier.padding(2.dp))
            BigButton("App info") { Launcher.openAppSettings(context) }
        }
    }
}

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
