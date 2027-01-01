package id.autohub.app.obd

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Data mobil dari alat OBD Bluetooth, tampil di layar mobil dan di HP. */
@SuppressLint("ViewConstructor")
class ObdPanel(context: Context) : LinearLayout(context) {
    private val status = teks(16f, 0xCCFFFFFF.toInt())
    private val tombol = LinearLayout(context)
    private val isi = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(24)) }
    private val kotak = HashMap<Besaran, TextView>()
    private val kolom = if (resources.displayMetrics.run { widthPixels > heightPixels }) 4 else 2
    /** Yang sedang tergambar, supaya layar hanya disusun ulang bila bentuknya berubah. */
    private var bentuk = ""
    private var memilih = false
    private var lihatBodi = false
    private val kabar: () -> Unit = { segarkan() }
    private val detak = object : Runnable { override fun run() { segarkan(); postDelayed(this, 2000) } }

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF0B1018.toInt())
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(10), dp(16), dp(6))
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(teks(22f).apply { text = "🔌  Data OBD"; typeface = Typeface.DEFAULT_BOLD }); addView(status)
            }, LayoutParams(0, -2, 1f))
            addView(tombol)
        }, LayoutParams(-1, -2))
        addView(ScrollView(context).apply { addView(isi) }, LayoutParams(-1, 0, 1f))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Obd.pilihOtomatis(context)
        Obd.pakai(context, this); Obd.pendengar.add(kabar); detak.run()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(detak); Obd.pendengar.remove(kabar); Obd.lepas(this)
        super.onDetachedFromWindow()
    }

    private fun segarkan() {
        val k = Obd.keadaan
        // Izin baru diberikan di HP selama layar ini terbuka
        if (k == Obd.Keadaan.TANPA_IZIN && Obd.diizinkan(context)) { Obd.pilihOtomatis(context); Obd.cobaLagi(context) }
        status.text = Obd.keterangan(context)
        val ada = Besaran.entries.filter { Obd.baca(it) != null || (it in kotak && !memilih && k == Obd.Keadaan.TERSAMBUNG) }
        val daftar = if (memilih || Obd.alamat(context) == null) Obd.terpasang(context) else null
        val kini = "$k|$memilih|${daftar?.map { it.alamat }}|$ada|$lihatBodi|${Obd.bisaCariBodi()}|${if (lihatBodi) "${Obd.bodiKabar}|${Obd.mencariBodi}|${System.identityHashCode(Obd.bodi)}" else ""}"
        if (kini != bentuk) { bentuk = kini; susun(ada, daftar) }
        kotak.forEach { (b, t) ->
            val v = Obd.tulis(b); t.text = v ?: "––"
            t.setTextColor(if (b == Besaran.DAYA && (Obd.baca(b) ?: 0.0) < -0.3) 0xFF5BE38A.toInt() else Color.WHITE)
        }
    }

    private fun susun(ada: List<Besaran>, daftar: List<Obd.Alat>?) {
        tombol.removeAllViews(); isi.removeAllViews(); kotak.clear()
        val k = Obd.keadaan
        if (daftar != null) { susunPilihan(daftar); return }
        if (lihatBodi) { susunBodi(); return }
        if (k == Obd.Keadaan.GAGAL || k == Obd.Keadaan.MOBIL_DIAM) tombol("Coba lagi") { Obd.cobaLagi(context) }
        if (k == Obd.Keadaan.TANPA_IZIN) tombolIzin()
        tombol("Ganti alat") { memilih = true; segarkan() }
        if (Obd.bisaCariBodi()) tombol("Cari data bodi") { lihatBodi = true; Obd.cariBodi(); segarkan() }
        ada.chunked(kolom).forEach { baris ->
            val r = LinearLayout(context)
            baris.forEach { b -> r.addView(petak(b), LayoutParams(0, dp(96), 1f).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) }) }
            repeat(kolom - baris.size) { r.addView(View(context), LayoutParams(0, 1, 1f).apply { setMargins(dp(5), 0, dp(5), 0) }) }
            isi.addView(r)
        }
        if (Besaran.DAYA in ada) catatan("Daya hijau dan minus berarti listrik masuk ke baterai: mengisi atau mengerem.")
        catatan("AutoHub hanya membaca. Tidak ada perintah yang mengubah apa pun di mobil.")
    }

    /** Percobaan: kode dari mobil lain, jadi jawaban mentahnya ikut ditulis dan pengguna yang mencocokkan. */
    private fun susunBodi() {
        tombol("Kembali") { lihatBodi = false; segarkan() }
        if (Obd.bisaCariBodi() && !Obd.mencariBodi) tombol("Baca lagi") { Obd.cariBodi(); segarkan() }
        catatan(Obd.bodiKabar)
        catatan("Buka pintu pengemudi, lalu tekan Baca lagi. Yang berubah menjadi hijau.")
        Obd.bodi.filter { it.hex.isNotEmpty() }.chunked(kolom).forEach { baris ->
            val r = LinearLayout(context)
            baris.forEach { h ->
                val lama = Obd.bodiSebelum[h.alamat + h.kode]
                r.addView(LinearLayout(context).apply {
                    orientation = VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(4), dp(8), dp(4))
                    background = latar(if (!lama.isNullOrEmpty() && lama != h.hex) 0xFF1F7A4D.toInt() else 0xFF1E2731.toInt())
                    addView(teks(13f, 0xAAFFFFFF.toInt()).apply { text = h.label; maxLines = 1 })
                    addView(teks(17f).apply { text = h.arti ?: "tidak dikenal"; maxLines = 2 })
                    addView(teks(11f, 0x88FFFFFF.toInt()).apply { text = "${h.alamat} ${h.kode} = ${h.hex}"; maxLines = 1 })
                }, LayoutParams(0, dp(84), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            repeat(kolom - baris.size) { r.addView(View(context), LayoutParams(0, 1, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }) }
            isi.addView(r)
        }
        catatan("Kode ini dari mobil lain segrup Geely dan belum tentu benar di mobil Anda. AutoHub hanya membaca.")
    }

    private fun susunPilihan(daftar: List<Obd.Alat>) {
        if (Obd.alamat(context) != null) tombol("Batal") { memilih = false; segarkan() }
        if (!Obd.diizinkan(context)) {
            tombolIzin()
            catatan("Di HP: buka AutoHub, lalu izinkan \"Perangkat di sekitar\" saat ditanya.")
            return
        }
        catatan(if (daftar.isEmpty()) "Belum ada alat Bluetooth yang dipasangkan. Di HP: Setelan › Bluetooth, pilih alat OBD, kode biasanya 1234 atau 0000. Lalu kembali ke sini."
            else "Ketuk alat OBD Anda. Belum ada di daftar? Pasangkan dulu di Setelan › Bluetooth HP.")
        daftar.forEach { a ->
            isi.addView(teks(19f).apply {
                text = (if (a.mirip) "🔌  " else "") + a.nama; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), 0, dp(18), 0)
                background = latar(if (a.alamat == Obd.alamat(context)) 0xFF2D6BE0.toInt() else 0xFF1E2731.toInt())
                setOnClickListener { memilih = false; Obd.pilih(context, a); segarkan() }
            }, LayoutParams(-1, dp(58)).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
        }
        if (Obd.alamat(context) != null) isi.addView(teks(17f, 0xFFFF8A80.toInt()).apply {
            text = "Jangan pakai OBD"; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), 0, dp(18), 0)
            setOnClickListener { memilih = false; Obd.pilih(context, null); segarkan() }
        }, LayoutParams(-1, dp(54)))
    }

    private fun petak(b: Besaran) = LinearLayout(context).apply {
        orientation = VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(6), dp(10), dp(6)); background = latar(0xFF1E2731.toInt())
        addView(teks(14f, 0xAAFFFFFF.toInt()).apply { text = b.label; maxLines = 1 })
        addView(teks(25f).apply { typeface = Typeface.DEFAULT_BOLD; maxLines = 1; kotak[b] = this })
    }

    private fun tombolIzin() = (context as? Activity)?.let { a ->
        tombol("Izinkan") { if (android.os.Build.VERSION.SDK_INT >= 31) a.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 7) }
    }

    private fun tombol(nama: String, aksi: () -> Unit) = tombol.addView(teks(16f).apply {
        text = nama; gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0); background = latar(0xFF2D3A48.toInt())
        setOnClickListener { aksi() }
    }, LayoutParams(-2, dp(48)).apply { marginStart = dp(8) })

    private fun catatan(s: String) = isi.addView(teks(15f, 0xAAFFFFFF.toInt()).apply { text = s; setPadding(dp(6), dp(8), dp(6), dp(6)) })
    private fun latar(w: Int) = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(w) }
    private fun teks(ukuran: Float, warna: Int = Color.WHITE) = TextView(context).apply { textSize = ukuran; setTextColor(warna) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
