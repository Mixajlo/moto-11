package io.github.mixajlo.moto11.car

import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/** Android Auto's entry point into the app (declared in the manifest with the IOT category). */
class MotoCarAppService : CarAppService() {

    /**
     * Who may bind to this car app. Debug builds accept any host (the Desktop Head Unit on the PC,
     * sideloaded tests). Release builds (Play) only accept the real Android Auto / Automotive hosts
     * from the Car App Library's allowlist, so another app can't pose as a car screen and switch
     * the bike's outputs.
     */
    override fun createHostValidator(): HostValidator =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onCreateSession(): Session = MotoSession()
}
