package id.autohub.app.hub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.view.View
import java.util.concurrent.Executors
import kotlin.math.min

/** Melaju, melambat, atau berhenti, dari bacaan yang sama dengan spedometer. Dipakai di utas utama. */
class Gerak(private val onUbah: (Status) -> Unit) {
    enum class Status(val label: String, val berjalan: Boolean) {
        TANPA_DATA("Menunggu data kecepatan", false), BERHENTI("Berhenti", false), MELAJU("Melaju", true), MELAMBAT("Melambat", true)
    }

    var status = Status.TANPA_DATA; private set
    /** m/s2, dihaluskan dari dua bacaan terakhir. */
    var percepatan = 0f; private set
    private var kmh = 0f
    private var pada = 0L

    fun baca() {
        val v = Laju.sekarang() ?: return
        val kini = SystemClock.elapsedRealtime()
        val jeda = (kini - pada) / 1000f
        if (pada == 0L || jeda > 4f) { percepatan = 0f; kmh = v; pada = kini }
        else if (jeda >= 0.4f) { // mobil bisa mengirim banyak bacaan per detik; selisih yang terlalu rapat hanya derau
            percepatan = percepatan * 0.3f + (v - kmh) / 3.6f / jeda * 0.7f
            kmh = v; pada = kini
        }
        periksa()
    }

    /** Dipanggil berkala: bacaan yang berhenti datang juga harus terlihat. */
    fun periksa() {
        val v = Laju.sekarang()
        if (SystemClock.elapsedRealtime() - pada > 4000) percepatan = 0f
        val baru = when {
            v == null -> Status.TANPA_DATA
            v < 1f -> Status.BERHENTI
            percepatan < -0.9f || (status == Status.MELAMBAT && percepatan < -0.4f) -> Status.MELAMBAT
            else -> Status.MELAJU
        }
        if (baru == status) return
        status = baru
        onUbah(baru)
    }
}

/**
 * Mobil di kartu layar utama: rangkaian gambar jadi dari model 3D yang sama (alat/mobil3d/buat_kartu.js), jadi layar utama
 * tidak perlu menyalakan OpenGL. Diam = tampak depan; melaju = berputar ke tampak belakang, lalu roda dan jalan bergerak.
 */
class MobilGambar(context: Context) : View(context) {
    var onStatus: ((Gerak.Status) -> Unit)? = null
    private val gerak = Gerak { onStatus?.invoke(it); jadwalkan() }
    val status get() = gerak.status

    private val utama = Handler(Looper.getMainLooper())
    private val cat = PilihanMobil.cat(context).id
    private val simpanan = LruCache<String, Bitmap>(JALAN + 2)
    private var tampil: Bitmap? = null
    private var putar = 0           // 0 = tampak depan, PUTAR - 1 = tampak belakang
    private var langkah = 0
    private val kotak = RectF()
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val lajuBaru: () -> Unit = { gerak.baca() }
    private val periksa = object : Runnable { override fun run() { gerak.periksa(); utama.postDelayed(this, 2000) } }
    private val bingkai = Runnable { maju() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Laju.pendengar.add(lajuBaru); gerak.baca(); periksa.run()
        if (gerak.status.berjalan) putar = PUTAR - 1 // layar utama dibuka saat mobil sudah jalan: tidak perlu berputar dulu
        muat(nama())
    }

    override fun onDetachedFromWindow() {
        Laju.pendengar.remove(lajuBaru); utama.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) jadwalkan() else utama.removeCallbacks(bingkai)
    }

    private fun nama() = if (putar == PUTAR - 1 && gerak.status.berjalan) "jalan${langkah % JALAN}" else "putar$putar"

    private fun jadwalkan(jeda: Long = 0) {
        utama.removeCallbacks(bingkai)
        if (isAttachedToWindow) utama.postDelayed(bingkai, jeda)
    }

    private fun maju() {
        if (!isShown) return
        val jalan = gerak.status.berjalan
        val jeda = when {
            jalan && putar < PUTAR - 1 -> { putar++; 70L }
            !jalan && putar > 0 -> { putar--; 70L }
            jalan -> { langkah++; (130 - (Laju.sekarang() ?: 0f) * 2.5f).toLong().coerceIn(55L, 130L) }
            else -> 0L
        }
        muat(nama())
        if (jeda > 0) jadwalkan(jeda)
    }

    private fun muat(n: String) {
        simpanan.get(n)?.let { tampil = it; invalidate(); return }
        PEMBACA.execute {
            val b = try { context.assets.open("mobil3d/kartu/$cat-$n.webp").use { BitmapFactory.decodeStream(it) } }
                catch (t: Throwable) { Log.w("AutoHub", "MOBIL3D gambar $n: $t"); null } ?: return@execute
            utama.post { simpanan.put(n, b); if (n == nama()) { tampil = b; invalidate() } }
        }
    }

    override fun onDraw(c: Canvas) {
        val b = tampil ?: return
        val k = min(width / b.width.toFloat(), height / b.height.toFloat())
        val w = b.width * k; val h = b.height * k
        kotak.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        c.drawBitmap(b, null, kotak, p)
    }

    private companion object {
        const val PUTAR = 12; const val JALAN = 9
        val PEMBACA = Executors.newSingleThreadExecutor { r -> Thread(r, "mobil-gambar").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    }
}
