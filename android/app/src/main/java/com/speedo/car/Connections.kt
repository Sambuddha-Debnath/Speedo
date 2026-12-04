package com.speedo.car

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.speedo.car.audio.AudioRoutes
import com.speedo.car.ui.IphoneSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Watches every link Speedo depends on (iPhone, internet, GPS, car audio) and both phones'
 * batteries. Says which ones are missing a little after start-up, warns when one drops, and
 * gives a short shout-out the moment it comes back. Low batteries warn at the chosen level
 * (20% by default) and again at 10%.
 */
object Connections {
    /** Speak the changes as well as showing them. Set from Settings → Phone. */
    var speak by mutableStateOf(true)

    enum class Link(val label: String) { IPHONE("iPhone link"), INTERNET("Internet"), GPS("GPS"), CAR("Car Bluetooth") }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var started = false
    private val known = mutableMapOf<Link, Boolean>()
    /** When each link was first seen down; a drop is only reported once it has lasted [GRACE_MS]. */
    private val downSince = mutableMapOf<Link, Long>()
    private val reportedDown = mutableSetOf<Link>()
    private val batteryStep = mutableMapOf<String, Int>() // phone -> 0 fine, 1 first warning, 2 critical
    private var nextId = 1L

    private const val GRACE_MS = 15_000L
    private const val START_QUIET_MS = 30_000L
    private const val GPS_STALE_MS = 12_000L
    const val CRITICAL_PCT = 10

    /** Current state of each link that applies (car only when a car is chosen in Settings). */
    fun status(s: GlanceState, now: Long = System.currentTimeMillis()): Map<Link, Boolean> = buildMap {
        put(Link.IPHONE, s.link.phase == LinkPhase.CONNECTED)
        put(Link.INTERNET, s.network.internet)
        put(Link.GPS, s.gps?.let { now - it.timeMillis < GPS_STALE_MS } == true)
        if (AudioRoutes.carName != null) put(Link.CAR, AudioRoutes.carConnected)
    }

    fun start() {
        if (started) return
        started = true
        val t0 = System.currentTimeMillis()
        scope.launch {
            var summarised = false
            while (true) {
                delay(3_000)
                val s = Glance.state.value
                if (s.demo) continue
                val now = System.currentTimeMillis()
                val st = status(s, now)
                if (now - t0 < START_QUIET_MS) { st.forEach { (k, v) -> known[k] = v; if (!v) downSince.putIfAbsent(k, now) else downSince.remove(k) }; continue }
                if (!summarised) {
                    summarised = true
                    val missing = st.filterValues { !it }.keys
                    if (missing.isNotEmpty()) {
                        reportedDown += missing
                        post("Not connected: " + missing.joinToString(", ") { it.label }, good = false,
                            spoken = "Not connected: " + missing.joinToString(", ") { it.label })
                    }
                }
                for ((k, up) in st) {
                    if (up) {
                        downSince.remove(k)
                        if (k in reportedDown) {
                            reportedDown -= k
                            post("${k.label} connected", good = true, spoken = "${k.label} connected")
                        }
                    } else {
                        val since = downSince.getOrPut(k) { now }
                        if (k !in reportedDown && now - since >= GRACE_MS) {
                            reportedDown += k
                            post("${k.label} lost", good = false, spoken = "${k.label} lost")
                        }
                    }
                    known[k] = up
                }
                battery("iPhone", s.iphoneBattery, charging = false)
                battery("This phone", s.phoneBattery, s.phoneCharging)
            }
        }
    }

    private fun battery(name: String, pct: Int?, charging: Boolean) {
        if (pct == null) return
        val warnAt = IphoneSetup.batteryWarn
        val step = when { charging -> 0; pct <= CRITICAL_PCT -> 2; pct <= warnAt -> 1; else -> 0 }
        val was = batteryStep[name] ?: 0
        // Re-arm only once it has climbed a little above the line, so 20↔21% doesn't nag.
        if (step < was && (charging || pct >= (if (was == 2) CRITICAL_PCT else warnAt) + 3)) batteryStep[name] = step
        if (step > was) {
            batteryStep[name] = step
            if (step == 2) post("$name battery $pct%: plug it in now", good = false, spoken = "$name battery at $pct percent. Plug it in.")
            else post("$name battery $pct%: charge soon", good = false, spoken = "$name battery low, $pct percent.")
        }
    }

    private fun post(text: String, good: Boolean, spoken: String) {
        val id = nextId++
        Glance.log(text)
        Glance.update { it.copy(notice = Notice(id, text, good)) }
        if (speak) runCatching { Controls.navigator.readAloud(spoken) }
        scope.launch {
            delay(6_000)
            Glance.update { if (it.notice?.id == id) it.copy(notice = null) else it }
        }
    }
}
