package com.speedo.car.ui

import androidx.compose.foundation.layout.widthIn
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import com.speedo.car.ai.ModelStore.Phase as ModelPhase
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedo.car.BuildConfig
import com.speedo.car.Controls
import com.speedo.car.Diagnostics
import com.speedo.car.LogFiles
import com.speedo.car.GlanceState
import com.speedo.car.Health
import com.speedo.car.Launcher
import com.speedo.car.LinkPhase
import com.speedo.car.Prefs
import com.speedo.car.SelfTest
import com.speedo.car.trips.TripSetup
import com.speedo.core.Destination
import java.util.Locale

/** The Settings sections; each sits in one of the six [SettingsGroup]s. */
enum class SettingsSection(val title: String, val keywords: String) {
    DISPLAY("Display", "day night brightness units km mph clock accent colour text size"),
    STARTUP("Start-up", "power ignition open screen on connect menu home screen"),
    ALERTS("Speed alerts", "limit warn chime voice camera top speed"),
    OBD("OBD", "adapter pages redline shift coolant battery"),
    VOICE("Voice and maps", "spoken directions voice language maps cache car bluetooth speaker mic microphone audio traffic tomtom toll routes"),
    HOME("Home", "tiles dash speed shape music bar save pin double tap camera split"),
    LOCATION("Location", "scene terrain compass climbing sky map"),
    TRIPS("Trips", "record hide short gps jumps hard brake traffic colour"),
    PLACES("Places", "home work favourites suggest found sort iphone"),
    IPHONE("Phone", "iphone calls messages notifications apps quiet battery pair connection spoken"),
    ASSISTANT("Assistant", "ai voice assistant talk ask mic model download language speech whisper qwen summarise offline"),
    ABOUT("Help and self-test", "version diagnostics permissions licences self test log"),
}

/** Six plain groups instead of eleven tiles: pick a group on the left, then a chip on the right. */
enum class SettingsGroup(val title: String, val sections: List<SettingsSection>) {
    LOOK("Screen and look", listOf(SettingsSection.DISPLAY, SettingsSection.STARTUP)),
    DRIVING("Driving and alerts", listOf(SettingsSection.ALERTS, SettingsSection.OBD)),
    SOUND("Navigation and sound", listOf(SettingsSection.VOICE)),
    ASSISTANT("Assistant", listOf(SettingsSection.ASSISTANT)),
    TABS("Tabs", listOf(SettingsSection.HOME, SettingsSection.LOCATION, SettingsSection.TRIPS, SettingsSection.PLACES)),
    PHONE("Phone", listOf(SettingsSection.IPHONE)),
    HELP("Help and self-test", listOf(SettingsSection.ABOUT));

    companion object { fun of(s: SettingsSection) = entries.first { s in it.sections } }
}

object SettingsUi {
    var section by mutableStateOf(SettingsSection.DISPLAY)
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
}

