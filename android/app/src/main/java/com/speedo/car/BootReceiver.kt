package com.speedo.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.speedo.car.link.LinkService

/** Starts the iPhone link when the phone boots, if "Start with the phone" is on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (Prefs.autostart(context)) LinkService.start(context)
    }
}
