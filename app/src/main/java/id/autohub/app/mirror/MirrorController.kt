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
        fun onMirrorPaused(paused: Boolean) {}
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
            // Bersihkan Mirroring lama TANPA menghentikan layanan latar depan: layanan itu baru saja dimulai untuk izin
            // rekam yang baru, dan Android 14 menghentikan izin rekam bila layanannya berhenti
            // ("non-current MediaProjection", terbukti di uji-nyata: 2 dari 4 mulai gagal)
            stop(hentikanLayanan = false)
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
                // Hanya bila izin rekam INI yang berhenti: izin lama yang dihentikan saat mulai ulang tidak boleh mematikan yang baru
                override fun onStop() { main.post { if (projection === mp) stop() else Log.i("AutoHub", "MIRROR izin lama berhenti, diabaikan") } }
            }, main)
            try {
                display = mp.createVirtualDisplay("AutoHubMirror", target.width, target.height, target.dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, target.surface, null, main)
                appContext = context.applicationContext
                LandscapeLock.on(context.applicationContext)
                mintaSuara(context.applicationContext)
                c.onMirrorChanged(true, null)
            } catch (t: Throwable) {
                Log.e("AutoHub", "Mirroring gagal", t)
                stop()
                c.onMirrorChanged(false, "Mirroring gagal: ${t.message}")
            }
        }
    }

    /**
     * Saat mobil berjalan dan aplikasi di HP bisa menampilkan video: gambar HP berhenti dikirim ke mobil
     * (layar mobil kembali ke AutoHub dengan pilihan navigasi/musik), mirroring tetap siap dilanjutkan.
     */
    @Volatile var paused = false; private set
    fun setPaused(on: Boolean) {
        val d = display ?: run { paused = false; return }
        if (on == paused) return
        paused = on
        try {
            if (on) { d.surface = null; canvas?.giveSurfaceBack() }
            else { val t = canvas?.takeSurface() ?: info; if (t != null) { info = t; d.surface = t.surface } }
        } catch (t: Throwable) { Log.w("AutoHub", "jeda mirroring: $t") }
        Log.i("AutoHub", "mirroring ${if (on) "dijeda (mobil berjalan)" else "dilanjutkan"}")
        canvas?.onMirrorPaused(on)
    }

    /** Surface mobil berganti (mis. ukuran berubah). */
    fun updateSurface(newInfo: CanvasInfo) {
        val d = display ?: return
        info = newInfo
        if (paused) return
        try {
            d.resize(newInfo.width, newInfo.height, newInfo.dpi)
            d.surface = newInfo.surface
        } catch (_: Throwable) {}
    }

    /**
     * Android Auto baru membuka jalur suara HP ke speaker mobil bila ada aplikasi yang memegang fokus suara.
     * Game sering memutar suara tanpa meminta fokus, jadi suaranya hilang. Seperti Fermata: selama Mirroring
     * AutoHub memegang fokus suara (aplikasi lain yang minta fokus, mis. Spotify, tetap bisa mengambilnya).
     */
    private var fokus: android.media.AudioFocusRequest? = null

    internal fun mintaSuara(c: Context) {
        if (fokus != null) return
        val am = c.getSystemService(android.media.AudioManager::class.java) ?: return
        val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { ch ->
                Log.i("AutoHub", "MIRROR-SUARA fokus berubah $ch")
                // Hilang permanen (aplikasi lain memutar): lepas, supaya bisa diminta lagi saat layar game disentuh
                if (ch == android.media.AudioManager.AUDIOFOCUS_LOSS) lepasSuara(c)
            }.build()
        val r = try { am.requestAudioFocus(req) } catch (t: Throwable) { -1 }
        Log.i("AutoHub", "MIRROR-SUARA minta fokus hasil=$r")
        if (r == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) fokus = req
    }

    /** Sentuhan di layar Mirroring: bila fokus suara sempat hilang dan tidak ada suara lain yang diputar, ambil lagi. */
    fun mintaSuaraLagi() {
        val c = appContext ?: return
        if (fokus != null || display == null) return
        val am = c.getSystemService(android.media.AudioManager::class.java) ?: return
        if (am.isMusicActive) return
        mintaSuara(c)
    }

    internal fun lepasSuara(c: Context) {
        val req = fokus ?: return
        fokus = null
        try { c.getSystemService(android.media.AudioManager::class.java)?.abandonAudioFocusRequest(req) } catch (_: Throwable) {}
        Log.i("AutoHub", "MIRROR-SUARA fokus dilepas")
    }

    fun stop() = stop(hentikanLayanan = true)

    private fun stop(hentikanLayanan: Boolean) {
        paused = false
        val wasActive = display != null || projection != null
        try { display?.release() } catch (_: Throwable) {}
        display = null
        try { projection?.stop() } catch (_: Throwable) {}
        projection = null
        info = null
        appContext?.let { LandscapeLock.off(it); lepasSuara(it) }
        if (wasActive) {
            canvas?.giveSurfaceBack()
            canvas?.onMirrorChanged(false, null)
        }
        if (hentikanLayanan) MirrorService.instance?.let { MirrorService.stop(it) }
    }

    /** Ubah titik sentuh di layar mobil menjadi titik di layar ponsel. */
    /**
     * Ukuran layar HP (piksel, sesuai arah layar sekarang). Selalu dari layar utama HP: WindowManager milik
     * CarContext menunjuk layar mobil, sehingga ketukan dulu dipetakan ke ukuran yang salah dan tidak sampai.
     */
    fun phoneSize(context: Context): Pair<Float, Float> {
        val dm = context.applicationContext.getSystemService(android.hardware.display.DisplayManager::class.java)
        val d = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY)
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION") d.getRealMetrics(m)
        return m.widthPixels.toFloat() to m.heightPixels.toFloat()
    }

    fun mapToPhone(context: Context, x: Float, y: Float, clamp: Boolean = false): Pair<Float, Float>? {
        val i = info ?: return null
        val (pw, ph) = phoneSize(context)
        return map(i.width.toFloat(), i.height.toFloat(), pw, ph, x, y, clamp)
    }

    /** Layar HP digambar di tengah layar mobil dengan perbandingan tetap (tegak = pita hitam kiri-kanan). */
    fun map(cw: Float, ch: Float, pw: Float, ph: Float, x: Float, y: Float, clamp: Boolean = false): Pair<Float, Float>? {
        val scale = minOf(cw / pw, ch / ph)
        val ox = (cw - pw * scale) / 2f
        val oy = (ch - ph * scale) / 2f
        val px = (x - ox) / scale
        val py = (y - oy) / scale
        if (clamp) return px.coerceIn(1f, pw - 1f) to py.coerceIn(1f, ph - 1f)
        if (px < 0 || py < 0 || px > pw || py > ph) return null
        return px to py
    }

}
