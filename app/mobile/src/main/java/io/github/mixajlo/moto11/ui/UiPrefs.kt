package io.github.mixajlo.moto11.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mixajlo.moto11.data.Output

/**
 * How THIS device shows the bike: which outputs, in which order, and how big the text is.
 * Kept on the phone/tablet (SharedPreferences), not on the ESP: a tablet on the bars and a phone
 * in the pocket are used differently. The names and icons themselves live on the ESP.
 *
 * Compose state, so screens update as soon as a setting changes. Main thread only.
 */
object UiPrefs {
    private const val PREFS = "moto11_ui"
    private const val KEY_HIDDEN = "hiddenOutputs"   // e.g. "4" or "3,4"
    private const val KEY_ORDER = "outputOrder"      // e.g. "2,1,3,4"
    private const val KEY_TEXT = "textScale"         // TextSize.name

    /** Text size for the whole app on this device. */
    enum class TextSize(val label: String, val scale: Float) {
        SMALL("Small", 0.9f), NORMAL("Normal", 1.0f), LARGE("Large", 1.15f), XL("Extra large", 1.3f)
    }

    var hidden by mutableStateOf(emptySet<Int>()); private set
    var order by mutableStateOf(listOf(1, 2, 3, 4)); private set
    var textSize by mutableStateOf(TextSize.NORMAL); private set

    private var app: Context? = null

    fun load(ctx: Context) {
        val c = ctx.applicationContext
        app = c
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        hidden = p.getString(KEY_HIDDEN, "")!!.split(',').mapNotNull { it.toIntOrNull() }.filter { it in 1..4 }.toSet()
        val saved = p.getString(KEY_ORDER, "")!!.split(',').mapNotNull { it.toIntOrNull() }.filter { it in 1..4 }.distinct()
        order = saved + (1..4).filter { it !in saved }   // any missing output goes to the end
        textSize = runCatching { TextSize.valueOf(p.getString(KEY_TEXT, "NORMAL")!!) }.getOrDefault(TextSize.NORMAL)
    }

    /** The outputs to show, in this device's order (hidden ones left out). */
    fun arrange(outputs: List<Output>): List<Output> =
        order.mapNotNull { n -> outputs.firstOrNull { it.number == n } }.filter { it.number !in hidden }

    fun setHidden(output: Int, hide: Boolean) {
        hidden = if (hide) hidden + output else hidden - output
        save()
    }

    /** Move OUTn one place earlier (-1) or later (+1) in this device's order. */
    fun move(output: Int, by: Int) {
        val l = order.toMutableList()
        val i = l.indexOf(output)
        val j = i + by
        if (i < 0 || j !in l.indices) return
        l[i] = l[j].also { l[j] = l[i] }
        order = l
        save()
    }

    fun setText(size: TextSize) {
        textSize = size
        save()
    }

    private fun save() {
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            ?.putString(KEY_HIDDEN, hidden.sorted().joinToString(","))
            ?.putString(KEY_ORDER, order.joinToString(","))
            ?.putString(KEY_TEXT, textSize.name)
            ?.apply()
    }
}
