package io.github.mixajlo.moto11

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.mixajlo.moto11.ble.BleBike
import io.github.mixajlo.moto11.data.Bike
import io.github.mixajlo.moto11.data.BikeView
import io.github.mixajlo.moto11.data.FakeBike
import io.github.mixajlo.moto11.data.Source
import io.github.mixajlo.moto11.link.BikeLinkService
import java.util.Locale

/**
 * Phone screen: the same status as the Android Auto pane, the choice between the real bike
 * (BLE) and demo data, and in demo mode the controls of the simulated bike.
 */
class MainActivity : Activity() {

    private companion object { const val REQ_BT = 1 }

    private lateinit var linkText: TextView
    private lateinit var statusText: TextView
    private lateinit var sourceButton: Button
    private lateinit var renameButton: Button
    private lateinit var forgetButton: Button
    private lateinit var fogButton: Button
    private lateinit var gripsButton: Button
    private lateinit var engineButton: Button
    private lateinit var chargeButton: Button

    private val listener: (BikeView) -> Unit = { render(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        linkText = TextView(this).apply { textSize = 16f }
        statusText = TextView(this).apply {
            textSize = 18f
            setPadding(0, pad, 0, pad)
        }
        sourceButton = Button(this).apply {
            setOnClickListener {
                val next = if (Bike.source(this@MainActivity) == Source.BIKE) Source.DEMO else Source.BIKE
                Bike.setSource(this@MainActivity, next)
                if (next == Source.BIKE) startBikeLink() else BikeLinkService.stop(this@MainActivity)
            }
        }
        renameButton = Button(this).apply {
            text = "Rename bike"
            setOnClickListener { askNewName() }
        }
        forgetButton = Button(this).apply {
            text = "Forget this bike (search again)"
            setOnClickListener { BleBike.forget(this@MainActivity) }
        }
        fogButton = Button(this).apply {
            setOnClickListener { toast(Bike.requestFog(!(Bike.view.status?.fogWanted ?: false))) }
        }
        gripsButton = Button(this).apply {
            setOnClickListener { toast(Bike.requestGrips(!(Bike.view.status?.gripsWanted ?: false))) }
        }
        engineButton = Button(this).apply {
            setOnClickListener { FakeBike.setEngineRunning(!FakeBike.isEngineRunning) }
        }
        chargeButton = Button(this).apply {
            setOnClickListener { FakeBike.setLowCharge(!FakeBike.isLowCharge) }
        }

        column.addView(linkText)
        column.addView(statusText)
        listOf(fogButton, gripsButton, sourceButton, renameButton, forgetButton, engineButton, chargeButton)
            .forEach { column.addView(it) }
        column.addView(TextView(this).apply {
            text = "\nThe Android Auto screen (Venbas, or the PC Desktop Head Unit) shows the same " +
                "status. The bike decides what is allowed: a request may show WAITING, e.g. grips " +
                "until the engine runs."
            textSize = 14f
        })

        // Android 15 draws apps edge to edge; keep the content clear of the bars.
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        })
    }

    override fun onStart() {
        super.onStart()
        if (Bike.source(this) == Source.BIKE) startBikeLink()
        Bike.addListener(this, listener)
    }

    override fun onStop() {
        Bike.removeListener(listener)
        super.onStop()
    }

    /**
     * Ask for Bluetooth (and, Android 13+, notifications for the link's status notification),
     * then start the background link service. The app is in front here, which Android requires
     * for starting it.
     */
    private fun startBikeLink() {
        val wanted = BleBike.requiredPermissions().toMutableList()
        if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQ_BT)
        if (BleBike.hasPermissions(this)) BikeLinkService.start(this)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        // Notifications may be refused: the link still runs, the notification is just hidden.
        if (requestCode == REQ_BT && BleBike.hasPermissions(this)) {
            Bike.restart()
            BikeLinkService.start(this)
        }
    }

    private fun render(v: BikeView) {
        val demo = v.source == Source.DEMO
        title = v.name   // the action bar shows the bike's name
        linkText.text = if (demo) "Demo data, no ESP connected." else "${v.name}: ${v.link}"
        val s = v.status
        statusText.text = if (s == null) "No data from the bike yet." else buildString {
            appendLine(String.format(Locale.US, "Battery: %.2f V", s.vbusVolts))
            appendLine("State: ${s.state.name}${if (s.benchSim) " (bench sim)" else ""}")
            appendLine("Fog: ${onOff(s.fogOn)} (wanted: ${yesNo(s.fogWanted)})")
            appendLine("Grips: ${onOff(s.gripsOn)} (wanted: ${yesNo(s.gripsWanted)})")
            append("Alert: ${s.alert ?: "none"}")
        }
        fogButton.text = if (s?.fogWanted == true) "Fog off" else "Fog on"
        gripsButton.text = if (s?.gripsWanted == true) "Grips off" else "Grips on"
        sourceButton.text = if (demo) "Use the real bike (Bluetooth)" else "Use demo data"

        forgetButton.visibility = if (demo) View.GONE else View.VISIBLE
        renameButton.visibility = if (demo) View.GONE else View.VISIBLE
        renameButton.isEnabled = v.live
        val demoVis = if (demo) View.VISIBLE else View.GONE
        engineButton.visibility = demoVis
        chargeButton.visibility = demoVis
        engineButton.text = if (FakeBike.isEngineRunning) "Simulate: stop engine" else "Simulate: start engine"
        chargeButton.text = if (FakeBike.isLowCharge) "Simulate: charging normal" else "Simulate: charging low"
    }

    /** The name lives on the ESP, so every paired phone and the car screen show the same one. */
    private fun askNewName() {
        val input = EditText(this).apply {
            setText(Bike.view.name)
            setSingleLine()
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Rename bike")
            .setMessage("Shown on every paired phone and on the car screen. Up to 18 characters; " +
                "symbols like . - * ★ are fine (some, like ★ or emoji, count as 3-4).")
            .setView(input)
            .setPositiveButton("Rename") { _, _ -> toast(Bike.renameBike(input.text.toString())) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toast(msg: String?) {
        if (msg != null) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun onOff(b: Boolean) = if (b) "ON" else "OFF"
    private fun yesNo(b: Boolean) = if (b) "yes" else "no"
}
