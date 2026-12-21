package id.autohub.app.diag

import android.app.Activity
import android.app.Presentation
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.widget.ImageView
import id.autohub.app.R
import id.autohub.app.hub.HubView
import java.io.File

/**
 * Uji otomatis: membuka halaman di AutoHub, baik langsung di layar ponsel ("phone")
 * maupun lewat layar virtual seperti di mobil ("vd"), lalu mengukur gambar yang tampil.
 */
class DiagnosticActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var presentation: Presentation? = null
    private var hub: HubView? = null
    private var gecko: id.autohub.app.gecko.GeckoBrowser? = null
    private val preview by lazy { ImageView(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url") ?: "https://appassets.androidplatform.net/assets/drmtest.html"
        val mode = intent.getStringExtra("mode") ?: "phone"
        Log.i(TAG, "mulai mode=$mode url=$url")
        if (mode == "chrome") {
            setContentView(preview)
            val w = 1280; val h = 720
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            reader = r
            val dm = getSystemService(DisplayManager::class.java)
            for ((name, flags) in listOf("public" to (DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY),
                    "private" to 0)) {
                try {
                    val d = dm.createVirtualDisplay("AutoHubChrome", w, h, 160, r.surface, flags)
                    vd = d
                    Log.i(TAG, "VD $name dibuat id=${d.display.displayId}")
                    break
                } catch (t: Throwable) { Log.i(TAG, "VD $name gagal: $t") }
            }
            val id = vd?.display?.displayId ?: return
            if (intent.getBooleanExtra("noLaunch", false)) {
                Log.i(TAG, "VDID=$id")
                main.postDelayed(::sample, 5000)
                return
            }
            val opts = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(id)
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .setPackage(intent.getStringExtra("pkg") ?: "com.android.chrome")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            try { startActivity(i, opts.toBundle()); Log.i(TAG, "Chrome diluncurkan ke layar $id") }
            catch (t: Throwable) { Log.i(TAG, "Chrome gagal diluncurkan: $t") }
            main.postDelayed(::sample, 5000)
            return
        }
        if (mode == "gecko" || mode == "geckovd") {
            val desktop = intent.getBooleanExtra("desktop", true)
            val geckoUrl = intent.getStringExtra("url") ?: "resource://android/assets/drmtest.html"
            if (mode == "gecko") {
                val b = id.autohub.app.gecko.GeckoBrowser(this, desktop)
                setContentView(b); gecko = b; b.load(geckoUrl)
                return
            }
            setContentView(preview)
            val w = 1280; val h = 720
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            reader = r
            val d = getSystemService(DisplayManager::class.java).createVirtualDisplay("AutoHubGecko", w, h, 160, r.surface, 0)
            vd = d
            val p = Presentation(this, d.display, R.style.Theme_AutoHub)
            val b = id.autohub.app.gecko.GeckoBrowser(p.context, desktop)
            p.setContentView(b, ViewGroup.LayoutParams(-1, -1))
            p.show(); presentation = p; gecko = b
            b.load(geckoUrl)
            main.postDelayed(::sample, 5000)
            return
        }
        if (mode == "vd") {
            setContentView(preview)
            val w = 1280; val h = 720
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            reader = r
            val d = getSystemService(DisplayManager::class.java)
                .createVirtualDisplay("AutoHubDiag", w, h, 160, r.surface, 0)
            vd = d
            val p = Presentation(this, d.display, R.style.Theme_AutoHub)
            val v = HubView(p.context, inCar = true)
            p.setContentView(v, ViewGroup.LayoutParams(-1, -1))
            p.show()
            presentation = p
            hub = v
            v.open(url, desktop = intent.getBooleanExtra("desktop", false).takeIf { intent.hasExtra("desktop") })
            main.postDelayed(::sample, 5000)
        } else {
            val v = HubView(this, inCar = false)
            setContentView(v)
            hub = v
            v.open(url, desktop = intent.getBooleanExtra("desktop", false).takeIf { intent.hasExtra("desktop") })
        }
    }

    private var samples = 0
    private fun sample() {
        val r = reader ?: return
        val img = try { r.acquireLatestImage() } catch (t: Throwable) { null }
        if (img != null) {
            val plane = img.planes[0]
            val w = img.width; val h = img.height
            val bmp = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(plane.buffer)
            img.close()
            val crop = Bitmap.createBitmap(bmp, 0, 0, w, h)
            // Ukur area video (bagian atas tengah halaman)
            var sum = 0L; var n = 0; var distinct = HashSet<Int>()
            for (y in (h * 0.15).toInt() until (h * 0.6).toInt() step 8) for (x in (w * 0.1).toInt() until (w * 0.9).toInt() step 8) {
                val c = crop.getPixel(x, y)
                sum += ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) / 3
                n++; if (distinct.size < 500) distinct.add(c and 0xF0F0F0)
            }
            Log.i(TAG, "FRAME #$samples lum=${sum / maxOf(n, 1)} warna=${distinct.size}")
            preview.setImageBitmap(crop)
            try {
                File(getExternalFilesDir(null), "diag_vd_$samples.png").outputStream().use {
                    crop.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            } catch (_: Throwable) {}
        } else Log.i(TAG, "FRAME #$samples kosong")
        samples++
        if (samples < 12) main.postDelayed(::sample, 5000)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        hub?.destroy()
        gecko?.close()
        try { presentation?.dismiss() } catch (_: Throwable) {}
        vd?.release(); reader?.close()
        super.onDestroy()
    }

    companion object { const val TAG = "AutoHubDiag" }
}
