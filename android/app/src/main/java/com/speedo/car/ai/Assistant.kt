package com.speedo.car.ai

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.speedo.car.Controls
import com.speedo.car.Glance
import com.speedo.car.GlanceState
import com.speedo.car.audio.AudioRoutes
import com.speedo.car.dest.DestinationResolver
import com.speedo.car.ui.IphoneSetup
import com.speedo.car.ui.Screen
import com.speedo.car.ui.Ui
import com.speedo.car.ui.Units
import com.speedo.core.AmsCommand
import com.speedo.core.Instructions
import com.speedo.core.PhoneNotification
import com.speedo.core.VoiceAction
import com.speedo.core.VoiceCommand
import com.speedo.core.VoiceCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Speedo's voice assistant, all on the phone: Whisper turns speech into text, common requests
 * are matched instantly, and anything else goes to the language model, which answers with one
 * action from a fixed list and one short spoken line. It only uses the car's own numbers.
 */
object Assistant {
    enum class Phase { IDLE, LISTENING, HEARING, THINKING, ANSWER, ERROR }

    var phase by mutableStateOf(Phase.IDLE)
    var heard by mutableStateOf("")
    var answer by mutableStateOf("")
    var level by mutableStateOf(0f)
    /** A longer text for the parked screens (trip story, message summary). */
    var busyWith by mutableStateOf<String?>(null)

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    @Volatile private var cancelled = false
    private var warmed = false

    fun init(c: Context) {
        app = c.applicationContext
        ModelStore.init(c)
        scope.launch {
            while (true) {
                delay(60_000)
                AiEngine.idleCheck()
            }
        }
        // Warm the language model a minute after start, so the first question is quick.
        scope.launch { delay(60_000); warmUp() }
    }

    fun onModelsChanged() { scope.launch { warmed = false; warmUp() } }

