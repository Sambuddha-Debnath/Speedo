package com.speedo.car

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Two plain-text logs the person can pick up from the phone's Files app and upload by hand:
 * Download/Speedo/Speedo-app-log.txt  – every Speedo log line, a state line each minute, crashes.
 * Download/Speedo/Speedo-test-log.txt – each self-test result with its diagnostics report.
 * Both are written inside Speedo first, then copied to Downloads (at most once a minute, and
 * right away after a self-test, a crash or "Save now"). Positions are rounded to about 1 km.
 */
object LogFiles {
    const val APP = "Speedo-app-log.txt"
    const val TEST = "Speedo-test-log.txt"
    /** The voice assistant's log: what it heard, what it did, what it said, and how long it took. */
    const val AI = "Speedo-ai-log.txt"
    const val FOLDER = "Download/Speedo"
    private const val MAX_BYTES = 2L * 1024 * 1024

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private val pending = mutableListOf<String>()
    @Volatile private var appDirty = false
    @Volatile private var aiDirty = false
    private val stamp get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    fun init(context: Context) {
        app = context.applicationContext
        val early = synchronized(pending) { pending.toList().also { pending.clear() } }
        io.execute {
            append(APP, "\n===== Speedo ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) started $stamp on ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} =====\n")
            early.forEach { append(APP, it + "\n") }
            CrashLog.read(context)?.let { append(APP, "Last crash:\n$it\n") }
        }
        main.postDelayed(tick, untilNextMinute())
    }

    /** Lines up the state line on the minute, so a late tick (phone asleep) doesn't push the rest later. */
    private fun untilNextMinute() = 60_000L - System.currentTimeMillis() % 60_000L + 500L

    /** Called by [Glance.log] for every line. */
    fun line(message: String) {
        val text = "$stamp  $message"
        if (app == null) {
            synchronized(pending) { if (pending.size < 200) pending += text }
            return
        }
        io.execute { append(APP, text + "\n") }
    }

    /** One assistant event, kept in its own file next to the app log. */
    fun ai(message: String) {
        if (app == null) return
        io.execute { append(AI, "$stamp  $message\n"); aiDirty = true }
    }

    /** A self-test finished: add its report to the test log and copy it out now. */
    fun saveTest(report: String) {
        val c = app ?: return
        io.execute {
            append(TEST, "\n===== $stamp =====\n$report\n\n${Diagnostics.report(c)}\n")
            export(c, TEST)
        }
    }

    /** Called from the crash handler, on the crashing thread: write straight away. */
    fun crash(text: String) {
        val c = app ?: return
        runCatching {
            File(c.filesDir, APP).appendText("$stamp  CRASH\n$text\n")
            export(c, APP)
        }
    }

    /** Settings → About → "Save now". */
    fun saveNow(done: (String) -> Unit) {
        val c = app ?: return
        io.execute {
            append(APP, "$stamp  ${stateLine()}\n")
            val ok = export(c, APP) and (if (File(c.filesDir, TEST).exists()) export(c, TEST) else true)
            main.post { done(if (ok) "Saved in Files → $FOLDER" else "Couldn't save to Downloads; see the log") }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val c = app ?: return
            io.execute {
                append(APP, "$stamp  ${stateLine()}\n")
                if (appDirty) export(c, APP)
                if (aiDirty) { aiDirty = false; export(c, AI) }
            }
            main.postDelayed(this, untilNextMinute())
        }
    }

    private fun stateLine(): String {
        val s = Glance.state.value
        val gps = s.gps?.let {
            val age = (System.currentTimeMillis() - it.timeMillis) / 1000
            String.format(Locale.US, "%.2f,%.2f ±%.0fm %ds old", it.lat, it.lon, it.accuracy ?: -1f, age)
        } ?: "no fix"
        return "STATE gps=$gps speed=${s.vehicle.speedKmh?.let { "%.0f".format(Locale.US, it) }} limit=${s.speedLimitKmh} " +
            "link=${s.link.phase} wifi=${s.network.wifi} internet=${s.network.internet} nav=${s.nav?.phase} " +
            "temp=${s.batteryTempC?.let { "%.0f".format(Locale.US, it) }}C"
    }

    private fun append(name: String, text: String) {
        val c = app ?: return
        runCatching {
            val f = File(c.filesDir, name)
            if (f.length() > MAX_BYTES) {
                // Keep the newest half so the file stays small enough to upload.
                val keep = f.readText().takeLast((MAX_BYTES / 2).toInt())
                f.writeText("… older lines removed …\n" + keep.substringAfter('\n'))
            }
            f.appendText(text)
            if (name == APP) appDirty = true
        }
    }

    /** Copies the internal file to Download/Speedo, replacing the earlier copy. */
    private fun export(c: Context, name: String): Boolean {
        val src = File(c.filesDir, name)
        if (!src.exists()) return false
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri = existing(c, name) ?: c.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "$FOLDER/")
                    },
                ) ?: error("Downloads refused the file")
                c.contentResolver.openOutputStream(uri, "wt")!!.use { out -> src.inputStream().use { it.copyTo(out) } }
            } else {
                // Android 8–9: the app's own folder (Android/data/com.speedo.car/files/Speedo).
                val dir = File(c.getExternalFilesDir(null), "Speedo").apply { mkdirs() }
                src.copyTo(File(dir, name), overwrite = true)
            }
            true
        }.getOrElse { android.util.Log.w("Speedo", "Log export failed: ${it.message}"); false }
        if (ok && name == APP) appDirty = false
        return ok
    }

    private fun existing(c: Context, name: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        c.contentResolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
            arrayOf(name, "$FOLDER/"), null,
        )?.use { cur ->
            if (cur.moveToFirst()) return android.content.ContentUris.withAppendedId(collection, cur.getLong(0))
        }
        return null
    }

    /** Where the files end up, for the About screen. */
    val where: String get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) "Files → $FOLDER" else "Android/data/com.speedo.car/files/Speedo"
}
