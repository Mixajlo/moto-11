package io.github.mixajlo.moto11.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.support.v4.media.MediaBrowserCompat.MediaItem
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media.MediaBrowserServiceCompat
import io.github.mixajlo.moto11.R
import io.github.mixajlo.moto11.ble.BleBike
import io.github.mixajlo.moto11.data.Bike
import io.github.mixajlo.moto11.data.BikeState
import io.github.mixajlo.moto11.data.BikeView
import io.github.mixajlo.moto11.data.Source
import io.github.mixajlo.moto11.link.BikeLinkService
import io.github.mixajlo.moto11.ui.UiPrefs
import java.util.Locale

/**
 * PROTOTYPE, debug builds only (src/debug): the bike status as an Android Auto *media* app.
 *
 * Why: Android Auto hides sideloaded template (IOT) apps on a real head unit unless the Play
 * Store owns them, but it still lists sideloaded media apps when its "Unknown sources"
 * developer setting is on (seen 2026-12-17: YT Music ReVanced shows, Play says "app owners
 * empty" for it too). So this tests whether the Venbas shows moto-11 through the media route.
 *
 * Layout: root -> one tab "moto11" -> rows. Each output is a FOLDER row ("Relay 1 · ON"); opening
 * it sends the toggle and shows the result. Folders, not playable items, so a tap never makes us
 * the active audio source (music keeps playing). Battery and alert are info rows.
 *
 * Risk handled: Android Auto may PRELOAD folders. A real tap opens one folder; a preload opens
 * several at once. So a toggle is only sent when no other output folder was loaded within
 * PRELOAD_WINDOW_MS. Every load is logged (tag MotoMedia) to see what the host really does.
 */
class MotoMediaService : MediaBrowserServiceCompat() {

    private lateinit var session: MediaSessionCompat
    private var latest: BikeView = Bike.view
    private var lastOutLoad = 0L
    private var lastOutId: String? = null

    private val listener: (BikeView) -> Unit = {
        latest = it
        notifyChildrenChanged(TAB)
        lastOpened?.let { id -> notifyChildrenChanged(id) }
    }
    private var lastOpened: String? = null

