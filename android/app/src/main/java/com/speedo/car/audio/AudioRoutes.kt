package com.speedo.car.audio

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.speedo.car.Glance
import com.speedo.car.Prefs
import com.speedo.car.SpeedoPermissions
import com.speedo.car.Wake
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * The car's Bluetooth and Speedo's own speaker and mic, chosen like the device menus in a
 * video-call app. Only Speedo's sounds move (voice directions, chimes, read-aloud messages);
 * the iPhone's calls and music stay on the iPhone.
 *
 * - Car: the head unit the Realme is paired with over classic Bluetooth. Android doesn't let an
 *   app start that connection itself, so Speedo watches for it, shows it, and can wake up
 *   when the car connects (like the USB power wake).
 * - Speaker: "Automatic" follows Android (the car when it's connected); any other choice plays
 *   Speedo's sounds on exactly that device.
 * - Mic: kept for Speedo's listening features; "Test" shows the level from the chosen mic.
 */
@SuppressLint("MissingPermission")
object AudioRoutes {
    const val AUTO = "Automatic"
    private const val KEY_CAR = "audio_car"
    private const val KEY_SPEAKER = "audio_speaker"
    private const val KEY_MIC = "audio_mic"
    private const val KEY_WAKE = "audio_wake_on_car"

    var carName by mutableStateOf<String?>(null)
    var carConnected by mutableStateOf(false)
    var speaker by mutableStateOf(AUTO)
    var mic by mutableStateOf(AUTO)
    var wakeOnCar by mutableStateOf(true)
    var micLevel by mutableStateOf<Float?>(null)

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var a2dp: BluetoothA2dp? = null

    fun init(c: Context) {
        app = c.applicationContext
        carName = Prefs.str(app, KEY_CAR, "").ifBlank { null }
        speaker = Prefs.str(app, KEY_SPEAKER, AUTO)
        mic = Prefs.str(app, KEY_MIC, AUTO)
        wakeOnCar = Prefs.bool(app, KEY_WAKE, true)
        val filter = IntentFilter().apply {
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        runCatching {
            app.getSystemService(BluetoothManager::class.java)?.adapter?.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    a2dp = proxy as BluetoothA2dp
                    refreshCar()
                }
                override fun onServiceDisconnected(profile: Int) { a2dp = null }
            }, BluetoothProfile.A2DP)
        }
    }

    fun save() {
        Prefs.setStr(app, KEY_CAR, carName ?: "")
        Prefs.setStr(app, KEY_SPEAKER, speaker)
        Prefs.setStr(app, KEY_MIC, mic)
        Prefs.setBool(app, KEY_WAKE, wakeOnCar)
    }

    fun reset() {
        speaker = AUTO; mic = AUTO; wakeOnCar = true
        save()
    }

    /** Paired Bluetooth devices that play audio (car stereos, speakers, headsets), by name. */
    fun pairedAudioDevices(): List<String> = runCatching {
        if (!SpeedoPermissions.hasBluetooth(app)) return emptyList()
        app.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
            .filter { d ->
                val major = d.bluetoothClass?.majorDeviceClass
                major == android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO || major == null
            }
            .mapNotNull { runCatching { it.name }.getOrNull()?.takeIf { n -> n.isNotBlank() } }
            .distinct().sorted()
    }.getOrDefault(emptyList())

    fun chooseCar(name: String?) {
        carName = name
        save()
        refreshCar()
    }

    private fun refreshCar() {
        val name = carName
        val connected = runCatching { a2dp?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
        carConnected = name != null && connected.any { runCatching { it.name }.getOrNull() == name }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val was = carConnected
            refreshCar()
            if (carConnected && !was) {
                Glance.log("Car Bluetooth connected: $carName")
                if (wakeOnCar) Wake.bringToFront(c, "the car's Bluetooth connected")
            } else if (!carConnected && was) {
                Glance.log("Car Bluetooth disconnected")
            }
        }
    }

    // ---- devices ---------------------------------------------------------------------------

    private val am get() = app.getSystemService(AudioManager::class.java)

    private fun label(d: AudioDeviceInfo): String = when (d.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone speaker"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Phone mic"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "${d.productName} (Bluetooth)"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "${d.productName} (Bluetooth mic)"
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headset"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "${d.productName} (USB)"
        else -> d.productName.toString()
    }

    private val speakerTypes = setOf(
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
    )
    private val micTypes = setOf(
        AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
    )

    private fun outputs() = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty().filter { it.type in speakerTypes }
    private fun inputs() = am?.getDevices(AudioManager.GET_DEVICES_INPUTS).orEmpty().filter { it.type in micTypes }

    fun speakerChoices(): List<String> = listOf(AUTO) + outputs().map(::label).distinct()
    fun micChoices(): List<String> = listOf(AUTO) + inputs().map(::label).distinct()

    private fun chosenOutput(): AudioDeviceInfo? = if (speaker == AUTO) null else outputs().firstOrNull { label(it) == speaker }
    private fun chosenInput(): AudioDeviceInfo? = if (mic == AUTO) null else inputs().firstOrNull { label(it) == mic }

    /** True when Speedo should route its own sounds itself (a specific speaker that is present now). */
    fun routed(): Boolean = chosenOutput() != null

    // ---- playing on the chosen speaker -------------------------------------------------------

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Plays a spoken file (from text-to-speech) on the chosen speaker, then deletes it. */
    fun playFile(file: File) {
        main.post {
            runCatching {
                val p = MediaPlayer()
                p.setAudioAttributes(attrs)
                p.setDataSource(file.path)
                chosenOutput()?.let { p.setPreferredDevice(it) }
                p.setOnCompletionListener { it.release(); file.delete() }
                p.setOnErrorListener { mp, _, _ -> mp.release(); file.delete(); true }
                p.prepare()
                p.start()
            }.onFailure { Glance.log("Couldn't play on ${speaker}: ${it.message}") }
        }
    }

    /** A short two-tone chime on the chosen speaker (or the default path). */
    fun chime() {
        io.execute {
            runCatching {
                val rate = 22_050
                val samples = ShortArray(rate * 35 / 100)
                for (i in samples.indices) {
                    val t = i.toDouble() / rate
                    val f = if (t < 0.15) 880.0 else 1320.0
                    val env = minOf(1.0, (samples.size - i) / (rate * 0.05)) * minOf(1.0, i / (rate * 0.01))
                    samples[i] = (sin(2 * PI * f * t) * 0.6 * env * Short.MAX_VALUE).toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.size * 2)
                    .build()
                chosenOutput()?.let { track.setPreferredDevice(it) }
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep(500)
                track.release()
            }.onFailure { Glance.log("Chime failed: ${it.message}") }
        }
    }

    // ---- mic test ------------------------------------------------------------------------------

    @Volatile private var testing = false

    /** Listens for 5 s on the chosen mic and shows the level. Needs the microphone permission. */
    fun testMic() {
        if (testing) return
        if (ContextCompat.checkSelfPermission(app, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Glance.log("Mic test needs the microphone permission (Settings → About → Permissions)")
            return
        }
        testing = true
        val input = chosenInput()
        io.execute {
            val usesSco = input?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            try {
                @Suppress("DEPRECATION")
                if (usesSco) { am?.mode = AudioManager.MODE_IN_COMMUNICATION; am?.startBluetoothSco(); am?.isBluetoothScoOn = true; Thread.sleep(1_500) }
                val rate = 16_000
                val size = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(2048)
                val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                input?.let { rec.setPreferredDevice(it) }
                rec.startRecording()
                val buf = ShortArray(size / 2)
                val end = System.currentTimeMillis() + 5_000
                while (System.currentTimeMillis() < end) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) {
                        var peak = 0
                        for (i in 0 until n) peak = maxOf(peak, abs(buf[i].toInt()))
                        val level = (peak / 32768f).coerceIn(0f, 1f)
                        main.post { micLevel = level }
                    }
                }
                rec.stop()
                rec.release()
            } catch (e: Exception) {
                Glance.log("Mic test failed: ${e.message}")
            } finally {
                @Suppress("DEPRECATION")
                if (usesSco) { am?.stopBluetoothSco(); am?.isBluetoothScoOn = false; am?.mode = AudioManager.MODE_NORMAL }
                testing = false
                main.post { micLevel = null }
            }
        }
    }
}
