package id.autohub.app.car

import android.annotation.SuppressLint
import android.app.Presentation
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.location.LocationListener
import android.location.LocationManager
import android.util.Log
import android.view.ViewGroup
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.Speed
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import id.autohub.app.R
import id.autohub.app.hub.HubView

/**
 * Layar AutoHub di mobil. Android Auto memberi "surface" (kanvas) kepada aplikasi navigasi;
 * AutoHub menggambar tampilannya sendiri di sana lewat VirtualDisplay + Presentation.
 */
class HubScreen(carContext: CarContext) : Screen(carContext), SurfaceCallback {

    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var hub: HubView? = null
    private val touch = TouchInjector { hub }

    private var carSpeedListener: OnCarDataAvailableListener<Speed>? = null
    private var locationListener: LocationListener? = null
    private var lastCarSpeedAt = 0L

    init {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) = startSpeedWatch()
            override fun onDestroy(owner: LifecycleOwner) = release()
        })
    }

    override fun onGetTemplate(): Template {
        val strip = ActionStrip.Builder()
            .addAction(Action.Builder().setTitle("Beranda").setOnClickListener { hub?.showHome() }.build())
            .addAction(Action.Builder().setTitle("Kembali").setOnClickListener { hub?.goBack() }.build())
            .build()
        val mapStrip = ActionStrip.Builder().addAction(Action.PAN).build()
        return NavigationTemplate.Builder()
            .setActionStrip(strip)
            .setMapActionStrip(mapStrip)
            .build()
    }

    // ---------------- surface ----------------

    override fun onSurfaceAvailable(container: SurfaceContainer) {
        val surface = container.surface ?: return
        val w = container.width
        val h = container.height
        val dpi = container.dpi
        if (w <= 0 || h <= 0) return
        try {
            val vd = virtualDisplay
            if (vd != null) {
                // Pakai ulang tampilan yang sama: tidak berkedip, video tidak berhenti
                vd.resize(w, h, dpi)
                vd.surface = surface
                return
            }
            val dm = carContext.getSystemService(DisplayManager::class.java)
            val created = dm.createVirtualDisplay("AutoHub", w, h, dpi, surface, 0)
            virtualDisplay = created
            val p = Presentation(carContext, created.display, R.style.Theme_AutoHub)
            val view = HubView(p.context, inCar = true)
            p.setContentView(view, ViewGroup.LayoutParams(-1, -1))
            p.setCancelable(false)
            p.show()
            presentation = p
            hub = view
        } catch (t: Throwable) {
            Log.e("AutoHub", "Gagal menyiapkan layar mobil", t)
        }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        val v = hub ?: return
        val vd = virtualDisplay ?: return
        val w = vd.display.mode.physicalWidth
        val h = vd.display.mode.physicalHeight
        v.setPadding(visibleArea.left, visibleArea.top,
            (w - visibleArea.right).coerceAtLeast(0), (h - visibleArea.bottom).coerceAtLeast(0))
    }

    override fun onStableAreaChanged(stableArea: Rect) {}

    override fun onSurfaceDestroyed(container: SurfaceContainer) {
        // Lepas kanvas saja; tampilan & video tetap hidup sampai kanvas baru datang
        try { virtualDisplay?.surface = null } catch (_: Throwable) {}
    }

    override fun onClick(x: Float, y: Float) = touch.click(x, y)

    override fun onScroll(distanceX: Float, distanceY: Float) = touch.scroll(distanceX, distanceY)

    override fun onFling(velocityX: Float, velocityY: Float) {}

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {}

    // ---------------- kecepatan mobil ----------------

    @SuppressLint("MissingPermission")
    private fun startSpeedWatch() {
        val exec = ContextCompat.getMainExecutor(carContext)
        try {
            val info = carContext.getCarService(CarHardwareManager::class.java).carInfo
            val l = OnCarDataAvailableListener<Speed> { speed ->
                val raw = speed.rawSpeedMetersPerSecond
                if (raw.status == CarValue.STATUS_SUCCESS) {
                    lastCarSpeedAt = System.currentTimeMillis()
                    onSpeed(raw.value ?: 0f)
                }
            }
            info.addSpeedListener(exec, l)
            carSpeedListener = l
        } catch (t: Throwable) {
            Log.w("AutoHub", "Kecepatan mobil tidak tersedia, pakai GPS ponsel", t)
        }
        // Cadangan: GPS ponsel
        try {
            val lm = carContext.getSystemService(LocationManager::class.java)
            val l = LocationListener { loc ->
                val fresh = System.currentTimeMillis() - lastCarSpeedAt < 5000
                if (!fresh && loc.hasSpeed()) onSpeed(loc.speed)
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l)
            locationListener = l
        } catch (t: Throwable) {
            Log.w("AutoHub", "GPS tidak tersedia", t)
        }
    }

    private fun onSpeed(metersPerSecond: Float) {
        // > 8 km/j dianggap berjalan; < 3 km/j dianggap berhenti
        val kmh = metersPerSecond * 3.6f
        when {
            kmh > 8f -> hub?.setDriving(true)
            kmh < 3f -> hub?.setDriving(false)
        }
    }

    private fun release() {
        try {
            carSpeedListener?.let {
                carContext.getCarService(CarHardwareManager::class.java).carInfo.removeSpeedListener(it)
            }
        } catch (_: Throwable) {}
        try {
            locationListener?.let { carContext.getSystemService(LocationManager::class.java).removeUpdates(it) }
        } catch (_: Throwable) {}
        hub?.destroy()
        hub = null
        try { presentation?.dismiss() } catch (_: Throwable) {}
        presentation = null
        virtualDisplay?.release()
        virtualDisplay = null
    }
}
