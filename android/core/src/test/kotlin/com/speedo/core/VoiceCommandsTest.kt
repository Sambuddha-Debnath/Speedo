package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCommandsTest {
    private fun q(s: String) = VoiceCommands.quick(s)

    @Test fun music() {
        assertEquals(VoiceAction.MUSIC_NEXT, q("Next song.")?.action)
        assertEquals(VoiceAction.MUSIC_NEXT, q("Hey Speedo, skip this track please")?.action)
        assertEquals(VoiceAction.MUSIC_PREVIOUS, q("previous track")?.action)
        assertEquals(VoiceAction.MUSIC_PAUSE, q("Pause the music.")?.action)
        assertEquals(VoiceAction.MUSIC_PLAY, q("Play music")?.action)
    }

    @Test fun places() {
        assertEquals(VoiceAction.GO_HOME, q("Take me home.")?.action)
        assertEquals(VoiceAction.GO_HOME, q("Navigate home")?.action)
        assertEquals(VoiceAction.GO_WORK, q("Take me to the office")?.action)
        val nav = q("Take me to Lalbagh Botanical Garden.")
        assertEquals(VoiceAction.NAVIGATE, nav?.action)
        assertEquals("lalbagh botanical garden", nav?.arg)
        assertEquals("mg road", q("Go to MG Road")?.arg)
        assertEquals(VoiceAction.END_ROUTE, q("Stop navigation")?.action)
    }

    @Test fun screensAreNotPlaces() {
        val c = q("Go to the trips tab")
        assertEquals(VoiceAction.SHOW, c?.action)
        assertEquals("trips", c?.arg)
        assertEquals("phone", q("Open phone")?.arg)
    }

    @Test fun questions() {
        assertEquals(VoiceAction.ASK_SPEED, q("What's my speed?")?.action)
        assertEquals(VoiceAction.ASK_LIMIT, q("What is the speed limit here?")?.action)
        assertEquals(VoiceAction.ASK_ETA, q("When will we get there?")?.action)
        assertEquals(VoiceAction.ASK_ETA, q("How far?")?.action)
        assertEquals(VoiceAction.ASK_BATTERY, q("Battery level")?.action)
        assertEquals(VoiceAction.ASK_WEATHER, q("Is it going to rain?")?.action)
        assertEquals(VoiceAction.ASK_SONG, q("What's this song?")?.action)
        assertEquals(VoiceAction.READ_MESSAGES, q("Read my messages")?.action)
        assertEquals(VoiceAction.SAVE_SPOT, q("Save this spot")?.action)
    }

    @Test fun freeQuestionsGoToTheModel() {
        assertNull(q("Find me a petrol pump on the way"))
        assertNull(q("Why is the traffic so bad today"))
        assertNull(q(""))
        assertNull(q("[engine noise]"))
    }

    @Test fun readsModelJson() {
        val c = VoiceCommands.fromModel("""{"action": "navigate", "arg": "Indiranagar \"100 ft\" road", "say": "Finding it."}""")
        assertNotNull(c)
        assertEquals(VoiceAction.NAVIGATE, c!!.action)
        assertEquals("Indiranagar \"100 ft\" road", c.arg)
        assertEquals("Finding it.", c.say)
        assertNull(VoiceCommands.fromModel("""{"action": "launch_rockets", "arg": "", "say": ""}"""))
        assertEquals("Hi", VoiceCommands.stripThinking("<think>\nhmm</think>\n\nHi"))
    }

    @Test fun grammarNamesEveryModelAction() {
        VoiceAction.forModel.forEach { assert(VoiceCommands.GRAMMAR.contains("\\\"${it.key}\\\"")) { it.key } }
    }
}
