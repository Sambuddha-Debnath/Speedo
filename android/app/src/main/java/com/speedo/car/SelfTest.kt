package com.speedo.car

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.speedo.car.dest.DestinationResolver
import com.speedo.car.nav.RouteClient
import com.speedo.core.AmsCommand
import com.speedo.core.DestinationParser
import com.speedo.core.DestinationRequest
import com.speedo.core.GpsVehicleEstimator
import com.speedo.core.LatLon
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings → About → Self-test: checks Speedo on the real phone, one step at a time, with no
 * computer. Automatic checks run by themselves; steps that need the person (hear a sound, play a
 * song, send a message) show a prompt with Yes / No / Skip. Nothing it does changes settings,
 * places or trips. Results can be shared as a text report.
 */
object SelfTest {
    enum class Status { WAITING, RUNNING, PASS, FAIL, WARN, SKIPPED }

    data class Step(
        val title: String,
        val status: Status = Status.WAITING,
        val detail: String = "",
        /** Shown while the step needs the person. */
        val prompt: String? = null,
        /** True: the prompt asks a yes/no question. False: it waits for something to happen (Skip only). */
        val question: Boolean = false,
    )

    val steps = mutableStateListOf<Step>()
    var running by mutableStateOf(false)
        private set
    var finishedAt by mutableStateOf<String?>(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var reply: CompletableDeferred<Boolean?>? = null
    private var auto = false

    private val CUBBON = LatLon(12.9763, 77.5929)
    private val LALBAGH = LatLon(12.9507, 77.5848)
    private val VIDHANA = LatLon(12.9716, 77.5946)

    /** The person's answer to the current prompt: true yes, false no, null skip. */
    fun answer(yes: Boolean?) {
        reply?.complete(yes)
    }

    fun stop() {
        job?.cancel()
        reply?.complete(null)
        running = false
    }

    /** [automatic]: skip every step that needs a person (used by the emulator tour). */
    fun start(context: Context, automatic: Boolean = false) {
        stop()
        auto = automatic
        steps.clear()
        TITLES.forEach { steps += Step(it) }
        finishedAt = null
        running = true
        Glance.log("Self-test started")
        job = scope.launch {
            try {
                runAll(context.applicationContext)
            } finally {
                running = false
                finishedAt = SimpleDateFormat("d MMM HH:mm", Locale.US).format(Date())
                Glance.log("Self-test finished: ${count(Status.PASS)} passed, ${count(Status.FAIL)} failed, ${count(Status.WARN)} warnings")
                LogFiles.saveTest(report())
            }
        }
    }

    fun count(s: Status) = steps.count { it.status == s }

    private val TITLES = listOf(
        "Permissions", "Runs in the background", "Display over other apps", "Bluetooth", "Location services",
        "GPS fix", "Internet", "Speed limit for this road", "Place search near you", "Google Maps share",
        "Map link (geo:)", "iPhone send page", "Route and turn-by-turn", "Spoken directions", "Speed alert chime",
        "iPhone link", "iPhone battery", "Now playing", "Music controls", "Message alert", "Call alert",
        "Comes to the front on power", "No crashes",
    )

    // ---- step plumbing ---------------------------------------------------------------------

    private var index = 0

    private fun set(status: Status, detail: String = "", prompt: String? = null, question: Boolean = false) {
        steps[index] = steps[index].copy(status = status, detail = detail, prompt = prompt, question = question)
    }

    private fun pass(detail: String = "") = set(Status.PASS, detail)
    private fun fail(detail: String) = set(Status.FAIL, detail)
    private fun warn(detail: String) = set(Status.WARN, detail)
    private fun skip(detail: String) = set(Status.SKIPPED, detail)

    /** Asks a yes/no question. */
    private suspend fun ask(prompt: String, detail: String = ""): Boolean? {
        if (auto) return null
        val r = CompletableDeferred<Boolean?>()
        reply = r
        set(Status.RUNNING, detail, prompt, question = true)
        return r.await()
    }

    /** True when the last [waitFor] ended because the person tapped Skip. */
    private var userSkipped = false

    /** Shows [prompt] and waits until [done] returns non-null, the person taps Skip, or [seconds] pass. */
    private suspend fun <T> waitFor(prompt: String?, seconds: Int, done: () -> T?): T? {
        done()?.let { return it }
        if (auto && prompt != null) return null
        val r = CompletableDeferred<Boolean?>()
        reply = r
        userSkipped = false
        set(Status.RUNNING, "", prompt)
        val until = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < until) {
            done()?.let { return it }
            if (r.isCompleted) { userSkipped = true; return null }
            withTimeoutOrNull(1000) { r.await() }
        }
        return done()
    }

