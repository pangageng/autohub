package id.autohub.app.car

import com.google.android.apps.auto.sdk.CarActivity
import com.google.android.apps.auto.sdk.CarActivityService

/** Ikon "AutoHub Mirroring" lewat jalur Android Auto lama: layar mobil meneruskan sentuhan banyak jari. */
class MirrorTouchCarService : CarActivityService() {
    override fun getCarActivity(): Class<out CarActivity> = MirrorTouchActivity::class.java
}
