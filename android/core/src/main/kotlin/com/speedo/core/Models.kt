package com.speedo.core

import java.util.Locale

/** A place to drive to. */
data class Destination(val lat: Double, val lon: Double, val name: String? = null) {
    fun label(): String = name?.takeIf { it.isNotBlank() } ?: String.format(Locale.US, "%.5f, %.5f", lat, lon)
}

enum class PlaybackState { PAUSED, PLAYING, REWINDING, FAST_FORWARDING, UNKNOWN }

/** What the iPhone is playing, from Apple Media Service (AMS). */
data class NowPlaying(
    val player: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationSec: Double? = null,
    val state: PlaybackState = PlaybackState.UNKNOWN,
    val elapsedSec: Double? = null,
    val elapsedAtMillis: Long = 0L,
    val volume: Float? = null,
) {
    val hasTrack: Boolean get() = title.isNotBlank() || artist.isNotBlank()
    val playing: Boolean get() = state == PlaybackState.PLAYING

    /** Playback position at [nowMillis], counting on from the last update while playing. */
    fun positionAt(nowMillis: Long): Double? {
        val elapsed = elapsedSec ?: return null
        val position = if (playing) elapsed + (nowMillis - elapsedAtMillis) / 1000.0 else elapsed
        val duration = durationSec
        return if (duration != null && duration > 0) position.coerceIn(0.0, duration) else position.coerceAtLeast(0.0)
    }
}

/** One iPhone notification, from Apple Notification Center Service (ANCS). */
data class PhoneNotification(
    val uid: Long,
    val category: AncsCategory,
    val appId: String,
    val title: String,
    val subtitle: String,
    val message: String,
    val positiveLabel: String,
    val negativeLabel: String,
    val flags: Int,
    val receivedAtMillis: Long,
) {
    val appName: String get() = AppNames.label(appId, category)
    val canPositive: Boolean get() = flags and Ancs.FLAG_POSITIVE_ACTION != 0
    val canNegative: Boolean get() = flags and Ancs.FLAG_NEGATIVE_ACTION != 0
    val preExisting: Boolean get() = flags and Ancs.FLAG_PRE_EXISTING != 0
    val silent: Boolean get() = flags and Ancs.FLAG_SILENT != 0
}

data class IncomingCall(
    val uid: Long,
    val caller: String,
    val canAnswer: Boolean,
    val canDecline: Boolean,
)

/** Friendly names for common iPhone app bundle ids. */
object AppNames {
    private val known = mapOf(
        "com.apple.mobilephone" to "Phone",
        "com.apple.MobileSMS" to "Messages",
        "com.apple.mobilemail" to "Mail",
        "com.apple.mobilecal" to "Calendar",
        "com.apple.reminders" to "Reminders",
        "com.apple.Maps" to "Apple Maps",
        "com.apple.facetime" to "FaceTime",
        "com.apple.Music" to "Music",
        "com.apple.podcasts" to "Podcasts",
        "net.whatsapp.WhatsApp" to "WhatsApp",
        "com.spotify.client" to "Spotify",
        "com.google.Maps" to "Google Maps",
        "com.google.Gmail" to "Gmail",
        "ph.telegra.Telegraph" to "Telegram",
        "com.burbn.instagram" to "Instagram",
        "com.atebits.Tweetie2" to "X",
        "com.linkedin.LinkedIn" to "LinkedIn",
        "com.microsoft.skype.teams" to "Teams",
        "com.tinyspeck.chatlyio" to "Slack",
        "com.phonepe.PhonePeApp" to "PhonePe",
        "com.google.paisa" to "Google Pay",
        "in.swiggy.swiggy" to "Swiggy",
        "com.zomato.zomato" to "Zomato",
        "com.ubercab.UberClient" to "Uber",
        "com.olacabs.customer" to "Ola",
    )

    fun label(appId: String, category: AncsCategory = AncsCategory.OTHER): String {
        known[appId]?.let { return it }
        if (appId.isBlank()) return when (category) {
            AncsCategory.INCOMING_CALL, AncsCategory.MISSED_CALL, AncsCategory.VOICEMAIL -> "Phone"
            else -> "iPhone"
        }
        val last = appId.substringAfterLast('.')
        return last.replaceFirstChar { it.uppercaseChar() }
    }
}
