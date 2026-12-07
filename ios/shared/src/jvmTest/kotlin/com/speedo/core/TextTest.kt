package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The plain-Kotlin helpers must match the java.* calls they replaced. */
class TextTest {
    @Test fun fixedMatchesStringFormat() {
        for (v in listOf(0.0, 1.0, -1.25, 12.345678, 0.04999, -0.0001, 1234.5, 77.60600, 12.97560, 9.99999)) {
            for (d in 0..6) assertEquals("$v/$d", String.format(Locale.US, "%.${d}f", v), Text.fixed(v, d))
        }
    }

    @Test fun roundMatchesMathRound() {
        for (v in listOf(0.5, 1.5, -0.5, -1.5, 2.4999, 99.5, -99.5)) assertEquals(Math.round(v), Text.round(v))
    }

    @Test fun urlDecodeMatches() {
        for (s in listOf("Cubbon+Park", "MG%20Road%2C%20Bengaluru", "caf%C3%A9", "100%", "a%zzb", "plain")) {
            val expected = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
            assertEquals(s, expected, runCatching { Text.urlDecode(s) }.getOrDefault(s))
        }
    }

    @Test fun isoMatches() {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        for (ms in listOf(0L, 1_765_000_000_123L, 951_782_400_000L, 4_102_444_799_000L)) assertEquals(f.format(Date(ms)), Text.isoUtc(ms))
    }
}
