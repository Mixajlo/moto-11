package io.github.mixajlo.moto11.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import io.github.mixajlo.moto11.MainActivity
import io.github.mixajlo.moto11.R
import io.github.mixajlo.moto11.data.Bike
import io.github.mixajlo.moto11.data.BikeView
import io.github.mixajlo.moto11.data.Source
import java.util.Locale

/**
 * Keeps the BLE link to the bike alive while no screen is open (phone screen off, Android Auto
 * closed). Android only lets an app hold a Bluetooth connection in the background from a
 * *foreground service*, which must show a notification: it shows the bike's state and has a
 * **Stop** action.
 *
 * It just keeps a listener on [Bike], so the link runs exactly as with a screen open.
 * Started from the phone screen (and tried from the car screen) when the source is the real
 * bike; stopped by the notification's Stop, or when switching to demo data.
 */
class BikeLinkService : Service() {

    companion object {
        private const val TAG = "BikeLinkService"
        private const val CHANNEL = "bike_link"
        private const val NOTE_ID = 1
        private const val ACTION_STOP = "io.github.mixajlo.moto11.STOP_LINK"

        /** True if started. Android refuses while the app is in the background; then the
         *  link still runs while a screen is open, just not after. */
        fun start(ctx: Context): Boolean = try {
            ctx.startForegroundService(Intent(ctx, BikeLinkService::class.java))
            true
        } catch (e: Exception) {   // ForegroundServiceStartNotAllowedException (API 31+), SecurityException
            Log.w(TAG, "could not start the background link: $e")
            false
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, BikeLinkService::class.java))
        }
    }

    private var listening = false
    private var lastText = ""

    private val listener: (BikeView) -> Unit = { update(it) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || Bike.source(this) != Source.BIKE) {
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        try {
            val n = build(Bike.view)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTE_ID, n)
            }
        } catch (e: Exception) {
            // e.g. Bluetooth permission withdrawn (API 34 requires it for this service type).
            Log.w(TAG, "startForeground refused: $e")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!listening) {
            Bike.addListener(this, listener)
            listening = true
        }
        return START_STICKY   // if Android kills it, bring it back (and reconnect)
    }

    override fun onDestroy() {
        if (listening) Bike.removeListener(listener)
        listening = false
        super.onDestroy()
    }

    private fun update(v: BikeView) {
        val text = summary(v)
        if (text == lastText) return   // Vbus jitter below 0.1 V doesn't re-post
        lastText = text
        getSystemService(NotificationManager::class.java).notify(NOTE_ID, build(v))
    }

    private fun summary(v: BikeView): String {
        val s = v.status ?: return v.link
        val parts = mutableListOf(
            s.state.name,
            String.format(Locale.US, "%.1f V", s.vbusVolts),
        )
        // Only the outputs that are on or waiting, by their names; "all outputs off" otherwise.
        val active = s.outputs.filter { it.wanted || it.on }
        parts += if (active.isEmpty()) "all outputs off" else active.joinToString(" · ") { "${it.name} ${onOff(it.on, it.wanted)}" }
        s.alert?.let { parts += it }
        return (if (v.live) "" else "${v.link} · last: ") + parts.joinToString(" · ")
    }

    private fun onOff(on: Boolean, wanted: Boolean) = when {
        on -> "ON"
        wanted -> "WAITING"
        else -> "OFF"
    }

    private fun build(v: BikeView): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BikeLinkService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_engine)
            .setContentTitle(if (v.live) v.name else "${v.name} · not connected")
            .setContentText(summary(v))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Bike link", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while moto-11 keeps the Bluetooth link to the bike"
                setShowBadge(false)
            })
    }
}