/** Groups on the left; the chosen group's chips and its settings on the right. No music here. */
@Composable
fun SettingsScreen(state: GlanceState, onRequestPermissions: () -> Unit) {
    val group = SettingsGroup.of(SettingsUi.section)
    Row(Modifier.fillMaxSize().padding(end = 8.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.width(260.dp).fillMaxHeight().padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Settings", color = Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(
                    if (SettingsUi.searching) Icon.CLOSE else Icon.SEARCH,
                    { SettingsUi.searching = !SettingsUi.searching; SettingsUi.query = "" },
                    size = 44.dp, background = Palette.panel, tint = Palette.text,
                )
            }
            if (SettingsUi.searching) {
                SearchBox()
                val q = SettingsUi.query.trim().lowercase()
                val shown = SettingsSection.entries.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.keywords.contains(q) }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shown.forEach { s -> GroupButton(s.title, SettingsGroup.of(s).title.takeIf { it != s.title }, SettingsUi.section == s) { SettingsUi.section = s } }
                    if (shown.isEmpty()) Text("Nothing matches “${SettingsUi.query}”.", color = Palette.muted, fontSize = 14.sp, modifier = Modifier.padding(6.dp))
                }
            } else {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsGroup.entries.forEach { g ->
                        GroupButton(g.title, groupSummary(g, state), g == group) { if (g != group) SettingsUi.section = g.sections.first() }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(22.dp)).background(Palette.panel.copy(alpha = 0.45f)).padding(10.dp)) {
            if (group.sections.size > 1) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.sections.forEach { s ->
                        val on = s == SettingsUi.section
                        Text(
                            s.title, color = if (on) Palette.bg else Palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Palette.text else Palette.panel)
                                .clickable { SettingsUi.section = s }.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (SettingsUi.section) {
                    SettingsSection.DISPLAY -> DisplaySection(state)
                    SettingsSection.ALERTS -> AlertsSection(state)
                    SettingsSection.VOICE -> VoiceSection()
                    SettingsSection.STARTUP -> StartupSection()
                    SettingsSection.HOME -> HomeSection()
                    SettingsSection.LOCATION -> LocationSection()
                    SettingsSection.TRIPS -> TripsSection(state)
                    SettingsSection.PLACES -> PlacesSection(state)
                    SettingsSection.IPHONE -> IphoneSection(state)
                    SettingsSection.ASSISTANT -> AssistantSection()
                    SettingsSection.OBD -> ObdSection(state)
                    SettingsSection.ABOUT -> AboutSection(state, onRequestPermissions)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp, top = 2.dp)) {
                    SvgIcon(Icon.CHECK, Palette.good, 14.dp, strokeWidth = 2.6f)
                    Spacer(Modifier.width(6.dp))
                    Text("Saved. Stays this way every drive until you change it.", color = Palette.muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun GroupButton(title: String, sub: String?, on: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp))
            .background(if (on) Palette.accent.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        sub?.let { Text(it, color = Palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

private fun groupSummary(g: SettingsGroup, state: GlanceState): String = when (g) {
    SettingsGroup.TABS -> "Home, Location, Trips, Places"
    else -> g.sections.joinToString(" · ") { summary(it, state) }
}

private fun summary(s: SettingsSection, state: GlanceState): String = when (s) {
    SettingsSection.DISPLAY -> Prefs.dayNight(Controls.app).replaceFirstChar { it.uppercase() } + " · " + Units.speedUnit
    SettingsSection.ALERTS -> if (AlertSetup.enabled) "Limit +${AlertSetup.margin}" else "Off"
    SettingsSection.VOICE -> (if (VoiceSetup.directions == "Off") "Off" else "On") + " · " + VoiceSetup.voice.substringAfter("(").substringBefore(")")
    SettingsSection.STARTUP -> "Opens on ${StartSetup.openOn}"
    SettingsSection.HOME -> if (HomeSetup.fourTiles) "4 tiles" else "2 tiles"
    SettingsSection.LOCATION -> LocationSetup.scene
    SettingsSection.TRIPS -> if (TripSetup.autoRecord) "Auto-record" else "Not recording"
    SettingsSection.PLACES -> listOfNotNull(state.places.home?.let { "Home" }, state.places.work?.let { "Work" }).joinToString(", ").ifBlank { "Not set" } +
        (if (state.places.favourites.isNotEmpty()) " +${state.places.favourites.size}" else "")
    SettingsSection.IPHONE -> if (state.link.phase == LinkPhase.CONNECTED) "Connected" else "Not connected"
    SettingsSection.OBD -> "${ObdSetup.pages.size} pages"
    SettingsSection.ASSISTANT -> com.speedo.car.ai.Assistant.summary()
    SettingsSection.ABOUT -> "Version ${BuildConfig.VERSION_NAME}"
}

@Composable
private fun SearchBox() {
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp)).background(Palette.panel).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SvgIcon(Icon.SEARCH, Palette.muted, 16.dp)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (SettingsUi.query.isEmpty()) Text("Search settings", color = Palette.muted, fontSize = 15.sp)
            BasicTextField(
                SettingsUi.query, { SettingsUi.query = it }, singleLine = true,
                textStyle = TextStyle(color = Palette.text, fontSize = 15.sp), cursorBrush = SolidColor(Palette.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (SettingsUi.query.isNotEmpty()) IconButton(Icon.CLOSE, { SettingsUi.query = "" }, size = 32.dp)
    }
}

// ---- building blocks -------------------------------------------------------------------------

@Composable
private fun Header(title: String, subtitle: String, onReset: (() -> Unit)?, extra: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.panel).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Palette.muted, fontSize = 13.sp, maxLines = 2)
        }
        extra()
        if (onReset != null) {
            Text(
                "Reset", color = Palette.text, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, Palette.line, RoundedCornerShape(12.dp)).clickable(onClick = onReset).padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun SetRow(title: String, sub: String? = null, enabled: Boolean = true, control: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(14.dp)).background(Palette.panel).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Palette.text else Palette.muted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            sub?.let { Text(it, color = Palette.muted, fontSize = 12.sp, maxLines = 2) }
        }
        control()
    }
}

@Composable
private fun ToggleRow(title: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) = SetRow(title, sub) { Toggle(on, onChange) }

@Composable
private fun ChoiceRow(title: String, sub: String?, options: List<String>, selected: String, onSelect: (String) -> Unit) =
    SetRow(title, sub) { Segmented(options, selected, onSelect) }

@Composable
private fun StepRow(title: String, sub: String?, value: String, unit: String, onMinus: () -> Unit, onPlus: () -> Unit) =
    SetRow(title, sub) { Stepper(value, unit, onMinus, onPlus) }

