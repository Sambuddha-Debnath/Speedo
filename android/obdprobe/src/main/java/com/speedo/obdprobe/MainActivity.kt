package com.speedo.obdprobe

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.speedo.core.ObdReadings
import java.util.Locale

/**
 * Speedo OBD probe: pick the adapter, tap it, and the probe reads everything the car offers and
 * writes it to Download/Speedo/Speedo-obd-log.txt. Nothing here touches the Speedo app.
 */
@SuppressLint("MissingPermission", "SetTextI18n")
class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var log: ProbeLog
    private lateinit var statusView: TextView
    private lateinit var liveView: TextView
    private lateinit var devicesView: LinearLayout
    private lateinit var recentView: TextView
    private val recent = ArrayDeque<String>()
    private var probe: Probe? = null
    private val scanned = LinkedHashMap<String, BluetoothDevice>()
    private var scanning = false

    private val bluetooth get() = getSystemService(BluetoothManager::class.java)?.adapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        log = ProbeLog(this)
        buildUi()
        askPermissions()
        listDevices()
    }

    override fun onDestroy() {
        probe?.finish()
        stopScan()
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(Color.rgb(18, 18, 20))
        }
        fun text(size: Float, color: Int = Color.WHITE, mono: Boolean = false) = TextView(this).apply {
            textSize = size
            setTextColor(color)
            if (mono) typeface = Typeface.MONOSPACE
        }
        root.addView(text(22f).apply { text = "Speedo OBD probe"; setTypeface(typeface, Typeface.BOLD) })
        root.addView(text(14f, Color.LTGRAY).apply {
            text = "Turn the ignition on, then tap your adapter below. Everything is saved to Files → Download/Speedo/${ProbeLog.NAME}."
        })
        statusView = text(16f, Color.rgb(255, 200, 80)).apply { text = "Pick the adapter"; setPadding(0, dp(10), 0, dp(4)) }
        root.addView(statusView)
        liveView = text(20f, Color.WHITE, mono = true).apply { text = "" }
        root.addView(liveView)

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(8)) }
        fun button(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
            buttons.addView(this, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        button("Find LE adapters") { startScan() }
        button("Stop") { stopProbe() }
        button("Save log") { Thread { val ok = log.export(); main.post { status(if (ok) "Saved to Download/Speedo/${ProbeLog.NAME}" else "Couldn't save to Downloads") } }.start() }
        button("Share log") { shareLog() }
        root.addView(buttons)

        root.addView(text(13f, Color.GRAY).apply { text = "Paired and found devices (likely adapters first):" })
        devicesView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(devicesView)
        root.addView(text(13f, Color.GRAY).apply { text = "Latest steps:"; setPadding(0, dp(8), 0, 0) })
        recentView = text(12f, Color.LTGRAY, mono = true)
        root.addView(recentView)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun askPermissions() {
        val wanted = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        listDevices()
    }

    private fun looksLikeObd(name: String?) =
        name != null && Regex("obd|elm|vgate|icar|v-?link|konnwei|veepeak|viecar|vlink|carista|obdlink|scan|kw\\d", RegexOption.IGNORE_CASE).containsMatchIn(name)

    private fun typeName(d: BluetoothDevice) = when (d.type) {
        BluetoothDevice.DEVICE_TYPE_CLASSIC -> "Classic"
        BluetoothDevice.DEVICE_TYPE_LE -> "LE"
        BluetoothDevice.DEVICE_TYPE_DUAL -> "Dual"
        else -> "?"
    }

    private fun listDevices() {
        devicesView.removeAllViews()
        val bt = bluetooth
        if (bt == null) { status("This phone has no Bluetooth"); return }
        if (!bt.isEnabled) { status("Bluetooth is off: turn it on, then reopen the probe"); return }
        val bonded = runCatching { bt.bondedDevices.toList() }.getOrElse { status("Bluetooth permission needed"); emptyList() }
        val all = (bonded.map { it to true } + scanned.values.filter { s -> bonded.none { it.address == s.address } }.map { it to false })
            .sortedByDescending { looksLikeObd(runCatching { it.first.name }.getOrNull()) }
        if (all.isEmpty()) {
            devicesView.addView(TextView(this).apply { setTextColor(Color.LTGRAY); text = "Nothing paired. Pair the adapter in Bluetooth settings (PIN is usually 1234 or 0000), or tap Find LE adapters." })
        }
        for ((d, paired) in all) {
            val name = runCatching { d.name }.getOrNull() ?: d.address
            val le = d.type == BluetoothDevice.DEVICE_TYPE_LE
            val tag = buildString {
                append(typeName(d))
                if (!paired) append(", found nearby")
                if (looksLikeObd(name)) append(", looks like OBD")
            }
            devicesView.addView(Button(this).apply {
                text = "$name  ·  $tag"
                isAllCaps = false
                setOnClickListener { startProbe(d, le) }
            })
            // A Dual device might be an LE adapter that also shows up as Classic: offer both.
            if (d.type == BluetoothDevice.DEVICE_TYPE_DUAL) devicesView.addView(Button(this).apply {
                text = "$name  ·  try as LE instead"
                isAllCaps = false
                setOnClickListener { startProbe(d, true) }
            })
        }
    }

    private fun startProbe(d: BluetoothDevice, le: Boolean) {
        if (probe?.isAlive == true) { status("Already running: tap Stop first"); return }
        stopScan()
        liveView.text = ""
        probe = Probe(
            this, d, le, log,
            status = { s -> main.post { status(s) } },
            live = { r, round -> main.post { showLive(r, round) } },
        ).also { it.start() }
    }

    private fun stopProbe() {
        probe?.finish()
        probe = null
        status("Stopped. Log saved to Download/Speedo/${ProbeLog.NAME}")
        Thread { log.export() }.start()
    }

    private fun status(s: String) {
        statusView.text = s
        recent.addFirst(s)
        while (recent.size > 12) recent.removeLast()
        recentView.text = recent.joinToString("\n")
    }

    private fun showLive(r: ObdReadings, round: Int) {
        fun v(x: Double?, fmt: String) = x?.let { String.format(Locale.US, fmt, it) } ?: "–"
        liveView.text = """
            Speed     ${v(r.speedKmh, "%.0f")} km/h
            RPM       ${v(r.rpm, "%.0f")}
            Coolant   ${v(r.coolantC, "%.0f")} °C
            Load      ${v(r.loadPct, "%.0f")} %
            Throttle  ${v(r.throttlePct, "%.0f")} %
            Intake    ${v(r.intakeC, "%.0f")} °C
            MAP       ${v(r.mapKpa, "%.0f")} kPa
            MAF       ${v(r.mafGs, "%.1f")} g/s
            Fuel      ${v(r.fuelPct, "%.0f")} %
            Battery   ${v(r.batteryV, "%.1f")} V
            Outside   ${v(r.ambientC, "%.0f")} °C
            (round $round)
        """.trimIndent()
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val d = result.device
            val name = runCatching { d.name }.getOrNull() ?: result.scanRecord?.deviceName
            if (name == null || d.address in scanned) return
            scanned[d.address] = d
            main.post { listDevices() }
        }
    }

    private fun startScan() {
        val scanner = bluetooth?.bluetoothLeScanner ?: run { status("Bluetooth is off"); return }
        if (scanning) return
        runCatching { scanner.startScan(scanCallback) }.onFailure { status("Can't scan: ${it.message}"); return }
        scanning = true
        status("Looking for LE adapters for 10 s…")
        main.postDelayed({ stopScan(); status("Scan done: ${scanned.size} found") }, 10_000)
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        runCatching { bluetooth?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    private fun shareLog() {
        val body = log.text().takeLast(200_000)
        if (body.isBlank()) { status("Nothing logged yet"); return }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, ProbeLog.NAME)
            putExtra(Intent.EXTRA_TEXT, body)
        }, "Share the OBD log"))
    }
}
