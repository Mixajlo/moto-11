package io.github.mixajlo.moto11.car

import android.content.Intent
import androidx.car.app.Screen
import androidx.car.app.Session

/** One Android Auto connection. Opens on the status screen. */
class MotoSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = StatusScreen(carContext)
}
