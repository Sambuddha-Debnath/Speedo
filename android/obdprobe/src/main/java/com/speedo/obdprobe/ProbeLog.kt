package com.speedo.obdprobe

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Everything the probe does, written to the app's own file and copied to
 * Download/Speedo/Speedo-obd-log.txt so it can be uploaded from the Files app.
 */
class ProbeLog(private val context: Context) {
    private val file = File(context.filesDir, NAME)
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private var lastExport = 0L

    @Synchronized
    fun line(text: String) {
        if (file.length() > 4L * 1024 * 1024) {
            val keep = file.readText().takeLast(2 * 1024 * 1024)
            file.writeText("… older lines removed …\n" + keep.substringAfter('\n'))
        }
        file.appendText("${fmt.format(Date())}  $text\n")
        val now = System.currentTimeMillis()
        if (now - lastExport > 10_000) export()
    }

    @Synchronized
    fun export(): Boolean {
        lastExport = System.currentTimeMillis()
        if (!file.exists()) return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri = existing() ?: context.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, NAME)
                        put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "$FOLDER/")
                    },
                ) ?: error("Downloads refused the file")
                context.contentResolver.openOutputStream(uri, "wt")!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Speedo").apply { mkdirs() }
                file.copyTo(File(dir, NAME), overwrite = true)
            }
            true
        }.getOrDefault(false)
    }

    fun text(): String = if (file.exists()) file.readText() else ""

    fun clear() = synchronized(this) { file.delete() }

    private fun existing(): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        context.contentResolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
            arrayOf(NAME, "$FOLDER/"), null,
        )?.use { c -> if (c.moveToFirst()) return ContentUris.withAppendedId(collection, c.getLong(0)) }
        return null
    }

    companion object {
        const val NAME = "Speedo-obd-log.txt"
        const val FOLDER = "Download/Speedo"
    }
}
