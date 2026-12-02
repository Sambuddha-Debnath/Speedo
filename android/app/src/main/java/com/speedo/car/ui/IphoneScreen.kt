package com.speedo.car.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Glance
import com.speedo.car.GlanceState
import com.speedo.car.Launcher
import com.speedo.car.SpeedoPermissions
import com.speedo.car.dest.DestinationServer
import com.speedo.car.link.LinkService

/** The iPhone link: a QR code to send places, the link status, notifications, setup and the log. */
@Composable
fun IphoneScreen(state: GlanceState, onRequestPermissions: () -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf("notifications") }
    val log by Glance.log.collectAsState()
    Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Scan to send places.
        Panel(Modifier.weight(0.9f).fillMaxHeight(), padding = 16.dp) {
            Label("Send places from the iPhone")
            val address = state.network.address
            if (address != null) {
                val url = "http://$address:${DestinationServer.PORT}"
                Row(Modifier.weight(1f).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    QrCode(url, Modifier.fillMaxHeight())
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Scan with the iPhone camera", color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("It opens the Send to Speedo page. Type a place, tap the right match, and the route starts here.", color = Palette.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
                        Text("Tip: Share → Add to Home Screen on the iPhone keeps it one tap away.", color = Palette.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                Text(url, color = Palette.muted, fontSize = 13.sp)
            } else {
                Spacer(Modifier.height(10.dp))
                Text("Join the iPhone's hotspot (or the same Wi-Fi as the iPhone) and a QR code appears here.", color = Palette.text, fontSize = 17.sp)
                Spacer(Modifier.height(10.dp))
                BigButton("Wi-Fi settings") { Launcher.openWifiSettings(context) }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel(Modifier.fillMaxWidth(), padding = 14.dp) {
                val n = state.network
                StatusLine(linkColor(state.link), "Bluetooth: " + state.link.phase.name.lowercase().replaceFirstChar { it.uppercase() })
                Text(
                    "Calls and notifications: " + (if (state.link.ancs) "yes" else "no") + "    Music: " + (if (state.link.ams) "yes" else "no"),
                    color = Palette.muted, fontSize = 14.sp, modifier = Modifier.padding(start = 20.dp, top = 2.dp),
                )
                Spacer(Modifier.height(8.dp))
                StatusLine(
                    if (n.internet) Palette.good else if (n.wifi) Palette.warn else Palette.bad,
                    when {
                        n.onIphoneHotspot -> "Wi-Fi: iPhone hotspot" + if (n.internet) ", internet OK" else ", no internet yet"
                        n.wifi -> "Wi-Fi: connected" + if (n.internet) ", internet OK" else ""
                        else -> "Wi-Fi: not connected"
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                    if (!SpeedoPermissions.hasBluetooth(context) || !SpeedoPermissions.hasLocation(context)) {
                        BigButton("Permissions", Palette.accent, Palette.onAccent, onClick = onRequestPermissions)
                    }
                    BigButton("Restart link") { LinkService.refresh(context) }
                    BigButton("Bluetooth") { Launcher.openBluetoothSettings(context) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((key, name) in listOf("notifications" to "Notifications", "setup" to "Setup", "log" to "Log")) {
                    BigButton(name, if (tab == key) Palette.accent else Palette.panel2, if (tab == key) Palette.onAccent else Palette.text, Modifier.weight(1f)) { tab = key }
                }
            }
            Panel(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    tab == "log" -> LazyColumn { items(log) { Text(it, color = Palette.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace) } }
                    tab == "setup" -> Column(Modifier.verticalScroll(rememberScrollState())) {
                        Steps(
                            "iPhone: Settings → Personal Hotspot → turn on Allow Others to Join.",
                            "This phone: join the iPhone's hotspot in Wi-Fi settings.",
                            "iPhone: Settings → Bluetooth. Under Other Devices, tap this phone's name.",
                            "Tap Pair on both phones, then Allow when the iPhone asks to share notifications.",
                            "Scan the QR code to send places. Open its Setup link for Siri and the share button.",
                        )
                    }
                    state.notifications.isEmpty() -> Text("Nothing yet. New iPhone notifications appear here and as a banner.", color = Palette.muted, fontSize = 15.sp)
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.notifications, key = { it.uid }) { n ->
                            Column {
                                Text(n.appName + (if (n.subtitle.isNotBlank()) " · ${n.subtitle}" else ""), color = Palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                if (n.title.isNotBlank()) Text(n.title, color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (n.message.isNotBlank()) Text(n.message, color = Palette.muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                HorizontalDivider(color = Palette.line, modifier = Modifier.padding(top = 8.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(color: androidx.compose.ui.graphics.Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(color, 12.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Steps(vararg steps: String) {
    steps.forEachIndexed { i, s ->
        Row(Modifier.padding(top = 6.dp)) {
            Text("${i + 1}.", color = Palette.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp))
            Text(s, color = Palette.text, fontSize = 15.sp)
        }
    }
}
