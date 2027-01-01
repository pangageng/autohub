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
import kotlin.math.roundToInt

/** Kartu kecil di layar utama: mobil 3D dan keadaannya. Diketuk = membuka [MobilPanel]. */
@SuppressLint("ViewConstructor")
class KartuMobil(context: Context, onBuka: () -> Unit) : FrameLayout(context) {
    init {
        val d = resources.displayMetrics.density
        val ket = TextView(context).apply { textSize = 13f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER; maxLines = 1 }
        val mobil = Mobil3D(context, onGagal = { ket.text = "Mobil 3D tidak didukung HP ini" })
        mobil.onStatus = { ket.text = it.label }; ket.text = mobil.status.label
        addView(mobil, LayoutParams(-1, -1).apply { setMargins((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (16 * d).toInt()) })
        addView(ket, LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = (7 * d).toInt() })
        contentDescription = "Mobil 3D"
        setOnClickListener { onBuka() }
    }
}

/**
 * Mobil 3D sepenuh layar. Gerak jalan, melambat, berhenti, dan belok mengikuti data mobil atau GPS HP.
 * Pintu, bagasi, sunroof, dan lampu adalah peragaan: Android Auto tidak memberikan keadaannya ke aplikasi HP,
 * jadi layar ini selalu menuliskannya dan tidak pernah menampilkannya seolah data mobil.
 */
@SuppressLint("ViewConstructor")
class MobilPanel(context: Context, private val diMobil: Boolean) : FrameLayout(context) {
    private val mobil = Mobil3D(context, bisaDiputar = true, onGagal = { status.text = "Mobil 3D tidak didukung HP ini" })
    private val angka = teks(54f).apply { typeface = Typeface.DEFAULT_BOLD }
    private val status = teks(18f)
    private val sumber = teks(13f, 0x99FFFFFF.toInt())
    private val lencana = teks(13f).apply {
        text = "PERAGAAN, bukan keadaan mobil"; setPadding(dp(12), dp(5), dp(12), dp(5)); visibility = GONE
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFFB26A00.toInt()) }
    }
    private val tombol = ArrayList<Pair<TextView, () -> Boolean>>()
    private val laju: () -> Unit = { tulisLaju() }
    private val detak = object : Runnable { override fun run() { tulisLaju(); postDelayed(this, 2000) } }

    init {
        setBackgroundColor(0xFF0B1018.toInt())
        val p = mobil.peragaan
        val tegak = resources.displayMetrics.run { heightPixels > widthPixels }
        val bawah = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), dp(10)) }
        fun baris(vararg t: TextView) = bawah.addView(LinearLayout(context).apply {
            t.forEach { addView(it, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
        })
        val pintu = arrayOf("Depan kiri", "Depan kanan", "Belakang kiri", "Belakang kanan").mapIndexed { i, n ->
            tombol(n, { p.pintu[i] }) { p.pintu[i] = it; if (it) mobil.lihatKe(if (i % 2 == 0) 52f else -52f, 16f) }
        }
        val lain = listOf(
            tombol("Bagasi", { p.bagasi }) { p.bagasi = it; if (it) mobil.lihatKe(150f, 16f) },
            tombol("Sunroof", { p.sunroof }) { p.sunroof = it; if (it) mobil.lihatKe(48f, 34f) },
            tombol("Lampu", { p.lampu }) { p.lampu = it; if (it) mobil.lihatKe(30f, 10f) },
            tombol("Rem", { p.rem }) { p.rem = it; if (it) mobil.lihatKe(150f, 12f) },
            tombol("Sein kiri", { p.seinKiri }) { p.seinKiri = it; if (it) mobil.lihatKe(40f, 12f) },
            tombol("Sein kanan", { p.seinKanan }) { p.seinKanan = it; if (it) mobil.lihatKe(-40f, 12f) },
        )
        bawah.addView(teks(14f, 0xCCFFFFFF.toInt()).apply {
            text = "Peragaan. Android Auto tidak memberi tahu aplikasi HP keadaan pintu, sunroof, dan lampu mobil."
            setPadding(dp(4), 0, dp(4), dp(2))
        })
        if (tegak) { baris(pintu[0], pintu[1]); baris(pintu[2], pintu[3]); baris(lain[0], lain[1], lain[2]); baris(lain[3], lain[4], lain[5]) }
        else { baris(*pintu.toTypedArray(), lain[0]); baris(*lain.drop(1).toTypedArray()) }

        val susun = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val atas = FrameLayout(context)
        atas.addView(mobil, LayoutParams(-1, -1))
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
    }

    private fun berjalan() = mobil.status == Mobil3D.Status.MELAJU || mobil.status == Mobil3D.Status.MELAMBAT

    private fun segarkan() {
        status.text = mobil.status.label
        lencana.visibility = if (mobil.peragaan.ada) VISIBLE else GONE
        tombol.forEach { (t, nyala) ->
            t.background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(if (nyala()) 0xFF2D6BE0.toInt() else 0xFF1E2731.toInt()) }
            t.alpha = if (berjalan()) 0.4f else 1f
        }
    }

    private fun tombol(nama: String, nyala: () -> Boolean, ubah: (Boolean) -> Unit) = teks(15f).apply {
        text = nama; gravity = Gravity.CENTER; maxLines = 1
        setOnClickListener { if (!berjalan()) { ubah(!nyala()); mobil.bangun(); segarkan() } }
        tombol += this to nyala
    }

    private fun bulat(c: PilihanMobil.Cat) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(c.layar)
        val pilih = PilihanMobil.cat(context).id == c.id
        setStroke(dp(if (pilih) 3 else 1), if (pilih) 0xFF5B9BFF.toInt() else 0x66FFFFFF)
    }

    private fun teks(ukuran: Float, warna: Int = Color.WHITE) = TextView(context).apply { textSize = ukuran; setTextColor(warna) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
