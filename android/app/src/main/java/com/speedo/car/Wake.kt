package com.speedo.car

import android.content.Context
import android.content.Intent
import android.os.PowerManager

/** Brings Speedo to the front with the screen on: when the car powers the phone, or the iPhone says hello. */
object Wake {
    /** When the charger was last plugged in, and when Speedo last came to the front (for the self-test). */
    @Volatile var powerAt = 0L
    @Volatile var frontAt = 0L

    fun bringToFront(context: Context, reason: String) {
        Glance.log("Opening Speedo: $reason")
        runCatching {
            val pm = context.getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            val lock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "speedo:wake",
            )
            lock.acquire(10_000)
        }
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }.onFailure { Glance.log("Android blocked opening Speedo from the background; allow \"Display over other apps\" in Settings") }
    }
}
