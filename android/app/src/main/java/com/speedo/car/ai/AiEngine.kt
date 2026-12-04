package com.speedo.car.ai

import android.os.ParcelFileDescriptor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.speedo.car.Glance
import com.speedo.llm.Llama
import com.speedo.stt.Whisper
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Loads the speech and language models and runs them, one job at a time, on Speedo's AI thread.
 * Models stay loaded while they're used (memory-mapped, so idle models cost no CPU) and are
 * unloaded after [IDLE_UNLOAD_MS] without use. Four threads: the Snapdragon 855+'s fast cores.
 */
object AiEngine {
    val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "speedo-ai").apply { priority = Thread.NORM_PRIORITY } }
    val dispatcher = thread.asCoroutineDispatcher()
    private const val THREADS = 4
    private const val IDLE_UNLOAD_MS = 15 * 60_000L
    const val CONTEXT_TOKENS = 4096

    @Volatile private var llm: Llama? = null
    private var llmId: String? = null
    private var llmFd: ParcelFileDescriptor? = null
    private var stt: Whisper? = null
    private var sttId: String? = null
    private var lastUse = 0L

    /** Shown in Settings: what's loaded now. */
    var loadedText by mutableStateOf("Nothing loaded")

    fun nativeProblem(): String? = Llama.libraryError ?: Whisper.libraryError

    /** The language model, loading it if needed. Call on [dispatcher]. */
    fun language(): Llama? {
        lastUse = System.currentTimeMillis()
        val want = AiSetup.languageModel
        if (llm != null && llmId == want) return llm
        closeLanguage()
        if (!ModelStore.isReady(want)) return null
        val (fd, path) = ModelStore.open(want) ?: return null
        val t0 = System.currentTimeMillis()
        val model = Llama.load(path, CONTEXT_TOKENS, THREADS)
        if (model == null) {
            fd.close()
            AiLog.event("Couldn't load language model $want${Llama.libraryError?.let { " ($it)" } ?: ""}")
            return null
        }
        llm = model; llmId = want; llmFd = fd
        AiLog.event("Loaded language model $want in ${System.currentTimeMillis() - t0} ms")
        Glance.log("Assistant: language model loaded")
        update()
        return model
    }

    /** The speech model, loading it if needed. Call on [dispatcher]. */
    fun speech(): Whisper? {
        lastUse = System.currentTimeMillis()
        val want = AiSetup.speechModel
        if (stt != null && sttId == want) return stt
        stt?.close(); stt = null; sttId = null
        if (!ModelStore.isReady(want)) return null
        val (fd, path) = ModelStore.open(want) ?: return null
        val t0 = System.currentTimeMillis()
        // Whisper reads the whole file at load, so the descriptor can close right after.
        val model = fd.use { Whisper.load(path) }
        if (model == null) {
            AiLog.event("Couldn't load speech model $want${Whisper.libraryError?.let { " ($it)" } ?: ""}")
            return null
        }
        stt = model; sttId = want
        AiLog.event("Loaded speech model $want in ${System.currentTimeMillis() - t0} ms")
        update()
        return model
    }

    private fun closeLanguage() {
        llm?.close(); llm = null; llmId = null
        runCatching { llmFd?.close() }; llmFd = null
    }

    /** Unloads both models (Settings, low memory, or long idle). */
    suspend fun unload() = withContext(dispatcher) {
        closeLanguage()
        stt?.close(); stt = null; sttId = null
        update()
    }

    /** Frees memory after a long idle spell; called from the assistant's minute tick. */
    suspend fun idleCheck() = withContext(dispatcher) {
        if ((llm != null || stt != null) && System.currentTimeMillis() - lastUse > IDLE_UNLOAD_MS) {
            AiLog.event("Unloading models after 15 minutes unused")
            closeLanguage()
            stt?.close(); stt = null; sttId = null
            update()
        }
    }

    fun stopGenerating() { llm?.stop() }

    private fun update() {
        val parts = listOfNotNull(sttId?.let { "speech: $it" }, llmId?.let { "language: $it" })
        val text = if (parts.isEmpty()) "Nothing loaded" else "Loaded " + parts.joinToString(", ")
        android.os.Handler(android.os.Looper.getMainLooper()).post { loadedText = text }
    }
}
