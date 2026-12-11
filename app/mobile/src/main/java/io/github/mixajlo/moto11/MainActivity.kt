package io.github.mixajlo.moto11

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.mixajlo.moto11.data.BikeStatus
import io.github.mixajlo.moto11.data.FakeBike
import java.util.Locale

/**
 * Phone screen for the proof of concept: shows the same fake status as the Android Auto
 * pane and lets you change the simulated bike (engine, charging) to watch the car screen react.
 */
class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var engineButton: Button
    private lateinit var chargeButton: Button
    private lateinit var fogButton: Button
    private lateinit var gripsButton: Button

    private val listener: (BikeStatus) -> Unit = { render(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        column.addView(TextView(this).apply {
            text = "Demo data, no ESP connected.\n" +
                "Connect the phone to Android Auto (Venbas screen or the PC Desktop Head Unit) " +
                "and open moto-11 there. Change the simulated bike below and watch the car screen."
            textSize = 15f
        })

        statusText = TextView(this).apply {
            textSize = 18f
            setPadding(0, pad, 0, pad)
        }
        column.addView(statusText)

        engineButton = Button(this).apply {
            setOnClickListener { FakeBike.setEngineRunning(!FakeBike.isEngineRunning) }
        }
        chargeButton = Button(this).apply {
            setOnClickListener { FakeBike.setLowCharge(!FakeBike.isLowCharge) }
        }
        fogButton = Button(this).apply {
            setOnClickListener { FakeBike.requestFog(!FakeBike.status.fogWanted) }
        }
        gripsButton = Button(this).apply {
            setOnClickListener { FakeBike.requestGrips(!FakeBike.status.gripsWanted) }
        }
        listOf(engineButton, chargeButton, fogButton, gripsButton).forEach { column.addView(it) }

        // Android 15 draws apps edge to edge; keep the content clear of the bars.
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        })
    }

    override fun onStart() {
        super.onStart()
        FakeBike.addListener(listener)
    }

    override fun onStop() {
        FakeBike.removeListener(listener)
        super.onStop()
    }

    private fun render(s: BikeStatus) {
        statusText.text = buildString {
            appendLine(String.format(Locale.US, "Battery: %.2f V", s.vbusVolts))
            appendLine("State: ${s.state.name}")
            appendLine("Fog: ${if (s.fogOn) "ON" else "OFF"} (wanted: ${yesNo(s.fogWanted)})")
            appendLine("Grips: ${if (s.gripsOn) "ON" else "OFF"} (wanted: ${yesNo(s.gripsWanted)})")
            append("Alert: ${s.alert ?: "none"}")
        }
        engineButton.text = if (FakeBike.isEngineRunning) "Simulate: stop engine" else "Simulate: start engine"
        chargeButton.text = if (FakeBike.isLowCharge) "Simulate: charging normal" else "Simulate: charging low"
        fogButton.text = if (s.fogWanted) "Fog off" else "Fog on"
        gripsButton.text = if (s.gripsWanted) "Grips off" else "Grips on"
    }

    private fun yesNo(b: Boolean) = if (b) "yes" else "no"
}
