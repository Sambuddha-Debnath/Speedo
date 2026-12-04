package com.speedo.car.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.Connections
import com.speedo.car.Controls
import com.speedo.car.Glance
import com.speedo.car.GlanceState
import com.speedo.car.Launcher
import com.speedo.car.LinkPhase
import com.speedo.car.Prefs
import com.speedo.car.SpeedoPermissions
import com.speedo.car.dest.DestinationIntake
import com.speedo.car.dest.DestinationServer
import com.speedo.car.link.LinkService
import com.speedo.core.AncsCategory
import com.speedo.core.PhoneNotification
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Phone choices from Settings → Phone; kept every drive. */
object IphoneSetup {
    val messageModes = listOf("Tap to play", "Read aloud")
    val knownApps = listOf("Phone", "WhatsApp", "Messages", "Calendar", "Mail", "Telegram", "Slack", "Teams", "Gmail")

    var callsOnHome by mutableStateOf(true)
    var messageMode by mutableStateOf("Tap to play")
    /** Apps whose notifications appear in the car; empty means every app. */
    var apps by mutableStateOf(setOf("Phone", "WhatsApp", "Messages", "Calendar"))
    var quietDrive by mutableStateOf(false)
    var batteryWarn by mutableStateOf(20)

    /** Conversations muted for this drive (app + sender). */
    var mutedForDrive by mutableStateOf(setOf<String>())

    fun load(c: Context) {
        callsOnHome = Prefs.bool(c, "iphone_calls_home", true)
        messageMode = Prefs.str(c, "iphone_messages", "Tap to play").takeIf { it in messageModes } ?: "Tap to play"
        apps = Prefs.str(c, "iphone_apps", "Phone,WhatsApp,Messages,Calendar").split(',').filter { it.isNotBlank() }.toSet()
        quietDrive = Prefs.bool(c, "iphone_quiet", false)
        batteryWarn = Prefs.int(c, "iphone_battery_warn", 20)
        Connections.speak = Prefs.bool(c, "conn_speak", true)
    }

    fun save(c: Context) {
        Prefs.setBool(c, "iphone_calls_home", callsOnHome)
        Prefs.setStr(c, "iphone_messages", messageMode)
        Prefs.setStr(c, "iphone_apps", apps.joinToString(","))
        Prefs.setBool(c, "iphone_quiet", quietDrive)
        Prefs.setInt(c, "iphone_battery_warn", batteryWarn)
        Prefs.setBool(c, "conn_speak", Connections.speak)
    }

    fun reset() {
        callsOnHome = true; messageMode = "Tap to play"; apps = setOf("Phone", "WhatsApp", "Messages", "Calendar"); quietDrive = false; batteryWarn = 20; Connections.speak = true
    }

    fun sender(n: PhoneNotification) = n.appId + "|" + n.title

    /** Whether a notification should reach the car screen at all. */
    fun allowed(n: PhoneNotification): Boolean {
        val call = n.category == AncsCategory.INCOMING_CALL || n.category == AncsCategory.MISSED_CALL
        if (quietDrive && !call) return false
        if (sender(n) in mutedForDrive) return false
        return apps.isEmpty() || n.appName in apps || (call && "Phone" in apps)
    }
}

/**
 * The Phone tab. Left: both phones' batteries, then one big block per link (calls and messages,
 * music, internet, GPS), each tappable to fix it. Right: music as a block with large buttons;
 * messages, set-up and the link log open in its place.
 */
