package com.speedo.core

internal val Byte.u: Int get() = toInt() and 0xFF

/** Reads an unsigned little-endian 32-bit value, as Apple's GATT services send them. */
internal fun readUInt32(b: ByteArray, at: Int): Long =
    (b[at].u.toLong()) or
        (b[at + 1].u.toLong() shl 8) or
        (b[at + 2].u.toLong() shl 16) or
        (b[at + 3].u.toLong() shl 24)

internal fun MutableList<Byte>.putUInt32(value: Long) {
    for (shift in intArrayOf(0, 8, 16, 24)) add(((value shr shift) and 0xFF).toByte())
}

internal fun MutableList<Byte>.putUInt16(value: Int) {
    add((value and 0xFF).toByte())
    add(((value shr 8) and 0xFF).toByte())
}
