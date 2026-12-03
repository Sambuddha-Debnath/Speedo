package com.speedo.car.nav

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import com.speedo.car.Glance
import com.speedo.car.GpsFix
import com.speedo.car.Prefs
import com.speedo.core.Destination
import com.speedo.core.LatLon
import com.speedo.core.Route
import com.speedo.core.RouteState
import com.speedo.core.RouteTracker
import com.speedo.core.VoiceAnnouncer
import java.util.concurrent.Executors

enum class NavPhase { ROUTING, WAITING_FOR_GPS, GUIDING, REROUTING, ARRIVED, FAILED }

/** One of the routes offered at the start: the fastest first. */
data class RouteOption(val route: Route, val lanes: Map<Int, List<Pair<List<String>, Boolean>>>, val tolls: Boolean)

data class NavState(
    val destination: Destination,
    val phase: NavPhase,
    val route: Route? = null,
    val progress: RouteState? = null,
    val lanes: Map<Int, List<Pair<List<String>, Boolean>>> = emptyMap(),
    val message: String? = null,
    val muted: Boolean = false,
    val arrivalAtMillis: Long? = null,
    /** Routes offered at the start (fastest first) and the one being followed. */
    val options: List<RouteOption> = emptyList(),
    val chosen: Int = 0,
)

/**
 * Speedo's own turn-by-turn: route from OSRM, progress from each GPS fix, spoken prompts,
 * automatic reroute when the car leaves the route.
 */