@Composable
fun IphoneScreen(state: GlanceState, onRequestPermissions: () -> Unit) {
    val context = LocalContext.current
    var page by remember { mutableStateOf("music") }
    val linked = state.link.phase == LinkPhase.CONNECTED
    val moving = (state.vehicle.speedKmh ?: 0.0) > 5
    val n = state.network
    val now = System.currentTimeMillis()
    val gpsOk = state.gps?.let { now - it.timeMillis < 12_000 } == true
    val messages = state.notifications.count { !it.preExisting && IphoneSetup.allowed(it) }
    Row(Modifier.fillMaxSize().padding(start = 4.dp, top = 8.dp, bottom = 8.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1.15f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Phone", color = Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Text(
                    (state.link.iphoneName ?: "Your iPhone") + if (linked) " · linked" else " · not linked",
                    color = Palette.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BatteryBlock("iPhone", state.iphoneBattery, false, Modifier.weight(1f))
                BatteryBlock("This phone", state.phoneBattery, state.phoneCharging, Modifier.weight(1f))
            }
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinkBlock("Calls and messages", state.link.ancs, if (state.link.ancs) (if (messages > 0) "$messages this drive" else "Connected") else "Off · tap to set up", Modifier.weight(1f)) {
                        page = if (state.link.ancs) "messages" else "setup"
                    }
                    LinkBlock("Music controls", state.link.ams, if (state.link.ams) "Connected" else "Off · tap to set up", Modifier.weight(1f)) {
                        page = if (state.link.ams) "music" else "setup"
                    }
                }
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinkBlock(
                        "Internet", n.internet,
                        if (n.internet) (if (n.onIphoneHotspot) "iPhone hotspot" else if (n.wifi) "Wi-Fi" else "Online") else "Offline · tap to fix",
                        Modifier.weight(1f),
                    ) { if (n.internet) Launcher.openWifiSettings(context) else page = "internet" }
                    LinkBlock("GPS", gpsOk, if (gpsOk) "Fix ±${state.gps?.accuracy?.toInt() ?: "–"} m" else "No fix · tap to fix", Modifier.weight(1f)) {
                        Launcher.openLocationSettings(context)
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val current = if (page == "music" && !linked && state.nowPlaying == null) "setup" else page
            when (current) {
                "music" -> {
                    MusicBlock(state.nowPlaying, state.link, Modifier.fillMaxWidth().weight(1f), big = true)
                    val sent = state.destination?.takeIf { state.destinationNote?.contains("iPhone") == true }
                    if (sent != null) SentRow(sent, state)
                }
                else -> Column(
                    Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp)).background(Palette.panel).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (current) {
                        "messages" -> DrivePage(state, moving)
                        "setup" -> SetupPage(state, onRequestPermissions)
                        "log" -> LogPage()
                        "internet" -> NoInternetCard(context, { page = "music" }, Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(if (current == "music") (if (messages > 0) "Messages · $messages" else "Messages") else "Music", Modifier.weight(1f)) {
                    page = if (current == "music") "messages" else "music"
                }
                BigButton("Set up and QR", Modifier.weight(1f), on = current == "setup") { page = if (current == "setup") "music" else "setup" }
                BigButton("Link log", Modifier.weight(0.8f), on = current == "log") { page = if (current == "log") "music" else "log" }
                if (com.speedo.car.ai.AiSetup.enabled) BigButton("Ask Speedo", Modifier.weight(0.8f)) { com.speedo.car.ai.Assistant.toggle() }
            }
        }
    }
}

@Composable
private fun SentRow(sent: com.speedo.core.Destination, state: GlanceState) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.panel).padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Sent from iPhone: " + sent.label(), color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(state.destinationNote ?: "", color = Palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (state.nav == null) {
            Text(
                "Go", color = Palette.bg, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Palette.text).clickable { DestinationIntake.start(sent, "Places") }.padding(horizontal = 18.dp, vertical = 12.dp),
            )
        }
    }
}

/** A phone's battery: big number and bar; amber at the warning level, red at 10%. */
@Composable
private fun BatteryBlock(name: String, pct: Int?, charging: Boolean, modifier: Modifier) {
    val critical = pct != null && !charging && pct <= Connections.CRITICAL_PCT
    val low = pct != null && !charging && pct <= IphoneSetup.batteryWarn
    val tone = when { critical -> Palette.bad; low -> Color(0xFFF5B400); else -> Palette.good }
    Column(
        modifier.clip(RoundedCornerShape(18.dp))
            .background(if (low) tone.copy(alpha = 0.16f) else Palette.panel)
            .then(if (low) Modifier.border(1.dp, tone, RoundedCornerShape(18.dp)) else Modifier)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            name + when { pct == null -> " · not known"; charging -> " · charging"; critical -> " · plug in now"; low -> " · charge soon"; else -> "" },
            color = if (low) tone else Palette.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(pct?.let { "$it%" } ?: "–", color = if (low) tone else Palette.text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Palette.panel2)) {
                Box(Modifier.fillMaxWidth(((pct ?: 0) / 100f).coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(tone))
            }
        }
    }
}

