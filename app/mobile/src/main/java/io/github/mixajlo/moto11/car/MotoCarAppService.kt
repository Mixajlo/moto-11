package io.github.mixajlo.moto11.car

import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/** Android Auto's entry point into the app (declared in the manifest with the IOT category). */
class MotoCarAppService : CarAppService() {

    // Proof of concept, sideloaded: accept any host (Android Auto, the Desktop Head Unit).
    // Before anything is distributed, restrict this to the known Android Auto hosts.
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onCreateSession(): Session = MotoSession()
}
