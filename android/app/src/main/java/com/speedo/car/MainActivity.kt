package com.speedo.car

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.speedo.car.dest.DestinationIntake
import com.speedo.car.link.LinkService
import com.speedo.car.ui.HOT_C
import com.speedo.car.ui.Screen
import com.speedo.car.ui.Ui
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.speedo.car.ui.SpeedoRoot
import com.speedo.car.ui.SpeedoTheme

class MainActivity : ComponentActivity() {
    lateinit var widgets: WidgetBoard
        private set

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val denied = result.filterValues { !it }.keys
        if (denied.isNotEmpty()) Glance.log("Permissions not granted: ${denied.joinToString { it.substringAfterLast('.') }}")
        LinkService.refresh(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        widgets = WidgetBoard(this)
        widgets.restore()
        setContent {
            SpeedoTheme {
                SpeedoRoot(widgets = widgets, onRequestPermissions = ::askPermissions)
            }
        }
        // Only ask when something is missing; a plain restart of the screen must not reset a working iPhone link.
        SpeedoPermissions.missing(this).takeIf { it.isNotEmpty() }?.let { permissionRequest.launch(it.toTypedArray()) }
        LinkService.start(this)
        if (intent?.hasExtra("screen") != true) Ui.screen = com.speedo.car.ui.StartSetup.firstScreen(this)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /**
     * Places shared or opened from other apps on the Realme (Google Maps "Share" or a maps link),
     * plus extras used by the emulator tests: screen, demo, search, style, night, message, call, home (edit,full,tiles2,circle,top,menu…).
     */
    private fun handle(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT)).joinToString("\n")
                DestinationIntake.receiveText(text, "Google Maps")
                Ui.screen = Screen.HOME
            }
            Intent.ACTION_VIEW -> intent.dataString?.let {
                DestinationIntake.receiveText(it, if (it.contains("google")) "Google Maps" else "a maps link")
                Ui.screen = Screen.HOME
            }
        }
        intent.getStringExtra("style")?.let { Prefs.setStyle(this, it); Health.applyLook(this) }
        intent.getStringExtra("night")?.let { Prefs.setDayNight(this, it); Health.applyLook(this) }
        intent.getStringExtra("screen")?.let { name -> Screen.entries.firstOrNull { it.name.equals(name, true) }?.let { Ui.screen = it } }
        if (intent.hasExtra("search")) Ui.openSearch(intent.getStringExtra("search").orEmpty()) else if (intent.hasExtra("screen")) Ui.searchOpen = false
        when (intent.getStringExtra("demo")) {
            "drive" -> Demo.start(intent.getIntExtra("fast", 4))
            "stop" -> Demo.stop()
            "trips" -> Demo.seedTrips()
        }
        intent.getStringExtra("home")?.split(',')?.forEach { opt ->
            when (opt.trim()) {
                "edit" -> com.speedo.car.ui.HomeSetup.editing = true
                "done" -> com.speedo.car.ui.HomeSetup.editing = false
                "full" -> Ui.fullMap = true
                "dash" -> Ui.fullMap = false
                "tiles2" -> com.speedo.car.ui.HomeSetup.fourTiles = false
                "tiles4" -> com.speedo.car.ui.HomeSetup.fourTiles = true
                "circle" -> com.speedo.car.ui.HomeSetup.circleSpeed = true
                "square" -> com.speedo.car.ui.HomeSetup.circleSpeed = false
                "top" -> com.speedo.car.ui.HomeSetup.ribbonTop = true
                "bottom" -> com.speedo.car.ui.HomeSetup.ribbonTop = false
                "menu" -> Ui.menuOpen = true
                "nomenu" -> Ui.menuOpen = false
            }
        }
        intent.getStringExtra("weather")?.let { com.speedo.car.weather.Outdoors.demo(rain = it == "rain") }
        intent.getStringExtra("split")?.let { size ->
            val f = when (size) { "essentials" -> 0.2f; "third" -> 1f / 3f; "twothirds" -> 2f / 3f; else -> 0.5f }
            com.speedo.car.ui.SplitSetup.set(this, "home", f)
            com.speedo.car.ui.SplitSetup.set(this, "location", f)
        }
        intent.getStringExtra("loc")?.let { scene ->
            com.speedo.car.ui.LocationSetup.scene = scene.replaceFirstChar { it.uppercaseChar() }
        }
        intent.getStringExtra("settings")?.let { name ->
            com.speedo.car.ui.SettingsSection.entries.firstOrNull { it.name.equals(name, true) }?.let { com.speedo.car.ui.SettingsUi.section = it }
        }
        when (intent.getStringExtra("trips")) {
            "open" -> com.speedo.car.trips.Trips.list.value.firstOrNull()?.let { com.speedo.car.ui.TripsUi.openId = it.id }
            "list" -> com.speedo.car.ui.TripsUi.openId = null
            "week", "month", "all" -> com.speedo.car.ui.TripsUi.range = intent.getStringExtra("trips")!!.replaceFirstChar { it.uppercaseChar() }
        }
        when (intent.getStringExtra("show")) {
            "message" -> Demo.message()
            "call" -> Demo.call(true)
            "nocall" -> Demo.call(false)
            "hot" -> Glance.update { it.copy(batteryTempC = 47.5f) }
            "clear" -> Glance.update { it.copy(banner = null, call = null, notice = null) }
            "notice" -> Glance.update { it.copy(notice = Notice(System.nanoTime(), "iPhone link connected", true)) }
            "lowbattery" -> Glance.update { it.copy(iphoneBattery = 18, phoneBattery = 9, phoneCharging = false, notice = Notice(System.nanoTime(), "This phone battery 9%: plug it in now", false)) }
        }
        // Real-device test script (tools/realme-test.sh): end a route it started, and play the alert sounds.
        when (intent.getStringExtra("route")) {
            "end" -> Controls.navigator.stop()
        }
        when (intent.getStringExtra("selftest")) {
            "run", "auto" -> {
                Ui.screen = Screen.SETTINGS
                com.speedo.car.ui.SettingsUi.section = com.speedo.car.ui.SettingsSection.ABOUT
                SelfTest.start(this, automatic = intent.getStringExtra("selftest") == "auto")
            }
            "yes" -> SelfTest.answer(true)
            "skip" -> SelfTest.answer(null)
        }
        when (intent.getStringExtra("sound")) {
            "chime" -> com.speedo.car.ui.AlertSetup.chime()
            "voice" -> Controls.navigator.readAloud("In 200 metres, turn left. Speed camera ahead.")
        }
    }

    override fun onStart() {
        super.onStart()
        Wake.frontAt = System.currentTimeMillis()
        widgets.startListening()
    }

    override fun onStop() {
        widgets.stopListening()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Deprecated("Widget binding still uses activity results")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!widgets.onActivityResult(requestCode, resultCode)) super.onActivityResult(requestCode, resultCode, data)
    }

    fun askPermissions() {
        val missing = SpeedoPermissions.missing(this)
        if (missing.isNotEmpty()) permissionRequest.launch(missing.toTypedArray()) else LinkService.refresh(this)
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