/** One link as a big tappable block: name on top, a coloured dot and its state below. */
@Composable
private fun LinkBlock(title: String, on: Boolean, detail: String, modifier: Modifier, onClick: () -> Unit) {
    val tone = if (on) Palette.good else Palette.bad
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(18.dp))
            .background(if (on) Palette.panel else Palette.bad.copy(alpha = 0.12f))
            .then(if (on) Modifier else Modifier.border(1.dp, Palette.bad, RoundedCornerShape(18.dp)))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2)
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(tone, 10.dp)
            Spacer(Modifier.width(8.dp))
            Text(detail, color = tone, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BigButton(text: String, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> Unit) = Box(
    modifier.fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(if (on) Palette.text else Palette.panel).clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
) { Text(text, color = if (on) Palette.bg else Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@Composable
private fun SmallButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Text(
    text, color = Palette.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
    modifier = modifier.clip(RoundedCornerShape(12.dp)).background(Palette.panel).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
)

@Composable
private fun NoInternetCard(context: Context, onLater: () -> Unit, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Palette.warn.copy(alpha = 0.12f)).border(2.dp, Palette.warn, RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SvgIcon(Icon.WIFI_OFF, Palette.warn, 18.dp)
            Spacer(Modifier.width(8.dp))
            Text("No internet for maps", color = Palette.warn, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            "Your iPhone hotspot is off or not joined. Saved maps and the speedo still work. On your iPhone, open Settings, then Personal Hotspot.",
            color = Palette.text, fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Wi-Fi settings", color = Palette.bg, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Palette.text).clickable { Launcher.openWifiSettings(context) }.padding(vertical = 12.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Text(
                "Not now", color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, Palette.line, RoundedCornerShape(14.dp)).clickable(onClick = onLater).padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

/** This drive's notifications, one row per sender. */
@Composable
private fun ColumnScope.DrivePage(state: GlanceState, moving: Boolean) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("This drive", color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(10.dp))
        if (moving) {
            Text("Message text hidden while moving", color = Palette.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        } else {
            Text(
                "Parked · full text shown", color = Palette.good, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Palette.good.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Spacer(Modifier.weight(1f))
        }
        val quiet = IphoneSetup.quietDrive
        Row(
            Modifier.height(40.dp).clip(RoundedCornerShape(12.dp)).background(if (quiet) Palette.accent else Color.Transparent)
                .border(1.dp, if (quiet) Palette.accent else Palette.line, RoundedCornerShape(12.dp))
                .clickable { IphoneSetup.quietDrive = !quiet; IphoneSetup.save(context) }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SvgIcon(Icon.BELL_OFF, if (quiet) Palette.onAccent else Palette.text, 16.dp)
            Spacer(Modifier.width(6.dp))
            Text("Quiet drive", color = if (quiet) Palette.onAccent else Palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
    val groups = state.notifications.filter { !it.preExisting && IphoneSetup.allowed(it) }.groupBy { IphoneSetup.sender(it) }.values.toList()
    if (groups.isEmpty()) {
        Text(
            if (IphoneSetup.quietDrive) "Quiet drive is on: only calls come through." else "Nothing yet. New calls and messages from your iPhone show here and on Home.",
            color = Palette.muted, fontSize = 14.sp,
        )
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(groups, key = { it.first().uid }) { g -> MessageRow(g, moving) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SvgIcon(Icon.INFO, Palette.muted, 14.dp)
        Spacer(Modifier.width(6.dp))
        Text(
            "Calls ring on your iPhone and play through its speaker or earbuds. Replies are sent from your iPhone; Speedo can read messages aloud but can't type back.",
            color = Palette.muted, fontSize = 12.sp,
        )
    }
}

@Composable
private fun MessageRow(group: List<PhoneNotification>, moving: Boolean) {
    val n = group.first()
    val call = n.category == AncsCategory.MISSED_CALL || n.category == AncsCategory.INCOMING_CALL
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(n.receivedAtMillis))
    val (badge, badgeColor) = when {
        call -> Icon.PHONE_FILL to Color(0xFFE53935)
        n.category == AncsCategory.SCHEDULE -> Icon.CALENDAR to Color(0xFF4DA3FF)
        else -> Icon.BUBBLE to Color(0xFF25D366)
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.bg.copy(alpha = 0.5f)).border(1.dp, Palette.line, RoundedCornerShape(16.dp)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Palette.panel2), contentAlignment = Alignment.Center) {
                Text(n.title.ifBlank { n.appName }.take(1).uppercase(), color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp).size(18.dp).clip(RoundedCornerShape(5.dp)).background(badgeColor),
                contentAlignment = Alignment.Center,
            ) { SvgIcon(badge, Color.White, 11.dp, fill = call) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(n.title.ifBlank { n.appName }, color = Palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val what = when {
                call -> "Missed call"
                group.size > 1 -> "${group.size} messages"
                else -> null
            }
            Text(listOfNotNull(n.appName.takeIf { !call }, what, time).joinToString(" · "), color = Palette.muted, fontSize = 12.sp, maxLines = 1)
            if (!moving && !call && n.message.isNotBlank()) {
                Text(group.reversed().joinToString("\n") { it.message }, color = Palette.text, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            call -> Text("Call back from iPhone", color = Palette.muted, fontSize = 13.sp)
            n.category == AncsCategory.SCHEDULE || n.canNegative && n.category != AncsCategory.SOCIAL -> RowButton("Dismiss") { Controls.dismissNotification(n.uid) }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RowButton("Play", Icon.PLAY_FILL) { Controls.readAloud(n) }
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Palette.panel2)
                        .clickable { IphoneSetup.mutedForDrive = IphoneSetup.mutedForDrive + IphoneSetup.sender(n) },
                    contentAlignment = Alignment.Center,
                ) { SvgIcon(Icon.SPEAKER_OFF, Palette.text, 18.dp) }
            }
        }
    }
}

@Composable
private fun RowButton(text: String, icon: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(Palette.panel2).clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { SvgIcon(it, Palette.text, 12.dp, fill = true); Spacer(Modifier.width(6.dp)) }
        Text(text, color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Pairing steps and the QR code that opens the Send to Speedo page on the iPhone. */
@Composable
private fun ColumnScope.SetupPage(state: GlanceState, onRequestPermissions: () -> Unit) {
    val context = LocalContext.current
    Text("Link your iPhone", color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text(state.link.detail, color = linkColor(state.link), fontSize = 13.sp, maxLines = 2)
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            listOf(
                "iPhone: Settings → Personal Hotspot → turn on Allow Others to Join.",
                "This phone: join the iPhone's hotspot in Wi-Fi settings.",
                "iPhone: Settings → Bluetooth. Under Other Devices, tap this phone's name.",
                "Tap Pair on both phones, then Allow when the iPhone asks to share notifications.",
                "Scan the code to send places. Its Setup link adds Siri and the share button.",
            ).forEachIndexed { i, s ->
                Row(Modifier.padding(top = 6.dp)) {
                    Text("${i + 1}.", color = Palette.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                    Text(s, color = Palette.text, fontSize = 14.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 10.dp)) {
                if (!SpeedoPermissions.hasBluetooth(context) || !SpeedoPermissions.hasLocation(context)) SmallButton("Permissions", onClick = onRequestPermissions)
                SmallButton("Restart link") { LinkService.refresh(context) }
                SmallButton("Bluetooth") { Launcher.openBluetoothSettings(context) }
                SmallButton("Wi-Fi") { Launcher.openWifiSettings(context) }
            }
        }
        val address = state.network.address
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (address != null) {
                val url = "http://$address:${DestinationServer.PORT}"
                QrCode(url, Modifier.width(170.dp))
                Text("Scan with the iPhone camera", color = Palette.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
                Text(url, color = Palette.muted, fontSize = 11.sp)
            } else {
                Text("Join the iPhone's hotspot and a QR code appears here.", color = Palette.muted, fontSize = 13.sp, modifier = Modifier.width(170.dp))
            }
        }
    }
}

@Composable
private fun ColumnScope.LogPage() {
    val log by Glance.log.collectAsState()
    Text("Link log", color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    LazyColumn(Modifier.fillMaxWidth().weight(1f)) { items(log) { Text(it, color = Palette.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace) } }
}
