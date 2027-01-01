package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import id.autohub.app.obd.Obd
import kotlin.math.roundToInt

/** Kartu kecil di layar utama: mobil 3D dan keadaannya. Diketuk = membuka [MobilPanel]. */
@SuppressLint("ViewConstructor")
class KartuMobil(context: Context, onBuka: () -> Unit) : FrameLayout(context) {
    private val tulis: () -> Unit
    init {
        val d = resources.displayMetrics.density
        val ket = TextView(context).apply { textSize = 13f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER; maxLines = 1 }
        val mobil = MobilGambar(context)
        tulis = { ket.text = listOfNotNull(mobil.status.label, Obd.ringkas()).joinToString("  ·  ") }
        mobil.onStatus = { tulis() }; tulis()
        addView(mobil, LayoutParams(-1, -1).apply { setMargins((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (16 * d).toInt()) })
        addView(ket, LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = (7 * d).toInt() })
        contentDescription = "Mobil 3D"
        setOnClickListener { onBuka() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Obd.pendengar.add(tulis); tulis() }
    override fun onDetachedFromWindow() { Obd.pendengar.remove(tulis); super.onDetachedFromWindow() }
}

/**
 * Mobil 3D sepenuh layar. Gerak jalan, melambat, berhenti, dan belok mengikuti data mobil atau GPS HP.
 * Pintu, bagasi, sunroof, dan lampu adalah peragaan: Android Auto tidak memberikan keadaannya ke aplikasi HP,
 * jadi layar ini menuliskannya dan tidak menampilkannya seolah data mobil. Sumber lain bisa mengisi [StatusMobil].
 */
@SuppressLint("ViewConstructor")
class MobilPanel(context: Context, private val diMobil: Boolean, onObd: () -> Unit) : FrameLayout(context) {
    private val mobil = Mobil3D(context, bisaDiputar = true, onGagal = { tanpa3D() })
    private val angka = teks(54f).apply { typeface = Typeface.DEFAULT_BOLD }
    private val status = teks(18f)
    private val sumber = teks(13f, 0x99FFFFFF.toInt())
    private val lencana = teks(13f).apply {
        text = "PERAGAAN, bukan keadaan mobil"; setPadding(dp(12), dp(5), dp(12), dp(5)); visibility = GONE
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFFB26A00.toInt()) }
    }
    private val obd = teks(16f).apply {
        gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0); setOnClickListener { onObd() }
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFF1F7A4D.toInt()) }
    }
    private val tombol = ArrayList<Pair<TextView, Bagian>>()
    private val catatan = teks(14f, 0xCCFFFFFF.toInt())
    private val barisTombol = ArrayList<View>()
    private val wadah = FrameLayout(context)
    private val laju: () -> Unit = { tulisLaju() }
    private val detak = object : Runnable { override fun run() { tulisLaju(); postDelayed(this, 2000) } }

    init {
        setBackgroundColor(0xFF0B1018.toInt())
        val tegak = resources.displayMetrics.run { heightPixels > widthPixels }
        val bawah = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), dp(10)) }
        fun baris(vararg t: TextView) = bawah.addView(LinearLayout(context).apply {
            barisTombol += this
            t.forEach { addView(it, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
        })
        val semua = Bagian.entries.map { b -> tombol(b) }
        bawah.addView(catatan.apply {
            text = "Peragaan. Android Auto tidak memberi tahu aplikasi HP keadaan pintu, sunroof, dan lampu mobil."
            setPadding(dp(4), 0, dp(4), dp(2))
        })
        (if (tegak) listOf(semua.take(2), semua.subList(2, 4), semua.subList(4, 7), semua.drop(7)) else semua.chunked(5)).forEach { baris(*it.toTypedArray()) }

        val susun = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val atas = FrameLayout(context)
        atas.addView(wadah.apply { addView(mobil, LayoutParams(-1, -1)) }, LayoutParams(-1, -1))
        atas.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(angka); addView(status); addView(sumber)
        }, LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(24), dp(10), 0, 0) })
        atas.addView(LinearLayout(context).apply {
            PilihanMobil.CAT.forEach { c ->
                addView(View(context).apply {
                    contentDescription = "Warna ${c.nama}"; tag = c.id; background = bulat(c)
                    setOnClickListener { PilihanMobil.setCat(context, c.id); mobil.warnai(); (parent as LinearLayout).let { l -> for (i in 0 until l.childCount) l.getChildAt(i).background = bulat(PilihanMobil.CAT[i]) } }
                }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) })
            }
        }, LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(14), dp(18), 0) })
        atas.addView(obd, LayoutParams(-2, dp(48), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(72), dp(18), 0) })
        atas.addView(lencana, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(6) })
        susun.addView(atas, LinearLayout.LayoutParams(-1, 0, 1f))
        susun.addView(bawah, LinearLayout.LayoutParams(-1, -2))
        addView(susun, LayoutParams(-1, -1))

        mobil.onStatus = { segarkan() }
        segarkan(); tulisLaju()
    }

    /** Geseran dari layar mobil (yang tidak punya titik awal jari) memutar mobil. */
    fun putar(dx: Float, dy: Float) = mobil.putar(dx, dy)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Laju.pendengar.add(laju); detak.run() }
    override fun onDetachedFromWindow() { Laju.pendengar.remove(laju); removeCallbacks(detak); super.onDetachedFromWindow() }

    private fun tulisLaju() {
        angka.text = Laju.sekarang()?.let { "${it.roundToInt()} km/j" } ?: "––"
        sumber.text = Laju.keterangan(context, diMobil)
        obd.text = (Obd.ringkas() ?: "🔌 Data OBD") + "  ›"
    }

    /** OpenGL tidak tersedia: gerak mobil tetap tampil dari gambar jadi, peragaan disembunyikan. */
    private fun tanpa3D() {
        mobil.visibility = GONE; mobil.peragaan.tutup(); segarkan()
        barisTombol.forEach { it.visibility = GONE }
        catatan.text = "HP ini tidak mendukung mobil 3D penuh, jadi pintu, sunroof, dan lampu tidak bisa diperagakan."
        wadah.addView(MobilGambar(context).apply { onStatus = { this@MobilPanel.status.text = it.label } }, LayoutParams(-1, -1))
    }

    private fun berjalan() = mobil.status.berjalan

    private fun segarkan() {
        status.text = mobil.status.label
        lencana.visibility = if (mobil.peragaan.ada) VISIBLE else GONE
        tombol.forEach { (t, b) ->
            t.background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(if (mobil.aktif(b)) 0xFF2D6BE0.toInt() else 0xFF1E2731.toInt()) }
            t.alpha = if (berjalan() && StatusMobil.nyata(b) == null) 0.4f else 1f
        }
    }

    private fun tombol(b: Bagian) = teks(15f).apply {
        text = b.label; gravity = Gravity.CENTER; maxLines = 1
        setOnClickListener {
            // Bagian yang keadaannya dibaca dari mobil tidak bisa diperagakan
            if (!berjalan() && StatusMobil.nyata(b) == null) {
                mobil.peragaan[b] = !mobil.peragaan[b]
                if (mobil.peragaan[b]) SUDUT.getValue(b).let { (yaw, pitch) -> mobil.lihatKe(yaw, pitch) }
                mobil.bangun(); segarkan()
            }
        }
        tombol += this to b
    }

    private fun bulat(c: PilihanMobil.Cat) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(c.layar)
        val pilih = PilihanMobil.cat(context).id == c.id
        setStroke(dp(if (pilih) 3 else 1), if (pilih) 0xFF5B9BFF.toInt() else 0x66FFFFFF)
    }

    private fun teks(ukuran: Float, warna: Int = Color.WHITE) = TextView(context).apply { textSize = ukuran; setTextColor(warna) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private companion object {
        /** Arah kamera yang memperlihatkan bagian itu. */
        val SUDUT = mapOf(
            Bagian.PINTU_DEPAN_KIRI to (52f to 16f), Bagian.PINTU_DEPAN_KANAN to (-52f to 16f), Bagian.PINTU_BELAKANG_KIRI to (52f to 16f), Bagian.PINTU_BELAKANG_KANAN to (-52f to 16f),
            Bagian.BAGASI to (150f to 16f), Bagian.SUNROOF to (48f to 34f), Bagian.LAMPU to (30f to 10f), Bagian.REM to (150f to 12f), Bagian.SEIN_KIRI to (40f to 12f), Bagian.SEIN_KANAN to (-40f to 12f))
    }
}
