package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import id.autohub.app.ruang.RuangLink
import id.autohub.app.ruang.RuangPanel
import java.util.concurrent.Executors

/**
 * Gambar langsung game Ruang Virtual yang sedang tampil di layar mobil, utuh dan proporsional di layar HP.
 * Pemain menekan tombol game yang ia lihat, seperti bermain di HP.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class GameDiHp(context: Context, private val onSentuh: (MotionEvent) -> Unit, private val onLepas: () -> Unit) : FrameLayout(context), SurfaceHolder.Callback {
    val gambar = SurfaceView(context)
    private val pesan = TextView(context).apply { textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(48, 0, 48, 0) }
    private var antre = Executors.newSingleThreadExecutor()
    private var lebar = 0
    private var tinggi = 0
    private var layar = -1
    private var gagal = false
    private var hasil = ""
    private var dicatat = ""

    init {
        setBackgroundColor(Color.BLACK)
        gambar.visibility = View.GONE
        gambar.holder.addCallback(this)
        gambar.setOnTouchListener { _, e -> onSentuh(e); true }
        addView(gambar, LayoutParams(1, 1, Gravity.CENTER))
        addView(pesan, LayoutParams(-1, -1))
        addOnLayoutChangeListener { _, l, t, r, b, l0, t0, r0, b0 -> if (r - l != r0 - l0 || b - t != b0 - t0) post { sesuaikan(paksa = true) } }
    }

    /** Game bisa berganti ukuran, ditutup, atau mobil mulai berjalan selama joystick terbuka. */
    private val detak = object : Runnable { override fun run() { sesuaikan(); catat(); postDelayed(this, 300) } }

    /** Letak gambar baru pasti setelah HP selesai berputar, jadi dicatat ulang tiap kali berubah. */
    private fun catat() {
        if (hasil.isEmpty() || gambar.visibility != View.VISIBLE) return
        val a = IntArray(2).also { gambar.getLocationOnScreen(it) }
        val s = "${lebar}x$tinggi di ${a[0]} ${a[1]} ${gambar.width} ${gambar.height}: $hasil"
        if (s != dicatat) { dicatat = s; Log.i("AutoHub", "JOYSTICK-RUANG gambar $s") }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (antre.isShutdown) antre = Executors.newSingleThreadExecutor()
        layar = -1; removeCallbacks(detak); post(detak)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(detak)
        super.onDetachedFromWindow() // permukaannya dilepas di sini
        antre.shutdown()
    }

    private fun sesuaikan(paksa: Boolean = false) {
        val alasan = when {
            DriveState.moving -> "Joystick tersedia saat mobil berhenti"
            !RuangPanel.tampilDiMobil() -> "Game belum tampil di layar mobil.\nBuka gamenya di Ruang Virtual pada layar mobil"
            else -> null
        }
        if (alasan != null) {
            if (gambar.visibility == View.VISIBLE) { onLepas(); gambar.visibility = View.GONE }
            pesan.text = alasan; layar = -1
            return
        }
        pesan.text = if (gagal) "Gambar game tidak bisa ditampilkan di HP ini.\nLihat layar mobil, titik sentuhnya tetap sama" else ""
        val w = RuangLink.lebar; val h = RuangLink.tinggi
        if (w <= 0 || h <= 0 || width <= 0 || height <= 0) return
        if (!paksa && gambar.visibility == View.VISIBLE && w == lebar && h == tinggi && layar == RuangLink.idLayar) return
        val ganti = w != lebar || h != tinggi || layar != RuangLink.idLayar
        if (ganti) onLepas() // jari yang menempel menunjuk ke ukuran lama
        lebar = w; tinggi = h; layar = RuangLink.idLayar
        val skala = minOf(width.toFloat() / w, height.toFloat() / h)
        gambar.layoutParams = LayoutParams((w * skala).toInt(), (h * skala).toInt(), Gravity.CENTER)
        gambar.holder.setFixedSize(w, h)
        if (gambar.visibility != View.VISIBLE) gambar.visibility = View.VISIBLE
        else if (ganti && gambar.holder.surface.isValid) cerminkan(gambar.holder)
    }

    private fun cerminkan(p: SurfaceHolder) {
        val s = p.surface; val w = lebar; val h = tinggi
        jalankan {
            val r = RuangLink.cermin(s, w, h)
            post {
                gagal = r != "OK true"; hasil = r; dicatat = ""
            }
        }
    }

    private fun jalankan(k: () -> Unit) { try { antre.execute(k) } catch (_: java.util.concurrent.RejectedExecutionException) {} }

    override fun surfaceCreated(p: SurfaceHolder) {}
    override fun surfaceChanged(p: SurfaceHolder, f: Int, w: Int, h: Int) = cerminkan(p)
    override fun surfaceDestroyed(p: SurfaceHolder) = jalankan { RuangLink.cermin(null, 0, 0) }
}