/** A row that only works when parked, like pairing or deleting. */
@Composable
private fun ParkedRow(title: String, state: GlanceState, action: String, onClick: () -> Unit) {
    val parked = (state.vehicle.speedKmh ?: 0.0) < 5
    SetRow(title, enabled = parked) {
        if (parked) {
            Text(
                action, color = Palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, Palette.line, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
            )
        } else {
            SvgIcon(Icon.LOCK, Palette.muted, 14.dp)
            Text("When parked", color = Palette.muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ActionChip(text: String, onClick: () -> Unit) = Text(
    text, color = Palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, Palette.line, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
)

// ---- sections --------------------------------------------------------------------------------

@Composable
private fun ColumnScope.DisplaySection(state: GlanceState) {
    val c = LocalContext.current
    var dayNight by remember { mutableStateOf(Prefs.dayNight(c)) }
    fun save() = DisplaySetup.save(c)
    Header("Display and units", "Applies to every screen", { DisplaySetup.reset(c); dayNight = "auto"; save(); Health.applyLook(c) })
    ChoiceRow("Day and night", if (dayNight == "auto") "Auto follows sunrise and sunset" else null, listOf("Auto", "Day", "Night"), dayNight.replaceFirstChar { it.uppercase() }) {
        dayNight = it.lowercase(); Prefs.setDayNight(c, dayNight); Health.applyLook(c)
    }
    SetRow("Brightness", if (DisplaySetup.brightness < 0) "Follows the phone" else "Dims when the phone gets hot") {
        Text(if (DisplaySetup.brightness < 0) "Phone" else "${(DisplaySetup.brightness * 100).toInt()}%", color = Palette.muted, fontSize = 13.sp)
        Slider(
            value = if (DisplaySetup.brightness < 0) 0.6f else DisplaySetup.brightness, onValueChange = { DisplaySetup.brightness = it.coerceIn(0.1f, 1f) },
            onValueChangeFinished = { save() }, modifier = Modifier.width(160.dp),
            colors = SliderDefaults.colors(thumbColor = Palette.text, activeTrackColor = Palette.accent, inactiveTrackColor = Palette.panel2),
        )
        if (DisplaySetup.brightness >= 0) ActionChip("Phone") { DisplaySetup.brightness = -1f; save() }
    }
    ChoiceRow("Speed and distance", null, listOf("km/h, km", "mph, mi"), if (DisplaySetup.mph) "mph, mi" else "km/h, km") { DisplaySetup.mph = it.startsWith("mph"); save() }
    ChoiceRow("Altitude and temperature", null, listOf("m, °C", "ft, °F"), if (DisplaySetup.feet) "ft, °F" else "m, °C") { DisplaySetup.feet = it.startsWith("ft"); save() }
    ChoiceRow("Clock", null, listOf("24 h", "12 h"), if (DisplaySetup.clock24) "24 h" else "12 h") { DisplaySetup.clock24 = it == "24 h"; save() }
    SetRow("Accent colour", "Buttons, route line, highlights") {
        for (key in Styles.names.keys) {
            val col = Styles.of(key, state.night).accent
            val on = state.style == key
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(col)
                    .then(if (on) Modifier.border(3.dp, Palette.text, CircleShape) else Modifier)
                    .clickable { Prefs.setStyle(c, key); Health.applyLook(c) },
            )
        }
    }
    ChoiceRow("Text size", null, listOf("Normal", "Large"), if (DisplaySetup.largeText) "Large" else "Normal") { DisplaySetup.largeText = it == "Large"; save() }
}

@Composable
private fun ColumnScope.AlertsSection(state: GlanceState) {
    val c = LocalContext.current
    fun save() = AlertSetup.save(c)
    val previewLimit = 60
    val previewSpeed = previewLimit + AlertSetup.margin + 1
    Header("Speed alerts", "Preview: limit $previewLimit, you at $previewSpeed", { AlertSetup.reset(); save() }) {
        val over = AlertSetup.over(previewSpeed.toDouble(), previewLimit) != null
        Column(
            Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(if (over && AlertSetup.how != "Off") Palette.warn else Palette.panel2),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text("$previewSpeed", color = if (over) Color(0xFF1A1200) else Palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
            Text("km/h", color = if (over) Color(0xFF1A1200) else Palette.muted, fontSize = 10.sp)
        }
        LimitSign(previewLimit, 46.dp)
    }
    ToggleRow("Speed alert", null, AlertSetup.enabled) { AlertSetup.enabled = it; save() }
    StepRow("Warn me above the limit by", "Under this, nothing happens. Stops flicker at the edge.", "+${AlertSetup.margin}", "km/h",
        { AlertSetup.margin = (AlertSetup.margin - 1).coerceAtLeast(0); save() }, { AlertSetup.margin = (AlertSetup.margin + 1).coerceAtMost(20); save() })
    ChoiceRow("How to warn", null, AlertSetup.modes, AlertSetup.how) { AlertSetup.how = it; save() }
    StepRow("My own top speed", if (AlertSetup.ownTop == 0) "Off" else "Warns even where no limit is known", if (AlertSetup.ownTop == 0) "Off" else "${AlertSetup.ownTop}", if (AlertSetup.ownTop == 0) "" else "km/h",
        { AlertSetup.ownTop = (AlertSetup.ownTop - 10).coerceAtLeast(0); save() }, { AlertSetup.ownTop = (AlertSetup.ownTop + 10).coerceAtMost(150); save() })
    ToggleRow("Speed cameras", "From map data, 400 m ahead", AlertSetup.cameras) { AlertSetup.cameras = it; save() }
    ToggleRow("Use my top speed only where no limit is known", "Limits come from map data; not every road has one", AlertSetup.onlyKnown) { AlertSetup.onlyKnown = it; save() }
}

@Composable
private fun ColumnScope.VoiceSection() {
    val c = LocalContext.current
    fun save() = VoiceSetup.save(c)
    Header("Voice and maps", "Turn-by-turn and the offline map cache", { VoiceSetup.reset(); save() })
    ChoiceRow("Spoken directions", if (VoiceSetup.directions == "Alerts only") "Only speed and camera alerts speak" else null, VoiceSetup.modes, VoiceSetup.directions) { VoiceSetup.directions = it; save() }
    ChoiceRow("Voice", "Uses the phone's text-to-speech", VoiceSetup.voices, VoiceSetup.voice) { VoiceSetup.voice = it; save() }
    AudioRows()
    var cleared by remember { mutableStateOf(false) }
    SetRow("Map cache", if (cleared) "Cleared" else "Roads you've seen are kept (up to 200 MB) so they still draw without internet") {
        ActionChip("Clear") {
            runCatching { org.maplibre.android.offline.OfflineManager.getInstance(c).clearAmbientCache(null) }
            cleared = true
        }
    }
    SetRow("Search and routes", "Places: Photon (OpenStreetMap). Routes: OSRM, with up to 3 choices and tolls marked. Both need internet; the last route is kept offline.") {}
    TrafficRows()
}

/** Car Bluetooth, and Speedo's speaker and mic, picked like the device menus in a video call. */
@Composable
private fun AudioRows() {
    val c = LocalContext.current
    val routes = com.speedo.car.audio.AudioRoutes
    var tick by remember { mutableStateOf(0) } // re-reads the device lists when a menu opens
    val plugged = routes.devicesVersion // and when a mic or speaker is plugged in or removed
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) routes.testMic() }
    PickRow(
        "Car Bluetooth",
        when {
            routes.carName == null -> "Pick your car's stereo after pairing it in Android Bluetooth settings"
            routes.carConnected -> "${routes.carName}: connected"
            else -> "${routes.carName}: not connected"
        },
        listOf("None") + routes.pairedAudioDevices().also { tick },
        routes.carName ?: "None",
    ) { routes.chooseCar(it.takeIf { n -> n != "None" }) }
    ToggleRow("Open Speedo when the car connects", null, routes.wakeOnCar) { routes.wakeOnCar = it; routes.save() }
    PickRow("Speaker", "Voice directions, chimes and read-aloud messages. Calls and music stay on the iPhone.", routes.speakerChoices().also { tick; plugged }, routes.speaker) {
        routes.speaker = it; routes.save()
    }
    PickRow("Mic", "For Speedo's listening features", routes.micChoices().also { tick; plugged }, routes.mic) { routes.mic = it; routes.save() }
    SetRow("Test", routes.micLevel?.let { "Mic level ${"▮".repeat((it * 12).toInt().coerceAtLeast(1))}" } ?: "Plays a chime on the speaker, then listens on the mic for 5 s") {
        ActionChip("Sound") { routes.chime() }
        Spacer(Modifier.width(8.dp))
        ActionChip("Mic") {
            if (androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) routes.testMic()
            else mic.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }
    routes.micResult?.let { SetRow("Mic test", it) {} }
    if (remember(plugged) { !routes.usbMicPresent() }) {
        SetRow(
            "Wireless clip mic not found",
            "Plug its USB-C receiver into this phone, then turn on OTG: phone Settings, Additional settings, OTG connection (realme turns it off after 10 minutes unused). " +
                "On the mic, the blue light means paused: press its switch key once.",
        ) {}
    }
    SetRow("Pair a new device", null) { ActionChip("Bluetooth") { Launcher.openBluetoothSettings(c); tick++ } }
}

/** Optional live traffic: the person's own free TomTom key turns it on. */
@Composable
private fun TrafficRows() {
    val c = LocalContext.current
    val t = com.speedo.car.nav.Traffic
    var draft by remember { mutableStateOf(t.key) }
    SetRow(
        "Live traffic (optional)",
        if (t.enabled) "On: TomTom traffic colours, closures and roadworks on the map, and traffic-aware arrival times"
        else "Free TomTom key from developer.tomtom.com turns on traffic, closures and roadworks. The key stays on this phone.",
    ) {
        androidx.compose.foundation.text.BasicTextField(
            draft, { draft = it.trim() }, singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = Palette.text, fontSize = 14.sp),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.accent),
            modifier = Modifier.width(170.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Palette.line, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 9.dp),
            decorationBox = { inner -> if (draft.isEmpty()) Text("Paste key", color = Palette.muted, fontSize = 14.sp); inner() },
        )
        Spacer(Modifier.width(8.dp))
        ActionChip(if (draft.isBlank() && t.enabled) "Remove" else "Save") { t.key = draft; t.save(c) }
    }
    if (t.enabled) ToggleRow("Show traffic on the map", null, t.showOnMap) { t.showOnMap = it; t.save(c) }
}

/** A row whose value opens a menu of choices (for lists too long for a segmented control). */
@Composable
private fun PickRow(title: String, sub: String?, options: List<String>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SetRow(title, sub) {
        Box {
            Text(
                "$selected  ▾", color = Palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 230.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Palette.line, RoundedCornerShape(12.dp))
                    .clickable { open = true }.padding(horizontal = 12.dp, vertical = 9.dp),
            )
            androidx.compose.material3.DropdownMenu(open, { open = false }) {
                options.forEach { o ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(o, fontWeight = if (o == selected) FontWeight.Bold else FontWeight.Normal) },
                        onClick = { open = false; onSelect(o) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.StartupSection() {
    val c = LocalContext.current
    var power by remember { mutableStateOf(Prefs.openOnPower(c)) }
    var auto by remember { mutableStateOf(Prefs.autostart(c)) }
    var home by remember { mutableStateOf(Launcher.isHomeEnabled(c)) }
    fun save() = StartSetup.save(c)
    Header("Start-up", "What happens when the car starts", { StartSetup.reset(c); power = true; auto = true; save() })
    ToggleRow("Start Speedo when the phone gets power", "Like a car screen: on with the ignition", power) { power = it; Prefs.setOpenOnPower(c, it) }
    ChoiceRow("Open on", null, StartSetup.openModes, StartSetup.openOn) { StartSetup.openOn = it; save() }
    ToggleRow("Keep screen on while driving", null, StartSetup.keepScreenOn) { StartSetup.keepScreenOn = it; save() }
    ToggleRow("Connect to iPhone automatically", "Bluetooth link starts with the phone", auto) { auto = it; Prefs.setAutostart(c, it) }
    ChoiceRow("Menu", if (StartSetup.menuAlways) "Always on the left" else "Hidden behind the arrow on the left", listOf("Arrow", "Always shown"), if (StartSetup.menuAlways) "Always shown" else "Arrow") {
        StartSetup.menuAlways = it == "Always shown"; save()
    }
    ToggleRow("Use Speedo as the home screen", "The Home button returns to Speedo. Pick Speedo in the list that opens.", home) { home = it; Launcher.setHomeEnabled(c, it) }
    SetRow("Let Speedo open itself", "Needed to come to the front when power comes on") {
        ActionChip(if (Launcher.canDrawOverlays(c)) "Allowed ✓" else "Allow") { Launcher.askDrawOverlays(c) }
        ActionChip(if (Launcher.ignoringBatteryOptimisation(c)) "Background ✓" else "Background") { Launcher.askBatteryExemption(c) }
    }
}

@Composable
private fun ColumnScope.HomeSection() {
    val c = LocalContext.current
    fun save() = HomeSetup.save(c)
    Header("Home screen", "Same as editing the dash with the pencil on Home", { HomeSetup.reset(); save() })
    ChoiceRow("Tiles on the dash", null, listOf("2", "4"), if (HomeSetup.fourTiles) "4" else "2") { HomeSetup.fourTiles = it == "4"; save() }
    SetRow("Tile readings", "${Tile.entries.size} to choose from") {
        Text(HomeSetup.tiles.take(if (HomeSetup.fourTiles) 4 else 2).joinToString(" · ") { it.label }, color = Palette.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        ActionChip("Change") { HomeSetup.editing = true; Ui.screen = Screen.HOME }
    }
    ChoiceRow("Speed shape", null, listOf("Square", "Circle"), if (HomeSetup.circleSpeed) "Circle" else "Square") { HomeSetup.circleSpeed = it == "Circle"; save() }
    ChoiceRow("Music bar", "On the dash side, never on the map", listOf("Top", "Bottom"), if (HomeSetup.ribbonTop) "Top" else "Bottom") { HomeSetup.ribbonTop = it == "Top"; save() }
    ToggleRow("Save-location button", "Small pin in the map corner", HomeSetup.savePin) { HomeSetup.savePin = it; save() }
    ToggleRow("Double-tap map for full screen", "Back returns to where you were", HomeSetup.doubleTapMap) { HomeSetup.doubleTapMap = it; save() }
    ToggleRow("Speed camera banner", "Shows in the dash, not on the map", HomeSetup.cameraBanner) { HomeSetup.cameraBanner = it; save() }
}

@Composable
private fun ColumnScope.LocationSection() {
    val c = LocalContext.current
    fun save() = LocationSetup.save(c)
    Header("Location screen", "Where you are, how high, which way", { LocationSetup.reset(); save() })
    ChoiceRow("Scene", null, LocationSetup.scenes, LocationSetup.scene) { LocationSetup.scene = it; save() }
    ChoiceRow("Compass strip", null, LocationSetup.compassModes, LocationSetup.compass) { LocationSetup.compass = it; save() }
    StepRow("Climbing badge", "Shows when the road is steeper than", "${LocationSetup.climbPct}", "%",
        { LocationSetup.climbPct = (LocationSetup.climbPct - 1).coerceAtLeast(1); save() }, { LocationSetup.climbPct = (LocationSetup.climbPct + 1).coerceAtMost(15); save() })
    ToggleRow("Save-this-spot button", null, LocationSetup.savePin) { LocationSetup.savePin = it; save() }
    ToggleRow("Double-tap turn card for full map", null, LocationSetup.doubleTapTurn) { LocationSetup.doubleTapTurn = it; save() }
}

@Composable
private fun ColumnScope.TripsSection(state: GlanceState) {
    val c = LocalContext.current
    fun save() = TripSetup.save(c)
    val count = com.speedo.car.trips.Trips.list.value.size
    Header("Trips", "Stored only on this phone · $count trips", { TripSetup.reset(); save() })
    ToggleRow("Record trips automatically", "Starts when you move, stops when you park", TripSetup.autoRecord) { TripSetup.autoRecord = it; save() }
    StepRow("Hide recordings shorter than", "Like moving the car in the lot", "%.1f".format(Locale.US, TripSetup.hideShortKm), "km",
        { TripSetup.hideShortKm = (TripSetup.hideShortKm - 0.1).coerceAtLeast(0.0); save() }, { TripSetup.hideShortKm = (TripSetup.hideShortKm + 0.1).coerceAtMost(5.0); save() })
    ToggleRow("Ignore GPS jumps", "One-second spikes like 250 km/h", TripSetup.ignoreJumps) { TripSetup.ignoreJumps = it; save() }
    StepRow("Hard brake means losing", "Per second. Lower catches more", "${TripSetup.hardBrakeKmhPerS}", "km/h",
        { TripSetup.hardBrakeKmhPerS = (TripSetup.hardBrakeKmhPerS - 1).coerceAtLeast(6); save() }, { TripSetup.hardBrakeKmhPerS = (TripSetup.hardBrakeKmhPerS + 1).coerceAtMost(25); save() })
    StepRow("Count as traffic below", null, "${TripSetup.trafficKmh}", "km/h",
        { TripSetup.trafficKmh = (TripSetup.trafficKmh - 1).coerceAtLeast(5); save() }, { TripSetup.trafficKmh = (TripSetup.trafficKmh + 1).coerceAtMost(40); save() })
    ChoiceRow("Colour routes by", null, TripSetup.colourModes, TripSetup.colourBy) { TripSetup.colourBy = it; save() }
    ParkedRow("Export or clear trips", state, "Open Trips") { Ui.screen = Screen.TRIPS }
}

@Composable
private fun ColumnScope.PlacesSection(state: GlanceState) {
    val c = LocalContext.current
    fun save() = PlacesSetup.save(c)
    val p = state.places
    val here = state.gps?.let { Destination(it.lat, it.lon, null) }
    Header("Places", "Home, Work and favourites", { PlacesSetup.reset(); save() })
    for ((name, d) in listOf("Home" to p.home, "Work" to p.work)) {
        SetRow(name, d?.label() ?: "Not set") {
            if (here != null) ActionChip("Set to here") { if (name == "Home") Controls.setHome(here.copy(name = "Home")) else Controls.setWork(here.copy(name = "Work")) }
            state.destination?.let { dest -> ActionChip("Use destination") { if (name == "Home") Controls.setHome(dest) else Controls.setWork(dest) } }
        }
    }
    ToggleRow("Suggest where I usually go next", "The big button on Places", PlacesSetup.suggest) { PlacesSetup.suggest = it; save() }
    StepRow("Find places from my trips", "After this many visits", "${PlacesSetup.findAfter}", "visits",
        { PlacesSetup.findAfter = (PlacesSetup.findAfter - 1).coerceAtLeast(2); save() }, { PlacesSetup.findAfter = (PlacesSetup.findAfter + 1).coerceAtMost(10); save() })
    ChoiceRow("Sort favourites by", null, PlacesSetup.sorts, PlacesSetup.sortBy) { PlacesSetup.sortBy = it; save() }
    ChoiceRow("Place sent from iPhone", null, listOf("Ask first", "Start route"), if (PlacesSetup.askFirst) "Ask first" else "Start route") { PlacesSetup.askFirst = it == "Ask first"; save() }
    if (PlacesSetup.dismissed.isNotEmpty()) SetRow("Spots marked “Not a place”", "${PlacesSetup.dismissed.size} hidden") { ActionChip("Show again") { PlacesSetup.dismissed = emptyList(); save() } }
}

@Composable
private fun ColumnScope.IphoneSection(state: GlanceState) {
    val c = LocalContext.current
    fun save() = IphoneSetup.save(c)
    val linked = state.link.phase == LinkPhase.CONNECTED
    Header("Phone · " + (state.link.iphoneName ?: "iPhone"), if (linked) "Bluetooth connected" + if (state.network.onIphoneHotspot) " · hotspot connected" else "" else state.link.detail, { IphoneSetup.reset(); save() })
    ToggleRow("Show calls on Home", "Takes the tile area, never the map", IphoneSetup.callsOnHome) { IphoneSetup.callsOnHome = it; save() }
    ChoiceRow("Messages while driving", "Text is always hidden while moving", IphoneSetup.messageModes, IphoneSetup.messageMode) { IphoneSetup.messageMode = it; save() }
    SetRow("Apps that can notify", if (IphoneSetup.apps.isEmpty()) "All apps" else null) {
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in IphoneSetup.knownApps.chunked(5)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (app in row) {
                        val on = app in IphoneSetup.apps
                        Text(
                            app, color = if (on) Palette.bg else Palette.text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) Palette.text else Color.Transparent)
                                .border(1.dp, if (on) Palette.text else Palette.line, RoundedCornerShape(14.dp))
                                .clickable { IphoneSetup.apps = if (on) IphoneSetup.apps - app else IphoneSetup.apps + app; save() }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
    ToggleRow("Quiet drive", "Hold everything except calls", IphoneSetup.quietDrive) { IphoneSetup.quietDrive = it; save() }
    StepRow("Warn when a phone's battery is below", listOfNotNull(state.iphoneBattery?.let { "iPhone $it%" }, state.phoneBattery?.let { "this phone $it%" }).joinToString(", ").ifBlank { null }?.let { "Now $it. Warns again at 10%." } ?: "Warns again at 10%.", "${IphoneSetup.batteryWarn}", "%",
        { IphoneSetup.batteryWarn = (IphoneSetup.batteryWarn - 5).coerceAtLeast(5); save() }, { IphoneSetup.batteryWarn = (IphoneSetup.batteryWarn + 5).coerceAtMost(50); save() })
    ToggleRow("Speak connection changes", "Says when the iPhone link, internet, GPS or car Bluetooth drops or comes back", com.speedo.car.Connections.speak) { com.speedo.car.Connections.speak = it; save() }
    ParkedRow("Forget or re-pair iPhone", state, "Bluetooth") { Launcher.openBluetoothSettings(c) }
}

@Composable
private fun ColumnScope.ObdSection(state: GlanceState) {
    val c = LocalContext.current
    fun save() = ObdSetup.save(c)
    Header("OBD", "Adapter not set up yet. Pages use phone sensors until then.", { ObdSetup.reset(); save() })
    SetRow("Pages", "Swipe between them on the OBD tab") {
        for (p in ObdSetup.pages) Text(p, color = Palette.text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, Palette.line, RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 6.dp))
    }
    ChoiceRow("Readings per side", null, listOf("2", "3"), "${ObdSetup.perSide}") { ObdSetup.perSide = it.toInt(); save() }
    StepRow("Redline", "Shift lights fill up to here", "${ObdSetup.redline}", "rpm",
        { ObdSetup.redline = (ObdSetup.redline - 250).coerceAtLeast(3000); save() }, { ObdSetup.redline = (ObdSetup.redline + 250).coerceAtMost(9000); save() })
    StepRow("Shift-up hint for economy", null, "${ObdSetup.shiftHint}", "rpm",
        { ObdSetup.shiftHint = (ObdSetup.shiftHint - 100).coerceAtLeast(1500); save() }, { ObdSetup.shiftHint = (ObdSetup.shiftHint + 100).coerceAtMost(4000); save() })
    StepRow("Warn: coolant above", "High priority", "${ObdSetup.coolantWarn}", "°C",
        { ObdSetup.coolantWarn = (ObdSetup.coolantWarn - 1).coerceAtLeast(90); save() }, { ObdSetup.coolantWarn = (ObdSetup.coolantWarn + 1).coerceAtMost(120); save() })
    StepRow("Warn: battery below", null, "%.1f".format(Locale.US, ObdSetup.batteryWarn / 10.0), "V",
        { ObdSetup.batteryWarn = (ObdSetup.batteryWarn - 1).coerceAtLeast(110); save() }, { ObdSetup.batteryWarn = (ObdSetup.batteryWarn + 1).coerceAtMost(130); save() })
    ParkedRow("Pair adapter", state, "Bluetooth") { Launcher.openBluetoothSettings(c) }
}

@Composable
private fun ColumnScope.AboutSection(state: GlanceState, onRequestPermissions: () -> Unit) {
    val c = LocalContext.current
    Header("Speedo Car ${BuildConfig.VERSION_NAME}", "Your own car screen, fed by your iPhone", null)
    SelfTestPanel()
    SetRow("Permissions", "Bluetooth, location and notifications") { ActionChip("Grant", onRequestPermissions) }
    SetRow("Phone temperature", "Now ${state.batteryTempC?.let { "%.0f °C".format(it) } ?: "–"}. Speedo dims the screen above ${HOT_C.toInt()} °C.") {}
    var saved by remember { mutableStateOf<String?>(null) }
    SetRow("Log files", saved ?: "${LogFiles.APP} and ${LogFiles.TEST}, kept up to date in ${LogFiles.where}") {
        ActionChip("Save now") { LogFiles.saveNow { saved = it } }
    }
    SetRow("Diagnostics report", "Share the link log and settings when something misbehaves") { ActionChip("Share") { Diagnostics.share(c) } }
    SetRow("App info", null) { ActionChip("Open") { Launcher.openAppSettings(c) } }
    Text(NOTICES, color = Palette.muted, fontSize = 12.sp, modifier = Modifier.padding(6.dp))
}

/** Settings → About → Self-test: the current step's prompt on top, then every step with its result. */
@Composable
private fun ColumnScope.SelfTestPanel() {
    val c = LocalContext.current
    val running = SelfTest.running
    val done = SelfTest.finishedAt
    SetRow(
        "Self-test",
        when {
            running -> "Running… you can switch to the iPhone and come back"
            done != null -> "${SelfTest.count(SelfTest.Status.PASS)} passed · ${SelfTest.count(SelfTest.Status.FAIL)} failed · ${SelfTest.count(SelfTest.Status.WARN)} warnings ($done)"
            else -> "Checks GPS, maps, sounds and the iPhone link, step by step. About 5 minutes."
        },
    ) {
        if (done != null && !running) ActionChip("Share results") { SelfTest.share(c) }
        ActionChip(if (running) "Stop" else if (done != null) "Run again" else "Run") {
            if (running) SelfTest.stop() else SelfTest.start(c)
        }
    }
    val current = SelfTest.steps.firstOrNull { it.status == SelfTest.Status.RUNNING && it.prompt != null }
    if (running && current != null) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.panel2).border(1.dp, Palette.accent, RoundedCornerShape(14.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(current.title.uppercase(), color = Palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(current.prompt ?: "", color = Palette.text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            if (current.detail.isNotBlank()) Text(current.detail, color = Palette.muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (current.question) {
                    ActionChip("Yes") { SelfTest.answer(true) }
                    ActionChip("No") { SelfTest.answer(false) }
                }
                ActionChip("Skip") { SelfTest.answer(null) }
            }
        }
    }
    if (SelfTest.steps.isNotEmpty()) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.panel).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SelfTest.steps.forEach { s ->
                val (mark, color) = when (s.status) {
                    SelfTest.Status.PASS -> "✓" to Palette.good
                    SelfTest.Status.FAIL -> "✕" to Palette.bad
                    SelfTest.Status.WARN -> "!" to Palette.warn
                    SelfTest.Status.SKIPPED -> "–" to Palette.muted
                    SelfTest.Status.RUNNING -> "…" to Palette.accent
                    SelfTest.Status.WAITING -> "·" to Palette.muted
                }
                Row(verticalAlignment = Alignment.Top) {
                    Text(mark, color = color, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, color = if (s.status == SelfTest.Status.WAITING) Palette.muted else Palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        if (s.detail.isNotBlank()) Text(s.detail, color = Palette.muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

const val NOTICES = """Speedo Car is free software: GPL-3.0-or-later.
• Widget board, launcher and service ideas adapted from DiPlay (GPL-3.0).
• Map © OpenStreetMap contributors (ODbL). Tiles by OpenFreeMap. Rendered with MapLibre Native (BSD-2-Clause).
• Routing: OSRM (BSD-2-Clause) on FOSSGIS and Project OSRM servers.
• Search: Photon by Komoot (Apache-2.0), OpenStreetMap data.
• Speed limits and cameras: OpenStreetMap via the Overpass API.
• AndroidX, Jetpack Compose and Kotlin (Apache-2.0).
• ANCS and AMS are Apple's published Bluetooth accessory services. Speedo does not use CarPlay."""

// ---- assistant -------------------------------------------------------------------------------

/** The on-phone assistant: which models, where they are, and a box to try it without the mic. */
@Composable
private fun ColumnScope.AssistantSection() {
    val c = LocalContext.current
    val ai = com.speedo.car.ai.AiSetup
    val store = com.speedo.car.ai.ModelStore
    val assistant = com.speedo.car.ai.Assistant
    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.refresh() } }
    Header("Assistant", "Runs on this phone, no internet or account needed once the models are downloaded", { ai.reset() })
    ToggleRow("Assistant", "Shows a mic button on Home and Location. Tap it, wait for the beep, then speak.", ai.enabled) { ai.enabled = it; ai.save() }
    if (!ai.enabled) return
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    if (androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        SetRow("Microphone permission", "Needed to hear you") { ActionChip("Allow") { micPerm.launch(android.Manifest.permission.RECORD_AUDIO) } }
    }
    com.speedo.car.ai.AiEngine.nativeProblem()?.let { SetRow("Couldn't start on this phone", it) {} }
    ModelGroup(com.speedo.car.ai.AiModel.Kind.SPEECH, "Speech model", "Turns what you say into text")
    ModelGroup(com.speedo.car.ai.AiModel.Kind.LANGUAGE, "Language model", "Understands requests the quick commands don't cover, and summarises messages")
    SetRow(
        "Models folder",
        "${store.FOLDER} on this phone" + (store.freeGb?.let { " · %.0f GB free".format(it) } ?: "") + " · " + com.speedo.car.ai.AiEngine.loadedText +
            ". Log: Download/Speedo/${com.speedo.car.LogFiles.AI}",
    ) { if (com.speedo.car.ai.AiEngine.loadedText != "Nothing loaded") ActionChip("Unload") { kotlinx.coroutines.MainScope().launch { com.speedo.car.ai.AiEngine.unload() } } }
    ToggleRow("Speak answers", null, ai.speakAnswers) { ai.speakAnswers = it; ai.save() }
    ToggleRow("Use the language model", "Off: only quick commands like \"take me home\", \"next song\", \"what's my ETA\"", ai.useLanguageModel) { ai.useLanguageModel = it; ai.save() }
    ToggleRow("Summarise long messages", "When messages are read aloud, long ones are shortened to one sentence first", ai.summariseMessages) { ai.summariseMessages = it; ai.save() }
    var draft by remember { mutableStateOf("") }
    SetRow("Try it", assistant.answer.takeIf { it.isNotBlank() }?.let { "Speedo: $it" } ?: "Type what you'd say, for example \"how far to go\" or \"find a petrol pump\"") {
        BasicTextField(
            draft, { draft = it }, singleLine = true,
            textStyle = TextStyle(color = Palette.text, fontSize = 14.sp), cursorBrush = SolidColor(Palette.accent),
            modifier = Modifier.width(200.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Palette.line, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 9.dp),
            decorationBox = { inner -> if (draft.isEmpty()) Text("Ask Speedo", color = Palette.muted, fontSize = 14.sp); inner() },
        )
        Spacer(Modifier.width(8.dp))
        ActionChip("Ask") { if (draft.isNotBlank()) assistant.ask(draft.trim()) }
        Spacer(Modifier.width(8.dp))
        ActionChip("Mic") { assistant.toggle() }
    }
}

@Composable
private fun ModelGroup(kind: com.speedo.car.ai.AiModel.Kind, title: String, sub: String) {
    val ai = com.speedo.car.ai.AiSetup
    val store = com.speedo.car.ai.ModelStore
    val lang = kind == com.speedo.car.ai.AiModel.Kind.LANGUAGE
    val chosen = if (lang) ai.languageModel else ai.speechModel
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { Controls.app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            ai.useCustom(kind, uri)
            com.speedo.car.ai.Assistant.onModelsChanged()
        }
    }
    SetRow(title, sub) { ActionChip("Use a file…") { picker.launch(arrayOf("*/*")) } }
    ai.customName(kind)?.let { name ->
        val custom = if (lang) ai.CUSTOM_LLM else ai.CUSTOM_STT
        SetRow("Your file: $name", if (chosen == custom) "In use" else null) {
            if (chosen != custom) ActionChip("Use") { if (lang) ai.languageModel = custom else ai.speechModel = custom; ai.save(); com.speedo.car.ai.Assistant.onModelsChanged() }
            Spacer(Modifier.width(8.dp))
            ActionChip("Forget") { ai.useCustom(kind, null) }
        }
    }
    for (m in com.speedo.car.ai.AiCatalog.models.filter { it.kind == kind }) {
        val st = store.status[m.id] ?: com.speedo.car.ai.ModelStore.Status(com.speedo.car.ai.ModelStore.Phase.MISSING, 0, m.sizeMb.toLong())
        val line = when (st.phase) {
            ModelPhase.READY -> if (chosen == m.id) "In use · ${m.note}" else "Downloaded · ${m.note}"
            ModelPhase.DOWNLOADING -> "Downloading ${st.percent}% · ${st.doneMb} of ${st.totalMb} MB"
            ModelPhase.PAUSED -> "Paused at ${st.percent}% · ${m.note}"
            ModelPhase.FAILED -> "Download failed: ${st.error ?: "unknown"}. Tap Retry."
            ModelPhase.MISSING -> m.note
        }
        SetRow(m.title, line) {
            when (st.phase) {
                ModelPhase.READY -> {
                    if (chosen != m.id) { ActionChip("Use") { if (lang) ai.languageModel = m.id else ai.speechModel = m.id; ai.save(); com.speedo.car.ai.Assistant.onModelsChanged() }; Spacer(Modifier.width(8.dp)) }
                    ActionChip("Delete") { store.delete(m) }
                }
                ModelPhase.DOWNLOADING -> ActionChip("Pause") { store.pause(m) }
                ModelPhase.PAUSED -> { ActionChip("Resume") { store.download(m) }; Spacer(Modifier.width(8.dp)); ActionChip("Delete") { store.delete(m) } }
                ModelPhase.FAILED -> ActionChip("Retry") { store.download(m) }
                ModelPhase.MISSING -> ActionChip("Download") { store.download(m); if (lang) ai.languageModel = m.id else ai.speechModel = m.id; ai.save() }
            }
        }
    }
}
