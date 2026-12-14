package io.github.mixajlo.moto11.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.mixajlo.moto11.R
import io.github.mixajlo.moto11.ble.BleBike
import io.github.mixajlo.moto11.data.Bike
import io.github.mixajlo.moto11.data.BikeState
import io.github.mixajlo.moto11.data.BikeStatus
import io.github.mixajlo.moto11.data.BikeView
import io.github.mixajlo.moto11.data.Source
import io.github.mixajlo.moto11.link.BikeLinkService
import io.github.mixajlo.moto11.ui.UiPrefs
import java.util.Locale

/**
 * The bike status on the Android Auto screen (ADR-0023, PROJECTED mode), as a grid of tiles:
 *
 *   OUT1 | OUT2 | OUT3 | OUT4 | Alert | Battery   (battery last: the bars have a voltmeter)
 *
 * The output tiles carry the names the rider gave them on the ESP ("Relay 1" until renamed).
 * The engine state is in the title, since it is information and not a button.
 * Android Auto has no free layout and a pane can't do columns, so this uses the grid template:
 * the tiles sit side by side, and a tile can be tapped, so each output is its own button and
 * no separate button bar takes space.
 * During a crash countdown the Alert tile becomes "CANCEL CRASH".
 *
 * Colourblind-safe: every tile has its own icon shape and says its state in words; nothing
 * depends on colour. Android Auto throttles refreshes to every few seconds, fine for this.
 */
class StatusScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private var latest: BikeView = Bike.view

    private val listener: (BikeView) -> Unit = {
        latest = it
        invalidate()
    }

    init {
        lifecycle.addObserver(this)
        UiPrefs.load(carContext)   // the car screen can start without the phone app open
    }

    override fun onStart(owner: LifecycleOwner) {
        // Keep the link after this screen closes too. Android may refuse this from the car
        // screen (background start rules); then the phone app starts it the next time it opens.
        if (Bike.source(carContext) == Source.BIKE && BleBike.hasPermissions(carContext)) {
            BikeLinkService.start(carContext)
        }
        Bike.addListener(carContext, listener)
    }

    override fun onStop(owner: LifecycleOwner) = Bike.removeListener(listener)

    override fun onGetTemplate(): Template {
        val v = latest
        val s = v.status
        val t = GridTemplate.Builder()
            .setTitle(title(v))
            .setHeaderAction(Action.APP_ICON)

        if (s == null) {
            // Nothing received yet: one tile saying what the link is doing.
            val list = ItemList.Builder()
                .addItem(tile(R.drawable.ic_tile_engine, "No bike data", v.link))
                .build()
            @Suppress("DEPRECATION")
            return t.setSingleList(list).build()
        }

        val canSend = v.live || v.source == Source.DEMO
        val list = ItemList.Builder()
        // One tile per output, under the rider's own name (ADR-0021).
        UiPrefs.arrange(s.outputs).forEach { o ->   // this phone's order; hidden outputs left out
            list.addItem(tile(o.icon.drawable,
                "${o.name} ${outText(o.on, o.wanted)}", tapHint(o.wanted, canSend),
                if (canSend) ({ Bike.requestOutput(o.number, !o.wanted) }) else null))
        }
        list.addItem(alertTile(s, canSend))
        // Last: the bike has its own voltmeter on the bars, so this is the least needed tile.
        list.addItem(tile(R.drawable.ic_tile_battery,
            String.format(Locale.US, "%.1f V", s.vbusVolts), chargeText(s)))

        @Suppress("DEPRECATION")
        return t.setSingleList(list.build()).build()
    }

    /** Engine state is information, not a button, so it rides in the title instead of a tile. */
    private fun engineText(s: BikeStatus) = when (s.state) {
        BikeState.RUNNING -> "engine running"
        BikeState.POWERED, BikeState.ARMED -> "engine off"
        BikeState.OFF_DELAY -> "key off"
        BikeState.SLEEP -> "asleep"
    } + if (s.benchSim) " (bench sim)" else ""

    private fun alertTile(s: BikeStatus, canSend: Boolean): GridItem =
        if (s.crashPending) {
            tile(R.drawable.ic_tile_alert, "CANCEL CRASH", s.alert ?: "crash alert",
                if (canSend) ({ Bike.cancelCrash() }) else null)
        } else {
            tile(R.drawable.ic_tile_alert, s.alert ?: "No alerts", "alerts")
        }

    private fun title(v: BikeView): String {
        val engine = v.status?.let { " · ${engineText(it)}" } ?: ""
        return when {
            v.source == Source.DEMO -> "${v.name}$engine (demo)"
            v.live -> "${v.name}$engine"                      // connected: name + engine state
            v.status != null -> "${v.name} · ${v.link}"   // last known values, link down
            else -> v.name
        }
    }

    private fun tile(icon: Int, title: String, text: String, onClick: (() -> String?)? = null): GridItem {
        val b = GridItem.Builder()
            .setTitle(title)
            .setText(text)
            .setImage(CarIcon.Builder(IconCompat.createWithResource(carContext, icon)).build(),
                GridItem.IMAGE_TYPE_ICON)
        if (onClick != null) {
            b.setOnClickListener {
                onClick()?.let { CarToast.makeText(carContext, it, CarToast.LENGTH_SHORT).show() }
            }
        }
        return b.build()
    }

    private fun chargeText(s: BikeStatus) = when {
        s.state != BikeState.RUNNING -> "engine off"
        s.chargeMarginal -> "CHARGING LOW"
        else -> "charging"
    }

    /** "ON", "OFF", or "WAITING" when wanted but held off by the ESP. */
    private fun outText(on: Boolean, wanted: Boolean) = when {
        on -> "ON"
        wanted -> "WAITING"
        else -> "OFF"
    }

    private fun tapHint(wanted: Boolean, canSend: Boolean) = when {
        !canSend -> "not connected"
        wanted -> "tap: off"
        else -> "tap: on"
    }
}
