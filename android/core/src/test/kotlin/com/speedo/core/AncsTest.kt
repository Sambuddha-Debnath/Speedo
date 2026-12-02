package com.speedo.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AncsTest {
    @Test fun parsesIncomingCallEvent() {
        val e = Ancs.parseNotificationSource(byteArrayOf(0, 0x18, 1, 1, 0x2A, 0, 0, 0))!!
        assertEquals(AncsEvent.ADDED, e.event)
        assertEquals(AncsCategory.INCOMING_CALL, e.category)
        assertEquals(42L, e.uid)
        assertTrue(e.hasPositiveAction && e.hasNegativeAction)
    }

    @Test fun rejectsShortPacket() {
        assertNull(Ancs.parseNotificationSource(byteArrayOf(0, 0, 1)))
    }

    @Test fun uidIsUnsigned() {
        val e = Ancs.parseNotificationSource(byteArrayOf(2, 0, 4, 1, -1, -1, -1, -1))!!
        assertEquals(0xFFFFFFFFL, e.uid)
        assertEquals(AncsEvent.REMOVED, e.event)
    }

    @Test fun buildsGetAttributesCommand() {
        val cmd = Ancs.getAttributesCommand(0x01020304L)
        val expected = byteArrayOf(
            0, 4, 3, 2, 1,
            0,
            1, 64, 0,
            2, 64, 0,
            3, 0, 1,
            5, 6, 7,
        )
        assertArrayEquals(expected, cmd)
    }

    @Test fun buildsActionCommand() {
        assertArrayEquals(byteArrayOf(2, 7, 0, 0, 0, 1), Ancs.performActionCommand(7, positive = false))
    }

    private fun response(uid: Int, vararg attrs: Pair<Int, String>): ByteArray {
        val out = mutableListOf<Byte>(0)
        out.putUInt32(uid.toLong())
        for ((id, value) in attrs) {
            val bytes = value.toByteArray()
            out.add(id.toByte())
            out.putUInt16(bytes.size)
            bytes.forEach { out.add(it) }
        }
        return out.toByteArray()
    }

    private fun fullResponse(uid: Int, title: String) = response(
        uid,
        0 to "com.apple.mobilephone", 1 to title, 2 to "", 3 to "Incoming call", 5 to "20261202T120000",
        6 to "Answer", 7 to "Decline",
    )

    @Test fun assemblesResponseSplitAcrossPackets() {
        val bytes = fullResponse(9, "Amma")
        val a = AncsResponseAssembler()
        assertTrue(a.feed(bytes.copyOfRange(0, 10)).isEmpty())
        assertTrue(a.feed(bytes.copyOfRange(10, 30)).isEmpty())
        val done = a.feed(bytes.copyOfRange(30, bytes.size))
        assertEquals(1, done.size)
        assertEquals(9L, done[0].uid)
        assertEquals("Amma", done[0].title)
        assertEquals("com.apple.mobilephone", done[0].appId)
        assertEquals("Decline", done[0].negativeLabel)
        assertEquals(0, a.pendingBytes)
    }

    @Test fun assemblesTwoResponsesInOnePacket() {
        val a = AncsResponseAssembler()
        val done = a.feed(fullResponse(1, "A") + fullResponse(2, "Bé ✓"))
        assertEquals(listOf(1L, 2L), done.map { it.uid })
        assertEquals("Bé ✓", done[1].title)
    }

    @Test fun dropsGarbage() {
        val a = AncsResponseAssembler()
        assertTrue(a.feed(byteArrayOf(9, 9, 9)).isEmpty())
        assertEquals(0, a.pendingBytes)
        assertEquals(1, a.feed(fullResponse(3, "x")).size)
    }
}
