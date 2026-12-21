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

    fun on(context: Context) {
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
        val v = view ?: return
        try { context.getSystemService(WindowManager::class.java).removeView(v) } catch (_: Throwable) {}
        view = null
    }
}
