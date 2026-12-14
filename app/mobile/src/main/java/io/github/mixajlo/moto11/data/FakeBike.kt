package io.github.mixajlo.moto11.data

import android.os.Handler
import android.os.Looper

/** Supervisor states, same names as the firmware (ADR-0012). */
enum class BikeState { SLEEP, ARMED, RUNNING, POWERED, OFF_DELAY }

/** One switched output (OUT1-OUT4, ADR-0021): its user name and what the ESP reports. */
data class Output(
    val number: Int,        // 1-4
    val name: String,       // set on the ESP; "Relay <n>" until renamed
    val on: Boolean,
    val wanted: Boolean,
    val icon: OutputIcon = OutputIcon.SWITCH,   // picked by the rider, stored on the ESP
    val heldReason: String? = null,             // why the ESP holds it off ("waits for the engine"...)
) {
    /** The rider wants it, but the ESP holds it off (engine not running, charging low...). */
    val waiting get() = wanted && !on
}

/** Default output name, same as the firmware (out_names.cpp). */
fun defaultOutputName(n: Int) = "Relay $n"

/**
 * What a screen shows: from the ESP's BLE STATUS characteristic (ble/StatusCodec.kt), or
 * made up by FakeBike in demo mode.
 */
data class BikeStatus(
    val vbusVolts: Float,
    val state: BikeState,
    val chargeMarginal: Boolean,
    val outputs: List<Output>,          // OUT1-OUT4, in order
    val alert: String?,
    val crashPending: Boolean = false,   // crash cancel window running: offer "Cancel"
    val benchSim: Boolean = false,       // the ESP runs on simulated sensors (bench)
)

/**
 * Stand-in for the ESP during the proof of concept: no Bluetooth, made-up numbers.
 *
 * It mirrors the firmware rules (ADR-0026 defaults) so the screens behave as they will for
 * real: the app only records what the rider *wants*; what is actually on is decided here
 * ("the ESP"). OUT1 = light (shed, stays 30 s after key-off), OUT2 = heater (engine-only,
 * shed, off at key-off), OUT3/OUT4 = plain. Shedding takes all shed outputs off at once. The
 * key-off simulation is the moment the 30 s have passed (box still held); the battery guard
 * cuts everything. Names and icons are renameable like on the real bike. The real app uses
 * the BLE client instead and never applies these rules itself (ADR-0001).
 *
 * All calls and listener callbacks happen on the main thread.
 */
object FakeBike {
    private const val TICK_MS = 3_000L

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<(BikeStatus) -> Unit>()

    private var engineRunning = true
    private var lowCharge = false
    private var keyOff = false        // simulated: 30 s after key-off, box still held
    private var lowBattery = false    // simulated: battery guard cut the box

    // Firmware default behaviour per output (ADR-0026): engine-only, shed. OUT1 light, OUT2 heater.
    private val engineOnly = booleanArrayOf(false, true, false, false)
    private val shed = booleanArrayOf(true, true, false, false)
    private val wanted = BooleanArray(4)
    private val names = Array(4) { defaultOutputName(it + 1) }
    private val icons = Array(4) { OutputIcon.SWITCH }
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
    fun request(output: Int, on: Boolean) { wanted[output - 1] = on; publish() }
    fun rename(output: Int, name: String?) {
        names[output - 1] = name ?: defaultOutputName(output)
        publish()
    }
    fun setIcon(output: Int, icon: OutputIcon) { icons[output - 1] = icon; publish() }

    // Simulation controls (phone screen only).
    fun setEngineRunning(running: Boolean) { engineRunning = running; publish() }
    fun setLowCharge(low: Boolean) { lowCharge = low; publish() }
    fun setKeyOff(off: Boolean) { keyOff = off; if (off) engineRunning = false; publish() }
    fun setLowBattery(low: Boolean) { lowBattery = low; publish() }
    val isEngineRunning get() = engineRunning
    val isLowCharge get() = lowCharge
    val isKeyOff get() = keyOff
    val isLowBattery get() = lowBattery

    private fun publish() {
        status = compute()
        listeners.toList().forEach { it(status) }
    }

    private fun compute(): BikeStatus {
        val base = when {
            lowBattery -> 11.8f
            !engineRunning -> 12.6f
            lowCharge -> 13.2f
            else -> 13.9f
        }
        val wobble = ((tick % 5) - 2) * 0.05f
        val state = when {
            lowBattery -> if (keyOff) BikeState.SLEEP else BikeState.ARMED   // guard cut the box
            keyOff -> BikeState.OFF_DELAY
            engineRunning -> BikeState.RUNNING
            else -> BikeState.POWERED
        }
        val marginal = engineRunning && lowCharge
        // Same order of reasons as the firmware (and StatusCodec): key off, engine, charge.
        val why = Array(4) { i ->
            when {
                !wanted[i] -> null
                lowBattery -> "held: battery low"               // the guard cut the box
                keyOff -> "held: key off"                       // past its 30 s (no "hold" set)
                engineOnly[i] && !engineRunning -> "waits for the engine"
                shed[i] && marginal -> "held: charging low"
                else -> null
            }
        }
        // Real alerts only; a held output shows its reason on its own card.
        val alert = when {
            lowBattery -> "Battery low: outputs off"
            marginal -> "Charging low"
            else -> null
        }
        return BikeStatus(
            vbusVolts = base + wobble,
            state = state,
            chargeMarginal = marginal,
            outputs = List(4) { Output(it + 1, names[it], wanted[it] && why[it] == null, wanted[it], icons[it], why[it]) },
            alert = alert,
        )
    }
}
