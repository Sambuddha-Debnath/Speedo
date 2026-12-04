package com.speedo.core

/** What the assistant should do after hearing the driver. */
enum class VoiceAction(val key: String) {
    ANSWER("answer"), NAVIGATE("navigate"), GO_HOME("go_home"), GO_WORK("go_work"), END_ROUTE("end_route"),
    MUSIC_PLAY("music_play"), MUSIC_PAUSE("music_pause"), MUSIC_NEXT("music_next"), MUSIC_PREVIOUS("music_previous"),
    READ_MESSAGES("read_messages"), QUIET_ON("quiet_on"), QUIET_OFF("quiet_off"),
    VOICE_MUTE("voice_mute"), VOICE_UNMUTE("voice_unmute"), SAVE_SPOT("save_spot"), SHOW("show"),
    // Answered straight from the car's own numbers, no language model needed.
    ASK_SPEED("ask_speed"), ASK_ETA("ask_eta"), ASK_LIMIT("ask_limit"), ASK_BATTERY("ask_battery"),
    ASK_WEATHER("ask_weather"), ASK_TIME("ask_time"), ASK_ALTITUDE("ask_altitude"), ASK_SONG("ask_song"),
    CANCEL("cancel");

    companion object {
        /** Actions the language model may choose (the ASK_ ones it answers itself with "answer"). */
        val forModel = listOf(
            ANSWER, NAVIGATE, GO_HOME, GO_WORK, END_ROUTE, MUSIC_PLAY, MUSIC_PAUSE, MUSIC_NEXT, MUSIC_PREVIOUS,
            READ_MESSAGES, QUIET_ON, QUIET_OFF, VOICE_MUTE, VOICE_UNMUTE, SAVE_SPOT, SHOW,
        )
        fun of(key: String) = entries.firstOrNull { it.key == key.trim().lowercase() }
    }
}

data class VoiceCommand(val action: VoiceAction, val arg: String = "", val say: String = "")

/**
 * Turns what the driver said into an action. Common requests are matched here instantly; the
 * rest go to the language model, which must answer in the JSON shape [GRAMMAR] allows.
 */
object VoiceCommands {
    val SCREENS = listOf("home", "location", "trips", "places", "phone", "settings")

