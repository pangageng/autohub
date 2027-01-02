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
        val mobil = MobilGambar(context)
        mobil.onStatus = { ket.text = it.label }; ket.text = mobil.status.label
        addView(mobil, LayoutParams(-1, -1).apply { setMargins((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (16 * d).toInt()) })
        addView(ket, LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = (7 * d).toInt() })
        contentDescription = "Mobil 3D"
        setOnClickListener { onBuka() }
    }
}

/**
 * Mobil 3D sepenuh layar. Gerak jalan, melambat, berhenti, belok, dan guncangan mengikuti data mobil atau sensor HP.
 * Pintu, lampu, kursi, dan bagian lain adalah peragaan: Android Auto tidak memberikan keadaannya ke aplikasi HP,
 * jadi layar ini menuliskannya dan tidak menampilkannya seolah data mobil. Sumber lain bisa mengisi [StatusMobil].
 * Tombolnya melayang tembus pandang di atas mobil dan hilang sendiri; ketuk layar untuk memunculkannya lagi.
 */
@SuppressLint("ViewConstructor")
class MobilPanel(context: Context, private val diMobil: Boolean) : FrameLayout(context) {
    private val mobil = Mobil3D(context, bisaDiputar = true, onKetuk = { if (tampil) sembunyikan() else munculkan() }, onGagal = { tanpa3D() })
    private val angka = teks(54f).apply { typeface = Typeface.DEFAULT_BOLD }
    private val status = teks(18f)
    private val sumber = teks(13f, 0x99FFFFFF.toInt())
    private val lencana = teks(13f).apply {
        text = "PERAGAAN, bukan keadaan mobil"; setPadding(dp(12), dp(5), dp(12), dp(5)); visibility = GONE
        background = latar(0xE6B26A00.toInt(), 14)
    }
    private val catatan = teks(13f, 0xCCFFFFFF.toInt())
    private val wadah = FrameLayout(context)
    private val atas = FrameLayout(context)
    private val kendali = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val barisKelompok = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val barisTombol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var kelompok = Kelompok.PINTU
    /** Menyegarkan tulisan dan warna satu tombol. */
    private val penyegar = ArrayList<() -> Unit>()
    private var ada3D = true
    /** Tombol sedang tampil (atau sedang dimunculkan). */
    private var tampil = true
    private val suara = context.getSystemService(android.media.AudioManager::class.java)
    private val tegak = resources.displayMetrics.run { heightPixels > widthPixels }
    private val laju: () -> Unit = { tulisLaju() }
    private val detak = object : Runnable { override fun run() { tulisLaju(); postDelayed(this, 2000) } }
    private val hilang = Runnable { sembunyikan() }

