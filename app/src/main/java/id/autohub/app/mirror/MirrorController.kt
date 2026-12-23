package id.autohub.app.mirror

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.WindowManager

/** Menghubungkan layar ponsel (MediaProjection) ke kanvas layar mobil. */
object MirrorController {

    /** Disediakan oleh layar mobil (HubScreen). */
    interface CarCanvas {
        fun takeSurface(): CanvasInfo?
        fun giveSurfaceBack()
        fun onMirrorChanged(active: Boolean, message: String?)
    }

    data class CanvasInfo(val surface: Surface, val width: Int, val height: Int, val dpi: Int)

    @Volatile var canvas: CarCanvas? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var info: CanvasInfo? = null
    private val main = Handler(Looper.getMainLooper())

    val isActive get() = display != null
    private var appContext: Context? = null

    /** Alamat yang dibuka di Chrome asli setelah mirroring mulai (mis. Netflix). */
    @Volatile var pendingUrl: String? = null
    /** Aplikasi HP yang dibuka begitu mirroring dimulai. */
    @Volatile var pendingPackage: String? = null

    fun start(context: Context, mp: MediaProjection) {
        main.post {
            stop()
            val c = canvas
            val target = c?.takeSurface()
            if (c == null || target == null) {
                mp.stop()
                MirrorService.stop(context)
                return@post
            }
            projection = mp
            info = target
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { main.post { stop() } }
            }, main)
            try {
                display = mp.createVirtualDisplay("AutoHubMirror", target.width, target.height, target.dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, target.surface, null, main)
                appContext = context.applicationContext
                LandscapeLock.on(context.applicationContext)
                c.onMirrorChanged(true, null)
            } catch (t: Throwable) {
                Log.e("AutoHub", "Mirroring gagal", t)
                stop()
                c.onMirrorChanged(false, "Mirroring gagal: ${t.message}")
            }
        }
    }

    /** Surface mobil berganti (mis. ukuran berubah). */
    fun updateSurface(newInfo: CanvasInfo) {
        val d = display ?: return
        info = newInfo
        try {
            d.resize(newInfo.width, newInfo.height, newInfo.dpi)
            d.surface = newInfo.surface
        } catch (_: Throwable) {}
    }

    fun stop() {
        val wasActive = display != null || projection != null
        try { display?.release() } catch (_: Throwable) {}
        display = null
        try { projection?.stop() } catch (_: Throwable) {}
        projection = null
        info = null
        appContext?.let { LandscapeLock.off(it) }
        if (wasActive) {
            canvas?.giveSurfaceBack()
            canvas?.onMirrorChanged(false, null)
        }
        MirrorService.instance?.let { MirrorService.stop(it) }
    }

    /** Ubah titik sentuh di layar mobil menjadi titik di layar ponsel. */
    fun mapToPhone(context: Context, x: Float, y: Float): Pair<Float, Float>? {
        val i = info ?: return null
        val wm = context.getSystemService(WindowManager::class.java)
        val bounds = wm.maximumWindowMetrics.bounds
        val pw = bounds.width().toFloat()
        val ph = bounds.height().toFloat()
        val scale = minOf(i.width / pw, i.height / ph)
        val ox = (i.width - pw * scale) / 2f
        val oy = (i.height - ph * scale) / 2f
        val px = (x - ox) / scale
        val py = (y - oy) / scale
        if (px < 0 || py < 0 || px > pw || py > ph) return null
        return px to py
    }

}
