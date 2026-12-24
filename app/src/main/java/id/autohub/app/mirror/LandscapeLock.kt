package id.autohub.app.mirror

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.WindowManager

/**
 * Memaksa layar ponsel mendatar selama mirroring, agar gambar pas di layar mobil.
 * Caranya: jendela kecil tak terlihat yang meminta orientasi mendatar.
 */
object LandscapeLock {
    private var view: View? = null
    /** Mirroring sedang jalan (kunci diminta), walau jendelanya sedang dilepas sementara. */
    @Volatile private var diminta = false
    @Volatile private var dilepas = false

    /**
     * Layar utama HP (launcher HyperOS dll.) dirancang tegak: dipaksa mendatar, ikonnya bertumpuk.
     * Selama launcher di depan, kunci dilepas; aplikasi lain di depan, kunci dipasang lagi.
     */
    fun aplikasiDepan(context: Context, pkg: String) {
        if (!diminta) return
        val launcher = pkg == DriveSafeApps.homePackage(context)
        if (launcher && !dilepas) {
            dilepas = true; arah(context, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); Log.i("AutoHub", "LANDSCAPE dilepas, layar utama HP di depan ($pkg)")
        } else if (!launcher && dilepas) {
            dilepas = false; arah(context, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE); Log.i("AutoHub", "LANDSCAPE dipasang lagi untuk $pkg")
        }
    }

    /** Ubah arah saja; jendelanya tetap ada supaya layar HP tetap menyala. */
    private fun arah(context: Context, o: Int) {
        val v = view ?: return
        val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
        lp.screenOrientation = o
        try { context.getSystemService(WindowManager::class.java).updateViewLayout(v, lp) } catch (t: Throwable) { Log.w("AutoHub", "LandscapeLock arah gagal", t) }
    }

    fun on(context: Context) {
        diminta = true; dilepas = false
        pasang(context)
    }

    private fun pasang(context: Context) {
        if (view != null) return
        if (!Settings.canDrawOverlays(context)) { Log.w("AutoHub", "Izin overlay belum ada"); return }
        val wm = context.getSystemService(WindowManager::class.java)
        val v = View(context.applicationContext)
        val lp = WindowManager.LayoutParams(1, 1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT)
        lp.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        try { wm.addView(v, lp); view = v } catch (t: Throwable) { Log.w("AutoHub", "LandscapeLock gagal", t) }
    }

    fun off(context: Context) {
        diminta = false; dilepas = false
        lepas(context)
    }

    private fun lepas(context: Context) {
        val v = view ?: return
        try { context.getSystemService(WindowManager::class.java).removeView(v) } catch (_: Throwable) {}
        view = null
    }
}
