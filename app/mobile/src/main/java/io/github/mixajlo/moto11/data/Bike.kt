package io.github.mixajlo.moto11.data

import android.content.Context
import io.github.mixajlo.moto11.ble.BleBike
import io.github.mixajlo.moto11.ble.StatusCodec

/** Where the numbers come from. */
enum class Source { BIKE, DEMO }

/**
 * Everything a screen needs: the status (null = nothing received yet), the link line, and the
 * bike's name (set on the ESP; "moto11" until renamed).
 */
data class BikeView(
    val status: BikeStatus?,
    val source: Source,
    val link: String,
    val live: Boolean,
    val name: String = DEFAULT_NAME,
)

/** The firmware's default BIKE_NAME. */
const val DEFAULT_NAME = "moto11"

/**
 * The one place screens get bike data from (phone screen and Android Auto alike), and send
 * rider requests to. It forwards to the real ESP over BLE (BleBike) or to the demo stand-in
 * (FakeBike), per a setting kept on the phone. The app never applies bike rules itself: it
 * sends what the rider wants and shows what the ESP reports (ADR-0001, ADR-0025).
 *
 * Main thread only. The BLE link runs while at least one screen is listening.
 */
object Bike {
    private const val PREFS = "moto11"
    private const val KEY_SOURCE = "source"

    private lateinit var app: Context
    private val listeners = mutableListOf<(BikeView) -> Unit>()

    var view = BikeView(null, Source.BIKE, "Not started", false)
        private set

    private val fakeListener: (BikeStatus) -> Unit = {
        publish(BikeView(it, Source.DEMO, "Demo data", true, "Demo bike"))
    }

    fun source(ctx: Context): Source =
        if (ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SOURCE, null) == Source.DEMO.name)
            Source.DEMO else Source.BIKE

    fun setSource(ctx: Context, s: Source) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SOURCE, s.name).apply()
        if (listeners.isNotEmpty()) { stopFeed(); startFeed() }
    }

    fun addListener(ctx: Context, l: (BikeView) -> Unit) {
        app = ctx.applicationContext
        listeners += l
        if (listeners.size == 1) startFeed() else l(view)
    }

    fun removeListener(l: (BikeView) -> Unit) {
        listeners -= l
        if (listeners.isEmpty()) stopFeed()
    }

    /** Re-try the BLE link, e.g. after the user granted the Bluetooth permission. */
    fun restart() {
        if (listeners.isNotEmpty()) { stopFeed(); startFeed() }
    }

    // Rider requests. Return a short reason when they can't be sent, else null.
    /** Rider wants OUTn (1-4) on/off; the ESP still decides (it may show "waiting"). */
    fun requestOutput(output: Int, on: Boolean): String? = request(output, on) { FakeBike.request(output, on) }

    /** Name OUTn; null/blank = back to "Relay n". Stored on the ESP (demo: in the demo bike). */
    fun renameOutput(output: Int, name: String?): String? {
        val clean = name?.trim()?.takeIf { it.isNotEmpty() }
        if (clean != null) StatusCodec.outputNameProblem(clean)?.let { return it }
        if (view.source == Source.DEMO) { FakeBike.rename(output, clean); return null }
        return BleBike.renameOutput(output, clean)
    }

    /** Pick OUTn's icon. Stored on the ESP (demo: in the demo bike). */
    fun setOutputIcon(output: Int, icon: OutputIcon): String? {
        if (view.source == Source.DEMO) { FakeBike.setIcon(output, icon); return null }
        return BleBike.setOutputIcon(output, icon.id)
    }

    /** Rename the bike; stored on the ESP. Null = sent, else why not. */
    fun renameBike(name: String): String? =
        if (view.source == Source.DEMO) "Switch to the real bike first" else BleBike.rename(name.trim())

    fun cancelCrash(): String? =
        if (view.source == Source.DEMO) null
        else if (BleBike.send(StatusCodec.crashCancel())) null else "Not connected to the bike"

    private fun request(output: Int, on: Boolean, demo: () -> Unit): String? {
        if (view.source == Source.DEMO) { demo(); return null }
        return if (BleBike.send(StatusCodec.setOutput(output, on))) null else "Not connected to the bike"
    }

    private fun startFeed() {
        when (source(app)) {
            Source.DEMO -> FakeBike.addListener(fakeListener)
            Source.BIKE -> {
                val name = BleBike.rememberedName(app) ?: DEFAULT_NAME
                publish(BikeView(null, Source.BIKE, "Starting Bluetooth", false, name))
                BleBike.listener = { status, link, live, n -> publish(BikeView(status, Source.BIKE, link, live, n)) }
                BleBike.start(app)
            }
        }
    }

    private fun stopFeed() {
        FakeBike.removeListener(fakeListener)
        BleBike.listener = null
        BleBike.stop()
    }

    /**
     * When each output (1-4) was last seen turning on, by this app (elapsedRealtime ms), or null
     * while it is off. Only as good as the link: after a reconnect it counts from the reconnect.
     */
    private val onSince = arrayOfNulls<Long>(4)

    /** Minutes OUTn has been on (as seen by the app), or null if it is off or unknown. */
    fun minutesOn(output: Int): Long? =
        onSince.getOrNull(output - 1)?.let { (android.os.SystemClock.elapsedRealtime() - it) / 60_000 }

    private fun publish(v: BikeView) {
        val now = android.os.SystemClock.elapsedRealtime()
        val outs = v.status?.outputs
        for (i in 0 until 4) {
            val on = outs?.getOrNull(i)?.on
            onSince[i] = when (on) {
                true -> onSince[i] ?: now      // just turned on (or first seen on)
                false -> null
                null -> onSince[i]             // no data right now: keep what we had
            }
        }
        view = v
        listeners.toList().forEach { it(v) }
    }
}
