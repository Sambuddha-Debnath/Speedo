package com.speedo.core

/**
 * ELM327 OBD-II protocol: the commands Speedo sends, and how the adapter's text replies turn
 * into numbers. No Android classes, so every decoder is unit-tested on the JVM.
 *
 * Replies look like "41 0C 1A F8" (mode 01 answer, PID 0C, two data bytes), maybe with
 * "SEARCHING...", several ECUs answering on separate lines, or no spaces at all ("410C1AF8").
 */
object Elm327 {
    /** Sent once after connecting. ATZ resets; echo, linefeeds and spaces off keep replies short. */
    val INIT = listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP0")

    /** One live reading: its mode 01 PID, a name for the log, and how often it is asked for. */
    data class Pid(val code: Int, val name: String, val fast: Boolean, val decode: (IntArray) -> Double?)

    val SPEED = Pid(0x0D, "speed", true) { b -> b.getOrNull(0)?.toDouble() }
    val RPM = Pid(0x0C, "rpm", true) { b -> if (b.size >= 2) (b[0] * 256 + b[1]) / 4.0 else null }
    val THROTTLE = Pid(0x11, "throttle", true) { b -> b.getOrNull(0)?.let { it * 100.0 / 255.0 } }
    val LOAD = Pid(0x04, "load", true) { b -> b.getOrNull(0)?.let { it * 100.0 / 255.0 } }
    val COOLANT = Pid(0x05, "coolant", false) { b -> b.getOrNull(0)?.let { it - 40.0 } }
    val INTAKE = Pid(0x0F, "intake", false) { b -> b.getOrNull(0)?.let { it - 40.0 } }
    val MAP = Pid(0x0B, "map", false) { b -> b.getOrNull(0)?.toDouble() }
    val MAF = Pid(0x10, "maf", false) { b -> if (b.size >= 2) (b[0] * 256 + b[1]) / 100.0 else null }
    val FUEL = Pid(0x2F, "fuel", false) { b -> b.getOrNull(0)?.let { it * 100.0 / 255.0 } }
    val MODULE_V = Pid(0x42, "module_v", false) { b -> if (b.size >= 2) (b[0] * 256 + b[1]) / 1000.0 else null }
    val AMBIENT = Pid(0x46, "ambient", false) { b -> b.getOrNull(0)?.let { it - 40.0 } }
    val RUNTIME = Pid(0x1F, "runtime", false) { b -> if (b.size >= 2) (b[0] * 256 + b[1]).toDouble() else null }

    val LIVE = listOf(SPEED, RPM, THROTTLE, LOAD, COOLANT, INTAKE, MAP, MAF, FUEL, MODULE_V, AMBIENT, RUNTIME)

    fun request(pid: Pid) = "01" + Text.hex(pid.code)

    /** Normalises a raw reply: drops the prompt, echo noise and "SEARCHING...", one entry per line. */
    fun lines(raw: String): List<String> = raw.replace(">", "")
        .split('\r', '\n')
        .map { it.trim().replace(Regex("^[0-9A-Fa-f]:\\s*"), "") }
        .filter { it.isNotEmpty() && !it.startsWith("SEARCHING", ignoreCase = true) && !it.startsWith("BUS INIT", ignoreCase = true) }

    /** True when the adapter answered with an error rather than data. */
    fun isError(raw: String): Boolean {
        val t = raw.uppercase()
        return listOf("NO DATA", "UNABLE TO CONNECT", "CAN ERROR", "BUS ERROR", "BUS BUSY", "STOPPED", "ERROR", "?", "FB ERROR", "DATA ERROR", "BUFFER FULL")
            .any { t.contains(it) } && !Regex("4[0-9A-F]").containsMatchIn(t.replace(" ", "").take(2))
    }

