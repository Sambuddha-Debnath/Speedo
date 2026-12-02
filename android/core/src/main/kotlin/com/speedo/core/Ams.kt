package com.speedo.core

import java.util.UUID

/** Apple Media Service remote commands. */
enum class AmsCommand(val code: Int) {
    PLAY(0), PAUSE(1), TOGGLE_PLAY_PAUSE(2), NEXT_TRACK(3), PREVIOUS_TRACK(4), VOLUME_UP(5),
    VOLUME_DOWN(6), ADVANCE_REPEAT(7), ADVANCE_SHUFFLE(8), SKIP_FORWARD(9), SKIP_BACKWARD(10),
    LIKE_TRACK(11), DISLIKE_TRACK(12), BOOKMARK_TRACK(13);

    companion object {
        fun parseSupported(b: ByteArray): Set<AmsCommand> =
            b.toList().mapNotNull { value -> entries.firstOrNull { it.code == value.u } }.toSet()
    }
}

data class AmsEntityUpdate(val entity: Int, val attribute: Int, val truncated: Boolean, val value: String)

/**
 * Apple Media Service (AMS), as published in Apple's AMS specification. It reports and controls
 * whatever app is playing on the iPhone (Spotify, Apple Music, YouTube...).
 */
object Ams {
    val SERVICE: UUID = UUID.fromString("89D3502B-0F36-433A-8EF4-C502AD55F8DC")
    val REMOTE_COMMAND: UUID = UUID.fromString("9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2")
    val ENTITY_UPDATE: UUID = UUID.fromString("2F7CABCE-808D-411F-9A0C-BB92BA96C102")
    val ENTITY_ATTRIBUTE: UUID = UUID.fromString("C6B2F38C-23AB-46D8-A6AB-A3A870BBD5D7")

    const val ENTITY_PLAYER = 0
    const val ENTITY_QUEUE = 1
    const val ENTITY_TRACK = 2

    const val PLAYER_NAME = 0
    const val PLAYER_PLAYBACK_INFO = 1
    const val PLAYER_VOLUME = 2

    const val TRACK_ARTIST = 0
    const val TRACK_ALBUM = 1
    const val TRACK_TITLE = 2
    const val TRACK_DURATION = 3

    const val FLAG_TRUNCATED = 1

    fun subscribePlayer(): ByteArray =
        byteArrayOf(ENTITY_PLAYER.toByte(), PLAYER_NAME.toByte(), PLAYER_PLAYBACK_INFO.toByte(), PLAYER_VOLUME.toByte())

    fun subscribeTrack(): ByteArray = byteArrayOf(
        ENTITY_TRACK.toByte(), TRACK_ARTIST.toByte(), TRACK_ALBUM.toByte(), TRACK_TITLE.toByte(), TRACK_DURATION.toByte(),
    )

    fun parseEntityUpdate(b: ByteArray): AmsEntityUpdate? {
        if (b.size < 3) return null
        return AmsEntityUpdate(
            entity = b[0].u,
            attribute = b[1].u,
            truncated = b[2].u and FLAG_TRUNCATED != 0,
            value = String(b, 3, b.size - 3, Charsets.UTF_8),
        )
    }
}

/** Applies AMS entity updates to the current [NowPlaying]. */
object NowPlayingReducer {
    fun apply(current: NowPlaying, update: AmsEntityUpdate, nowMillis: Long): NowPlaying = when (update.entity) {
        Ams.ENTITY_PLAYER -> when (update.attribute) {
            Ams.PLAYER_NAME -> if (update.value.isBlank()) NowPlaying() else current.copy(player = update.value)
            Ams.PLAYER_PLAYBACK_INFO -> playbackInfo(current, update.value, nowMillis)
            Ams.PLAYER_VOLUME -> current.copy(volume = update.value.trim().toFloatOrNull())
            else -> current
        }
        Ams.ENTITY_TRACK -> when (update.attribute) {
            Ams.TRACK_ARTIST -> current.copy(artist = update.value)
            Ams.TRACK_ALBUM -> current.copy(album = update.value)
            Ams.TRACK_TITLE -> current.copy(title = update.value)
            Ams.TRACK_DURATION -> current.copy(durationSec = update.value.trim().toDoubleOrNull())
            else -> current
        }
        else -> current
    }

    /** PlaybackInfo is "state,rate,elapsed", for example "1,1.0,42.5". */
    private fun playbackInfo(current: NowPlaying, value: String, nowMillis: Long): NowPlaying {
        val parts = value.split(',').map { it.trim() }
        val state = when (parts.getOrNull(0)?.toIntOrNull()) {
            0 -> PlaybackState.PAUSED
            1 -> PlaybackState.PLAYING
            2 -> PlaybackState.REWINDING
            3 -> PlaybackState.FAST_FORWARDING
            else -> PlaybackState.UNKNOWN
        }
        return current.copy(
            state = state,
            elapsedSec = parts.getOrNull(2)?.toDoubleOrNull() ?: current.elapsedSec,
            elapsedAtMillis = nowMillis,
        )
    }
}
