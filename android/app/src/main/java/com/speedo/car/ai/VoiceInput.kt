package com.speedo.car.ai

import com.speedo.car.audio.AudioRoutes
import kotlin.math.sqrt

/**
 * Records one spoken request from the mic Speedo listens on (a USB clip mic first, when one is
 * plugged in). Starts when speech starts, stops after a short pause, gives up if nobody speaks.
 */
object VoiceInput {
    const val RATE = 16_000
    private const val FRAME = 480 // 30 ms
    private const val WAIT_FOR_SPEECH_MS = 6_000
    private const val END_SILENCE_MS = 900
    private const val MAX_MS = 12_000

    class Heard(val pcm: FloatArray, val device: String, val peak: Float)

    /**
     * Blocks until the driver has spoken (or [cancelled] turns true). [level] gets 0..1 about
     * thirty times a second for the on-screen meter. Null when nothing was said.
     */
    fun record(level: (Float) -> Unit, cancelled: () -> Boolean): Heard? {
        val rec = AudioRoutes.openRecorder(RATE)
        val device = AudioRoutes.routedLabel(rec)
        val out = ArrayList<Short>(RATE * 8)
        val pre = ArrayDeque<ShortArray>() // keep ~300 ms before speech starts
        val buf = ShortArray(FRAME)
        var noise = 0.004f
        var started = false
        var speechFrames = 0
        var silentMs = 0
        var elapsed = 0
        var peak = 0f
        try {
            while (!cancelled()) {
                val n = rec.read(buf, 0, FRAME)
                if (n <= 0) continue
                elapsed += n * 1000 / RATE
                var sum = 0.0
                var p = 0
                for (i in 0 until n) { val v = buf[i].toInt(); sum += v * v; p = maxOf(p, kotlin.math.abs(v)) }
                val rms = (sqrt(sum / n) / 32768.0).toFloat()
                peak = maxOf(peak, p / 32768f)
                level((rms * 8).coerceIn(0f, 1f))
                val loud = rms > maxOf(noise * 3f, 0.012f)
                if (!started) {
                    // Learn the background (engine, road, AC) while waiting.
                    if (!loud) noise = noise * 0.95f + rms * 0.05f
                    pre.addLast(buf.copyOf(n))
                    if (pre.size > 10) pre.removeFirst()
                    speechFrames = if (loud) speechFrames + 1 else 0
                    if (speechFrames >= 3) {
                        started = true
                        pre.forEach { f -> f.forEach(out::add) }
                    } else if (elapsed > WAIT_FOR_SPEECH_MS) return null
                } else {
                    for (i in 0 until n) out.add(buf[i])
                    silentMs = if (loud) 0 else silentMs + n * 1000 / RATE
                    if (silentMs >= END_SILENCE_MS || out.size > RATE * MAX_MS / 1000) break
                }
            }
        } finally {
            AudioRoutes.closeRecorder(rec)
        }
        if (!started || cancelled()) return null
        // Whisper wants at least a second; pad short commands ("next") with quiet.
        val total = maxOf(out.size, RATE * 3 / 2)
        val pcm = FloatArray(total)
        for (i in out.indices) pcm[i] = out[i] / 32768f
        return Heard(pcm, device, peak)
    }
}