    private fun hexBytes(line: String): IntArray? {
        var hex = line.replace(" ", "")
        // A CAN 11-bit header ("7E8") makes the line odd: drop it.
        if (hex.length % 2 != 0 && hex.length > 3) hex = hex.substring(3)
        if (hex.isEmpty() || hex.length % 2 != 0 || !hex.all { it.isDigit() || it.uppercaseChar() in 'A'..'F' }) return null
        return IntArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16) }
    }

    /**
     * The data bytes of a mode 01 reply to [pid], from the first ECU that answered, or null.
     * Accepts "41 0C 1A F8", "410C1AF8" and CAN replies with a header when headers are on.
     */
    fun payload(raw: String, pid: Int, mode: Int = 0x01): IntArray? {
        val answer = 0x40 + mode
        for (line in lines(raw)) {
            val bytes = hexBytes(line) ?: continue
            for (i in 0 until bytes.size - 1) {
                if (bytes[i] == answer && bytes[i + 1] == pid) return bytes.copyOfRange(i + 2, bytes.size)
            }
        }
        return null
    }

    fun decode(p: Pid, raw: String): Double? = payload(raw, p.code)?.let { p.decode(it) }

    /** The VIN from a mode 09 PID 02 reply, single or multi-frame, or null. */
    fun vin(raw: String): String? {
        val all = lines(raw).mapNotNull { hexBytes(it) }.flatMap { it.toList() }
        val i = all.windowed(2).indexOfFirst { it[0] == 0x49 && it[1] == 0x02 }
        if (i < 0) return null
        val text = all.drop(i + 2).filter { it in 0x30..0x5A }.map { it.toChar() }.joinToString("")
        return text.takeLast(17).takeIf { it.length == 17 }
    }

    /** "ATRV" answers like "12.6V". */
    fun voltage(raw: String): Double? =
        Regex("(\\d{1,2}(?:\\.\\d+)?)\\s*V", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toDoubleOrNull()

    /**
     * Supported-PID bitmaps (0100, 0120, 0140 …): each reply carries 32 bits, one per PID
     * from [base]+1 to [base]+32. Returns the PIDs it marks as supported.
     */
    fun supported(raw: String, base: Int): Set<Int> {
        val b = payload(raw, base) ?: return emptySet()
        if (b.size < 4) return emptySet()
        val out = mutableSetOf<Int>()
        for (byte in 0 until 4) for (bit in 0 until 8) {
            if (b[byte] and (0x80 shr bit) != 0) out += base + byte * 8 + bit + 1
        }
        return out
    }

    /** "ATDPN" says which protocol it found, e.g. "A6" (auto, ISO 15765-4 CAN 11/500). */
    fun protocolName(raw: String): String? {
        val code = lines(raw).firstOrNull()?.removePrefix("A")?.trim()?.uppercase() ?: return null
        return when (code) {
            "1" -> "SAE J1850 PWM"
            "2" -> "SAE J1850 VPW"
            "3" -> "ISO 9141-2"
            "4" -> "ISO 14230-4 KWP (5 baud)"
            "5" -> "ISO 14230-4 KWP (fast)"
            "6" -> "CAN 11-bit 500k"
            "7" -> "CAN 29-bit 500k"
            "8" -> "CAN 11-bit 250k"
            "9" -> "CAN 29-bit 250k"
            "A" -> "SAE J1939 CAN"
            else -> "protocol $code"
        }
    }

    /**
     * Stored trouble codes from a mode 03 reply ("43 01 33 00 00 00 00" → P0133).
     * Works for one or several ECUs; CAN replies carry a count byte after 43, which is skipped.
     */
    fun troubleCodes(raw: String, can: Boolean): List<String> {
        val out = mutableListOf<String>()
        for (line in lines(raw)) {
            val bytes = hexBytes(line) ?: continue
            val start = bytes.indexOf(0x43).takeIf { it >= 0 } ?: continue
            var i = start + 1 + if (can) 1 else 0
            while (i + 1 < bytes.size) {
                val a = bytes[i]; val b = bytes[i + 1]
                if (a != 0 || b != 0) {
                    val letter = "PCBU"[a shr 6]
                    out += "$letter${(a shr 4) and 3}${Text.hex(a and 0xF, 1)}${Text.hex(b)}"
                }
                i += 2
            }
        }
        return out.distinct()
    }
}

/** What the OBD poller knows right now. Null fields were not read (yet, or the car lacks them). */
data class ObdReadings(
    val speedKmh: Double? = null,
    val rpm: Double? = null,
    val throttlePct: Double? = null,
    val loadPct: Double? = null,
    val coolantC: Double? = null,
    val intakeC: Double? = null,
    val mapKpa: Double? = null,
    val mafGs: Double? = null,
    val fuelPct: Double? = null,
    val batteryV: Double? = null,
    val ambientC: Double? = null,
    val runtimeS: Double? = null,
    val atMillis: Long = 0,
) {
    fun with(pid: Elm327.Pid, v: Double?, now: Long): ObdReadings = when (pid.code) {
        0x0D -> copy(speedKmh = v)
        0x0C -> copy(rpm = v)
        0x11 -> copy(throttlePct = v)
        0x04 -> copy(loadPct = v)
        0x05 -> copy(coolantC = v)
        0x0F -> copy(intakeC = v)
        0x0B -> copy(mapKpa = v)
        0x10 -> copy(mafGs = v)
        0x2F -> copy(fuelPct = v)
        0x46 -> copy(ambientC = v)
        0x1F -> copy(runtimeS = v)
        0x42 -> if (batteryV == null) copy(batteryV = v) else this
        else -> this
    }.copy(atMillis = now)

    /** One short line for the log. */
    fun summary(): String = listOfNotNull(
        speedKmh?.let { "speed=${Text.fixed(it, 0)}" },
        rpm?.let { "rpm=${Text.fixed(it, 0)}" },
        coolantC?.let { "coolant=${Text.fixed(it, 0)}C" },
        loadPct?.let { "load=${Text.fixed(it, 0)}%" },
        throttlePct?.let { "throttle=${Text.fixed(it, 0)}%" },
        intakeC?.let { "intake=${Text.fixed(it, 0)}C" },
        mapKpa?.let { "map=${Text.fixed(it, 0)}kPa" },
        mafGs?.let { "maf=${Text.fixed(it, 1)}g/s" },
        fuelPct?.let { "fuel=${Text.fixed(it, 0)}%" },
        batteryV?.let { "battery=${Text.fixed(it, 1)}V" },
    ).joinToString(" ")
}