    /** Why the assistant can't listen yet, or null when it can. */
    fun notReady(): String? = when {
        !AiSetup.enabled -> "The assistant is off in Settings"
        AiEngine.nativeProblem() != null -> "The assistant didn't start on this phone (${AiEngine.nativeProblem()})"
        !ModelStore.isReady(AiSetup.speechModel) -> "Download the speech model first: Settings, Assistant"
        ContextCompat.checkSelfPermission(app, android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> "Speedo needs the microphone permission"
        else -> null
    }

    /** One line for the Settings group list. */
    fun summary(): String = when {
        !AiSetup.enabled -> "Off"
        !ModelStore.isReady(AiSetup.speechModel) -> "Models not downloaded"
        languageReady() -> "Ready"
        else -> "Quick commands only"
    }

    fun languageReady() = AiSetup.useLanguageModel && ModelStore.isReady(AiSetup.languageModel)

    /** The mic button: start listening, or stop whatever is happening. */
    fun toggle() {
        if (phase == Phase.LISTENING || phase == Phase.HEARING || phase == Phase.THINKING) { cancel(); return }
        notReady()?.let { show(Phase.ERROR, "", it); speak(it); return }
        cancelled = false
        job = scope.launch { listenAndAct() }
    }

    fun cancel() {
        cancelled = true
        AiEngine.stopGenerating()
        job?.cancel()
        phase = Phase.IDLE
    }

    fun dismiss() { if (phase == Phase.ANSWER || phase == Phase.ERROR) phase = Phase.IDLE }

    /** A typed request (Settings → Assistant → Try it), skipping the mic. */
    fun ask(text: String) {
        cancelled = false
        job = scope.launch {
            heard = text
            act(text, System.currentTimeMillis(), "typed")
        }
    }

    private suspend fun listenAndAct() {
        heard = ""; answer = ""
        phase = Phase.LISTENING
        AudioRoutes.chime()
        delay(450)
        val t0 = System.currentTimeMillis()
        val got = withContext(Dispatchers.IO) {
            runCatching { VoiceInput.record({ l -> scope.launch { level = l } }, { cancelled }) }
        }
        level = 0f
        if (cancelled) return
        got.exceptionOrNull()?.let { e -> show(Phase.ERROR, "", "The mic didn't start: ${e.message}"); AiLog.event("Mic error: ${e.message}"); return }
        val audio = got.getOrNull() ?: run { show(Phase.ERROR, "", "I didn't hear anything. Tap the mic and speak after the beep."); return }
        phase = Phase.HEARING
        val t1 = System.currentTimeMillis()
        val text = withContext(AiEngine.dispatcher) {
            AiEngine.speech()?.transcribe(audio.pcm, 4, hint())
        }
        val t2 = System.currentTimeMillis()
        AiLog.event("Heard on ${audio.device} (${audio.pcm.size / 16} ms audio, loudest ${(audio.peak * 100).toInt()}%) in ${t2 - t1} ms: \"${text ?: "?"}\"")
        if (cancelled) return
        if (text.isNullOrBlank() || VoiceCommands.normalise(text).isBlank()) {
            show(Phase.ERROR, "", "Sorry, I didn't catch that.")
            return
        }
        heard = text
        act(text, t0, audio.device)
    }

    /** Words the speech model should expect: Speedo's own names and the person's places. */
    private fun hint(): String {
        val p = Glance.state.value.places
        val names = (p.favourites + p.recents).mapNotNull { it.name }.take(12).joinToString(", ")
        return "Speedo, take me home, next song, what's my ETA. $names"
    }

    private suspend fun act(text: String, t0: Long, via: String) {
        val quick = VoiceCommands.quick(text)
        val cmd: VoiceCommand = quick ?: run {
            if (!languageReady()) {
                VoiceCommand(VoiceAction.ANSWER, say = "I can do music, directions, messages and car questions. For other questions, download the language model in Settings.")
            } else {
                phase = Phase.THINKING
                think(text) ?: VoiceCommand(VoiceAction.ANSWER, say = "Sorry, I couldn't work that out.")
            }
        }
        if (cancelled) return
        val said = perform(cmd)
        AiLog.event("Request \"$text\" via $via → ${if (quick != null) "instant" else "model"} ${cmd.action.key}${cmd.arg.ifBlank { null }?.let { " ($it)" } ?: ""} → \"$said\" in ${System.currentTimeMillis() - t0} ms")
    }

    // ---- the language model ---------------------------------------------------------------------

    private val SYSTEM = """
You are Speedo, the voice assistant on a car's dashboard screen. The driver speaks to you while driving.
Reply with exactly one JSON object: {"action": "...", "arg": "...", "say": "..."}.
Actions:
- answer: only speak (arg empty)
- navigate: drive somewhere; arg is the place as the driver named it
- go_home, go_work, end_route
- music_play, music_pause, music_next, music_previous
- read_messages: read new phone messages aloud
- quiet_on, quiet_off: hold messages except calls / let them through again
- voice_mute, voice_unmute: spoken directions off / on
- save_spot: remember where the car is now
- show: open a screen; arg is one of home, location, trips, places, phone, settings
Rules:
- "say" is one or two short spoken sentences, at most 25 words, no lists, no emoji, no markdown.
- Use only facts given under CAR NOW. If something isn't there, say you don't know.
- Never invent places, numbers, messages or traffic.
- If a request needs the driver to read or type, or could distract them, suggest doing it when parked.
- For "find a petrol pump / cafe / ATM nearby", use navigate with that as arg.
Examples:
Driver: find me a petrol pump → {"action": "navigate", "arg": "petrol pump", "say": "Looking for the nearest petrol pump."}
Driver: I'm tired → {"action": "answer", "arg": "", "say": "Please take a break soon. Want me to find a cafe nearby?"}
Driver: turn the music off → {"action": "music_pause", "arg": "", "say": "Pausing the music."}
""".trim()

    private suspend fun think(text: String): VoiceCommand? = withContext(AiEngine.dispatcher) {
        val llm = AiEngine.language() ?: return@withContext null
        val user = "CAR NOW:\n${facts(Glance.state.value)}\n\nDriver: $text"
        val prompt = chat(llm, SYSTEM, user)
        val t = System.currentTimeMillis()
        val out = llm.generate(prompt, 120, 0f, VoiceCommands.GRAMMAR) ?: return@withContext null
        AiLog.event("Model answer in ${System.currentTimeMillis() - t} ms: $out")
        VoiceCommands.fromModel(out)
    }

    /** The model's own chat format, or ChatML (Qwen's) when it has none built in. */
    private fun chat(llm: com.speedo.llm.Llama, system: String, user: String): String =
        llm.format(listOf("system" to system, "user" to user))
            ?: "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"

    /** Processes the fixed instructions once, so later questions only pay for their own words. */
    private suspend fun warmUp() {
        if (warmed || !AiSetup.enabled || !languageReady()) return
        if (com.speedo.car.Power.mode(Glance.state.value) == com.speedo.car.Power.Mode.SAVER) return
        withContext(AiEngine.dispatcher) {
            val llm = AiEngine.language() ?: return@withContext
            val t = System.currentTimeMillis()
            llm.generate(chat(llm, SYSTEM, "CAR NOW:\n(none)\n\nDriver: hello"), 1, 0f, VoiceCommands.GRAMMAR)
            AiLog.event("Warmed the language model in ${System.currentTimeMillis() - t} ms")
            warmed = true
        }
    }

    /** Free text from the language model (summaries, trip stories). Null when it isn't available. */
    suspend fun write(instruction: String, material: String, maxTokens: Int = 160): String? {
        if (!languageReady()) return null
        return withContext(AiEngine.dispatcher) {
            val llm = AiEngine.language() ?: return@withContext null
            val sys = "You write short, plain, friendly English for a driver. No lists, no markdown, no emoji. Use only the facts given."
            val prompt = chat(llm, sys, "$instruction\n\n$material /no_think")
            val t = System.currentTimeMillis()
            val out = llm.generate(prompt, maxTokens, 0.3f)?.let(VoiceCommands::stripThinking)?.trim()
            AiLog.event("Wrote ${out?.length ?: 0} chars in ${System.currentTimeMillis() - t} ms for: ${instruction.take(60)}")
            out?.ifBlank { null }
        }
    }

    // ---- what the car knows right now ----------------------------------------------------------

    private fun facts(s: GlanceState): String {
        val now = System.currentTimeMillis()
        val lines = mutableListOf<String>()
        lines += "Time: ${Units.clock(now)}, ${Calendar.getInstance().getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, java.util.Locale.ENGLISH)}"
        s.vehicle.speedKmh?.let { lines += "Speed: ${Units.speed(it)} ${Units.speedUnit}" }
        s.speedLimitKmh?.let { lines += "Speed limit: ${Units.limit(it)} ${Units.speedUnit}" }
        s.roadName?.let { lines += "Road: $it" }
        s.vehicle.altitudeM?.let { lines += "Altitude: ${Units.altitude(it)} ${Units.altitudeUnit}" }
        val nav = s.nav
        if (nav != null) {
            val p = nav.progress
            lines += "Navigating to: ${nav.destination.label()}"
            p?.let {
                lines += "Remaining: ${Instructions.shortDistance(it.remainingM)}, about ${(it.remainingS / 60).roundToInt()} min"
                (nav.arrivalAtMillis ?: (now + (it.remainingS * 1000).toLong())).let { a -> lines += "Arrival: ${Units.clock(a)}" }
                nav.route?.steps?.getOrNull(it.nextStep)?.let { st -> lines += "Next turn: ${st.instruction} in ${Instructions.shortDistance(it.distanceToNextM)}" }
            }
        } else lines += "Not navigating"
        s.places.home?.let { lines += "Home is saved" }
        s.places.work?.let { lines += "Work is saved" }
        com.speedo.car.weather.Outdoors.weather.value?.let { w ->
            lines += "Weather: ${Units.temp(w.tempC)}${Units.tempUnit}, ${w.sky.label}" + (w.rainChancePct?.let { ", rain chance $it%" } ?: "") + (w.alert?.let { ", $it" } ?: "")
        }
        s.iphoneBattery?.let { lines += "iPhone battery: $it%" }
        s.phoneBattery?.let { lines += "Dashboard phone battery: $it%" + if (s.phoneCharging) " (charging)" else "" }
        s.nowPlaying?.takeIf { it.hasTrack }?.let { lines += "Playing: ${it.title} by ${it.artist}" }
        val unread = s.notifications.count { !it.preExisting && IphoneSetup.allowed(it) }
        lines += "New messages this drive: $unread"
        val t = s.vehicle.trip
        lines += "This trip: ${"%.1f".format(java.util.Locale.US, t.distanceKm)} km"
        return lines.joinToString("\n")
    }

    // ---- doing it ----------------------------------------------------------------------------

    /** Carries out [c] and returns what was said. */
    private suspend fun perform(c: VoiceCommand): String {
        val s = Glance.state.value
        val say: String = when (c.action) {
            VoiceAction.CANCEL -> { phase = Phase.IDLE; return "" }
            VoiceAction.ANSWER -> c.say
            VoiceAction.MUSIC_NEXT -> { Controls.media(AmsCommand.NEXT_TRACK); "" }
            VoiceAction.MUSIC_PREVIOUS -> { Controls.media(AmsCommand.PREVIOUS_TRACK); "" }
            VoiceAction.MUSIC_PAUSE -> { Controls.media(AmsCommand.PAUSE); "" }
            VoiceAction.MUSIC_PLAY -> { Controls.media(AmsCommand.PLAY); "" }
            VoiceAction.GO_HOME -> s.places.home?.let { Controls.navigateTo(it); "Taking you home." } ?: "Home isn't saved yet. Set it on the Places screen."
            VoiceAction.GO_WORK -> s.places.work?.let { Controls.navigateTo(it); "Taking you to work." } ?: "Work isn't saved yet. Set it on the Places screen."
            VoiceAction.END_ROUTE -> if (s.nav != null) { Controls.stopNavigation(); "Route ended." } else "There's no route to end."
            VoiceAction.NAVIGATE -> navigate(c.arg.ifBlank { return speakAndShow("Where to?") })
            VoiceAction.READ_MESSAGES -> readMessages(s)
            VoiceAction.QUIET_ON -> { IphoneSetup.quietDrive = true; IphoneSetup.save(app); "Quiet drive on. Only calls come through." }
            VoiceAction.QUIET_OFF -> { IphoneSetup.quietDrive = false; IphoneSetup.save(app); "Quiet drive off." }
            VoiceAction.VOICE_MUTE -> { Controls.setVoiceMuted(true); "Directions muted." }
            VoiceAction.VOICE_UNMUTE -> { Controls.setVoiceMuted(false); "Directions on." }
            VoiceAction.SAVE_SPOT -> Controls.saveHere()?.let { "Saved this spot." } ?: "No GPS fix yet, so I can't save this spot."
            VoiceAction.SHOW -> {
                val screen = when (c.arg.lowercase()) {
                    "home" -> Screen.HOME; "location" -> Screen.LOCATION; "trips" -> Screen.TRIPS
                    "places" -> Screen.PLACES; "phone" -> Screen.IPHONE; "settings" -> Screen.SETTINGS; else -> null
                }
                screen?.let { Ui.screen = it; "" } ?: "I can open Home, Location, Trips, Places, Phone or Settings."
            }
            VoiceAction.ASK_SPEED -> s.vehicle.speedKmh?.let { "You're doing ${Units.speed(it)} ${spokenUnit()}." + (s.speedLimitKmh?.let { l -> " The limit is ${Units.limit(l)}." } ?: "") } ?: "No speed yet; waiting for GPS."
            VoiceAction.ASK_LIMIT -> s.speedLimitKmh?.let { "The limit here is ${Units.limit(it)} ${spokenUnit()}." } ?: "I don't know the limit on this road."
            VoiceAction.ASK_ETA -> s.nav?.progress?.let { p ->
                val arrive = s.nav.arrivalAtMillis ?: (System.currentTimeMillis() + (p.remainingS * 1000).toLong())
                "About ${(p.remainingS / 60).roundToInt().coerceAtLeast(1)} minutes, ${Instructions.spokenDistance(p.remainingM)} to go. You'll arrive around ${Units.clock(arrive)}."
            } ?: "You're not navigating anywhere right now."
            VoiceAction.ASK_BATTERY -> listOfNotNull(
                s.iphoneBattery?.let { "iPhone $it percent" },
                s.phoneBattery?.let { "this phone $it percent" + if (s.phoneCharging) " and charging" else "" },
            ).joinToString(", ").ifBlank { "I can't read the batteries right now" }.replaceFirstChar { it.uppercase() } + "."
            VoiceAction.ASK_WEATHER -> com.speedo.car.weather.Outdoors.weather.value?.let { w ->
                "${Units.temp(w.tempC)} degrees and ${w.sky.label.lowercase()}." + (w.alert?.let { " $it." } ?: w.rainChancePct?.takeIf { it >= 30 }?.let { " $it percent chance of rain." } ?: "")
            } ?: "I don't have the weather yet; it needs internet."
            VoiceAction.ASK_TIME -> "It's ${Units.clock(System.currentTimeMillis())}."
            VoiceAction.ASK_ALTITUDE -> s.vehicle.altitudeM?.let { "You're about ${Units.altitude(it)} ${if (Units.altitudeUnit == "m") "metres" else "feet"} above sea level." } ?: "No altitude yet."
            VoiceAction.ASK_SONG -> s.nowPlaying?.takeIf { it.hasTrack }?.let { "This is ${it.title} by ${it.artist}." } ?: "Nothing is playing right now."
        }
        return speakAndShow(say.ifBlank { if (c.say.isNotBlank() && c.action != VoiceAction.ANSWER) c.say else "" })
    }

    private fun spokenUnit() = if (Units.speedUnit == "mph") "miles an hour" else "kilometres an hour"

    private fun speakAndShow(text: String): String {
        if (text.isBlank()) { phase = Phase.IDLE; return "" }
        show(Phase.ANSWER, heard, text)
        speak(text)
        return text
    }

    private fun show(p: Phase, h: String, a: String) {
        heard = h; answer = a; phase = p
        val shownAt = System.currentTimeMillis()
        scope.launch {
            delay(8_000)
            if ((phase == Phase.ANSWER || phase == Phase.ERROR) && answer == a && System.currentTimeMillis() - shownAt >= 7_900) phase = Phase.IDLE
        }
    }

    private fun speak(text: String) { if (AiSetup.speakAnswers) Controls.navigator.readAloud(text) }

    private suspend fun navigate(place: String): String {
        phase = Phase.THINKING
        val gps = Glance.state.value.gps
        val found = withContext(Dispatchers.IO) { runCatching { DestinationResolver.search(place, gps) } }
        return found.fold(
            onSuccess = { d ->
                Controls.navigateTo(d)
                "Taking you to ${d.label()}."
            },
            onFailure = { "I couldn't find $place nearby." },
        )
    }

    private suspend fun readMessages(s: GlanceState): String {
        val list = s.notifications.filter { !it.preExisting && IphoneSetup.allowed(it) }.sortedByDescending { it.receivedAtMillis }.take(5)
        if (list.isEmpty()) return "No new messages."
        val moving = (s.vehicle.speedKmh ?: 0.0) > 5
        if (languageReady() && AiSetup.summariseMessages && (list.size > 1 || list.first().message.length > 160)) {
            phase = Phase.THINKING
            val material = list.joinToString("\n") { "${it.title.ifBlank { it.appName }} on ${it.appName}: ${it.message.take(400)}" }
            write("Summarise these new phone messages for a driver in at most three short sentences. Say who each is from.", material)?.let { return it }
        }
        if (moving && list.size > 2) return "You have ${list.size} new messages. Latest from ${list.first().title.ifBlank { list.first().appName }}: ${list.first().message.take(160)}"
        return list.joinToString(". ") { "${it.title.ifBlank { it.appName }} says ${it.message.take(200)}" }
    }

    /**
     * Reads an incoming message aloud (Phone settings "Read aloud"). Long ones, or several from
     * the same person, are summarised first when the language model is there.
     */
    fun readIncoming(n: PhoneNotification, fallback: () -> Unit) {
        if (!AiSetup.enabled || !AiSetup.summariseMessages || !languageReady() || n.message.length < 160) { fallback(); return }
        scope.launch {
            val who = n.title.ifBlank { n.appName }
            val text = write("Summarise this message for a driver in one sentence of at most 20 words. Start with who it's from.", "$who on ${n.appName}: ${n.message.take(800)}", 60)
            if (text == null) fallback() else Controls.navigator.readAloud(text)
        }
    }
}
