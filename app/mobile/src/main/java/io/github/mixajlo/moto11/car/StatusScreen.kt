package io.github.mixajlo.moto11.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.mixajlo.moto11.data.BikeState
import io.github.mixajlo.moto11.data.BikeStatus
import io.github.mixajlo.moto11.data.FakeBike
import java.util.Locale

/**
 * The bike status pane on the Android Auto screen (ADR-0023, PROJECTED mode).
 *
 * Pane template: up to 4 rows of text + 2 buttons. Everything is words, never colour
 * alone (colourblind-safe by construction). Android Auto throttles refreshes, so the
 * values update every few seconds, which is fine for voltage and state.
 */
class StatusScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private var latest: BikeStatus = FakeBike.status

    private val listener: (BikeStatus) -> Unit = {
        latest = it
        invalidate()
    }

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) = FakeBike.addListener(listener)

    override fun onStop(owner: LifecycleOwner) = FakeBike.removeListener(listener)

    override fun onGetTemplate(): Template {
        val s = latest

        val pane = Pane.Builder()
            .addRow(row("Battery", String.format(Locale.US, "%.1f V · %s", s.vbusVolts, chargeText(s))))
            .addRow(row("State", s.state.name))
            .addRow(row("Outputs", "Fog ${onOff(s.fogOn)} · Grips ${gripsText(s)}"))
            .addRow(row("Alerts", s.alert ?: "none"))
            .addAction(
                Action.Builder()
                    .setTitle(if (s.fogWanted) "Fog off" else "Fog on")
                    .setOnClickListener { FakeBike.requestFog(!s.fogWanted) }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle(if (s.gripsWanted) "Grips off" else "Grips on")
                    .setOnClickListener { FakeBike.requestGrips(!s.gripsWanted) }
                    .build()
            )
            .build()

        @Suppress("DEPRECATION")
        return PaneTemplate.Builder(pane)
            .setTitle("moto-11 (demo data)")
            .setHeaderAction(Action.APP_ICON)
            .build()
    }

    /**
     * One line per row ("Battery: 13.9 V · charging"). Title + separate text took two lines,
     * and on a wide, low screen (DHU, Venbas) only two rows fitted without scrolling.
     */
    private fun row(label: String, value: String): Row =
        Row.Builder().setTitle("$label: $value").build()

    private fun onOff(on: Boolean) = if (on) "ON" else "OFF"

    private fun chargeText(s: BikeStatus) = when {
        s.state != BikeState.RUNNING -> "engine off"
        s.chargeMarginal -> "CHARGING LOW"
        else -> "charging"
    }

    /** "ON", "OFF", or "WAITING" when wanted but held off by the ESP. */
    private fun gripsText(s: BikeStatus) = when {
        s.gripsOn -> "ON"
        s.gripsWanted -> "WAITING"
        else -> "OFF"
    }
}
