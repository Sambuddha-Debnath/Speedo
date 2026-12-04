package com.speedo.stt

/** A whisper.cpp speech-to-text model running on the phone. Use from one worker thread. */
class Whisper private constructor(private var handle: Long) {

    /** Words spoken in [pcm16k] (16 kHz mono, -1..1). [hint] helps with names Speedo expects. */
    fun transcribe(pcm16k: FloatArray, threads: Int = 4, hint: String? = null): String? =
        nativeTranscribe(handle, pcm16k, threads, hint)?.toString(Charsets.UTF_8)?.trim()

    fun close() {
        if (handle != 0L) nativeFree(handle)
        handle = 0
    }

    companion object {
        @Volatile private var loaded: Throwable? = null
        private val libOk: Boolean by lazy {
            runCatching { System.loadLibrary("speedo_stt") }.onFailure { loaded = it }.isSuccess
        }
        val libraryError: String? get() = if (libOk) null else loaded?.message ?: "not loaded"

        fun load(path: String): Whisper? {
            if (!libOk) return null
            val h = nativeLoad(path)
            return if (h == 0L) null else Whisper(h)
        }

        @JvmStatic private external fun nativeLoad(path: String): Long
        @JvmStatic private external fun nativeFree(handle: Long)
        @JvmStatic private external fun nativeTranscribe(handle: Long, pcm: FloatArray, threads: Int, hint: String?): ByteArray?
    }
}
