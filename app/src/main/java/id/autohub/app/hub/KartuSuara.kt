package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

/** Keadaan asisten suara. Warna, gambar, dan kalimatnya sengaja jauh berbeda supaya terbaca sekilas. */
enum class KeadaanSuara(val warna: Int, val judul: String) {
    SIAGA(0xFF5B6675.toInt(), "Siaga"),
    MENYIAPKAN(0xFF5B6675.toInt(), "Tunggu sebentar…"),
    MENUNGGU(0xFF8A5CF0.toInt(), "Jalankan?"),
    MENDENGARKAN(0xFF2F80ED.toInt(), "Silakan bicara"),
    MEMPROSES(0xFFE59A1C.toInt(), "Sedang saya proses…"),
    BERHASIL(0xFF27A35A.toInt(), "Baik"),
    GAGAL(0xFFD64545.toInt(), "Belum berhasil"),
}

/** Lingkaran besar, judul, keterangan, dan paling banyak dua tombol. */
@SuppressLint("ViewConstructor")
class KartuSuara(context: Context) : LinearLayout(context) {
    private val bola = Bola(context)
    private val judul = TextView(context).apply { textSize = 28f; setTextColor(Color.WHITE); gravity = Gravity.CENTER }
    private val ket = TextView(context).apply { textSize = 20f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER; maxLines = 3 }
    private val tombol = LinearLayout(context).apply { gravity = Gravity.CENTER }
    var keadaan = KeadaanSuara.SIAGA; private set

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(24), dp(12), dp(24), dp(16))
        addView(bola, LayoutParams(dp(132), dp(132)))
        addView(judul, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        addView(ket, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        addView(tombol, LayoutParams(-1, -2).apply { topMargin = dp(18) })
    }

    fun tampil(k: KeadaanSuara, j: String = k.judul, keterangan: String? = null, vararg aksi: Pair<String, () -> Unit>) {
        if (k != keadaan) Log.i("AutoHub", "SUARA keadaan=$k")
        keadaan = k
        judul.text = j
        ket.text = keterangan ?: ""; ket.visibility = if (keterangan == null) GONE else VISIBLE
        tombol.removeAllViews()
        aksi.forEachIndexed { i, (label, jalan) ->
            tombol.addView(TextView(context).apply {
                text = label; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(dp(32), 0, dp(32), 0)
                background = GradientDrawable().apply { cornerRadius = dp(34).toFloat(); setColor(if (i == 0) 0xFF2D6BE0.toInt() else 0xFF3A4656.toInt()) }
                setOnClickListener { jalan() }
            }, LayoutParams(-2, dp(68)).apply { setMargins(dp(8), 0, dp(8), 0) })
        }
        bola.atur(k)
    }

    fun teks(s: String) { ket.text = s; ket.visibility = VISIBLE }
    fun keras(v: Float) = bola.keras(v)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Bergerak hanya saat mendengarkan (mengikuti suara) dan memproses (titik berjalan). */
    private class Bola(c: Context) : View(c) {
        private val cat = Paint(Paint.ANTI_ALIAS_FLAG)
        private var k = KeadaanSuara.SIAGA
        private var tingkat = 0f
        private var tampak = 0f
        private var langkah = 0
        private val detak = object : Runnable {
            override fun run() {
                langkah++
                if (k == KeadaanSuara.MENDENGARKAN) { tampak += (tingkat - tampak) * 0.5f; tingkat *= 0.8f }
                invalidate()
                if (k == KeadaanSuara.MENDENGARKAN || k == KeadaanSuara.MEMPROSES) postDelayed(this, if (k == KeadaanSuara.MEMPROSES) 300 else 80)
            }
        }
        fun atur(baru: KeadaanSuara) { k = baru; tingkat = 0f; tampak = 0f; removeCallbacks(detak); detak.run() }
        fun keras(v: Float) { tingkat = max(tingkat, v) }
        override fun onDetachedFromWindow() { removeCallbacks(detak); super.onDetachedFromWindow() }

        override fun onDraw(c: Canvas) {
            val x = width / 2f; val y = height / 2f; val r = width * 0.3f; val s = r / 24f
            if (k == KeadaanSuara.MENDENGARKAN) {
                cat.style = Paint.Style.FILL; cat.color = (k.warna and 0xFFFFFF) or 0x55000000
                c.drawCircle(x, y, r * (1.12f + 0.5f * tampak), cat)
            }
            cat.style = Paint.Style.FILL; cat.color = k.warna; c.drawCircle(x, y, r, cat)
            cat.color = Color.WHITE; cat.strokeWidth = 3.4f * s; cat.strokeCap = Paint.Cap.ROUND
            when (k) {
                KeadaanSuara.SIAGA, KeadaanSuara.MENDENGARKAN -> {
                    c.drawRoundRect(x - 4.5f * s, y - 13 * s, x + 4.5f * s, y + 3 * s, 4.5f * s, 4.5f * s, cat)
                    cat.style = Paint.Style.STROKE
                    c.drawArc(x - 9 * s, y - 10 * s, x + 9 * s, y + 8 * s, 0f, 180f, false, cat)
                    c.drawLine(x, y + 8 * s, x, y + 13 * s, cat)
                }
                KeadaanSuara.MENYIAPKAN, KeadaanSuara.MEMPROSES -> for (i in 0..2)
                    c.drawCircle(x + (i - 1) * 10 * s, y, (if (k == KeadaanSuara.MEMPROSES && langkah % 3 == i) 4.6f else 2.6f) * s, cat)
                KeadaanSuara.MENUNGGU -> {
                    cat.textSize = 32 * s; cat.textAlign = Paint.Align.CENTER; cat.isFakeBoldText = true
                    c.drawText("?", x, y + 11.5f * s, cat)
                }
                KeadaanSuara.BERHASIL -> { c.drawLine(x - 10 * s, y + 1 * s, x - 3 * s, y + 8 * s, cat); c.drawLine(x - 3 * s, y + 8 * s, x + 11 * s, y - 8 * s, cat) }
                KeadaanSuara.GAGAL -> { c.drawLine(x, y - 11 * s, x, y + 3 * s, cat); c.drawCircle(x, y + 10 * s, 2.2f * s, cat) }
            }
        }
    }
}
