package io.github.mixajlo.moto11

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mixajlo.moto11.ble.BleBike
import io.github.mixajlo.moto11.data.Bike
import io.github.mixajlo.moto11.data.BikeView
import io.github.mixajlo.moto11.data.FakeBike
import io.github.mixajlo.moto11.data.OutputIcon
import io.github.mixajlo.moto11.data.Source
import io.github.mixajlo.moto11.link.BikeLinkService
import io.github.mixajlo.moto11.ui.BikeActions
import io.github.mixajlo.moto11.ui.MotoApp
import io.github.mixajlo.moto11.ui.MotoTheme
import io.github.mixajlo.moto11.ui.SimState
import io.github.mixajlo.moto11.ui.UiPrefs

/**
 * Phone/tablet screen (ui/MotoApp.kt): live bike status and controls, the real-bike/demo switch,
 * and the logbook/trips tabs to come. The Android Auto screen is car/StatusScreen.kt.
 */
class MainActivity : ComponentActivity() {

    private companion object { const val REQ_BT = 1 }

    private var view by mutableStateOf(Bike.view)
    private var sim by mutableStateOf(SimState(FakeBike.isEngineRunning, FakeBike.isLowCharge, FakeBike.isKeyOff, FakeBike.isLowBattery))

    private val listener: (BikeView) -> Unit = {
        view = it
        sim = SimState(FakeBike.isEngineRunning, FakeBike.isLowCharge, FakeBike.isKeyOff, FakeBike.isLowBattery)
    }

    private val actions = object : BikeActions {
        override fun output(number: Int, on: Boolean) = toast(Bike.requestOutput(number, on))
        override fun renameOutput(number: Int, name: String?) = toast(Bike.renameOutput(number, name))
        override fun outputIcon(number: Int, icon: OutputIcon) = toast(Bike.setOutputIcon(number, icon))
        override fun cancelCrash() = toast(Bike.cancelCrash())
        override fun useSource(source: Source) {
            if (Bike.source(this@MainActivity) == source) return
            Bike.setSource(this@MainActivity, source)
            if (source == Source.BIKE) startBikeLink() else BikeLinkService.stop(this@MainActivity)
        }
        override fun rename(name: String) = toast(Bike.renameBike(name))
        override fun forget() = BleBike.forget(this@MainActivity)
        override fun simEngine(running: Boolean) = FakeBike.setEngineRunning(running)
        override fun simLowCharge(low: Boolean) = FakeBike.setLowCharge(low)
        override fun simKeyOff(off: Boolean) = FakeBike.setKeyOff(off)
        override fun simLowBattery(low: Boolean) = FakeBike.setLowBattery(low)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Dark app: light status/navigation bar icons on a transparent bar.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        UiPrefs.load(this)   // this device's dashboard settings (order, hidden outputs, text size)
        setContent { MotoTheme { MotoApp(view, sim, actions) } }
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

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, results)
        // Notifications may be refused: the link still runs, the notification is just hidden.
        if (requestCode == REQ_BT && BleBike.hasPermissions(this)) {
            Bike.restart()
            BikeLinkService.start(this)
        }
    }

    private fun toast(msg: String?) {
        if (msg != null) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
