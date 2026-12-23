package id.autohub.app.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/**
 * Ikon kedua di Android Auto: "AutoHub Mirroring" (seperti Fermata: satu pemasangan, dua ikon).
 * Langsung ke layar HP tanpa lewat Dashboard. Bisa dimatikan/dinyalakan dari ⚙️ Setelan.
 */
class MirrorCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = HubScreen(carContext, mirrorOnly = true)
    }

    companion object {
        private fun comp(c: Context) = ComponentName(c, MirrorCarAppService::class.java)

        fun isEnabled(c: Context) = c.packageManager.getComponentEnabledSetting(comp(c)) !=
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED

        fun setEnabled(c: Context, on: Boolean) = c.packageManager.setComponentEnabledSetting(comp(c),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
    }
}