    private val st get() = Glance.state.value

    private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    private fun km(a: LatLon, lat: Double, lon: Double) = GpsVehicleEstimator.haversineKm(a.lat, a.lon, lat, lon)

    private suspend fun step(i: Int, body: suspend () -> Unit) {
        index = i
        set(Status.RUNNING)
        try {
            body()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            fail("Error: ${e.javaClass.simpleName}: ${e.message}")
        }
        if (steps[i].status == Status.RUNNING) set(Status.SKIPPED, "Skipped")
    }

    // ---- the checks ------------------------------------------------------------------------

    private suspend fun runAll(c: Context) {
        var i = 0
        step(i++) {
            val needed = buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION to "Location")
                if (Build.VERSION.SDK_INT >= 31) {
                    add(Manifest.permission.BLUETOOTH_CONNECT to "Nearby devices (connect)")
                    add(Manifest.permission.BLUETOOTH_ADVERTISE to "Nearby devices (advertise)")
                }
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS to "Notifications")
            }
            val missing = needed.filterNot { has(c, it.first) }.map { it.second }
            if (missing.isEmpty()) pass(needed.joinToString { it.second } + " allowed")
            else fail("Not allowed: ${missing.joinToString()}. Tap Grant above.")
        }
        step(i++) {
            val pm = c.getSystemService(PowerManager::class.java)
            if (pm?.isIgnoringBatteryOptimizations(c.packageName) == true) pass("Battery saver won't stop the iPhone link")
            else fail("Battery optimisation is on. Settings → Start-up → Allow running in background.")
        }
        step(i++) {
            if (Settings.canDrawOverlays(c)) pass("Speedo can jump to the front when the car powers on")
            else fail("Off. Needed to come to the front on power: Settings → Start-up.")
        }
        step(i++) {
            val adapter = c.getSystemService(BluetoothManager::class.java)?.adapter
            when {
                adapter == null -> fail("This phone has no Bluetooth")
                !adapter.isEnabled -> fail("Bluetooth is off")
                else -> {
                    val adv = runCatching { adapter.isMultipleAdvertisementSupported }.getOrNull()
                    if (adv == false) fail("Bluetooth is on, but this phone can't advertise to the iPhone")
                    else pass("On, and can advertise to the iPhone")
                }
            }
        }
        step(i++) {
            val lm = c.getSystemService(LocationManager::class.java)
            if (lm?.isLocationEnabled == true) {
                val gpsOn = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
                if (gpsOn) pass("On, with GPS") else warn("On, but GPS is off: only rough location")
            } else fail("Location is off in the phone's quick settings")
        }
        step(i++) {
            val t0 = System.currentTimeMillis()
            val fix = waitFor("Waiting for GPS. Near a window or outside works best.", 120) {
                st.gps?.takeIf { System.currentTimeMillis() - it.timeMillis < 15_000 }
            }
            val secs = (System.currentTimeMillis() - t0) / 1000
            if (fix == null) fail("No GPS fix in ${secs} s")
            else {
                val acc = fix.accuracy?.toInt()
                val text = "Fix in ${secs} s, accurate to ${acc ?: "?"} m, speed ${fix.speedKmh?.toInt() ?: 0} km/h"
                if (acc != null && acc > 30) warn("$text. Accuracy is weak indoors.") else pass(text)
            }
        }
        step(i++) {
            val n = st.network
            val where = if (n.onIphoneHotspot) "on the iPhone hotspot (${n.address})" else if (n.wifi) "on Wi-Fi (${n.address})" else "on mobile data or nothing"
            if (n.internet) pass("Online, $where") else warn("No internet, $where. Search, routes and speed limits need it.")
        }
        val online = st.network.internet
        step(i++) {
            if (!online) return@step skip("Needs internet")
            val got = waitFor(null, 25) { st.speedLimitKmh ?: st.roadName }
            when {
                st.speedLimitKmh != null -> pass("${st.roadName ?: "This road"}: limit ${st.speedLimitKmh} km/h")
                got != null -> warn("Road found (${st.roadName}), but it has no speed limit on the map")
                else -> warn("No road or limit found here yet (normal when parked off-road)")
            }
        }
        step(i++) {
            if (!online) return@step skip("Needs internet")
            val d = withContext(Dispatchers.IO) { DestinationResolver.resolve(DestinationRequest.Search("Cubbon Park"), st.gps) }
            val off = km(CUBBON, d.lat, d.lon)
            if (off < 2) pass("“Cubbon Park” → ${d.label()} (right place)")
            else fail("“Cubbon Park” landed ${"%.1f".format(off)} km away: ${d.label()} at %.4f, %.4f".format(d.lat, d.lon))
        }
        step(i++) {
            val req = DestinationParser.parse("Lalbagh Botanical Garden https://maps.google.com/?q=12.9507,77.5848")
                ?: return@step fail("Couldn't read a Google Maps share")
            val d = withContext(Dispatchers.IO) { DestinationResolver.resolve(req, st.gps) }
            val off = km(LALBAGH, d.lat, d.lon)
            if (off < 0.3) pass("Lands on Lalbagh") else fail("Landed ${"%.1f".format(off)} km off: %.4f, %.4f".format(d.lat, d.lon))
        }
        step(i++) {
            val req = DestinationParser.parse("geo:12.9716,77.5946?q=12.9716,77.5946(Vidhana%20Soudha)")
                ?: return@step fail("Couldn't read a geo: link")
            val d = withContext(Dispatchers.IO) { DestinationResolver.resolve(req, st.gps) }
            val off = km(VIDHANA, d.lat, d.lon)
            if (off < 0.3) pass("Lands on ${d.label()}") else fail("Landed ${"%.1f".format(off)} km off: %.4f, %.4f".format(d.lat, d.lon))
        }
        step(i++) {
            val code = withContext(Dispatchers.IO) {
                runCatching {
                    (URL("http://127.0.0.1:8765/status").openConnection() as HttpURLConnection).run {
                        connectTimeout = 3000; readTimeout = 3000
                        responseCode.also { disconnect() }
                    }
                }.getOrNull()
            }
            val addr = st.network.address
            if (code == 200) pass(if (addr != null) "Running. On the iPhone open http://$addr:8765" else "Running. Join the iPhone hotspot to use it.")
            else fail("The page for the iPhone isn't running")
        }
        step(i++) {
            if (!online) return@step skip("Needs internet")
            val from = st.gps?.let { LatLon(it.lat, it.lon) } ?: Here.best()
            val saved = RouteClient.cacheFile
            val r = try {
                RouteClient.cacheFile = null // don't replace the saved route for dead zones
                withContext(Dispatchers.IO) { RouteClient.fetch(from, CUBBON) }
            } finally {
                RouteClient.cacheFile = saved
            }
            val road = r.route.steps.firstOrNull { it.road.isNotBlank() }?.road
            pass("To Cubbon Park: %.1f km, %d min, %d turns%s".format(
                Locale.US, r.route.distanceM / 1000, (r.route.durationS / 60).toInt(), r.route.steps.size, road?.let { ", starting on $it" } ?: "",
            ))
        }
        step(i++) {
            Controls.navigator.readAloud("This is Speedo. In 200 metres, turn left.")
            when (ask("Did you hear “In 200 metres, turn left” clearly?", "Uses the media volume")) {
                true -> pass("Heard clearly")
                false -> fail("Not heard. Check media volume and Settings → Voice.")
                null -> skip("Skipped")
            }
        }
        step(i++) {
            com.speedo.car.ui.AlertSetup.chime()
            when (ask("Did you hear the speed chime? Loud enough over road noise?", "Plays at media volume")) {
                true -> pass("Loud enough")
                false -> fail("Too quiet or not heard")
                null -> skip("Skipped")
            }
        }
        step(i++) {
            val linked = waitFor(
                "Pair the iPhone: on the iPhone, Settings → Bluetooth → tap this phone under Other Devices → Pair, then Allow notifications.",
                180,
            ) { st.link.takeIf { it.phase == LinkPhase.CONNECTED } }
            val l = st.link
            if (linked == null) fail("Not linked: ${l.phase.name.lowercase()}. ${l.detail}")
            else if (l.ancs && l.ams) pass("${l.iphoneName ?: "iPhone"} linked. Calls and messages: yes. Music: yes.")
            else warn("${l.iphoneName ?: "iPhone"} linked. Calls and messages: ${if (l.ancs) "yes" else "NO"}. Music: ${if (l.ams) "yes" else "NO"}.")
        }
        val linked = st.link.phase == LinkPhase.CONNECTED
        step(i++) {
            if (!linked) return@step skip("Needs the iPhone link")
            val b = waitFor(null, 15) { st.iphoneBattery }
            if (b != null) pass("iPhone at $b%") else fail("The iPhone didn't share its battery level")
        }
        step(i++) {
            if (!linked) return@step skip("Needs the iPhone link")
            val np = waitFor("Play a song in Spotify or Music on the iPhone.", 90) { st.nowPlaying?.takeIf { it.title.isNotBlank() } }
            if (np != null) pass("“${np.title}” by ${np.artist.ifBlank { "?" }} (${np.player.ifBlank { "player" }})") else fail("No song showed up")
        }
        step(i++) {
            val before = st.nowPlaying?.title?.takeIf { it.isNotBlank() } ?: return@step skip("Needs a song playing")
            Controls.media(AmsCommand.NEXT_TRACK)
            val changed = waitFor(null, 10) { st.nowPlaying?.title?.takeIf { it.isNotBlank() && it != before } }
            if (changed == null) return@step fail("Next didn't change the song")
            Controls.media(AmsCommand.PREVIOUS_TRACK)
            pass("Next skipped to “$changed”, then Previous went back")
        }
        step(i++) {
            if (!linked || !st.link.ancs) return@step skip("Needs the iPhone sharing notifications")
            val seen = st.notifications.map { it.uid }.toSet()
            val n = waitFor("Send yourself a WhatsApp or SMS now (or ask someone to message you).", 120) {
                st.notifications.firstOrNull { it.uid !in seen && it.category != com.speedo.core.AncsCategory.INCOMING_CALL }
            }
            when {
                n != null -> pass("Got “${n.title.ifBlank { n.appName }}” from ${n.appName}")
                userSkipped -> skip("Skipped")
                else -> fail("No new message arrived in 2 minutes. On the iPhone: Settings → Bluetooth → ⓘ next to this phone → Share System Notifications on, and Focus off.")
            }
        }
        step(i++) {
            if (!linked || !st.link.ancs) return@step skip("Needs the iPhone sharing notifications")
            val call = waitFor("Optional: call the iPhone from another phone. Tap Skip if you can't.", 120) { st.call }
            if (call == null) return@step
            when (ask("Call banner shows “${call.caller}”. Tap Decline on it. Did the call stop on the iPhone?")) {
                true -> pass("Showed “${call.caller}”; Decline works")
                false -> warn("Showed “${call.caller}”, but Decline didn't work")
                null -> pass("Showed “${call.caller}”")
            }
        }
        step(i++) {
            if (auto) return@step skip("Needs the person")
            val t0 = System.currentTimeMillis()
            val back = waitFor("Press Home, then unplug the charger and plug it back in. Speedo should come back to the front by itself within a few seconds.", 90) {
                if (Wake.powerAt > t0 && Wake.frontAt > Wake.powerAt) true else null
            }
            when {
                back == true -> pass("Came to the front ${(Wake.frontAt - Wake.powerAt) / 1000} s after the charger was plugged in")
                userSkipped -> skip("Skipped")
                Wake.powerAt <= t0 -> fail("Android never told Speedo the charger was plugged in. On realme: Settings → Battery → Speedo → allow background activity and Auto launch.")
                else -> fail("Charger seen, but Android didn't let Speedo come to the front. Turn on Display over other apps and realme's Auto launch for Speedo.")
            }
        }
        step(i++) {
            val crash = CrashLog.read(c)
            if (crash == null) pass("No crash saved") else warn("A crash was saved earlier: ${crash.lineSequence().firstOrNull { it.isNotBlank() }?.take(120)}")
        }
    }

    // ---- report ----------------------------------------------------------------------------

    fun report(): String = buildString {
        appendLine("SPEEDO SELF-TEST ${finishedAt ?: "(running)"}")
        appendLine("${count(Status.PASS)} passed · ${count(Status.FAIL)} failed · ${count(Status.WARN)} warnings · ${count(Status.SKIPPED)} skipped")
        appendLine()
        steps.forEach { s ->
            val mark = when (s.status) {
                Status.PASS -> "PASS"; Status.FAIL -> "FAIL"; Status.WARN -> "WARN"; Status.SKIPPED -> "SKIP"
                Status.RUNNING -> "....";  Status.WAITING -> "    "
            }
            appendLine("$mark  ${s.title}${if (s.detail.isNotBlank()) ": ${s.detail}" else ""}")
        }
    }

    fun share(context: Context) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "speedo-self-test.txt").apply { writeText(report() + "\n\n" + Diagnostics.report(context)) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, report())
            .putExtra(Intent.EXTRA_SUBJECT, "Speedo self-test")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share self-test").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