class Navigator(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var tracker: RouteTracker? = null
    private val announcer = VoiceAnnouncer()
    private var lastRouteRequest = 0L
    private var generation = 0
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                tts?.setOnUtteranceProgressListener(progress)
                val chosen = if (Prefs.str(context, "voice_voice", "English (India)") == "English (UK)") java.util.Locale.UK else java.util.Locale("en", "IN")
                setVoice(chosen)
            }
        }
    }

    /** Picks the spoken voice's accent when the phone has it. */
    fun setVoice(locale: java.util.Locale) {
        if (!ttsReady) return
        if ((tts?.isLanguageAvailable(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE) tts?.language = locale
    }

    fun shutdown() {
        worker.shutdownNow()
        tts?.shutdown()
    }

    fun start(destination: Destination) {
        generation++
        tracker = null
        announcer.reset()
        val muted = !Prefs.voice(context)
        Glance.update { it.copy(destination = destination, nav = NavState(destination, NavPhase.ROUTING, muted = muted)) }
        val fix = Glance.state.value.gps
        if (fix == null) {
            Glance.update { s -> s.copy(nav = s.nav?.copy(phase = NavPhase.WAITING_FOR_GPS, message = "Waiting for GPS…")) }
            return
        }
        route(fix, destination, reroute = false)
    }

    /** Switches to another of the routes offered at the start. */
    fun choose(index: Int) {
        val nav = Glance.state.value.nav ?: return
        val option = nav.options.getOrNull(index) ?: return
        if (index == nav.chosen) return
        tracker = RouteTracker(option.route)
        announcer.reset()
        Glance.update { s -> s.copy(nav = s.nav?.copy(route = option.route, lanes = option.lanes, chosen = index, progress = null)) }
        Glance.log("Route ${index + 1} chosen: ${"%.1f".format(option.route.distanceM / 1000)} km, ${(option.route.durationS / 60).toInt()} min${if (option.tolls) ", tolls" else ""}")
        Glance.state.value.gps?.let { guide(it, Glance.state.value.nav ?: return) }
    }

    fun stop() {
        generation++
        tracker = null
        Glance.update { it.copy(nav = null) }
    }

    fun setMuted(muted: Boolean) {
        Prefs.setVoice(context, !muted)
        if (muted) tts?.stop()
        Glance.update { s -> s.copy(nav = s.nav?.copy(muted = muted)) }
    }

    /** Called with every GPS fix. */
    fun onFix(fix: GpsFix) {
        val nav = Glance.state.value.nav ?: return
        when (nav.phase) {
            NavPhase.WAITING_FOR_GPS -> route(fix, nav.destination, reroute = false)
            NavPhase.GUIDING -> guide(fix, nav)
            else -> Unit
        }
    }

    private fun route(fix: GpsFix, destination: Destination, reroute: Boolean) {
        val now = System.currentTimeMillis()
        if (reroute && now - lastRouteRequest < 15_000) return
        lastRouteRequest = now
        val gen = generation
        Glance.update { s -> s.copy(nav = s.nav?.copy(phase = if (reroute) NavPhase.REROUTING else NavPhase.ROUTING, message = if (reroute) "Rerouting…" else "Finding a route…")) }
        if (reroute) say("Rerouting")
        worker.execute {
            val result = runCatching {
                RouteClient.fetchAll(LatLon(fix.lat, fix.lon), LatLon(destination.lat, destination.lon), fix.bearing?.toDouble(), alternatives = !reroute)
            }
            main.post {
                if (gen != generation) return@post
                result.onSuccess { all ->
                    val r = all.first()
                    val options = if (reroute) Glance.state.value.nav?.options.orEmpty() else all.map { RouteOption(it.route, it.lanes, it.tolls) }
                    tracker = RouteTracker(r.route).also { if (reroute) it.markJoined() }
                    announcer.reset()
                    val first = r.route.steps.getOrNull(1)?.instruction
                    Glance.update { s ->
                        s.copy(nav = s.nav?.copy(phase = NavPhase.GUIDING, route = r.route, lanes = r.lanes, message = null, progress = null,
                            options = options, chosen = if (reroute) -1 else 0))
                    }
                    Glance.log("Route: ${"%.1f".format(r.route.distanceM / 1000)} km, ${(r.route.durationS / 60).toInt()} min")
                    if (!reroute && first != null) say("Starting route. ${first}.")
                    lastTrafficCheck = 0L
                    guide(fix, Glance.state.value.nav ?: return@post)
                }.onFailure { e ->
                    Glance.log("Routing failed: ${e.message}")
                    Glance.update { s -> s.copy(nav = s.nav?.copy(phase = if (reroute) NavPhase.GUIDING else NavPhase.FAILED, message = "No route: ${e.message ?: "check the internet"}")) }
                }
            }
        }
    }

    private var lastTrafficCheck = 0L

    /** With a TomTom key, every 5 minutes: the time left with live traffic sets the arrival time. */
    private fun checkTraffic(fix: GpsFix, nav: NavState, t: RouteTracker, remainingM: Double) {
        if (!Traffic.enabled) return
        val now = System.currentTimeMillis()
        if (now - lastTrafficCheck < 300_000) return
        lastTrafficCheck = now
        val gen = generation
        worker.execute {
            val s = runCatching { Traffic.travelTimeS(LatLon(fix.lat, fix.lon), LatLon(nav.destination.lat, nav.destination.lon)) }
                .onFailure { Glance.log("Traffic unavailable: ${it.message}") }.getOrNull() ?: return@execute
            main.post { if (gen == generation && tracker === t) t.useTrafficEstimate(s, remainingM) }
        }
    }

    private fun guide(fix: GpsFix, nav: NavState) {
        val t = tracker ?: return
        val route = nav.route ?: return
        val state = t.update(LatLon(fix.lat, fix.lon), fix.accuracy?.toDouble(), fix.speedKmh?.toDouble(), fix.bearing?.toDouble(), fix.timeMillis)
        val arrival = System.currentTimeMillis() + (state.remainingS * 1000).toLong()
        if (state.arrived) {
            Glance.update { s -> s.copy(nav = s.nav?.copy(phase = NavPhase.ARRIVED, progress = state, message = "You have arrived", arrivalAtMillis = arrival)) }
            say("You have arrived")
            main.postDelayed({ if (Glance.state.value.nav?.phase == NavPhase.ARRIVED) stop() }, 20_000)
            return
        }
        Glance.update { s -> s.copy(nav = s.nav?.copy(progress = state, arrivalAtMillis = arrival)) }
        checkTraffic(fix, nav, t, state.remainingM)
        if (state.offRoute) {
            Glance.log("Off route by ${state.offsetM.toInt()} m; rerouting")
            route(fix, nav.destination, reroute = true)
            return
        }
        announcer.next(route, state, fix.speedKmh?.toDouble())?.let(::say)
    }

    /** Reads a message aloud (iPhone tab "Play"); not tied to route voice mute. */
    fun readAloud(text: String) {
        if (!ttsReady) return
        speak(text, "speedo-msg-${System.nanoTime()}")
    }

    private fun say(text: String) {
        if (Glance.state.value.nav?.muted == true || !ttsReady) return
        speak(text, "speedo-${System.nanoTime()}")
    }

    /**
     * Speaks on the speaker chosen in Settings → Voice. "Automatic" lets Android pick (the car when
     * connected); a chosen speaker gets the speech as a short file played on exactly that device.
     */
    private fun speak(text: String, id: String) {
        val t = tts ?: return
        if (!com.speedo.car.audio.AudioRoutes.routed()) {
            t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
            return
        }
        val file = java.io.File(context.cacheDir, "$id.wav")
        files[id] = file
        if (t.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) {
            files.remove(id)
            t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
        }
    }

    private val files = java.util.concurrent.ConcurrentHashMap<String, java.io.File>()

    private val progress = object : android.speech.tts.UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) {
            files.remove(utteranceId ?: return)?.let { com.speedo.car.audio.AudioRoutes.playFile(it) }
        }
        @Deprecated("Deprecated in Android")
        override fun onError(utteranceId: String?) { files.remove(utteranceId ?: return)?.delete() }
    }
}
