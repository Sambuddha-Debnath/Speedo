package com.speedo.car.ai

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.speedo.car.Glance
import com.speedo.car.LogFiles
import com.speedo.car.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** One downloadable model. [urls] are tried in order; the file is saved as [file]. */
data class AiModel(
    val id: String,
    val kind: Kind,
    val title: String,
    val note: String,
    val file: String,
    val sizeMb: Int,
    val urls: List<String>,
) {
    enum class Kind { LANGUAGE, SPEECH }
}

/**
 * The models Speedo can use, chosen for the Realme X2 Pro (Snapdragon 855+, 12 GB RAM):
 * - Qwen3 4B Instruct (2507), 4-bit: the strongest model that still answers in a few seconds on
 *   this chip; follows instructions and fixed answer formats well.
 * - Qwen3 1.7B, 4-bit: about three times faster, a little less clever.
 * - Whisper small.en: the most accurate English speech model that still runs faster than you speak.
 * - Whisper base.en: quicker, for when small feels slow.
 */
object AiCatalog {
    val models = listOf(
        AiModel(
            "qwen3-4b", AiModel.Kind.LANGUAGE, "Qwen3 4B Instruct", "Best answers on this phone · about 2.5 GB",
            "Qwen3-4B-Instruct-2507-Q4_K_M.gguf", 2500,
            listOf(
                "https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF/resolve/main/Qwen3-4B-Instruct-2507-Q4_K_M.gguf",
                "https://huggingface.co/bartowski/Qwen_Qwen3-4B-Instruct-2507-GGUF/resolve/main/Qwen_Qwen3-4B-Instruct-2507-Q4_K_M.gguf",
            ),
        ),
        AiModel(
            "qwen3-1.7b", AiModel.Kind.LANGUAGE, "Qwen3 1.7B", "Faster, simpler answers · about 1.1 GB",
            "Qwen3-1.7B-Q4_K_M.gguf", 1100,
            listOf(
                "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf",
                "https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/Qwen_Qwen3-1.7B-Q4_K_M.gguf",
            ),
        ),
        AiModel(
            "whisper-small-en", AiModel.Kind.SPEECH, "Whisper small (English)", "Most accurate · about 190 MB",
            "ggml-small.en-q5_1.bin", 190,
            listOf("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small.en-q5_1.bin"),
        ),
        AiModel(
            "whisper-base-en", AiModel.Kind.SPEECH, "Whisper base (English)", "Quicker · about 60 MB",
            "ggml-base.en-q5_1.bin", 60,
            listOf("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en-q5_1.bin"),
        ),
    )

    fun byId(id: String) = models.firstOrNull { it.id == id }
}

/**
 * Keeps the models in Download/Speedo/models (next to Speedo's logs in Download/Speedo), so
 * they show in the Files app and survive app updates. Files are written through Android's
 * Downloads store and opened by file descriptor, which works with Android 11's storage rules.
 * A model picked from anywhere on the phone (Settings → Assistant → "Use a file") is opened
 * the same way.
 */
object ModelStore {
    const val FOLDER = "Download/Speedo/models"

    enum class Phase { MISSING, DOWNLOADING, PAUSED, READY, FAILED }

    data class Status(val phase: Phase, val doneMb: Long = 0, val totalMb: Long = 0, val error: String? = null) {
        val percent: Int get() = if (totalMb > 0) (doneMb * 100 / totalMb).toInt().coerceIn(0, 100) else 0
    }

    val status = mutableStateMapOf<String, Status>()
    /** Free space shown in Settings. */
    var freeGb by mutableStateOf<Double?>(null)

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<String, Job>()

    fun init(c: Context) {
        app = c.applicationContext
        scope.launch { refresh() }
    }

    /** Re-reads which models are on the phone. */
    fun refresh() {
        AiCatalog.models.forEach { m ->
            if (jobs[m.id]?.isActive == true) return@forEach
            val uri = find(m.file, includePending = true)
            val size = uri?.let { sizeOf(it) } ?: 0L
            val complete = uri != null && !isPending(uri) && size > 0
            status[m.id] = when {
                complete -> Status(Phase.READY, size shr 20, size shr 20)
                uri != null && size > 0 -> Status(Phase.PAUSED, size shr 20, m.sizeMb.toLong())
                else -> Status(Phase.MISSING, 0, m.sizeMb.toLong())
            }
        }
        freeGb = runCatching { android.os.Environment.getExternalStorageDirectory().usableSpace / 1e9 }.getOrNull()
    }

    fun isReady(id: String) = if (id == AiSetup.CUSTOM_LLM || id == AiSetup.CUSTOM_STT) AiSetup.customUri(id) != null else status[id]?.phase == Phase.READY

    /** Starts or resumes a download. */
    fun download(m: AiModel) {
        if (jobs[m.id]?.isActive == true) return
        jobs[m.id] = scope.launch { fetch(m) }
    }

