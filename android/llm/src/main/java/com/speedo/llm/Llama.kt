package com.speedo.llm

/**
 * A llama.cpp language model running on the phone. Not thread-safe: use one instance from one
 * worker thread at a time. [stop] may be called from any thread.
 */
class Llama private constructor(private var handle: Long) {

    fun interface Listener {
        /** The answer so far (UTF-8). Return false to stop early. */
        fun onText(soFar: ByteArray): Boolean
    }

    /** The model's chat template applied to the messages, or null when the model has none built in. */
    fun format(messages: List<Pair<String, String>>, addAssistant: Boolean = true): String? =
        nativeFormat(handle, messages.map { it.first }.toTypedArray(), messages.map { it.second }.toTypedArray(), addAssistant)
            ?.toString(Charsets.UTF_8)

    /** Continues [prompt]; [grammar] (GBNF) constrains the output when given. */
    fun generate(prompt: String, maxTokens: Int, temperature: Float = 0f, grammar: String? = null, onText: ((String) -> Boolean)? = null): String? {
        val listener = onText?.let { f -> Listener { b -> f(b.toString(Charsets.UTF_8)) } }
        return nativeGenerate(handle, prompt, maxTokens, temperature, grammar, listener)?.toString(Charsets.UTF_8)
    }

    fun countTokens(text: String): Int = nativeCountTokens(handle, text)

    fun stop() { if (handle != 0L) nativeStop(handle) }

    fun close() {
        if (handle != 0L) nativeFree(handle)
        handle = 0
    }

    companion object {
        @Volatile private var loaded: Throwable? = null
        private val libOk: Boolean by lazy {
            runCatching { System.loadLibrary("speedo_llm") }.onFailure { loaded = it }.isSuccess
        }

        /** Why the native library couldn't load, if it couldn't. */
        val libraryError: String? get() = if (libOk) null else loaded?.message ?: "not loaded"

        /** Loads a GGUF model from [path] (a file path, or /proc/self/fd/N). Null on failure. */
        fun load(path: String, contextTokens: Int = 4096, threads: Int = 4): Llama? {
            if (!libOk) return null
            val h = nativeLoad(path, contextTokens, threads)
            return if (h == 0L) null else Llama(h)
        }

        @JvmStatic private external fun nativeLoad(path: String, nCtx: Int, nThreads: Int): Long
        @JvmStatic private external fun nativeFree(handle: Long)
        @JvmStatic private external fun nativeStop(handle: Long)
        @JvmStatic private external fun nativeFormat(handle: Long, roles: Array<String>, contents: Array<String>, addAssistant: Boolean): ByteArray?
        @JvmStatic private external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int, temperature: Float, grammar: String?, listener: Listener?): ByteArray?
        @JvmStatic private external fun nativeCountTokens(handle: Long, text: String): Int
    }
}
