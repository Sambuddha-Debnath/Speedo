package com.speedo.car.link

import android.os.Handler
import com.speedo.car.Glance

/**
 * Android allows one GATT operation at a time per connection. Each operation returns true when a
 * callback will follow (then [done] must be called from that callback) or false when it failed or
 * finished at once. Runs on the handler's thread only.
 */
class GattQueue(private val handler: Handler, private val timeoutMs: Long = 6_000) {
    private val ops = ArrayDeque<Pair<String, () -> Boolean>>()
    private var busy: String? = null
    private val timeout = Runnable {
        Glance.log("Bluetooth step timed out: $busy")
        busy = null
        next()
    }

    fun enqueue(label: String, op: () -> Boolean) {
        ops.addLast(label to op)
        if (busy == null) next()
    }

    fun done() {
        handler.removeCallbacks(timeout)
        busy = null
        next()
    }

    fun clear() {
        ops.clear()
        handler.removeCallbacks(timeout)
        busy = null
    }

    private fun next() {
        while (busy == null) {
            val (label, op) = ops.removeFirstOrNull() ?: return
            val waiting = try {
                op()
            } catch (e: SecurityException) {
                Glance.log("Bluetooth permission missing for $label")
                false
            } catch (e: Exception) {
                Glance.log("Bluetooth step $label failed: ${e.message}")
                false
            }
            if (waiting) {
                busy = label
                handler.postDelayed(timeout, timeoutMs)
            }
        }
    }
}
