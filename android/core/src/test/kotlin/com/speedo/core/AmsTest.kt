package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmsTest {
    private fun update(entity: Int, attr: Int, value: String) =
        Ams.parseEntityUpdate(byteArrayOf(entity.toByte(), attr.toByte(), 0) + value.toByteArray())!!

    @Test fun buildsNowPlayingFromUpdates() {
        var np = NowPlaying()
        np = NowPlayingReducer.apply(np, update(0, 0, "Spotify"), 0)
        np = NowPlayingReducer.apply(np, update(2, 2, "Kesariya"), 0)
        np = NowPlayingReducer.apply(np, update(2, 0, "Arijit Singh"), 0)
        np = NowPlayingReducer.apply(np, update(2, 3, "268.4"), 0)
        np = NowPlayingReducer.apply(np, update(0, 1, "1,1.0,30.0"), 1_000)
        assertEquals("Spotify", np.player)
        assertEquals("Kesariya", np.title)
        assertEquals("Arijit Singh", np.artist)
        assertTrue(np.playing)
        assertEquals(40.0, np.positionAt(11_000)!!, 0.001)
        assertEquals(268.4, np.positionAt(1_000_000)!!, 0.001)
    }

    @Test fun pausedPositionDoesNotMove() {
        val np = NowPlayingReducer.apply(NowPlaying(), update(0, 1, "0,0.0,12.5"), 0)
        assertFalse(np.playing)
        assertEquals(12.5, np.positionAt(60_000)!!, 0.001)
    }

    @Test fun emptyPlayerClearsTrack() {
        val np = NowPlayingReducer.apply(NowPlaying(title = "x", player = "Music"), update(0, 0, ""), 0)
        assertFalse(np.hasTrack)
    }

    @Test fun readsTruncatedFlag() {
        val u = Ams.parseEntityUpdate(byteArrayOf(2, 2, 1, 65))!!
        assertTrue(u.truncated)
        assertEquals("A", u.value)
    }

    @Test fun parsesSupportedCommands() {
        assertEquals(setOf(AmsCommand.PLAY, AmsCommand.NEXT_TRACK), AmsCommand.parseSupported(byteArrayOf(0, 3, 99)))
    }
}
