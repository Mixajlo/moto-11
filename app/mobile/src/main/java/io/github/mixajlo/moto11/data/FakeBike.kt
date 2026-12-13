package io.github.mixajlo.moto11.data

import android.os.Handler
import android.os.Looper

/** Supervisor states, same names as the firmware (ADR-0012). */
enum class BikeState { SLEEP, ARMED, RUNNING, POWERED, OFF_DELAY }

/**
 * What a screen shows: from the ESP's BLE STATUS characteristic (ble/StatusCodec.kt), or
 * made up by FakeBike in demo mode.
 */
data class BikeStatus(
    val vbusVolts: Float,
    val state: BikeState,
    val chargeMarginal: Boolean,
    val fogWanted: Boolean,
    val fogOn: Boolean,
    val gripsWanted: Boolean,
    val gripsOn: Boolean,
    val alert: String?,
    val crashPending: Boolean = false,   // crash cancel window running: offer "Cancel"
    val benchSim: Boolean = false,       // the ESP runs on simulated sensors (bench)
)

/**
 * Stand-in for the ESP during the proof of concept: no Bluetooth, made-up numbers.
 *
 * It mirrors the firmware rules so the screens behave as they will for real:
 * the app only records what the rider *wants*; what is actually on is decided here
 * ("the ESP"), e.g. grips are engine-only and are shed first when charging is low
 * (ADR-0019 / ADR-0021). The real app replaces this object with a BLE client and
 * never applies these rules itself (ADR-0001: the ESP decides, screens only render).
 *
 * All calls and listener callbacks happen on the main thread.
 */
object FakeBike {
    private const val TICK_MS = 3_000L

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<(BikeStatus) -> Unit>()

    private var engineRunning = true
    private var lowCharge = false
    private var fogWanted = false
    private var gripsWanted = false
    private var tick = 0

    var status: BikeStatus = compute()
        private set

    private val ticker = object : Runnable {
        override fun run() {
            tick++
            publish()
            handler.postDelayed(this, TICK_MS)
        }
    }

    fun addListener(listener: (BikeStatus) -> Unit) {
        listeners += listener
        listener(status)
        if (listeners.size == 1) handler.postDelayed(ticker, TICK_MS)
    }

    fun removeListener(listener: (BikeStatus) -> Unit) {
        listeners -= listener
        if (listeners.isEmpty()) handler.removeCallbacks(ticker)
    }

    // Rider requests ("wants"). On the real bike these become BLE writes to the ESP.
    fun requestFog(on: Boolean) { fogWanted = on; publish() }
    fun requestGrips(on: Boolean) { gripsWanted = on; publish() }

    // Simulation controls (phone screen only).
    fun setEngineRunning(running: Boolean) { engineRunning = running; publish() }
    fun setLowCharge(low: Boolean) { lowCharge = low; publish() }
    val isEngineRunning get() = engineRunning
    val isLowCharge get() = lowCharge

    private fun publish() {
        status = compute()
        listeners.toList().forEach { it(status) }
    }

    private fun compute(): BikeStatus {
        val base = when {
            !engineRunning -> 12.6f
            lowCharge -> 13.2f
            else -> 13.9f
        }
        val wobble = ((tick % 5) - 2) * 0.05f
        val state = if (engineRunning) BikeState.RUNNING else BikeState.POWERED
        val marginal = engineRunning && lowCharge
        val gripsOn = gripsWanted && engineRunning && !marginal
        val alert = when {
            marginal -> "Charging low"
            gripsWanted && !engineRunning -> "Grips wait for the engine"
            else -> null
        }
        return BikeStatus(
            vbusVolts = base + wobble,
            state = state,
            chargeMarginal = marginal,
            fogWanted = fogWanted,
            fogOn = fogWanted,
            gripsWanted = gripsWanted,
            gripsOn = gripsOn,
            alert = alert,
        )
    }
}
