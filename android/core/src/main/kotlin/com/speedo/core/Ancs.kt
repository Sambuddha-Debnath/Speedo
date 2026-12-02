package com.speedo.core

import java.util.UUID

/** Apple Notification Center Service categories. */
enum class AncsCategory(val id: Int) {
    OTHER(0), INCOMING_CALL(1), MISSED_CALL(2), VOICEMAIL(3), SOCIAL(4), SCHEDULE(5), EMAIL(6),
    NEWS(7), HEALTH_FITNESS(8), BUSINESS_FINANCE(9), LOCATION(10), ENTERTAINMENT(11);

    companion object {
        fun of(id: Int): AncsCategory = entries.firstOrNull { it.id == id } ?: OTHER
    }
}

enum class AncsEvent { ADDED, MODIFIED, REMOVED, UNKNOWN }

/** One 8-byte packet from the Notification Source characteristic. */
data class AncsNotificationEvent(
    val event: AncsEvent,
    val flags: Int,
    val category: AncsCategory,
    val categoryCount: Int,
    val uid: Long,
) {
    val preExisting: Boolean get() = flags and Ancs.FLAG_PRE_EXISTING != 0
    val silent: Boolean get() = flags and Ancs.FLAG_SILENT != 0
    val hasPositiveAction: Boolean get() = flags and Ancs.FLAG_POSITIVE_ACTION != 0
    val hasNegativeAction: Boolean get() = flags and Ancs.FLAG_NEGATIVE_ACTION != 0
}

/** The attributes of one notification, from the Data Source characteristic. */
data class AncsAttributes(val uid: Long, val values: Map<Int, String>) {
    val appId: String get() = values[Ancs.ATTR_APP_ID].orEmpty()
    val title: String get() = values[Ancs.ATTR_TITLE].orEmpty()
    val subtitle: String get() = values[Ancs.ATTR_SUBTITLE].orEmpty()
    val message: String get() = values[Ancs.ATTR_MESSAGE].orEmpty()
    val date: String get() = values[Ancs.ATTR_DATE].orEmpty()
    val positiveLabel: String get() = values[Ancs.ATTR_POSITIVE_LABEL].orEmpty()
    val negativeLabel: String get() = values[Ancs.ATTR_NEGATIVE_LABEL].orEmpty()
}

/**
 * Apple Notification Center Service (ANCS), as published in Apple's ANCS specification.
 * The iPhone is the GATT server; Speedo is the client once the two are bonded.
 */
object Ancs {
    val SERVICE: UUID = UUID.fromString("7905F431-B5CE-4E99-A40F-4B1E122D00D0")
    val NOTIFICATION_SOURCE: UUID = UUID.fromString("9FBF120D-6301-42D9-8C58-25E699A21DBD")
    val CONTROL_POINT: UUID = UUID.fromString("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9")
    val DATA_SOURCE: UUID = UUID.fromString("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB")

    const val FLAG_SILENT = 1
    const val FLAG_IMPORTANT = 2
    const val FLAG_PRE_EXISTING = 4
    const val FLAG_POSITIVE_ACTION = 8
    const val FLAG_NEGATIVE_ACTION = 16

    const val CMD_GET_NOTIFICATION_ATTRIBUTES = 0
    const val CMD_PERFORM_NOTIFICATION_ACTION = 2

    const val ATTR_APP_ID = 0
    const val ATTR_TITLE = 1
    const val ATTR_SUBTITLE = 2
    const val ATTR_MESSAGE = 3
    const val ATTR_MESSAGE_SIZE = 4
    const val ATTR_DATE = 5
    const val ATTR_POSITIVE_LABEL = 6
    const val ATTR_NEGATIVE_LABEL = 7

    const val ACTION_POSITIVE = 0
    const val ACTION_NEGATIVE = 1

    /** Attributes Speedo asks for, in order. The second value is the maximum length, for those that need one. */
    internal val REQUESTED: List<Pair<Int, Int?>> = listOf(
        ATTR_APP_ID to null,
        ATTR_TITLE to 64,
        ATTR_SUBTITLE to 64,
        ATTR_MESSAGE to 256,
        ATTR_DATE to null,
        ATTR_POSITIVE_LABEL to null,
        ATTR_NEGATIVE_LABEL to null,
    )

    fun parseNotificationSource(b: ByteArray): AncsNotificationEvent? {
        if (b.size < 8) return null
        val event = when (b[0].u) {
            0 -> AncsEvent.ADDED
            1 -> AncsEvent.MODIFIED
            2 -> AncsEvent.REMOVED
            else -> AncsEvent.UNKNOWN
        }
        return AncsNotificationEvent(event, b[1].u, AncsCategory.of(b[2].u), b[3].u, readUInt32(b, 4))
    }

    fun getAttributesCommand(uid: Long): ByteArray {
        val out = mutableListOf<Byte>()
        out.add(CMD_GET_NOTIFICATION_ATTRIBUTES.toByte())
        out.putUInt32(uid)
        for ((id, max) in REQUESTED) {
            out.add(id.toByte())
            if (max != null) out.putUInt16(max)
        }
        return out.toByteArray()
    }

    fun performActionCommand(uid: Long, positive: Boolean): ByteArray {
        val out = mutableListOf<Byte>()
        out.add(CMD_PERFORM_NOTIFICATION_ACTION.toByte())
        out.putUInt32(uid)
        out.add((if (positive) ACTION_POSITIVE else ACTION_NEGATIVE).toByte())
        return out.toByteArray()
    }
}

/**
 * Joins Data Source packets into whole responses. A response can be split over several GATT
 * notifications, so bytes are kept until every requested attribute has arrived.
 */
class AncsResponseAssembler {
    private var buffer = ByteArray(0)

    val pendingBytes: Int get() = buffer.size

    fun reset() {
        buffer = ByteArray(0)
    }

    fun feed(chunk: ByteArray): List<AncsAttributes> {
        buffer += chunk
        val done = mutableListOf<AncsAttributes>()
        while (buffer.isNotEmpty()) {
            if (buffer[0].u != Ancs.CMD_GET_NOTIFICATION_ATTRIBUTES) {
                // Out of step with the iPhone: drop what we have and wait for the next response.
                buffer = ByteArray(0)
                break
            }
            val (attributes, used) = tryParse(buffer) ?: break
            done += attributes
            buffer = buffer.copyOfRange(used, buffer.size)
        }
        return done
    }

    private fun tryParse(b: ByteArray): Pair<AncsAttributes, Int>? {
        if (b.size < 5) return null
        val uid = readUInt32(b, 1)
        var i = 5
        val values = LinkedHashMap<Int, String>()
        for (index in Ancs.REQUESTED.indices) {
            if (i + 3 > b.size) return null
            val id = b[i].u
            val length = b[i + 1].u or (b[i + 2].u shl 8)
            i += 3
            if (i + length > b.size) return null
            values[id] = String(b, i, length, Charsets.UTF_8)
            i += length
        }
        return AncsAttributes(uid, values) to i
    }
}
