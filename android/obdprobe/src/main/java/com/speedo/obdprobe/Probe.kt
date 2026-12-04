package com.speedo.obdprobe

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Build
import com.speedo.core.Elm327
import com.speedo.core.ObdReadings
import java.io.IOException
import java.util.Locale

/**
 * One probe run: connect, identify the adapter and car, list what it supports, read trouble
 * codes, then keep reading live values until stopped. Runs on its own thread.
 */
@SuppressLint("MissingPermission")
class Probe(
    private val context: Context,
    private val device: BluetoothDevice,
    private val useLe: Boolean,
    private val log: ProbeLog,
    private val status: (String) -> Unit,
    private val live: (ObdReadings, Int) -> Unit,
) : Thread("obd-probe") {
    @Volatile var running = true
    private var transport: Transport? = null
    private val started = System.currentTimeMillis()

    fun finish() {
        running = false
        interrupt()
        transport?.close()
    }

    private fun note(text: String) {
        log.line(text)
        status(text)
    }

    /** Sends a command and logs the raw exchange (control characters shown). */
    private fun ask(cmd: String, timeoutMs: Long = 2_000, quiet: Boolean = false): String {
        val t = transport ?: throw IOException("not connected")
        val at = System.currentTimeMillis()
        val reply = t.send(cmd, timeoutMs)
        val ms = System.currentTimeMillis() - at
        if (!quiet) log.line(">> $cmd  <<  ${reply.replace("\r", "\\r").replace("\n", "\\n").trim()}  (${ms} ms)")
        return reply
    }

    override fun run() {
        val name = runCatching { device.name }.getOrNull() ?: "?"
        log.line("")
        log.line("===== OBD probe ${BuildConfig.VERSION_NAME} on ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} =====")
        log.line("Adapter: $name (${device.address}), Bluetooth type ${typeName(device.type)}, bonded=${device.bondState == BluetoothDevice.BOND_BONDED}")
        var attempt = 0
        while (running && attempt < 3) {
            attempt++
            try {
                note("Connecting to $name (try $attempt)…")
                transport = if (useLe) BleTransport.open(context, device, log::line) else ClassicTransport.open(device, log::line)
                note("Connected over ${transport!!.kind}")
                session()
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                if (!running) break
                note("Link problem: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                transport?.close()
                transport = null
            }
            if (running) runCatching { Thread.sleep(3_000) }
        }
        note(if (running) "Gave up after 3 tries. Check the adapter's light and that the ignition is on." else "Stopped.")
        log.export()
    }

    private fun session() {
        // 1. Wake and set up the adapter.
        note("Setting up the adapter…")
        ask("ATZ", 4_000)
        Thread.sleep(500)
        for (c in Elm327.INIT.drop(1)) ask(c)
        val id = ask("ATI").trim()
        ask("AT@1")
        val volts = Elm327.voltage(ask("ATRV"))
        log.line("Adapter says: $id, ${volts?.let { "%.1f V at the port".format(Locale.US, it) } ?: "no voltage"}")

        // 2. Find the car's protocol. The first request can take ~10 s while it searches.
        note("Talking to the car (can take 10 s)…")
        val first = ask("0100", 15_000)
        if (Elm327.isError(first) && Elm327.payload(first, 0x00) == null) {
            note("The car didn't answer (${first.trim()}). Is the ignition on?")
            throw IOException("car not answering: ${first.trim()}")
        }
        val protocol = Elm327.protocolName(ask("ATDPN"))
        val can = ask("ATDP").uppercase().contains("CAN") || protocol?.contains("CAN") == true
        log.line("Protocol: ${protocol ?: "unknown"}")

        // 3. Which mode 01 PIDs does it support?
        val supported = mutableSetOf<Int>()
        supported += Elm327.supported(first, 0x00)
        var base = 0x20
        while (base <= 0xA0 && (base in supported)) {
            supported += Elm327.supported(ask("01%02X".format(base), 3_000), base)
            base += 0x20
        }
        log.line("Supported PIDs (${supported.size}): " + supported.sorted().joinToString(" ") { "%02X".format(it) })

        // 4. Car identity, engine-light status and stored trouble codes, for the record.
        Elm327.vin(ask("0902", 5_000))?.let { log.line("VIN: $it") } ?: log.line("VIN: not given")
        Elm327.payload(ask("0101"), 0x01)?.let { b ->
            if (b.isNotEmpty()) log.line("Engine light ${if (b[0] and 0x80 != 0) "ON" else "off"}, ${b[0] and 0x7F} stored codes")
        }
        val codes = Elm327.troubleCodes(ask("03", 5_000), can)
        log.line("Trouble codes: ${if (codes.isEmpty()) "none" else codes.joinToString(", ")}")
        // A single read of every supported PID once, raw, so we can see what the car really sends.
        for (pid in supported.sorted().filter { it % 0x20 != 0 && it <= 0x5F }) ask("01%02X".format(pid), 1_500)

        // 5. Live loop: fast values every round, slow ones every 5th round, battery every 10th.
        val livePids = Elm327.LIVE.filter { supported.isEmpty() || it.code in supported }
        log.line("Reading live: " + livePids.joinToString { it.name })
        note("Reading live data")
        var readings = ObdReadings()
        var round = 0
        var lastSummary = 0L
        var errors = 0
        while (running) {
            val rawPhase = System.currentTimeMillis() - started < 120_000 // full raw log for the first 2 minutes
            for (pid in livePids) {
                if (!pid.fast && round % 5 != 0) continue
                val reply = ask(Elm327.request(pid), 1_500, quiet = !rawPhase)
                val v = Elm327.decode(pid, reply)
                if (v == null && !rawPhase) log.line("!! ${pid.name}: ${reply.replace("\r", " ").trim()}")
                if (v == null) errors++ else errors = 0
                readings = readings.with(pid, v, System.currentTimeMillis())
            }
            if (round % 10 == 0) Elm327.voltage(ask("ATRV", quiet = !rawPhase))?.let { readings = readings.copy(batteryV = it) }
            live(readings, round)
            val now = System.currentTimeMillis()
            if (now - lastSummary >= 1_000) {
                log.line("LIVE ${readings.summary()}")
                lastSummary = now
            }
            if (errors > 30) throw IOException("the car stopped answering (ignition off?)")
            round++
        }
    }

    private fun typeName(t: Int) = when (t) {
        BluetoothDevice.DEVICE_TYPE_CLASSIC -> "Classic"
        BluetoothDevice.DEVICE_TYPE_LE -> "LE"
        BluetoothDevice.DEVICE_TYPE_DUAL -> "Dual"
        else -> "unknown"
    }
}
