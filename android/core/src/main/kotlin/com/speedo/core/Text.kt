package com.speedo.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

/**
 * Small formatting helpers in plain Kotlin, so the core builds for both Android (JVM) and
 * iPhone (Kotlin/Native) without java.* classes.
 */
internal object Text {
    /** Like String.format(Locale.US, "%.Nf", v): rounds half up, always a dot. */
    fun fixed(v: Double, digits: Int): String {
        if (v.isNaN() || v.isInfinite()) return v.toString()
        val factor = 10.0.pow(digits)
        val scaled = floor(abs(v) * factor + 0.5).toLong()
        val f = factor.toLong()
        val whole = scaled / f
        val sign = if (v < 0) "-" else ""
        if (digits <= 0) return "$sign$whole"
        val frac = (scaled % f).toString().padStart(digits, '0')
        return "$sign$whole.$frac"
    }

    /** Math.round for doubles: the nearest whole number, halves rounded up. */
    /** Upper-case hex, zero-padded to [width] digits (like %02X). */
    fun hex(v: Int, width: Int = 2): String = v.toString(16).uppercase().padStart(width, '0')

    fun round(v: Double): Long = floor(v + 0.5).toLong()

    fun toRadians(deg: Double): Double = deg * kotlin.math.PI / 180.0

    fun toDegrees(rad: Double): Double = rad * 180.0 / kotlin.math.PI

    /** URL decoding (form style: + is a space), UTF-8. Bad escapes are left as they are. */
    fun urlDecode(s: String): String {
        val out = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '+' -> { out += ' '.code.toByte(); i++ }
                c == '%' && i + 2 < s.length -> {
                    val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex == null) { out.addAll(c.toString().encodeToByteArray().toList()); i++ } else { out += hex.toByte(); i += 3 }
                }
                else -> {
                    // Keep whole characters (surrogate pairs too) as UTF-8.
                    val end = if (c.isHighSurrogate() && i + 1 < s.length) i + 2 else i + 1
                    out.addAll(s.substring(i, end).encodeToByteArray().toList())
                    i = end
                }
            }
        }
        return out.toByteArray().decodeToString()
    }

    /** "2026-12-07T05:40:23Z" for a time in milliseconds (UTC). */
    fun isoUtc(ms: Long): String {
        val secs = floorDiv(ms, 1000L)
        val days = floorDiv(secs, 86_400L)
        val sod = secs - days * 86_400L
        // Civil date from days since 1970-01-01 (Howard Hinnant's algorithm).
        val z = days + 719_468
        val era = floorDiv(z, 146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        fun p(n: Long, w: Int = 2) = n.toString().padStart(w, '0')
        return "${p(y, 4)}-${p(m)}-${p(d)}T${p(sod / 3600)}:${p(sod % 3600 / 60)}:${p(sod % 60)}Z"
    }

    private fun floorDiv(a: Long, b: Long): Long {
        val q = a / b
        return if ((a % b != 0L) && ((a < 0) != (b < 0))) q - 1 else q
    }
}
