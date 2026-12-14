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
 * It mirrors the firmware rules so the screens behave as they will for real:
 * the app only records what the rider *wants*; what is actually on is decided here
 * ("the ESP"): OUT2 is engine-only and is shed first when charging is low, as the
 * firmware's default per-output policy (ADR-0019 / ADR-0021). Names are generic and
 * renameable, like on the real bike. The real app replaces this object with a BLE client and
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
        val on = BooleanArray(4) { i ->
            when (i + 1) {
                2 -> wanted[i] && engineRunning && !marginal   // engine-only, shed first
                else -> wanted[i]   // (OUT1 is shed only after 30 s more: not simulated)
            }
        }
        // Real alerts only; a held output shows its reason on its own card.
        val alert = if (marginal) "Charging low" else null
        return BikeStatus(
            vbusVolts = base + wobble,
            state = state,
            chargeMarginal = marginal,
            outputs = List(4) {
                val held = wanted[it] && !on[it]
                val why = when {
                    !held -> null
                    !engineRunning -> "waits for the engine"
                    else -> "held: charging low"
                }
                Output(it + 1, names[it], on[it], wanted[it], icons[it], why)
            },
            alert = alert,
        )
    }
}
