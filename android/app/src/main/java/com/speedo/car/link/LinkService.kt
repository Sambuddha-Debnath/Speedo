package com.speedo.car.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.speedo.car.Controls
import com.speedo.car.Glance
import com.speedo.car.MainActivity
import com.speedo.car.Prefs
import com.speedo.car.R
import com.speedo.car.SpeedoPermissions
import com.speedo.car.Wake
import com.speedo.car.dest.DestinationServer
import com.speedo.car.vehicle.PhoneVehicleSource

/**
 * Keeps Speedo's links alive while any screen is showing: the iPhone over Bluetooth, the
 * destination server on the hotspot, Wi-Fi status and the car data source.
 * (Same role as DiPlay's DiPlaySessionService.)
 */
class LinkService : Service() {
    private var link: IphoneLink? = null
    private var server: DestinationServer? = null
    private var network: NetworkWatcher? = null
    private var vehicle: PhoneVehicleSource? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        link = IphoneLink(this).also { Controls.link = it; it.start() }
        server = DestinationServer().also { it.start() }
        network = NetworkWatcher(this).also { it.start() }
        vehicle = PhoneVehicleSource(this).also { Controls.vehicle = it; it.start() }
        val filter = IntentFilter(Intent.ACTION_POWER_CONNECTED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(power, filter, Context.RECEIVER_EXPORTED) else registerReceiver(power, filter)
    }

    /** The car's USB power came on: bring Speedo to the front, like a head unit waking up. */
    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Wake.powerAt = System.currentTimeMillis()
            Glance.log("Charger connected")
            if (Prefs.openOnPower(context)) Wake.bringToFront(context, "the car powered the phone")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_REFRESH) {
            Glance.log("Restarting links")
            goForeground()
            link?.restart()
            vehicle?.stop()
            vehicle?.start()
            network?.stop()
            network?.start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(power) }
        link?.stop()
        server?.stop()
        network?.stop()
        vehicle?.stop()
        Controls.link = null
        Controls.vehicle = null
        super.onDestroy()
    }

    private fun goForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Speedo link", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Keeps the iPhone link and car data running"
                },
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_stat_speedo)
            .setContentTitle("Speedo is running")
            .setContentText("iPhone link and car data")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        // With the location type, Android keeps GPS flowing while another app is on top or the screen is off.
        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        val location = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && SpeedoPermissions.hasLocation(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        try {
            try {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, device or location)
            } catch (e: Exception) {
                if (location == 0) throw e
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, device)
            }
        } catch (e: Exception) {
            Glance.log("Couldn't run in the foreground yet (${e.javaClass.simpleName}); grant permissions and restart the link")
        }
    }

    companion object {
        private const val CHANNEL = "link"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_REFRESH = "com.speedo.car.REFRESH"

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, LinkService::class.java)) }
                .onFailure { Glance.log("Couldn't start the link service: ${it.message}") }
        }

        fun refresh(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, LinkService::class.java).setAction(ACTION_REFRESH))
            }
        }
    }
}
