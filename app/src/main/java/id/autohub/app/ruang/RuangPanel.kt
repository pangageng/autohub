package id.autohub.app.ruang

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.text.TextUtils
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import id.autohub.app.hub.DriveCover
import id.autohub.app.hub.HomeTheme
import id.autohub.app.hub.PhoneApps
import id.autohub.app.hub.Ucapkan
import id.autohub.app.mirror.DriveSafeApps
import id.autohub.app.mirror.MirrorController
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.abs

/**
 * Ruang Virtual di dalam AutoHub: daftar aplikasi di ruang itu, dan aplikasinya terbuka di dalam panel ini.
 * Saat mobil berjalan hanya aplikasi aman (navigasi, telepon, audio) yang tampil, sama dengan aturan Mirroring.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class RuangPanel(
    context: Context,
    private val inCar: Boolean,
    private val mengemudi: () -> Boolean,
    private val onExit: () -> Unit,
    private val onNetflix: () -> Unit,
    private val onSetelan: () -> Unit,
    private val pesan: (String) -> Unit,
    private val onJoystick: () -> Unit,
    /** Tinggi tombol Android Auto di tepi atas; gambar game diletakkan di bawahnya. */
    private val batasAtas: () -> Int = { 0 },
    private val onPermainan: () -> Unit = {},
) : LinearLayout(context), SurfaceHolder.Callback {
    /** Sentuhan, permukaan, dan pemeriksaan: harus cepat. Perintah lama (am, pm, ADB) punya benang sendiri. */
    private val cepat = Executors.newSingleThreadExecutor()
    private var lama = Executors.newSingleThreadExecutor()

    /** SurfaceView, bukan TextureView: gambar dari ruang langsung ke layar, tanpa menggambar ulang seluruh AutoHub tiap bingkai. */
    private val layar = SurfaceView(context)
    private val beranda = LinearLayout(context).apply { orientation = VERTICAL; isClickable = true }
    private val kisi = GridView(context)  // semua aplikasi
    private val info = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER; isClickable = true }
    private val penutup = DriveCover(context) { a -> aksiPenutup(a) }
    /** Ikon aplikasi yang sedang dibuka, sampai aplikasinya benar-benar tampil. */
    private val memuat = ImageView(context).apply { setBackgroundColor(0xFF181A2C.toInt()); scaleType = ImageView.ScaleType.CENTER; visibility = GONE; isClickable = true }
    private val pilihan = PilihanAplikasi(context, onBuka = { k -> bukaPaket(k.paket) }, onTutup = { k -> tutup(k) }, onLuar = { tutupPilihan() }).apply { visibility = GONE }
    private val menu = FrameLayout(context).apply { visibility = GONE; setOnClickListener { visibility = GONE } }
    private val gambar = HashMap<String, Bitmap>()  // tampilan terakhir tiap aplikasi, untuk kotak pindah aplikasi

    private var permukaan: Surface? = null
    private var lebarGambar = 0       // ukuran gambar SurfaceView; bisa berbeda dari ukuran tampilnya
    private var tinggiGambar = 0
    @Volatile private var cocok = false                // layar virtual sudah tergambar di permukaan ini
    @Volatile private var terpasangDi: Surface? = null
    private val pindah = TextView(context).apply {
        visibility = GONE; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setBackgroundColor(0xF2181A2C.toInt()); setOnClickListener { pasang(rebut = true) }
    }
    private val wadah = FrameLayout(context)
    private val barisNav = BarisNav(context) { permainan }
    /** Tampil hanya bersama kotak izin: sebagian HP menolak ketukan yang diteruskan di sana, jadi izinnya ditekan di HP. */
    private val tombolIzin = TextView(context).apply {
        visibility = GONE; text = "Izin tidak bisa ditekan?\nKetuk di sini, lalu atur di layar HP"
        textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(dp(16), dp(10), dp(16), dp(10))
        background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xFF2F80ED.toInt()) }
        setOnClickListener {
            val nama = aplikasi.firstOrNull { it.componentName.packageName == paketDibuka }?.label ?: "aplikasi"
            bukaIzin(nama, paketDibuka)
        }
    }
    @Volatile private var ruang = -1
    private var aplikasi: List<LauncherActivityInfo> = emptyList()
    private var terbuka = false       // aplikasi sedang ditampilkan (bukan kisi)
    private var aman = false          // semua aplikasi yang terlihat boleh tampil saat mobil jalan
    private var paketDibuka = ""
    private var komponenDibuka = ""
    private var terakhirTerlihat: List<String> = emptyList()
    private var kembaliPada = 0L      // kapan tombol Kembali terakhir ditekan
    private var dariAplikasi = false  // kotak pindah aplikasi dibuka saat aplikasi tampil
    private var pernahTampil = false  // aplikasi yang diluncurkan sudah pernah terlihat
    private var kosong = 0            // berapa kali berturut-turut layar virtual tidak berisi aplikasi
    private var kosongSejak = 0L
    private var dibukaPada = 0L
    @Volatile private var peluncuran = 0 // nomor peluncuran terakhir; hasil pemeriksaan sebelum itu diabaikan
    private var meluncurkan = false
    private var memeriksa = false
    private var sentuhGagal = false
    @Volatile private var keyboardBoleh = true
    private var dilepas = false
    private var menungguIzin = false
    private var putusPada = listOf<Long>()
    private var tokoTutup = -60_000L
    private var izinTampil = false
    // Harus di atas init: mulai() dipanggil dari sana
    private var percobaan = 0
    private var sibuk = false
    private var mulaiPada = 0L
    private var diulang = false       // peluncuran ini sudah percobaan kedua

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.BLACK)
        layar.holder.addCallback(this)
        layar.setOnTouchListener { _, e -> sentuh(e); true }
        kisi.apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(104)
            verticalSpacing = dp(16)
            setPadding(dp(16), dp(20), dp(16), dp(16))
            setBackgroundColor(0xFF181A2C.toInt())
            setOnItemClickListener { _, _, i, _ -> if (menambah) dariHp.getOrNull(i)?.let { tambah(it) } else aplikasi.getOrNull(i)?.let { buka(it) } }
        }
        info.setBackgroundColor(0xFF181A2C.toInt())
        info.setPadding(dp(32), dp(16), dp(32), dp(16))
        pilihan.isClickable = true
        addView(wadah.apply {
            // Urutan = lapisan: penutup selalu di atas aplikasi, menu paling atas
            for (v in listOf(layar, memuat, pindah, penutup, beranda, kisi, pilihan, info, menu)) addView(v, FrameLayout.LayoutParams(-1, -1))
            addView(tombolIzin, indexOfChild(penutup), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(12), dp(12), 0, 0) })
            // HP diputar atau layar mobil berganti ukuran
            addOnLayoutChangeListener { _, l, t, r, b, l0, t0, r0, b0 -> if (r - l != r0 - l0 || b - t != b0 - t0) post { if (!dilepas) pasang() } }
        }, LayoutParams(-1, 0, 1f))
        // Baris bawah seperti HP: kotak, beranda, kembali; titik tiga kecil di sudut
        addView(barisNav.apply {
            setBackgroundColor(Color.BLACK)
            addView(TombolNav(context, TombolNav.Jenis.JOYSTICK) { menu.visibility = GONE; onJoystick() }, LayoutParams(dp(44), -1))
            addView(TombolNav(context, TombolNav.Jenis.KOTAK) { tampilPilihan() }, LayoutParams(0, -1, 1f))
            addView(TombolNav(context, TombolNav.Jenis.BERANDA) { menu.visibility = GONE; tampilBeranda() }, LayoutParams(0, -1, 1f))
            addView(TombolNav(context, TombolNav.Jenis.KEMBALI) { if (!back() && info.visibility == VISIBLE) onExit() }, LayoutParams(0, -1, 1f))
            addView(TombolNav(context, TombolNav.Jenis.MENU) { tampilMenu() }, LayoutParams(dp(44), -1))
        }, LayoutParams(-1, dp(if (inCar) 36 else 46)))
        mulai()
    }

    // ---------------- menyalakan ruang ----------------

    private fun mulai() {
        menungguIzin = false
        if (sibuk) { lama.shutdownNow(); lama = Executors.newSingleThreadExecutor() } // yang lama masih macet: ditinggalkan
        val nomor = ++percobaan
        awasi("Menyalakan Ruang Virtual…", 45)
        jalankan(lama) {
            try {
                RuangLink.pastikanJalan(context.applicationContext, nyalakan = true)
                val u = Ruang.nomor(context)
                if (nomor != percobaan) return@jalankan
                if (u == null) post { perkenalan() } else masuk(u)
            } catch (t: Throwable) {
                if (nomor != percobaan) return@jalankan
                gagal(t.message ?: t.toString())
                if (RuangLink.server == null) post { menungguIzin = true; removeCallbacks(detak); post(detak) }
            }
        }
    }

    /** Selama menunggu: langkah dan lamanya terlihat, dan setelah [batas] detik selalu ada penjelasan serta tombol. */
    private fun awasi(judul: String, batas: Int) {
        val nomor = percobaan
        val mulai = SystemClock.uptimeMillis()
        mulaiPada = mulai
        RuangLink.langkah = ""
        tampilInfo(judul)
        val teks = info.getChildAt(0) as TextView
        sibuk = true
        postDelayed(object : Runnable {
            override fun run() {
                if (dilepas || nomor != percobaan || teks.parent !== info || info.visibility != VISIBLE) { if (nomor == percobaan) sibuk = false; return }
                val detik = (SystemClock.uptimeMillis() - mulai) / 1000
                if (detik >= batas) {
                    // Pekerjaannya tetap boleh selesai; bila berhasil, Ruang Virtual terbuka sendiri
                    gagal("Ruang Virtual belum menyala setelah $detik detik.\nTerhenti di: ${RuangLink.langkah.ifEmpty { "menunggu HP" }}.\n\n" +
                        "Ketuk Coba lagi. Bila tetap terhenti di sini, mulai ulang HP. Aplikasi dan login di Ruang Virtual tetap tersimpan.")
                    return
                }
                if (detik >= 6 && batas < 60 && info.childCount == 1) // lebih lama dari biasanya: bisa diulang tanpa menunggu
                    info.addView(tombol("Ulangi sekarang") { mulai() }, LayoutParams(-2, dp(56)).apply { topMargin = dp(20) })
                teks.text = if (detik < 3) judul else "$judul\n\n${RuangLink.langkah}\n$detik detik"
                postDelayed(this, 1000)
            }
        }, 1000)
    }

    private fun perkenalan() {
        if (inCar) { tampilInfo("Ruang Virtual belum dibuat. Buka AutoHub di HP, lalu ketuk ikon Ruang Virtual di sana."); return }
        val pembuka = if (Ruang.tersimpan(context) > 0) "Ruang yang dulu dibuat sudah tidak ada di HP ini, jadi perlu dibuat baru dan login Google lagi.\n\n" else ""
        tampilInfo(pembuka + "Ruang Virtual adalah tempat terpisah di HP ini dengan Play Store dan akun Google sendiri. " +
            "Aplikasi yang diunduh di sana tersimpan di ruang itu dan terbuka di dalam layar AutoHub.\n\n" +
            "Netflix tetap memakai Netflix AutoHub, karena Android menghitamkan gambar aplikasi Netflix di layar virtual.",
            "Buat Ruang Virtual") {
            awasi("Membuat Ruang Virtual, sekitar satu menit…", 240)
            jalankan(lama) {
                try { masuk(Ruang.siapkan(context)) } catch (t: Throwable) { gagal(t.message ?: t.toString()) }
            }
        }
    }

    /** Di benang lama. */
    private fun masuk(u: Int) {
        Ruang.lengkapi(context, u)
        ruang = u
        RuangLink.pengguna = u
        Log.i("AutoHub", "RUANG siap dalam ${SystemClock.uptimeMillis() - mulaiPada} ms")
        post { if (!dilepas) { info.visibility = GONE; tampilBeranda(); if (!kerjakanPermintaan()) lanjutkanAplikasi(); removeCallbacks(detak); post(detak) } }
    }

    /** Dipanggil sebelum layar HP dibuat ulang, supaya aplikasi yang sedang dipakai tampil lagi, bukan layar muka ruang. */
    fun ingatUntukLanjut() {
        // Bisa dibuat ulang dua kali berturut-turut, sebelum aplikasinya sempat dibuka lagi: ingatan yang lama dipertahankan
        if (terbuka) lanjut = terakhirTerlihat.firstOrNull() ?: paketDibuka
        else if (info.visibility != VISIBLE || !perluLanjut()) lanjut = ""
        lanjutPada = SystemClock.uptimeMillis()
    }

    /** Dari layar utama AutoHub, dikerjakan setelah ruang siap: "buka:paket", "tambah:paket", "lihat:alamat" (web di Chrome ruang, market:// di Play Store ruang), atau [DAFTAR_HP]. */
    var permintaan: String? = null

    private fun kerjakanPermintaan(): Boolean {
        val p = permintaan ?: return false
        permintaan = null
        Log.i("AutoHub", "RUANG permintaan " + if (p.startsWith("lihat:")) "lihat" else p)
        if (p == DAFTAR_HP) { tampilTambah(); return true }
        if (p.startsWith("lihat:")) {
            val url = p.removePrefix("lihat:"); val pembuka = Ruang.pembuka(url)
            if (pembuka == null || aplikasi.none { it.componentName.packageName == pembuka }) { pesan("Alamat ini tidak bisa dibuka di Ruang Virtual"); return true }
            alamat = url; bukaPaket(pembuka); alamat = null
            return true
        }
        val paket = p.substringAfter(':'); val buka = p.startsWith("buka:")
        if (aplikasi.any { it.componentName.packageName == paket }) {
            if (buka) bukaPaket(paket) else pesan("${PhoneApps.label(context, paket)} sudah ada di Ruang Virtual")
            return true
        }
        val a = try { context.getSystemService(LauncherApps::class.java).getActivityList(paket, Process.myUserHandle()).firstOrNull() } catch (t: Throwable) { null }
        if (a == null) pesan("Aplikasi tidak ditemukan di HP") else tambah(a, langsungBuka = buka)
        return true
    }

    private fun lanjutkanAplikasi() {
        val paket = lanjut
        if (inCar || !perluLanjut()) return
        lanjut = null
        if (paket.isNullOrEmpty()) return
        Log.i("AutoHub", "RUANG layar HP dibuat ulang, dilanjutkan ke $paket")
        bukaPaket(paket)
    }

    private fun gagal(s: String) {
        Log.w("AutoHub", "RUANG gagal: $s")
        post {
            if (!inCar && s.contains("belum dipasangkan")) {
                tampilInfo("AutoHub belum dipasangkan dengan Wireless debugging. Ketuk tombol di bawah, lalu ikuti langkah 2.", "Buka langkah pemasangan") {
                    bukaLangkahPemasangan(context)
                }
            } else if (!inCar && s.contains("butuh Wi-Fi")) {
                tampilInfo(s, "Buka Wi-Fi", { bukaSetelan(android.provider.Settings.ACTION_WIFI_SETTINGS) }, "Coba lagi") { mulai() }
            } else if (!inCar && s.contains("Debug nirkabel")) {
                tampilInfo(s, "Buka Opsi pengembang", { bukaSetelan(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) }, "Coba lagi") { mulai() }
            } else tampilInfo(s, "Coba lagi") { mulai() }
        }
    }

    /** Kembali dari Setelan HP: langsung dicoba lagi, tanpa menekan apa pun. */
    private var dariSetelan = false
    private fun bukaSetelan(aksi: String) {
        try {
            context.startActivity(android.content.Intent(aksi).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            dariSetelan = true
        } catch (t: Throwable) { pesan("Setelan HP tidak bisa dibuka") }
    }

    private fun tampilInfo(teks: String, tombol: String? = null, aksi: () -> Unit = {}, tombol2: String, aksi2: () -> Unit) {
        tampilInfo(teks, tombol, aksi)
        info.addView(tombol(tombol2, aksi2), LayoutParams(-2, dp(56)).apply { topMargin = dp(8) })
    }

    private fun tampilInfo(teks: String, tombol: String? = null, aksi: () -> Unit = {}) {
        fokusHp(true)
        info.removeAllViews()
        info.addView(TextView(context).apply { text = teks; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER })
        if (tombol != null) info.addView(tombol(tombol, aksi).apply {
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xFF2F80ED.toInt()) }
        }, LayoutParams(-2, dp(56)).apply { topMargin = dp(20) })
        info.visibility = VISIBLE
    }

    // ---------------- layar virtual ----------------

    /**
     * Menampilkan layar virtual di panel ini. HP dan mobil memakai satu layar virtual, jadi hanya satu yang menampilkannya;
     * [rebut] = ambil alih dari yang lain. Bila ukuran gambarnya belum cocok, SurfaceView disesuaikan dulu lalu dipanggil lagi.
     */
    private fun pasang(rebut: Boolean = false) {
        val s = permukaan ?: return
        if (ruang < 0 || !(terbuka || pilihan.visibility == VISIBLE) || !isShown || windowVisibility != VISIBLE) return
        if (RuangLink.diMirroring) return   // sedang tampil di AutoHub Mirroring multi-sentuh
        val w = wadah.width; val h = wadah.height; val dpi = resources.displayMetrics.densityDpi
        val bw = lebarGambar; val bh = tinggiGambar
        if (w <= 0 || h <= 0 || bw <= 0 || bh <= 0) return
        val lain = pemilik
        if (lain != null && lain !== this && !rebut) { perbaruiPindah(); return }
        pemilik = this
        perbaruiPindah()
        val tujuan = if (meluncurkan) komponenDibuka else ""
        val atas = ruangAtas()
        val hp = DisplayMetrics()
        @Suppress("DEPRECATION")
        context.applicationContext.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(hp)
        jalankan(cepat) {
            if (pemilik == null && !dilepas) pemilik = this // baru dilepas saat kembali ke Beranda
            if (!s.isValid || pemilik !== this) return@jalankan
            val ada = RuangLink.idLayar >= 0
            // Juga sebelum layarnya ada: game yang dibuka pertama kali setelah ruang menyala harus langsung mendapat ukuran HP
            val (lw, lh, ld, g) = RuangLink.ukuran(w, h, dpi, tujuan, ruang, hp, atas)
            val tetap = g == 1
            if (tetap != ukuranTetap) post { ukuranTetap = tetap; aturGambar(lw, lh); laporPermainan() }
            if (lw != bw || lh != bh) { post { aturGambar(lw, lh) }; return@jalankan }
            if (cocok && lw == RuangLink.lebar && lh == RuangLink.tinggi && s === terpasangDi) return@jalankan
            var r = if (ada) RuangLink.permukaan(s, lw, lh, ld) else "GAGAL"
            if (!r.startsWith("OK")) { // belum ada, atau hilang (mis. HP menutup AutoHub di latar): dibuat baru
                r = RuangLink.buat(s, lw, lh, ld)
                RuangLink.idLayar = if (r.startsWith("OK ")) r.removePrefix("OK ").toInt() else -1
            }
            Log.i("AutoHub", "RUANG layar ${lw}x$lh dpi=$ld id=${RuangLink.idLayar}: $r panel=${w}x$h")
            if (!r.startsWith("OK")) gagal("Layar virtual ditolak HP ini.\n$r")
            else { terpasangDi = s; cocok = true; RuangLink.keyboard(keyboardBoleh) }
        }
    }

    /** Yang tampil mengunci ukurannya sendiri (game), juga bila kebetulan sama dengan ukuran panel. */
    @Volatile private var ukuranTetap = false

    /** Gambar [w]x[h] ditampilkan utuh di tengah panel, dikecilkan atau dibesarkan bila perlu. */
    private fun aturGambar(w: Int, h: Int) {
        if (dilepas || wadah.width <= 0 || wadah.height <= 0) return
        val sama = w == wadah.width && h == wadah.height
        val atas = if (w < h || (sama && !ukuranTetap)) 0 else ruangAtas() // gambar tegak di tengah tidak sampai ke sudut tombol
        val pas = sama && atas == 0
        val sisa = wadah.height - atas
        val skala = minOf(wadah.width.toFloat() / w, sisa.toFloat() / h)
        val t = (h * skala).toInt()
        // Di tengah seluruh layar bila cukup, selain itu tepat di bawah tombol Android Auto
        val jarak = maxOf((wadah.height - t) / 2, atas)
        val baru = if (pas) FrameLayout.LayoutParams(-1, -1)
            else FrameLayout.LayoutParams((w * skala).toInt(), t, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = jarak }
        val lama = layar.layoutParams as FrameLayout.LayoutParams
        if (lama.width != baru.width || lama.height != baru.height || lama.topMargin != baru.topMargin || lama.gravity != baru.gravity) {
            layar.layoutParams = baru
            if (!pas) Log.i("AutoHub", "RUANG gambar ${baru.width}x$t mulai dari $jarak, tombol Android Auto setinggi $atas")
        }
        layar.holder.setFixedSize(w, h)
    }

    /** Batas yang tidak masuk akal (lebih dari seperlima layar) diabaikan supaya game tidak menjadi kecil. */
    private fun ruangAtas() = if (!inCar) 0 else batasAtas().let { if (it in 1..wadah.height / 5) it else 0 }

    /** Android Auto baru memberi tahu letak tombolnya. */
    fun batasBerubah() { if (permainan) aturGambar(lebarGambar, tinggiGambar) }

    /**
     * Game sedang dimainkan di layar mobil dan gambarnya sampai ke sudut tombol: tombol disembunyikan atau dikunci.
     * Gambar tegak di layar mendatar tidak termasuk, sudutnya kosong.
     */
    val permainan get() = inCar && game && lebarGambar > 0 && (lebarGambar > tinggiGambar || wadah.height > wadah.width) && ruang >= 0 && info.visibility != VISIBLE && pilihan.visibility != VISIBLE && !(mengemudi() && !aman)

    private var permainanLalu = false
    private fun laporPermainan() {
        val p = permainan
        if (p == permainanLalu) return
        permainanLalu = p
        Log.i("AutoHub", "RUANG permainan=$p")
        barisNav.segarkan(); onPermainan()
    }

    fun nyalakanBaris() = barisNav.nyalakan()

    /** Yang tampil adalah game atau aplikasi yang ukurannya dipertahankan. */
    val game get() = terbuka && (ukuranTetap || lebarGambar != wadah.width || tinggiGambar != wadah.height)

    /** Aplikasi sedang tampil di layar lain: dijelaskan di sini, dan satu ketukan memindahkannya. */
    private fun perbaruiPindah() {
        val lain = pemilik
        val tampil = lain != null && lain !== this && terbuka
        if (tampil) pindah.text = "Aplikasi ini sedang tampil di ${if (lain?.inCar == true) "layar mobil" else "layar HP"}.\nKetuk untuk menampilkannya di sini."
        if (tampil != (pindah.visibility == VISIBLE)) pindah.visibility = if (tampil) VISIBLE else GONE
    }

    override fun surfaceCreated(h: SurfaceHolder) {}
    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
        permukaan = h.surface; lebarGambar = w; tinggiGambar = hgt; cocok = false
        pasang()
        laporPermainan()
    }
    override fun surfaceDestroyed(h: SurfaceHolder) {
        permukaan = null
        try { cepat.execute { lepasPermukaan() } } catch (_: RejectedExecutionException) { Thread { lepasPermukaan() }.start() }
    }

    /** Aplikasi berhenti menggambar tapi tidak ditutup, seperti saat pindah aplikasi di HP. */
    private fun lepasPermukaan() {
        if (pemilik !== this) return
        pemilik = null
        cocok = false
        if (RuangLink.idLayar >= 0) RuangLink.permukaan(null, 0, 0, 0)
    }

    /** Panel di HP baru tampil lagi setelah aplikasi lain dipakai: fokus keyboard disegarkan pada ketukan berikutnya. */
    @Volatile private var fokusUlang = false

    /** Jari turun lalu dibatalkan supaya layar ruang menjadi layar utama, baru fokusnya disegarkan. */
    private fun siapkanKeyboard(turun: MotionEvent) {
        val perlu = if (inCar) RuangLink.perluFokus() else fokusUlang
        fokusUlang = false
        if (!perlu) return
        for (aksi in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL)) {
            val e = MotionEvent.obtain(turun).apply { action = aksi }
            RuangLink.sentuh(e, true); e.recycle()
        }
        FokusRuang.segarkan(context, RuangLink.idLayar)
    }

    private var jariTurun = false
    private fun sentuh(e: MotionEvent) {
        if (!terbuka || pemilik !== this || (inCar && mengemudi() && !aman)) {
            // Jari yang sudah terlanjur turun dibatalkan, supaya tidak tersangkut di aplikasinya
            if (jariTurun) {
                jariTurun = false
                val batal = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                jalankan(cepat) { RuangLink.sentuh(batal, false); batal.recycle() }
            }
            return
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> jariTurun = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!jariTurun) return; jariTurun = false }
            else -> if (!jariTurun) return
        }
        val salin = MotionEvent.obtain(e)
        // Gambar yang dikecilkan: titik di layar dihitung balik ke titik di gambar
        if (layar.width > 0 && layar.height > 0 && (layar.width != lebarGambar || layar.height != tinggiGambar))
            salin.transform(Matrix().apply { setScale(lebarGambar.toFloat() / layar.width, tinggiGambar.toFloat() / layar.height) })
        val e0 = e.eventTime
        val permainan = game
        val menekanTerus = salin.actionMasked == MotionEvent.ACTION_DOWN && ketukanSiaSia(salin.x, salin.y)
        jalankan(cepat) {
            val turun = salin.actionMasked == MotionEvent.ACTION_DOWN
            if (menekanTerus) Log.i("AutoHub", "RUANG ketukan berulang, dipulihkan: " + RuangLink.pulihkan())
            if (turun && !permainan) siapkanKeyboard(salin)
            val r = RuangLink.sentuh(salin, turun)
            if (turun) Log.i("AutoHub", "RUANG sentuhan diteruskan: $r (${SystemClock.uptimeMillis() - e0} ms)")
            salin.recycle()
            if (turun && r.contains(RuangServer.TANPA_LAYAR)) post { tampilBeranda() }
            else if (turun && r.contains(RuangLink.TIDAK_MENJAWAB)) post { pesan("Ruang Virtual belum menjawab, sedang disambungkan lagi…") }
            else if (turun && !r.startsWith("OK true") && !sentuhGagal) {
                sentuhGagal = true
                Log.w("AutoHub", "RUANG sentuh: $r")
                post { pesan("Sentuhan ditolak HP. Di Opsi pengembang, nyalakan \"USB debugging (Security settings)\"") }
            }
        }
    }

    /** Tombol yang sama diketuk 3 kali dalam 4 detik: mungkin aplikasinya tidak merespons. Paling sering sekali per 5 detik. */
    private val ketukan = ArrayDeque<Triple<Float, Float, Long>>()
    private var pulihTerakhir = 0L
    private fun ketukanSiaSia(x: Float, y: Float): Boolean {
        val kini = SystemClock.uptimeMillis()
        ketukan.removeAll { kini - it.third > 4000 || abs(it.first - x) > lebarGambar * 0.06f || abs(it.second - y) > lebarGambar * 0.06f }
        ketukan += Triple(x, y, kini)
        if (ketukan.size < 3 || kini - pulihTerakhir < 5000) return false
        pulihTerakhir = kini
        return true
    }

    // ---------------- ketukan panjang untuk kemudi game ----------------

    private val pilihanGame = context.getSharedPreferences("ruang_game", Context.MODE_PRIVATE)
    /** Diingat per game. */
    private var panjang: Boolean
        get() = pilihanGame.getBoolean(paketDibuka, false)
        set(v) { pilihanGame.edit().putBoolean(paketDibuka, v).apply(); if (!v) jariTahan.lepasSemua() }
    private val jariTahan = JariTahan { e -> jalankan(cepat) { RuangLink.sentuh(e, false); e.recycle() } }

    /** Titik dalam koordinat [induk]. false = bukan di gambar game, ditangani seperti ketukan biasa. */
    fun ketukPanjang(induk: View, x: Float, y: Float): Boolean {
        if (!inCar || !terbuka || pemilik !== this || (mengemudi() && !aman) || !panjang) return false
        if (menu.visibility == VISIBLE || pilihan.visibility == VISIBLE || memuat.visibility == VISIBLE || layar.width <= 0) return false
        val a = IntArray(2).also { layar.getLocationInWindow(it) }; val b = IntArray(2).also { induk.getLocationInWindow(it) }
        val lx = x - (a[0] - b[0]); val ly = y - (a[1] - b[1])
        if (lx < 0 || ly < 0 || lx >= layar.width || ly >= layar.height) return false
        if (tombolIzin.visibility == VISIBLE) return false
        val skala = lebarGambar.toFloat() / layar.width
        jariTahan.ketuk(lx * skala, ly * skala, dp(60) * skala)
        return true
    }

    fun geserPanjang(dx: Float, dy: Float): Boolean {
        if (!terbuka || !panjang || layar.width <= 0) return false
        val skala = lebarGambar.toFloat() / layar.width
        return jariTahan.geser(dx * skala, dy * skala)
    }

    /** Uji otomatis. */
    fun panjangUji(nyala: Boolean) { panjang = nyala }

    // ---------------- daftar aplikasi ----------------

    private fun tampilBeranda() {
        if (ruang < 0) return
        potret()
        terbuka = false
        izinTampil = false; tombolIzin.visibility = GONE
        jariTahan.lepasSemua()
        pilihan.visibility = GONE
        // Seperti menekan Beranda di HP: video berhenti, musik di latar tetap jalan, aplikasinya tidak ditutup
        jalankan(cepat) { lepasPermukaan() }
        fokusHp(true)
        val la = context.getSystemService(LauncherApps::class.java)
        val pemilikRuang = la.profiles.firstOrNull { it.hashCode() == ruang }
        menambah = false
        aplikasi = (try { pemilikRuang?.let { la.getActivityList(null, it) } } catch (t: Throwable) { Log.w("AutoHub", "RUANG daftar: $t"); null })
            ?.sortedWith(compareBy({ it.componentName.packageName != "com.android.vending" }, { it.label.toString().lowercase() })) ?: emptyList()
        Log.i("AutoHub", "RUANG beranda ${aplikasi.size} aplikasi")
        kisi.adapter = isiKisi(aplikasi)
        kisi.visibility = GONE
        susunBeranda()
        beranda.visibility = VISIBLE
        periksaAkun()
        perbaruiPenutup()
        laporPermainan()
    }

    private var belumMasuk = false

    private fun masukTertutup() {
        val u = ruang
        jalankan(lama) {
            if (Ruang.adaAkun(u) == false) {
                Log.i("AutoHub", "RUANG halaman masuk tertutup sebelum selesai")
                post { if (!dilepas && terbuka) pesan("Halaman masuk tertutup karena layanan Google sedang disiapkan. Ketuk Sign in sekali lagi") }
            } else periksaAkun()
        }
    }

    /** Selama ruang belum punya akun Google, layar mukanya menampilkan tombol untuk masuk. */
    private fun periksaAkun() {
        val u = ruang
        jalankan(lama) {
            val ada = Ruang.adaAkun(u)
            Log.i("AutoHub", "RUANG akun Google=$ada")
            post {
                val belum = ada == false
                if (dilepas || belum == belumMasuk) return@post
                belumMasuk = belum
                if (!terbuka) susunBeranda()
            }
        }
    }

    /** [tombolTambah]: tombol Tambah setelah aplikasi terakhir. */
    private fun isiKisi(daftar: List<LauncherActivityInfo>, tombolTambah: Boolean = false) = object : BaseAdapter() {
        override fun getCount() = daftar.size + if (tombolTambah) 1 else 0
        override fun getItem(i: Int) = i
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, v: View?, induk: ViewGroup?): View =
            if (i >= daftar.size) tombolBulat("＋", "Tambah", 60) else daftar[i].let { ikon(it.getIcon(0), it.label) }
    }

    // ---------------- menambahkan aplikasi yang sudah ada di HP ----------------

    private var menambah = false
    private var dariHp: List<LauncherActivityInfo> = emptyList()

    private fun tampilTambah() {
        val sudah = aplikasi.map { it.componentName.packageName }.toSet() + setOf(context.packageName, Ruang.NETFLIX)
        dariHp = (try { context.getSystemService(LauncherApps::class.java).getActivityList(null, Process.myUserHandle()) } catch (t: Throwable) { emptyList<LauncherActivityInfo>() })
            .filter { it.componentName.packageName !in sudah }.distinctBy { it.componentName.packageName }.sortedBy { it.label.toString().lowercase() }
        if (dariHp.isEmpty()) { pesan("Semua aplikasi HP sudah ada di Ruang Virtual"); return }
        menambah = true
        kisi.adapter = isiKisi(dariHp)
        kisi.visibility = VISIBLE
        pesan("Ketuk aplikasi HP untuk menambahkannya. Login dan datanya tidak ikut")
    }

    private fun tambah(a: LauncherActivityInfo, langsungBuka: Boolean = false) {
        if (inCar && mengemudi()) { pesan("Tambahkan aplikasi saat mobil berhenti"); return }
        val u = ruang; val paket = a.componentName.packageName
        pesan("Menambahkan ${a.label}…")
        jalankan(lama) {
            val salah = Ruang.tambahDariHp(u, paket)
            // Sebagian aplikasi bawaan (mis. Setelan) terpasang tetapi tidak boleh dibuka dari profil ini
            var tampil = false
            if (salah == null) for (i in 0..4) { tampil = Ruang.ada(context, paket); if (tampil) break; Thread.sleep(400) }
            post {
                if (dilepas) return@post
                if (salah != null) { pesan("${a.label} tidak bisa ditambahkan: $salah"); return@post }
                if (!tampil) {
                    Log.w("AutoHub", "RUANG $paket tidak bisa dipakai di ruang")
                    pesan("${a.label} hanya bisa dibuka langsung di HP, tidak di Ruang Virtual"); return@post
                }
                pesan("${a.label} sudah ditambahkan ke Ruang Virtual. Bila perlu, login lagi di sana")
                if (!terbuka) tampilBeranda()
                if (langsungBuka && !terbuka) bukaPaket(paket)
            }
        }
    }

    /** Uji otomatis. */
    fun tambahUji(paket: String) { tampilTambah(); dariHp.firstOrNull { it.componentName.packageName == paket }?.let { tambah(it) } ?: Log.w("AutoHub", "RUANG $paket tidak ada di daftar HP") }

    private fun ikon(gambar: Drawable?, nama: CharSequence, ukuran: Int = 60) = LinearLayout(context).apply {
        orientation = VERTICAL; gravity = Gravity.CENTER
        addView(ImageView(context).apply { setImageDrawable(gambar) }, LayoutParams(dp(ukuran), dp(ukuran)))
        addView(TextView(context).apply {
            text = nama; textSize = 14f; gravity = Gravity.CENTER; maxLines = 1; setTextColor(Color.WHITE)
            ellipsize = TextUtils.TruncateAt.END; setPadding(dp(4), dp(6), dp(4), 0)
        })
    }

    /** Layar utama ruang, seperti HP: jam, aplikasi yang diunduh sendiri, dok di bawah. Sisanya di "Semua aplikasi". */
    private fun susunBeranda() {
        beranda.removeAllViews()
        beranda.background = HomeTheme.background(context)
        val pendek = height in 1..dp(560)
        beranda.addView(TextClock(context).apply {
            format24Hour = "HH:mm"; format12Hour = "HH:mm"; textSize = if (pendek) 40f else 64f; setTextColor(Color.WHITE)
            gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }, LayoutParams(-1, -2).apply { topMargin = dp(if (pendek) 10 else 40) })
        beranda.addView(TextClock(context).apply {
            format24Hour = "EEEE, d MMMM"; format12Hour = "EEEE, d MMMM"; textSize = 16f; setTextColor(0xDDFFFFFF.toInt())
            textLocale = Locale("id", "ID"); gravity = Gravity.CENTER
        }, LayoutParams(-1, -2))
        if (belumMasuk) beranda.addView(LinearLayout(context).apply {
            orientation = VERTICAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(if (pendek) 8 else 20), dp(16), 0)
            addView(tombol("Masuk akun Google") { if (inCar && mengemudi()) pesan("Masuk akun saat mobil berhenti") else bukaPaket(TOKO) }.apply {
                background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xFF2F80ED.toInt()) }
            }, LayoutParams(-2, dp(48)))
            addView(TextView(context).apply {
                text = "Ketuk Sign in di Play Store. Cukup sekali, untuk semua aplikasi di ruang ini"; textSize = 13f
                setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
            })
        }, LayoutParams(-1, -2))
        val dok = DOK.mapNotNull { p -> aplikasi.firstOrNull { it.componentName.packageName == p } }
        val unduhan = aplikasi.filter { it !in dok && it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
        if (unduhan.isEmpty()) beranda.addView(TextView(context).apply {
            text = "Unduh aplikasi dari Play Store, atau ketuk Tambah untuk memakai aplikasi yang sudah ada di HP"
            textSize = 15f; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(dp(24), dp(16), dp(24), 0)
        }, LayoutParams(-1, -2))
        beranda.addView(GridView(context).apply {
            numColumns = GridView.AUTO_FIT; columnWidth = dp(84); verticalSpacing = dp(14); stretchMode = GridView.STRETCH_SPACING_UNIFORM
            isVerticalScrollBarEnabled = false; setPadding(dp(16), dp(if (pendek) 12 else 32), dp(16), 0)
            adapter = isiKisi(unduhan, tombolTambah = true)
            setOnItemClickListener { _, _, i, _ -> if (i >= unduhan.size) tampilTambah() else buka(unduhan[i]) }
        }, LayoutParams(-1, 0, 1f))
        beranda.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER; setPadding(dp(8), dp(10), dp(8), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(0x40FFFFFF) }
            for (a in dok) addView(ikon(a.getIcon(0), a.label, 50).apply { setOnClickListener { buka(a) } }, LayoutParams(dp(78), -2))
            addView(tombolBulat("⋯", "Semua", 50).apply { setOnClickListener { tampilSemua() } }, LayoutParams(dp(78), -2))
        }, LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; setMargins(0, dp(8), 0, dp(10)) })
    }

    private fun tombolBulat(tanda: String, nama: String, ukuran: Int) = LinearLayout(context).apply {
        orientation = VERTICAL; gravity = Gravity.CENTER
        addView(TextView(context).apply {
            text = tanda; textSize = 26f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; includeFontPadding = false
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x55000000) }
        }, LayoutParams(dp(ukuran), dp(ukuran)))
        addView(TextView(context).apply { text = nama; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
    }

    private fun tampilSemua() { menambah = false; kisi.adapter = isiKisi(aplikasi); kisi.visibility = VISIBLE; kisi.setSelection(0) }

    /** Dipakai uji otomatis. */
    fun bukaPaket(paket: String) = aplikasi.firstOrNull { it.componentName.packageName == paket }?.let { buka(it) }
        ?: Log.w("AutoHub", "RUANG $paket tidak ada di ruang")

    private fun buka(a: LauncherActivityInfo, ulang: Boolean = false) { buka(a.componentName, a.label, a.getIcon(0), ulang) }

    /** Uji otomatis: aplikasi uji tidak punya ikon di daftar. */
    fun bukaUji(k: ComponentName) { buka(k, k.className, null, false) }

    private var alamat: String? = null  // untuk pembukaan berikutnya: halaman yang dituju, bukan halaman awal aplikasinya

    private fun buka(komponen: ComponentName, nama: CharSequence, ikon: Drawable?, ulang: Boolean) {
        val tujuan = alamat
        if (ruang < 0) { Log.i("AutoHub", "RUANG masih menyambung, $nama belum dibuka"); return }
        val paket = komponen.packageName
        if (paket == Ruang.NETFLIX) { onNetflix(); return }
        RuangLink.paketTerakhir = paket
        if (inCar && mengemudi() && !DriveSafeApps.isSafe(context, paket)) { pesan("$nama tersedia saat mobil berhenti"); return }
        terbuka = true
        aman = false
        kosong = 0
        tergantikanSejak = 0L
        tugasSaatToko = emptySet()
        keluarDariToko = false
        pernahTampil = false
        diulang = ulang
        meluncurkan = true
        if (!suaraDiminta) musikLain = context.applicationContext.getSystemService(AudioManager::class.java).isMusicActive
        dibukaPada = SystemClock.uptimeMillis()
        val nomor = ++peluncuran
        paketDibuka = paket
        komponenDibuka = komponen.flattenToString()
        kembaliPada = 0
        beranda.visibility = GONE; kisi.visibility = GONE; pilihan.visibility = GONE
        memuat.setImageDrawable(ikon); memuat.visibility = VISIBLE
        cocok = false
        pasang(rebut = true)
        fokusHp(false)
        perbaruiPenutup()
        jalankan(lama) {
            // Layar virtual dipasang dulu dengan ukuran akhirnya, karena game mengunci ukuran yang ia temui saat dibuka
            val batas = SystemClock.uptimeMillis() + 1500
            do { try { cepat.submit {}.get() } catch (_: Exception) { break }; if (cocok) break; Thread.sleep(20) } while (SystemClock.uptimeMillis() < batas)
            if (nomor != peluncuran) return@jalankan // sudah ada permintaan yang lebih baru
            val id = RuangLink.idLayar
            val r = if (id < 0) "GAGAL layar virtual belum ada" else if (tujuan != null) Ruang.lihat(ruang, id, tujuan)
                else if (RuangLink.majukan(paket)) "OK halaman masuk akun dilanjutkan" else Ruang.buka(ruang, id, komponen.flattenToString())
            Log.i("AutoHub", "RUANG buka $paket: " + if (tujuan != null) r.take(12) else r)
            post {
                if (nomor != peluncuran) return@post
                meluncurkan = false
                if (r.startsWith("GAGAL") || r.contains("Error") || r.contains("Exception")) {
                    // Masih dipasang pembaruannya oleh sistem: periksa() mencoba lagi
                    if (paket == TOKO && SystemClock.uptimeMillis() - tokoTutup < 25_000 && RuangLink.server != null) return@post
                    pesan("$nama tidak bisa dibuka"); tampilBeranda()
                }
            }
        }
    }

    /** true bila Kembali dipakai di dalam ruang; false bila panel boleh ditutup. */
    fun back(): Boolean {
        if (menu.visibility == VISIBLE) { menu.visibility = GONE; return true }
        if (pilihan.visibility == VISIBLE) { tutupPilihan(); return true }
        if (!terbuka) { if (kisi.visibility == VISIBLE) { if (menambah) tampilSemua() else kisi.visibility = GONE; return true }; return false }
        if (inCar && mengemudi() && !aman) { tampilBeranda(); return true }
        kembaliPada = SystemClock.uptimeMillis()
        jalankan(cepat) { RuangLink.tombol(KeyEvent.KEYCODE_BACK) }
        return true
    }

    // ---------------- remote dari HP ----------------

    /** Aplikasi sedang tampil, jadi remote mengirim tombol ke aplikasinya; selain itu remote memilih ikon di layar ruang. */
    val remoteKeAplikasi: Boolean get() = terbuka && menu.visibility != VISIBLE && pilihan.visibility != VISIBLE
    private val terkunci get() = inCar && mengemudi() && !aman
    fun remoteTombol(vararg kode: Int) { if (!terkunci) jalankan(cepat) { kode.forEach { RuangLink.tombol(it) } } }
    /** Kendali suara tetap boleh saat mobil berjalan, sama seperti tombol di penutup layar. */
    fun remoteMedia(a: String) { if (a == "play" || a == "prev" || a == "next") aksiPenutup(a) }
    fun remoteTulis(teks: String, enter: Boolean, selesai: (Boolean) -> Unit) = jalankan(lama) {
        val r = if (teks.isEmpty()) "OK" else Ruang.ketik(RuangLink.idLayar, teks)
        val ok = r.startsWith("OK")
        if (ok && enter) RuangLink.tombol(KeyEvent.KEYCODE_ENTER)
        Log.i("AutoHub", "REMOTE teks ke aplikasi Ruang: ${teks.length} huruf ok=$ok")
        post { selesai(ok) }
    }

    // ---------------- pindah aplikasi dan menu ----------------

    private fun potret() {
        if (!terbuka || memuat.visibility == VISIBLE || penutup.visibility == VISIBLE) return
        val paket = terakhirTerlihat.firstOrNull() ?: return
        if (permukaan?.isValid != true || layar.width < 3 || layar.height < 3) return
        try {
            val b = Bitmap.createBitmap(layar.width / 3, layar.height / 3, Bitmap.Config.ARGB_8888)
            PixelCopy.request(layar, b, { hasil ->
                if (hasil != PixelCopy.SUCCESS) return@request
                gambar[paket] = b
                if (!dilepas && pilihan.visibility == VISIBLE) isiPilihan()
            }, Handler(Looper.getMainLooper()))
        } catch (t: Throwable) { Log.w("AutoHub", "RUANG potret: $t") }
    }

    private fun tampilPilihan() {
        if (ruang < 0 || info.visibility == VISIBLE) return
        if (pilihan.visibility == VISIBLE) { tutupPilihan(); return }
        menu.visibility = GONE
        potret()
        dariAplikasi = terbuka
        isiPilihan()
    }

    private fun isiPilihan() = jalankan(cepat) {
        val daftar = RuangLink.tugas() ?: emptyList()
        post {
            if (dilepas) return@post
            val jalan = inCar && mengemudi()
            val kartu = daftar.distinctBy { it.dasar }.mapNotNull { t ->
                val a = aplikasi.firstOrNull { it.componentName.packageName == t.dasar } ?: return@mapNotNull null
                PilihanAplikasi.Kartu(t.dasar, t.id, a.label, a.getIcon(0), if (jalan) null else gambar[t.paket])
            }
            terbuka = false
            fokusHp(true)
            pilihan.visibility = VISIBLE
            pilihan.isi(kartu, layar.width, layar.height)
            perbaruiPenutup()
            Log.i("AutoHub", "RUANG pilihan ${kartu.map { it.paket }}")
        }
    }

    private fun tutup(k: PilihanAplikasi.Kartu) {
        gambar.remove(k.paket)
        if (k.paket == terakhirTerlihat.firstOrNull()) dariAplikasi = false
        if (k.paket == paketDibuka) paketDibuka = "" // sengaja ditutup: tidak dibuka lagi sendiri
        jalankan(cepat) { RuangLink.tutupTugas(k.tugas) }
        isiPilihan()
    }

    private fun tutupPilihan() {
        if (!dariAplikasi) { tampilBeranda(); return }
        pilihan.visibility = GONE
        terbuka = true
        aman = false
        fokusHp(false)
        perbaruiPenutup()
    }

    private fun tampilMenu() {
        if (menu.visibility == VISIBLE) { menu.visibility = GONE; return }
        menu.removeAllViews()
        val isi = LinearLayout(context).apply {
            orientation = VERTICAL; setPadding(0, dp(6), 0, dp(6))
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xF2222B36.toInt()) }
        }
        fun baris(t: String, aksi: () -> Unit) = isi.addView(TextView(context).apply {
            text = t; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(20), 0)
            setOnClickListener { menu.visibility = GONE; aksi() }
        }, LayoutParams(-1, dp(52)))
        val paket = paketDibuka
        val a = aplikasi.firstOrNull { it.componentName.packageName == paket }
        if (a != null && !izinTampil && (terbuka || dariAplikasi)) baris("🔐   Izin ${a.label} (di layar HP)") { bukaIzin(a.label, paket) }
        if (terbuka && inCar) baris(if (panjang) "🏎   Ketukan panjang: nyala" else "🏎   Ketukan panjang (kemudi, gas)") {
            panjang = !panjang
            pesan(if (panjang) "Ketuk = tombol game ditahan sebentar. Ketuk berulang di tempat yang sama untuk terus menahan" else "Ketukan kembali biasa")
        }
        if (terbuka) baris("🎤   Ketik dengan suara") { dengarkan() }
        baris("⚙️   Setelan") { onSetelan() }
        baris("⌂   Keluar ke AutoHub") { onExit() }
        menu.addView(isi, FrameLayout.LayoutParams(dp(250), -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(8), dp(8)) })
        menu.visibility = VISIBLE
    }

    /**
     * Aplikasi di layar virtual bisa tidak mendapat suara mikrofon, jadi AutoHub yang mendengarkan dengan izinnya sendiri,
     * lalu teksnya diberikan ke aplikasi.
     */
    private fun dengarkan() {
        if (inCar && mengemudi()) { pesan("Ketik dengan suara tersedia saat mobil berhenti"); return }
        pesan("Silakan bicara…")
        Ucapkan.dengar(context, object : Ucapkan.Hasil {
            override fun selesai(teks: String) { if (!dilepas) { pesan("\"$teks\""); tulisUcapan(teks) } }
            override fun gagal(pesan: String) { if (!dilepas) this@RuangPanel.pesan(pesan) }
        })
    }

    fun tulisUcapan(teks: String) {
        val u = ruang; val toko = terakhirTerlihat.firstOrNull() == TOKO
        jalankan(lama) { Log.i("AutoHub", "RUANG ucapan toko=$toko: " + Ruang.tulis(u, RuangLink.idLayar, teks, toko)) }
    }

    /** Sebagian HP menolak ketukan yang diteruskan di kotak izin. Perlindungan itu dibiarkan; izinnya diatur langsung di HP. */
    private fun bukaIzin(nama: CharSequence, paket: String) {
        if (inCar && mengemudi()) { pesan("Atur izin saat mobil berhenti"); return }
        val u = ruang
        jalankan(lama) {
            val r = Ruang.bukaIzinDiHp(u, paket)
            Log.i("AutoHub", "RUANG izin $paket: $r")
            val ok = r.startsWith("OK") && !r.contains("Error") && !r.contains("Exception")
            post { pesan(if (ok) "Buka kunci layar HP, lalu atur izin $nama di sana" else "Halaman izin $nama tidak bisa dibuka di HP") }
        }
    }

    // ---------------- pemeriksaan berkala ----------------

    private val detak = object : Runnable {
        override fun run() {
            if (dilepas) return
            // Izin shell menyala belakangan (mis. dinyalakan dari HP): lanjut sendiri tanpa menunggu "Coba lagi"
            if (menungguIzin && RuangLink.server != null) mulai()
            if (isShown && windowVisibility == VISIBLE && ruang >= 0) {
                if (pemilik == null && terbuka && !RuangLink.diMirroring) pasang() // panel di layar lain sudah selesai memakainya
                perbaruiPindah()
                periksa()
            }
            aturSuara()
            laporPermainan()
            postDelayed(this, if ((inCar && mengemudi()) || memuat.visibility == VISIBLE) 300 else 1000)
        }
    }

    /** Aplikasi apa yang sedang terlihat: menentukan penutup, Netflix, dan kembali ke daftar bila semua sudah ditutup. */
    private var tergantikanSejak = 0L
    private var tugasSaatToko = emptySet<Int>() // tugas yang ada ketika Play Store terakhir terlihat
    private var keluarDariToko = false          // pengguna sudah berpindah dari Play Store ke aplikasi lain
    private fun periksa() {
        if (memeriksa) return
        memeriksa = true
        val nomor = peluncuran
        val sedangMeluncur = meluncurkan
        jalankan(cepat) {
            val putus = RuangLink.server == null
            RuangLink.cobaLagi()
            val mulaiCek = SystemClock.uptimeMillis()
            val semua = RuangLink.tugas()
            val daftar = semua?.filter { it.terlihat }?.map { it.paket }
            val lamaCek = SystemClock.uptimeMillis() - mulaiCek
            if (lamaCek > 150) Log.w("AutoHub", "RUANG pemeriksaan lambat: $lamaCek ms")
            post {
                memeriksa = false
                if (dilepas || info.visibility == VISIBLE) return@post
                if (putus) { // dinyalakan lagi sendiri; bila gagal, mulai() menampilkan sebabnya
                    ruang = -1; terbuka = false; pilihan.visibility = GONE
                    // Jangan berputar terus bila HP selalu mematikannya
                    val kini = SystemClock.uptimeMillis()
                    putusPada = (putusPada + kini).filter { kini - it < 120_000 }
                    if (putusPada.size <= 3) mulai()
                    else gagal("HP ini terus menghentikan izin shell AutoHub. Aplikasi dan login di Ruang Virtual tetap tersimpan.\nPeriksa di Opsi pengembang: Debug nirkabel dan \"USB debugging (Security settings)\" menyala, lalu coba lagi.")
                    return@post
                }
                if (!terbuka || nomor != peluncuran) return@post
                val amanBaru = !daftar.isNullOrEmpty() && daftar.all { DriveSafeApps.isSafe(context, it) }
                if (amanBaru != aman || (daftar != null && daftar != terakhirTerlihat)) { aman = amanBaru; Log.i("AutoHub", "RUANG terlihat $daftar aman=$aman") }
                perbaruiPenutup()
                // Game dan aplikasi biasa butuh ukuran berbeda: disesuaikan dengan yang sedang tampil
                if (daftar != null && !meluncurkan) pasang()
                // Di ruang yang baru dibuat, layanan Google bisa memulai ulang dirinya sekali dan ikut menutup halaman masuk
                if (belumMasuk && daftar != null && TOKO in daftar && daftar.none { it == LAYANAN_GOOGLE } &&
                    LAYANAN_GOOGLE in terakhirTerlihat && SystemClock.uptimeMillis() - kembaliPada > 3000) masukTertutup()
                if (daftar != null) terakhirTerlihat = daftar
                if (daftar != null && Ruang.NETFLIX in daftar) { alihkanNetflix(); return@post }
                kosong = if (daftar != null && daftar.isEmpty() && !sedangMeluncur) kosong + 1 else 0
                if (kosong == 1) kosongSejak = SystemClock.uptimeMillis()
                if (!daftar.isNullOrEmpty()) pernahTampil = true
                val kotakIzin = daftar?.firstOrNull() in KOTAK_IZIN
                if (kotakIzin != izinTampil) { izinTampil = kotakIzin; tombolIzin.visibility = if (kotakIzin) VISIBLE else GONE }
                val lamaBuka = SystemClock.uptimeMillis() - dibukaPada
                if ((daftar != null && (paketDibuka in daftar || semua.orEmpty().any { it.terlihat && it.dasar == paketDibuka }) && lamaBuka > 600) || lamaBuka > 10_000) memuat.visibility = GONE
                // Kosong setelah Kembali = aplikasinya ditutup. Sudah pernah tampil lalu hilang = ditutup
                // sistem atau keluar sendiri. Belum pernah tampil = mungkin baru menyala: tunggu lebih lama.
                val ditutup = kembaliPada > 0 && pernahTampil
                // Play Store ditutup sistem saat memasang pembaruannya sendiri (sering pada pemakaian pertama). Selama itu
                // (beberapa detik) belum bisa dibuka, jadi dicoba ulang sampai 30 detik.
                val kini = SystemClock.uptimeMillis()
                // Diterima sistem tapi tidak pernah muncul (mis. layanan Google di ruang baru dimulai ulang): coba sekali lagi
                if (kosong > 0 && !pernahTampil && !diulang && kembaliPada == 0L && kini - kosongSejak > 4000) {
                    Log.i("AutoHub", "RUANG $paketDibuka tidak muncul, dibuka lagi")
                    aplikasi.firstOrNull { it.componentName.packageName == paketDibuka }?.let { buka(it, ulang = true); return@post }
                }
                // Bila ada aplikasi lain di bawahnya, aplikasi itu yang tampak. Aplikasi yang dibuka dari Play Store tidak
                // terhitung, juga bila Play Store-nya baru berhenti sesudah itu: game yang sedang dipakai tidak boleh tertimpa.
                if (paketDibuka == TOKO && semua != null) {
                    val tampak = semua.firstOrNull { it.terlihat }
                    if (tampak?.dasar == TOKO) { tugasSaatToko = semua.map { it.id }.toSet(); keluarDariToko = false }
                    else if (tampak != null && tugasSaatToko.isNotEmpty() && tampak.paket !in KOTAK_IZIN &&
                        (tampak.id !in tugasSaatToko || semua.any { it.dasar == TOKO })) keluarDariToko = true
                }
                val tergantikan = !keluarDariToko && paketDibuka == TOKO && pernahTampil && kembaliPada == 0L && !semua.isNullOrEmpty() && semua.none { it.dasar == TOKO || it.paket == TOKO } &&
                    daftar.orEmpty().none { it.startsWith("com.google.android.gms") || it.startsWith("com.google.android.gsf") }
                if (!tergantikan) tergantikanSejak = 0L else if (tergantikanSejak == 0L) tergantikanSejak = kini
                val tokoHilang = (kosong > 0 && kini - kosongSejak > 2500) || (tergantikan && kini - tergantikanSejak > 2500)
                // Jeda di antara dua percobaan: sistem perlu waktu, dan pembukaan beruntun membuat ruang macet belasan detik
                if (tokoHilang && !keluarDariToko && kembaliPada == 0L && paketDibuka == TOKO && kini - dibukaPada > 4000) {
                    if (pernahTampil && kini - tokoTutup > 60_000) tokoTutup = kini
                    if (kini - tokoTutup < 30_000) {
                        Log.i("AutoHub", "RUANG Play Store tertutup sendiri, dibuka lagi")
                        bukaPaket(TOKO); return@post
                    }
                }
                if (kosong > 0 && SystemClock.uptimeMillis() - kosongSejak > (if (ditutup) 900 else if (pernahTampil) 4000 else 12_000)) tampilBeranda()
            }
        }
    }

    /** Netflix dibuka dari dalam ruang (mis. tombol Buka di Play Store): gambarnya hitam, jadi pindah ke Netflix AutoHub. */
    private fun alihkanNetflix() {
        val u = ruang
        jalankan(lama) { Ruang.hentikan(u, Ruang.NETFLIX) }
        Log.i("AutoHub", "RUANG Netflix dialihkan")
        tampilBeranda()
        onNetflix()
        pesan("Netflix dibuka lewat AutoHub supaya gambarnya tampil")
    }

    /** Saat mobil berjalan: aplikasi yang bukan navigasi, telepon, atau audio ditutup dan tidak bisa disentuh. */
    fun perbaruiPenutup() {
        val jalan = inCar && mengemudi()
        val tutup = jalan && terbuka && !aman
        if (tutup != (penutup.visibility == VISIBLE)) {
            penutup.visibility = if (tutup) VISIBLE else GONE
            Log.i("AutoHub", "RUANG penutup=$tutup")
        }
        if (keyboardBoleh == jalan) {
            keyboardBoleh = !jalan
            jalankan(cepat) { if (RuangLink.idLayar >= 0) RuangLink.keyboard(!jalan) }
        }
    }

    private fun aksiPenutup(a: String) {
        val kode = when (a) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "prev" -> KeyEvent.KEYCODE_MEDIA_REWIND
            "next" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
            else -> { onExit(); return }
        }
        jalankan(cepat) { RuangLink.tombol(kode) }
    }

    /**
     * Speaker mobil baru menerima suara HP bila ada aplikasi yang memegang fokus suara, dan game sering tidak memintanya.
     * Diminta sekali per pembukaan, dan tidak selama musik lain sedang main (jalur suaranya sudah terbuka).
     */
    private fun aturSuara() {
        if (!inCar) return
        val perlu = terbuka && game && pemilik === this && !dilepas
        if (perlu == suaraDiminta) return
        val am = context.applicationContext.getSystemService(AudioManager::class.java)
        if (perlu) {
            if (musikLain && am.isMusicActive) return
            suaraDiminta = true
            MirrorController.mintaSuara(context.applicationContext)
        } else {
            suaraDiminta = false
            if (!MirrorController.isActive) MirrorController.lepasSuara(context.applicationContext)
        }
    }
    private var suaraDiminta = false
    private var musikLain = false

    // ---------------- lain-lain ----------------

    /**
     * Di HP: selama aplikasi terbuka, jendela AutoHub tidak boleh merebut fokus saat disentuh,
     * karena keyboard milik aplikasi di layar virtual akan langsung menutup.
     */
    private fun fokusHp(boleh: Boolean) {
        val w = (context as? Activity)?.window ?: return
        if (boleh) w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) else w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }

    override fun onVisibilityChanged(v: View, visibility: Int) {
        super.onVisibilityChanged(v, visibility)
        if (v !== this || dilepas) return
        // Panel lain di atasnya (mis. Netflix) butuh keyboard HP
        fokusHp(visibility != VISIBLE || !terbuka)
        if (visibility == VISIBLE) pasang(rebut = inCar) else jalankan(cepat) { lepasPermukaan() }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (dilepas) return
        if (visibility == VISIBLE && dariSetelan) { dariSetelan = false; if (info.visibility == VISIBLE) postDelayed({ if (!dilepas) mulai() }, 1500) }
        if (visibility == VISIBLE) { fokusUlang = true; pasang(rebut = inCar) } else jalankan(cepat) { lepasPermukaan() }
    }

    fun release() {
        if (dilepas) return
        dilepas = true
        Ucapkan.berhenti()
        jariTahan.lepasSemua()
        aturSuara()
        removeCallbacks(detak)
        fokusHp(true)
        jalankan(cepat) { if (!keyboardBoleh && RuangLink.idLayar >= 0) RuangLink.keyboard(true); lepasPermukaan() }
        cepat.shutdown(); lama.shutdown()
    }

    private fun jalankan(di: ExecutorService, kerja: () -> Unit) {
        try { di.execute(kerja) } catch (_: RejectedExecutionException) {}
    }

    private fun tombol(t: String, aksi: () -> Unit) = TextView(context).apply {
        text = t; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(dp(16), 0, dp(16), 0); setOnClickListener { aksi() }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val DAFTAR_HP = "daftar-hp"
        private var lanjut: String? = null
        private var lanjutPada = 0L
        fun perluLanjut() = lanjut != null && SystemClock.uptimeMillis() - lanjutPada < 10_000

        private val KOTAK_IZIN = setOf("com.lbe.security.miui", "com.android.permissioncontroller", "com.google.android.permissioncontroller")
        private const val TOKO = "com.android.vending"
        private const val LAYANAN_GOOGLE = "com.google.android.gms"
        private val DOK = listOf(TOKO, "com.android.chrome", "com.google.android.apps.maps")

        /** Panel yang terakhir memakai layar virtual (HP atau mobil); hanya dia yang boleh melepasnya. */
        @Volatile private var pemilik: RuangPanel? = null
        /** Ruang sedang tampil di layar mobil (Dashboard atau Mirroring multi-sentuh): joystick HP bisa dipakai. */
        fun tampilDiMobil() = RuangLink.idLayar >= 0 && (RuangLink.diMirroring || pemilik?.inCar == true)
        /** Mirroring multi-sentuh mengambil layar virtual; panel yang memakainya berhenti menggambar. */
        fun serahkanKeMirroring() { pemilik?.cocok = false; pemilik = null }
    }
}

/** Membuka halaman langkah pemasangan AutoHub (pairing Wireless debugging) di HP. */
fun bukaLangkahPemasangan(c: Context) {
    try {
        c.startActivity(android.content.Intent(c, id.autohub.app.setup.MainActivity::class.java)
            .putExtra("langkah", 2).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (t: Throwable) { Log.w("AutoHub", "langkah pemasangan gagal dibuka: $t") }
}
