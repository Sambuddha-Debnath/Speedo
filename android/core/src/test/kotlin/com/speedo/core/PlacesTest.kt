package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {
    private val home = Destination(12.93, 77.62, "Home")
    private val work = Destination(12.97, 77.75, "Office")
    private val gym = Destination(12.95, 77.64, "Cult Gym")

    @Test fun matchesSpokenShortcuts() {
        val p = SavedPlaces(home = home, work = work, favourites = listOf(gym))
        assertEquals(home, p.match("Take me home"))
        assertEquals(home, p.match("home."))
        assertEquals(work, p.match("go to the office".replace("the ", "")))
        assertEquals(gym, p.match("cult gym"))
        assertNull(p.match("Phoenix Marketcity"))
    }

    @Test fun recentsAreDedupedAndCapped() {
        var p = SavedPlaces()
        repeat(20) { p = p.withRecent(Destination(12.0 + it * 0.01, 77.0, "P$it")) }
        p = p.withRecent(Destination(12.0 + 19 * 0.01 + 0.0001, 77.0, "P19 again"))
        assertEquals(SavedPlaces.MAX_RECENTS, p.recents.size)
        assertEquals("P19 again", p.recents[0].name)
        assertEquals("P18", p.recents[1].name)
    }

    @Test fun togglesFavourite() {
        var p = SavedPlaces()
        p = p.toggleFavourite(gym)
        assertTrue(p.isFavourite(gym))
        p = p.toggleFavourite(gym.copy(name = "x"))
        assertFalse(p.isFavourite(gym))
    }
}