    init {
        setBackgroundColor(0xFF0B1018.toInt())
        addView(wadah.apply { addView(mobil, LayoutParams(-1, -1)) }, LayoutParams(-1, -1))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(angka); addView(status); addView(sumber)
        }, LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(24), dp(10), 0, 0) })

        atas.addView(LinearLayout(context).apply {
            PilihanMobil.CAT.forEach { c ->
                addView(View(context).apply {
                    contentDescription = "Warna ${c.nama}"; tag = c.id; background = bulat(c)
                    setOnClickListener { PilihanMobil.setCat(context, c.id); mobil.warnai(); munculkan(); (parent as LinearLayout).let { l -> for (i in 0 until l.childCount) l.getChildAt(i).background = bulat(PilihanMobil.CAT[i]) } }
                }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) })
            }
        }, LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        addView(atas, LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(14), dp(18), 0) })

        kendali.setPadding(dp(14), 0, dp(14), dp(8))
        kendali.addView(barisKelompok); kendali.addView(barisTombol); kendali.addView(catatan.apply { setPadding(dp(6), dp(2), dp(6), 0); maxLines = if (tegak) 3 else 1 })
        kendali.addOnLayoutChangeListener { _, _, t, _, b, _, _, _, _ -> if (tampil) mobil.tertutup = (b - t) / height.coerceAtLeast(1).toFloat() }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            addView(lencana, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) }); addView(kendali, LinearLayout.LayoutParams(-1, -2))
        }, LayoutParams(-1, -2, Gravity.BOTTOM))

        mobil.onStatus = { segarkan() }
        pilih(kelompok); tulisLaju()
    }

    /** Geseran dari layar mobil (yang tidak punya titik awal jari) memutar mobil. */
    fun putar(dx: Float, dy: Float) = mobil.putar(dx, dy)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Laju.pendengar.add(laju); detak.run(); munculkan() }
    override fun onDetachedFromWindow() { Laju.pendengar.remove(laju); removeCallbacks(detak); removeCallbacks(hilang); super.onDetachedFromWindow() }

    // ---------------- tombol yang muncul dan hilang sendiri ----------------

    private fun munculkan() {
        removeCallbacks(hilang); postDelayed(hilang, 8000)
        if (tampil) return
        tampil = true; lencana.animate().translationY(0f).setDuration(200).start()
        for (v in listOf(kendali, atas)) { v.visibility = VISIBLE; v.animate().alpha(1f).setDuration(200).withEndAction(null).start() }
        mobil.tertutup = kendali.height / height.coerceAtLeast(1).toFloat()
    }

    private fun sembunyikan() {
        removeCallbacks(hilang)
        if (!ada3D || !tampil) return
        tampil = false; lencana.animate().translationY(kendali.height.toFloat()).setDuration(350).start()   // turun supaya tidak menutupi mobil
        for (v in listOf(kendali, atas)) v.animate().alpha(0f).setDuration(350).withEndAction { v.visibility = INVISIBLE }.start()
        mobil.tertutup = 0f
    }

    private fun tulisLaju() {
        angka.text = Laju.sekarang()?.let { "${it.roundToInt()} km/j" } ?: "––"
        sumber.text = Laju.keterangan(context, diMobil)
        // Tersambung ke mobil dan HP memutar suara: speaker mobil memang sedang berbunyi
        mobil.suaraHp = diMobil && suara.isMusicActive
    }

    /** OpenGL tidak tersedia: gerak mobil tetap tampil dari gambar jadi, peragaan disembunyikan. */
    private fun tanpa3D() {
        ada3D = false; munculkan(); removeCallbacks(hilang)
        mobil.visibility = GONE; mobil.peragaan.tutup(); segarkan()
        barisKelompok.visibility = GONE; barisTombol.visibility = GONE
        catatan.text = "HP ini tidak mendukung mobil 3D penuh, jadi pintu, lampu, dan isi kabin tidak bisa diperagakan."
        wadah.addView(MobilGambar(context).apply { onStatus = { this@MobilPanel.status.text = it.label } }, LayoutParams(-1, -1))
    }

    private fun berjalan() = mobil.status.berjalan

    private fun segarkan() {
        status.text = listOfNotNull(mobil.status.label, mobil.lereng()).joinToString(" · ")
        catatan.text = keterangan(kelompok)
        lencana.visibility = if (mobil.memperagakan) VISIBLE else GONE
        penyegar.forEach { it() }
    }

    private fun pilih(k: Kelompok) {
        kelompok = k; penyegar.clear(); barisKelompok.removeAllViews(); barisTombol.removeAllViews()
        // Layar tegak: dua baris berisi empat, supaya tulisannya tidak terpotong
        Kelompok.entries.chunked(if (tegak) 4 else Kelompok.entries.size).forEach { l -> barisKelompok.addView(LinearLayout(context).apply {
            l.forEach { e -> addView(tombol(14f, e == k, { e.label }, { 1f }, { e == kelompok }, garis = true) { pilih(e) }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
        }, LinearLayout.LayoutParams(-1, -2)) }
        val isi = ArrayList<TextView>()
        for (b in Bagian.entries) if (b.kelompok == k && b !in Bagian.SABUK && b != Bagian.JOK_PENGEMUDI_SANDAR && b != Bagian.JOK_DEPAN_SANDAR) isi += tombol(15f, false, { tulisan(b) }, { if (berjalan() && StatusMobil.nyata(b) == null) .4f else 1f }, { nyala(b) }) { mobil.ketuk(b) }
        if (k == Kelompok.DALAM) isi += tombol(15f, false, { "Tembus pandang" }, { 1f }, { mobil.peragaan.tembus }) { mobil.tembusPandang() }
        if (k == Kelompok.JALAN) Mobil3D.Adegan.entries.forEach { a -> isi += tombol(15f, false, { a.label }, { if (berjalan()) .4f else 1f }, { mobil.adegan == a }) { mobil.ketuk(a) } }
        val lebar = if (tegak) 3 else if (isi.size > 8) (isi.size + 1) / 2 else isi.size
        isi.chunked(lebar).forEach { l -> barisTombol.addView(LinearLayout(context).apply {
            l.forEach { addView(it, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
            repeat(lebar - l.size) { addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }) }
        }) }
        segarkan()
    }

    private fun keterangan(k: Kelompok) = when {
            !ada3D -> catatan.text
            k == Kelompok.JALAN && mobil.peragaan.beban > 0 -> "Perkiraan, bukan ukuran: badan mobil turun sekitar ${mobil.turunMm()} mm di bagian tengah. Mobil tidak memberi tahu beban dan jarak ke tanah."
            else -> when (k) {
            Kelompok.JALAN -> "Nyata saat jalan: laju, rem, belok, guncangan, dan tanjakan (sensor HP, muncul setelah sekitar 1 km). Slip, setir, dan beban di sini peragaan."
            Kelompok.UDARA -> "Peragaan. Arah angin AC, defogger, ventilasi, dan pijat jok belum dibaca dari mobil."
            Kelompok.DALAM -> "Peragaan. Ketuk kursi: duduk dengan sabuk, tanpa sabuk, kosong. Yang nyata di sini hanya speaker saat HP memutar suara. Letak speaker perkiraan."
            Kelompok.JOK -> "Peragaan. Ketuk jok: maju, mundur, rebah, biasa. Posisi jok tidak dibaca dari mobil."
            Kelompok.DAYA -> "Peragaan. Android Auto tidak memberi tahu aplikasi HP keadaan tutup charger dan colokan."
            Kelompok.MESIN -> "Peragaan. Ruang mesin digambar perkiraan. Keadaan kap, wiper, dan grille shutter tidak dibaca dari mobil."
            else -> "Peragaan. Android Auto tidak memberi tahu aplikasi HP keadaan pintu, kunci, kaca, dan lampu mobil."
            }
    }

    private fun nyala(b: Bagian) = when (b) { Bagian.KUNCI -> mobil.kunci() != null; Bagian.KISI_UDARA -> mobil.kisi() != null
        Bagian.SETIR -> mobil.peragaan.setir > 0; Bagian.BEBAN -> mobil.peragaan.beban > 0
        Bagian.JOK_PENGEMUDI_MAJU, Bagian.JOK_DEPAN_MAJU -> mobil.peragaan.jok[if (b == Bagian.JOK_DEPAN_MAJU) 1 else 0] > 0; else -> mobil.aktif(b) }

    private fun tulisan(b: Bagian): String {
        val i = Bagian.KURSI.indexOf(b)
        return when {
            b == Bagian.KUNCI -> when (mobil.kunci()) { null -> "Kunci"; true -> "Terkunci"; else -> "Kunci terbuka" }
            b == Bagian.KISI_UDARA -> "Grille shutter" + when (mobil.kisi()) { null -> ""; true -> ": buka"; else -> ": tutup" }
            b == Bagian.JOK_PENGEMUDI_MAJU || b == Bagian.JOK_DEPAN_MAJU -> b.label + listOf("", ": maju", ": mundur", ": rebah")[mobil.peragaan.jok[if (b == Bagian.JOK_DEPAN_MAJU) 1 else 0]]
            b == Bagian.SETIR -> listOf("Putar setir", "Setir: kiri", "Setir: kanan")[mobil.peragaan.setir]
            b == Bagian.BEBAN -> listOf("Beban", "Beban: 5 orang", "+ isi bagasi")[mobil.peragaan.beban]
            // Arus baterai tidak membedakan AC dan CCS2, jadi data dari mobil tidak menyebut jenis colokannya
            b == Bagian.COLOK_CCS2 && StatusMobil.nyata(b) != null -> "Mengisi"
            b == Bagian.AMBIENT && mobil.aktif(b) -> "Ambient: " + Mobil3D.AMBIEN[mobil.peragaan.ambien].first
            i >= 0 && mobil.aktif(b) -> b.label + if (mobil.aktif(Bagian.SABUK[i])) " ✓ sabuk" else " ✕ sabuk"
            else -> b.label
        }
    }

    private fun tombol(ukuran: Float, pilihan: Boolean, tulis: () -> String, terang: () -> Float, aktif: () -> Boolean, garis: Boolean = false, ketuk: () -> Unit) = teks(ukuran).apply {
        gravity = Gravity.CENTER; maxLines = 1; setPadding(dp(4), 0, dp(4), 0); isSelected = pilihan
        setAutoSizeTextTypeUniformWithConfiguration(10, ukuran.toInt(), 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        setOnClickListener { ketuk(); munculkan(); segarkan() }
        penyegar += {
            val t = tulis(); if (text.toString() != t) text = t
            alpha = terang()
            background = if (garis) latar(if (aktif()) 0x66FFFFFF else 0x29FFFFFF, 22) else latar(if (aktif()) 0xCC2D6BE0.toInt() else 0x8C1B2530.toInt(), 14)
        }
    }

    private fun latar(warna: Int, sudut: Int) = GradientDrawable().apply { cornerRadius = dp(sudut).toFloat(); setColor(warna) }
    private fun bulat(c: PilihanMobil.Cat) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(c.layar)
        val pilih = PilihanMobil.cat(context).id == c.id
        setStroke(dp(if (pilih) 3 else 1), if (pilih) 0xFF5B9BFF.toInt() else 0x66FFFFFF)
    }

    private fun teks(ukuran: Float, warna: Int = Color.WHITE) = TextView(context).apply { textSize = ukuran; setTextColor(warna) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