    fun pause(m: AiModel) {
        jobs.remove(m.id)?.cancel()
    }

    fun delete(m: AiModel) {
        pause(m)
        scope.launch {
            find(m.file, includePending = true)?.let { runCatching { app.contentResolver.delete(it, null, null) } }
            legacyFile(m.file).delete()
            AiLog.event("Deleted ${m.file}")
            refresh()
        }
    }

    /**
     * Opens a model for reading. Returns the open descriptor (keep it until the model is
     * unloaded) and a path native code can open: /proc/self/fd/N.
     */
    fun open(id: String): Pair<ParcelFileDescriptor, String>? {
        val custom = AiSetup.customUri(id)
        val uri = custom ?: AiCatalog.byId(id)?.let { find(it.file, includePending = false) }
        val pfd = when {
            uri != null -> runCatching { app.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            else -> AiCatalog.byId(id)?.let { legacyFile(it.file) }?.takeIf { it.exists() }
                ?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        } ?: return null
        return pfd to "/proc/self/fd/${pfd.fd}"
    }

    // ---- downloading ---------------------------------------------------------------------------

    private suspend fun fetch(m: AiModel) {
        val uri = find(m.file, includePending = true) ?: create(m.file) ?: run {
            status[m.id] = Status(Phase.FAILED, error = "Couldn't create the file in $FOLDER")
            return
        }
        var have = sizeOf(uri)
        var lastError: String? = null
        for (url in m.urls) {
            try {
                AiLog.event("Downloading ${m.file} from $url (have ${have shr 20} MB)")
                val conn = open(url, have)
                val code = conn.responseCode
                if (code == 416 && have > 0) { finish(uri); AiLog.event("${m.file} already complete"); refresh(); return }
                if (code !in 200..299) { lastError = "Server said $code"; conn.disconnect(); continue }
                val append = code == 206
                if (!append) have = 0
                val total = have + conn.contentLengthLong.coerceAtLeast(0)
                status[m.id] = Status(Phase.DOWNLOADING, have shr 20, total shr 20)
                app.contentResolver.openFileDescriptor(uri, if (append) "wa" else "wt")!!.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).use { out ->
                        if (append) out.channel.position(have)
                        conn.inputStream.use { input ->
                            val buf = ByteArray(1 shl 20)
                            var lastShown = 0L
                            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                have += n
                                val now = System.currentTimeMillis()
                                if (now - lastShown > 500) {
                                    lastShown = now
                                    status[m.id] = Status(Phase.DOWNLOADING, have shr 20, total shr 20)
                                }
                            }
                        }
                    }
                }
                conn.disconnect()
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) {
                    status[m.id] = Status(Phase.PAUSED, have shr 20, total shr 20)
                    AiLog.event("Paused ${m.file} at ${have shr 20} MB")
                    return
                }
                if (total > 0 && have < total) { lastError = "Connection dropped at ${have shr 20} MB"; status[m.id] = Status(Phase.PAUSED, have shr 20, total shr 20); return }
                if (!looksRight(uri, m.kind)) {
                    runCatching { app.contentResolver.delete(uri, null, null) }
                    status[m.id] = Status(Phase.FAILED, error = "The file isn't a model (wrong download)")
                    AiLog.event("${m.file}: downloaded file is not a model, deleted")
                    return
                }
                finish(uri)
                AiLog.event("Downloaded ${m.file} (${have shr 20} MB)")
                Glance.log("AI model ready: ${m.title}")
                refresh()
                jobs.remove(m.id)
                Assistant.onModelsChanged()
                return
            } catch (e: kotlinx.coroutines.CancellationException) {
                status[m.id] = Status(Phase.PAUSED, have shr 20, m.sizeMb.toLong())
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                AiLog.event("Download of ${m.file} failed from $url: $lastError")
            }
        }
        status[m.id] = Status(Phase.FAILED, have shr 20, m.sizeMb.toLong(), lastError ?: "Download failed")
        jobs.remove(m.id)
    }

    private fun open(url: String, from: Long): HttpURLConnection {
        var u = URL(url)
        repeat(6) {
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "SpeedoCar")
            if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: return c
                c.disconnect()
                u = URL(u, loc)
            } else return c
        }
        error("Too many redirects")
    }

    /** GGUF files start with "GGUF"; whisper.cpp models with "lmgg" (0x67676d6c little-endian). */
    private fun looksRight(uri: Uri, kind: AiModel.Kind): Boolean = runCatching {
        app.contentResolver.openInputStream(uri)!!.use { s ->
            val b = ByteArray(4)
            if (s.read(b) != 4) return false
            val text = String(b, Charsets.US_ASCII)
            if (kind == AiModel.Kind.LANGUAGE) text == "GGUF" else text == "lmgg" || text == "ggml"
        }
    }.getOrDefault(true)

    // ---- the Downloads store -------------------------------------------------------------------

    private fun find(name: String, includePending: Boolean): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val base = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val sel = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        val args = arrayOf(name, "$FOLDER/")
        val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val q = Bundle().apply {
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, sel)
                putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                if (includePending) putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }
            app.contentResolver.query(base, arrayOf(MediaStore.MediaColumns._ID), q, null)
        } else {
            @Suppress("DEPRECATION")
            val uri = if (includePending) MediaStore.setIncludePending(base) else base
            app.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), sel, args, null)
        }
        cursor?.use { if (it.moveToFirst()) return ContentUris.withAppendedId(base, it.getLong(0)) }
        return null
    }

    private fun create(name: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val f = legacyFile(name)
            f.parentFile?.mkdirs()
            f.createNewFile()
            return Uri.fromFile(f)
        }
        return app.contentResolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$FOLDER/")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        )
    }

    private fun finish(uri: Uri) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching { app.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
    }

    private fun isPending(uri: Uri): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || uri.scheme == "file") return false
        val q = Bundle().apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE) }
        return runCatching {
            app.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.IS_PENDING), q, null)?.use { c -> c.moveToFirst() && c.getInt(0) == 1 } ?: false
        }.getOrDefault(false)
    }

    private fun sizeOf(uri: Uri): Long = runCatching {
        app.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
    }.getOrDefault(0L)

    /** Android 8–9: the app's own folder. */
    private fun legacyFile(name: String) = File(app.getExternalFilesDir(null), "Speedo/models/$name")

    /** Size of a file the person picked, in MB. */
    fun pickedSizeMb(uri: Uri): Long = sizeOf(uri) shr 20
}