    /** Lower case, no punctuation, no "hey speedo"/"please"/"can you" padding. */
    fun normalise(text: String): String {
        var t = text.lowercase()
            .replace(Regex("[\\[(][^\\])]*[\\])]"), " ") // whisper's [music], (engine noise)
            .replace(Regex("[^a-z0-9' ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        val fillers = listOf("hey speedo", "ok speedo", "okay speedo", "speedo", "please", "can you", "could you", "would you", "will you", "i want to", "i'd like to", "just", "hey", "okay", "ok")
        var changed = true
        while (changed) {
            changed = false
            for (f in fillers) {
                if (t == f) { t = ""; changed = true }
                else if (t.startsWith("$f ")) { t = t.removePrefix("$f ").trim(); changed = true }
                else if (t.endsWith(" $f")) { t = t.removeSuffix(" $f").trim(); changed = true }
            }
        }
        return t
    }

    private fun r(p: String) = Regex("^(?:$p)$")

    private val rules: List<Pair<Regex, (MatchResult) -> VoiceCommand>> = listOf(
        r("(?:cancel|never mind|nevermind|nothing|stop listening)") to { _ -> VoiceCommand(VoiceAction.CANCEL) },
        r("(?:next|skip)(?: (?:the )?(?:song|track))?|play (?:the )?next(?: song| track)?|skip this(?: song| track)?") to { _ -> VoiceCommand(VoiceAction.MUSIC_NEXT) },
        r("(?:previous|last|go back)(?: (?:the )?(?:song|track))?|play (?:the )?previous(?: song| track)?") to { _ -> VoiceCommand(VoiceAction.MUSIC_PREVIOUS) },
        r("(?:pause|stop)(?: (?:the )?(?:music|song|track|playback))?") to { _ -> VoiceCommand(VoiceAction.MUSIC_PAUSE) },
        r("(?:play|resume|continue)(?: (?:the )?(?:music|song|track|playback))?|play music") to { _ -> VoiceCommand(VoiceAction.MUSIC_PLAY) },
        r("(?:take me|go|drive|navigate|head|directions|get me|let's go) ?(?:back )?(?:to )?home|(?:go|going) home") to { _ -> VoiceCommand(VoiceAction.GO_HOME) },
        r("(?:take me|go|drive|navigate|head|directions|get me|let's go) ?(?:to )?(?:the )?(?:work|office)") to { _ -> VoiceCommand(VoiceAction.GO_WORK) },
        r("(?:end|stop|cancel|exit|quit) (?:the )?(?:route|navigation|directions|trip guidance)|stop navigating") to { _ -> VoiceCommand(VoiceAction.END_ROUTE) },
        r("(?:take me|drive|navigate|head|directions|get me|find a route|route) to (.+)|go to (?!(?:the )?(?:home|location|trips|places|phone|settings)(?: tab| screen| page)?$)(.+)") to { m ->
            VoiceCommand(VoiceAction.NAVIGATE, (m.groupValues[1].ifBlank { m.groupValues[2] }).trim())
        },
        r("(?:read|play|what are|what's in) (?:out )?(?:my |the )?(?:new |latest |last )?messages?|any (?:new )?messages|did (?:anyone|someone) (?:message|text) me") to { _ -> VoiceCommand(VoiceAction.READ_MESSAGES) },
        r("(?:turn on |start )?quiet (?:drive|mode)(?: on)?|do not disturb|don't disturb me") to { _ -> VoiceCommand(VoiceAction.QUIET_ON) },
        r("(?:turn off |stop |end )quiet (?:drive|mode)|quiet (?:drive|mode) off") to { _ -> VoiceCommand(VoiceAction.QUIET_OFF) },
        r("(?:mute|silence|quiet) (?:the )?(?:voice|directions|navigation|guidance)(?: voice)?") to { _ -> VoiceCommand(VoiceAction.VOICE_MUTE) },
        r("(?:unmute|turn on) (?:the )?(?:voice|directions|navigation|guidance)(?: voice)?") to { _ -> VoiceCommand(VoiceAction.VOICE_UNMUTE) },
        r("(?:save|remember|mark|pin) (?:this )?(?:spot|place|location|parking)(?: here)?|save here") to { _ -> VoiceCommand(VoiceAction.SAVE_SPOT) },
        r("(?:open|show|go to|switch to) (?:the )?(home|location|trips|places|phone|settings)(?: tab| screen| page)?") to { m -> VoiceCommand(VoiceAction.SHOW, m.groupValues[1]) },
        r("(?:what(?:'s| is) )?(?:my |the |our )?(?:current )?speed|how fast (?:am i|are we) (?:going|driving)") to { _ -> VoiceCommand(VoiceAction.ASK_SPEED) },
        r("(?:what(?:'s| is) )?(?:the )?speed limit(?: here)?") to { _ -> VoiceCommand(VoiceAction.ASK_LIMIT) },
        r("(?:when (?:will|do|would) (?:i|we) (?:get there|arrive|reach)|eta|what(?:'s| is) (?:my |the |our )?eta|how (?:far|long)(?: is it| to go| left| more)?(?: to go)?|are we there yet|how much (?:longer|further|farther))") to { _ -> VoiceCommand(VoiceAction.ASK_ETA) },
        r("(?:what(?:'s| is) )?(?:my |the )?(?:phone |iphone )?batter(?:y|ies)(?: level)?|how much (?:battery|charge)(?: is left| do i have)?") to { _ -> VoiceCommand(VoiceAction.ASK_BATTERY) },
        r("(?:what(?:'s| is) )?(?:the )?(?:weather|temperature)(?: like)?(?: outside| now| today)?|is it (?:going to )?rain(?:ing)?|will it rain") to { _ -> VoiceCommand(VoiceAction.ASK_WEATHER) },
        r("what(?:'s| is) the time|what time is it|time") to { _ -> VoiceCommand(VoiceAction.ASK_TIME) },
        r("(?:what(?:'s| is) )?(?:my |the |our )?(?:altitude|elevation|height)|how high (?:am i|are we)") to { _ -> VoiceCommand(VoiceAction.ASK_ALTITUDE) },
        r("what(?:'s| is) (?:this|the) song|what(?:'s| is) playing|who(?:'s| is) (?:this|singing)|which song is this") to { _ -> VoiceCommand(VoiceAction.ASK_SONG) },
    )

    /** An instant match for common requests, or null when it needs the language model. */
    fun quick(text: String): VoiceCommand? {
        val t = normalise(text)
        if (t.isEmpty()) return null
        for ((re, make) in rules) re.matchEntire(t)?.let { return make(it) }
        return null
    }

    /** GBNF: exactly {"action": one of the allowed actions, "arg": "...", "say": "..."}. */
    val GRAMMAR: String = buildString {
        append("root ::= \"{\" ws \"\\\"action\\\":\" ws action \",\" ws \"\\\"arg\\\":\" ws str \",\" ws \"\\\"say\\\":\" ws str ws \"}\"\n")
        append("action ::= ")
        append(VoiceAction.forModel.joinToString(" | ") { "\"\\\"${it.key}\\\"\"" })
        append("\n")
        append("str ::= \"\\\"\" ( [^\"\\\\\\n] | \"\\\\\" [\"\\\\/nt] )* \"\\\"\"\n")
        append("ws ::= [ \\t\\n]*\n")
    }

    /** Reads the model's JSON answer; tolerant of extra spaces or text around it. */
    fun fromModel(output: String): VoiceCommand? {
        fun field(name: String): String? {
            val m = Regex("\"$name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(output) ?: return null
            return m.groupValues[1].replace("\\n", " ").replace("\\t", " ").replace("\\\"", "\"").replace("\\/", "/").replace("\\\\", "\\").trim()
        }
        val action = VoiceAction.of(field("action") ?: return null) ?: return null
        return VoiceCommand(action, field("arg").orEmpty(), field("say").orEmpty())
    }

    /** Removes a <think>…</think> block some models write before answering. */
    fun stripThinking(text: String): String =
        text.replace(Regex("(?s)<think>.*?</think>"), "").replace(Regex("(?s)^.*</think>"), "").trim()
}