    override fun onCreate() {
        super.onCreate()
        session = MediaSessionCompat(this, "moto11").apply {
            setPlaybackState(PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_NONE, 0, 0f).build())
        }
        sessionToken = session.sessionToken
        UiPrefs.load(this)
        if (Bike.source(this) == Source.BIKE && BleBike.hasPermissions(this)) {
            runCatching { BikeLinkService.start(this) }
        }
        Bike.addListener(this, listener)
        Log.i(TAG, "created")
    }

    override fun onDestroy() {
        Bike.removeListener(listener)
        session.release()
        Log.i(TAG, "destroyed")
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot {
        Log.i(TAG, "onGetRoot from $clientPackageName")
        val extras = Bundle().apply {
            putInt(STYLE_BROWSABLE, STYLE_LIST)
            putInt(STYLE_PLAYABLE, STYLE_LIST)
        }
        return BrowserRoot(ROOT, extras)
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaItem>>) {
        Log.i(TAG, "onLoadChildren $parentId")
        result.sendResult(when {
            parentId == ROOT -> mutableListOf(folder(TAB, latest.name, "bike status", R.drawable.ic_launcher_foreground))
            parentId == TAB -> rows()
            parentId.startsWith(OUT) -> openOutput(parentId)
            else -> mutableListOf()
        })
    }

    private fun rows(): MutableList<MediaItem> {
        val v = latest
        val s = v.status ?: return mutableListOf(
            info("nodata", "No bike data", v.link, R.drawable.ic_tile_engine))
        val items = mutableListOf<MediaItem>()
        if (s.alert != null) items += info("alert", "ALERT: ${s.alert}", "see the phone", R.drawable.ic_tile_alert)
        UiPrefs.arrange(s.outputs).forEach { o ->
            val look = when { o.on -> 0; o.wanted -> 1; else -> 2 }
            val word = arrayOf("ON", "WAITING", "OFF")[look]
            val sub = if (look == 1) (o.heldReason ?: "held") + " · open: cancel"
                      else if (o.wanted) "open: turn off" else "open: turn on"
            items += MediaItem(MediaDescriptionCompat.Builder()
                .setMediaId("$OUT${o.number}")
                .setTitle("${o.name} · $word")
                .setSubtitle(sub)
                .setIconBitmap(stateIcon(o.icon.drawable, look))
                .build(), MediaItem.FLAG_BROWSABLE)
        }
        val charge = when {
            s.state != BikeState.RUNNING -> "engine off"
            s.chargeMarginal -> "LOW CHARGE"
            else -> "charging"
        }
        items += info("batt", String.format(Locale.US, "Battery %.1f V", s.vbusVolts), charge, R.drawable.ic_tile_battery)
        return items
    }

    /** A folder was opened: a real tap toggles the output; a preload burst does nothing. */
    private fun openOutput(id: String): MutableList<MediaItem> {
        val n = id.removePrefix(OUT).toIntOrNull() ?: return mutableListOf()
        val now = SystemClock.elapsedRealtime()
        val burst = lastOutId != null && lastOutId != id && now - lastOutLoad < PRELOAD_WINDOW_MS
        val repeat = lastOutId == id && now - lastOutLoad < REPEAT_WINDOW_MS   // refresh of the open folder
        lastOutLoad = now
        lastOutId = id
        lastOpened = id
        val o = latest.status?.outputs?.firstOrNull { it.number == n }
            ?: return mutableListOf(info("x", "No bike data", latest.link, R.drawable.ic_tile_engine))
        val msg = when {
            burst -> { Log.w(TAG, "load $id looks like a PRELOAD burst: no toggle"); "not switched (preload)" }
            repeat -> { Log.i(TAG, "load $id again (refresh): no toggle"); null }
            else -> {
                val err = Bike.requestOutput(n, !o.wanted)
                Log.i(TAG, "TOGGLE OUT$n -> ${!o.wanted} (${err ?: "sent"})")
                err ?: if (!o.wanted) "asked: ON" else "asked: OFF"
            }
        }
        val word = when { o.on -> "ON"; o.wanted -> "WAITING"; else -> "OFF" }
        return mutableListOf(info("res$n", "${o.name} · $word", msg ?: "press back", o.icon.drawable))
    }

    private fun folder(id: String, title: String, sub: String, icon: Int) = MediaItem(
        MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(sub)
            .setIconBitmap(plainIcon(icon)).build(), MediaItem.FLAG_BROWSABLE)

    /** Info row. Browsable (opening it does nothing) so every host lists it. */
    private fun info(id: String, title: String, sub: String, icon: Int) = folder("info:$id", title, sub, icon)

    private val cache = HashMap<Pair<Int, Int>, Bitmap>()

    private fun plainIcon(res: Int) = stateIcon(res, -1)

    /** Same shapes as the tile screen: ON solid ring, WAITING dashed ring, OFF faded + slash. */
    private fun stateIcon(res: Int, look: Int): Bitmap = cache.getOrPut(res to look) {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 7f; strokeCap = Paint.Cap.ROUND
        }
        val inset = 30
        ContextCompat.getDrawable(this, res)?.mutate()?.let { d ->
            d.setTint(Color.WHITE)
            d.setBounds(inset, inset, size - inset, size - inset)
            d.alpha = if (look == 2) 110 else 255
            d.draw(c)
        }
        val r = size / 2f - 6f
        when (look) {
            0 -> c.drawCircle(size / 2f, size / 2f, r, stroke)
            1 -> c.drawCircle(size / 2f, size / 2f, r,
                Paint(stroke).apply { pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f) })
            2 -> c.drawLine(22f, 22f, size - 22f, size - 22f, stroke)
        }
        bmp
    }

    companion object {
        private const val TAG = "MotoMedia"
        private const val ROOT = "root"
        private const val TAB = "tab"
        private const val OUT = "out:"
        private const val PRELOAD_WINDOW_MS = 1500L
        private const val REPEAT_WINDOW_MS = 4000L
        private const val STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val STYLE_LIST = 1
    }
}