/** The assistant's own log file (Download/Speedo/Speedo-ai-log.txt), plus the app log for big events. */
object AiLog {
    fun event(text: String) {
        LogFiles.ai(text)
    }
}

/** Assistant choices from Settings → Assistant; kept every drive. */
object AiSetup {
    var enabled by mutableStateOf(true)
    var languageModel by mutableStateOf("qwen3-4b")
    var speechModel by mutableStateOf("whisper-small-en")
    var speakAnswers by mutableStateOf(true)
    var summariseMessages by mutableStateOf(true)
    var useLanguageModel by mutableStateOf(true)
    private var customLlm by mutableStateOf("")
    private var customStt by mutableStateOf("")
    private lateinit var app: Context

    fun load(c: Context) {
        app = c.applicationContext
        enabled = Prefs.bool(c, "ai_on", true)
        languageModel = Prefs.str(c, "ai_llm", "qwen3-4b")
        speechModel = Prefs.str(c, "ai_stt", "whisper-small-en")
        speakAnswers = Prefs.bool(c, "ai_speak", true)
        summariseMessages = Prefs.bool(c, "ai_summarise", true)
        useLanguageModel = Prefs.bool(c, "ai_use_llm", true)
        customLlm = Prefs.str(c, "ai_custom_llm", "")
        customStt = Prefs.str(c, "ai_custom_stt", "")
    }

    fun save() {
        Prefs.setBool(app, "ai_on", enabled)
        Prefs.setStr(app, "ai_llm", languageModel)
        Prefs.setStr(app, "ai_stt", speechModel)
        Prefs.setBool(app, "ai_speak", speakAnswers)
        Prefs.setBool(app, "ai_summarise", summariseMessages)
        Prefs.setBool(app, "ai_use_llm", useLanguageModel)
        Prefs.setStr(app, "ai_custom_llm", customLlm)
        Prefs.setStr(app, "ai_custom_stt", customStt)
    }

    const val CUSTOM_LLM = "custom-llm"
    const val CUSTOM_STT = "custom-stt"

    fun customUri(id: String): Uri? = when (id) {
        CUSTOM_LLM -> customLlm.ifBlank { null }?.let(Uri::parse)
        CUSTOM_STT -> customStt.ifBlank { null }?.let(Uri::parse)
        else -> null
    }

    fun customName(kind: AiModel.Kind): String? = (if (kind == AiModel.Kind.LANGUAGE) customLlm else customStt)
        .ifBlank { null }?.let { Uri.parse(it).lastPathSegment?.substringAfterLast('/') ?: "picked file" }

    /** A model file picked from the phone (the person keeps it wherever they like). */
    fun useCustom(kind: AiModel.Kind, uri: Uri?) {
        if (kind == AiModel.Kind.LANGUAGE) { customLlm = uri?.toString() ?: ""; if (uri != null) languageModel = CUSTOM_LLM else if (languageModel == CUSTOM_LLM) languageModel = "qwen3-4b" }
        else { customStt = uri?.toString() ?: ""; if (uri != null) speechModel = CUSTOM_STT else if (speechModel == CUSTOM_STT) speechModel = "whisper-small-en" }
        save()
    }

    fun reset() {
        enabled = true; languageModel = "qwen3-4b"; speechModel = "whisper-small-en"; speakAnswers = true; summariseMessages = true; useLanguageModel = true
        save()
    }
}
