package com.speedo.car.link

import com.speedo.core.Ams
import com.speedo.core.Ancs
import java.util.UUID

// Apple's Bluetooth service ids for ANCS (notifications) and AMS (media). Kept here, not in
// :core, so the core stays plain Kotlin that also builds for the iPhone app.
val Ancs.SERVICE: UUID get() = UUID.fromString("7905F431-B5CE-4E99-A40F-4B1E122D00D0")
val Ancs.NOTIFICATION_SOURCE: UUID get() = UUID.fromString("9FBF120D-6301-42D9-8C58-25E699A21DBD")
val Ancs.CONTROL_POINT: UUID get() = UUID.fromString("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9")
val Ancs.DATA_SOURCE: UUID get() = UUID.fromString("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB")
val Ams.SERVICE: UUID get() = UUID.fromString("89D3502B-0F36-433A-8EF4-C502AD55F8DC")
val Ams.REMOTE_COMMAND: UUID get() = UUID.fromString("9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2")
val Ams.ENTITY_UPDATE: UUID get() = UUID.fromString("2F7CABCE-808D-411F-9A0C-BB92BA96C102")
val Ams.ENTITY_ATTRIBUTE: UUID get() = UUID.fromString("C6B2F38C-23AB-46D8-A6AB-A3A870BBD5D7")
