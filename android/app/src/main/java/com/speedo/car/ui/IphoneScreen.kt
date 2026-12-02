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

/** The iPhone link: status, setup steps, recent notifications and the log. */
@Composable
fun IphoneScreen(state: GlanceState, onRequestPermissions: () -> Unit) {
    val context = LocalContext.current
    var showLog by remember { mutableStateOf(false) }
    val log by Glance.log.collectAsState()
    Row(Modifier.fillMaxSize().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1.15f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(linkColor(state.link), 12.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Bluetooth: " + state.link.phase.name.lowercase().replaceFirstChar { it.uppercase() }, color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Text(state.link.detail, color = Palette.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(6.dp))
                Text(
                    "Calls & notifications: " + (if (state.link.ancs) "yes" else "no") + "   ·   Music: " + (if (state.link.ams) "yes" else "no"),
                    color = Palette.muted, fontSize = 14.sp,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!SpeedoPermissions.hasBluetooth(context) || !SpeedoPermissions.hasLocation(context)) {
                        BigButton("Grant permissions", Palette.accent, onClick = onRequestPermissions)
                    }
                    BigButton("Restart link") { LinkService.refresh(context) }
                    BigButton("Bluetooth settings") { Launcher.openBluetoothSettings(context) }
                }
            }
            Panel(Modifier.fillMaxWidth()) {
                val n = state.network
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(if (n.onIphoneHotspot && n.internet) Palette.good else if (n.wifi) Palette.warn else Palette.bad, 12.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            n.onIphoneHotspot -> "Wi-Fi: iPhone hotspot" + if (n.internet) ", internet OK" else ", no internet yet"
                            n.wifi -> "Wi-Fi: connected (not the iPhone hotspot?)"
                            else -> "Wi-Fi: not connected"
                        },
                        color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    )
                }
                val address = n.address
                if (address != null) {
                    Text("Send destinations from the iPhone's Safari:", color = Palette.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                    Text("http://$address:${DestinationServer.PORT}", color = Palette.accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                BigButton("Wi-Fi settings") { Launcher.openWifiSettings(context) }
            }
            Panel(Modifier.fillMaxWidth()) {
                Label("First-time setup")
                Steps(
                    "On the iPhone: Settings → Personal Hotspot → turn on Allow Others to Join.",
                    "On this phone: join the iPhone's hotspot in Wi-Fi settings.",
                    "On the iPhone: Settings → Bluetooth. Under Other Devices, tap this phone's name.",
                    "Tap Pair on both phones, then Allow when the iPhone asks to share notifications.",
                    "Play a song on the iPhone: it shows up on Home and Dash.",
                )
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(if (showLog) "Link log" else "iPhone notifications")
                Spacer(Modifier.weight(1f))
                BigButton(if (showLog) "Notifications" else "Log") { showLog = !showLog }
            }
            Panel(Modifier.weight(1f).fillMaxWidth()) {
                if (showLog) {
                    LazyColumn { items(log) { Text(it, color = Palette.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace) } }
                } else if (state.notifications.isEmpty()) {
                    Text("Nothing yet. New iPhone notifications appear here and as a banner.", color = Palette.muted, fontSize = 15.sp)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
private fun Steps(vararg steps: String) {
    steps.forEachIndexed { i, s ->
        Row(Modifier.padding(top = 6.dp)) {
            Text("${i + 1}.", color = Palette.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp))
            Text(s, color = Palette.text, fontSize = 15.sp)
        }
    }
}
