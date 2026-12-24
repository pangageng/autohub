package id.autohub.app.ruang

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import id.autohub.app.hub.DriveCover
import id.autohub.app.mirror.DriveSafeApps
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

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
    private val pesan: (String) -> Unit,
) : LinearLayout(context), TextureView.SurfaceTextureListener {
    /** Sentuhan, permukaan, dan pemeriksaan: harus cepat. Perintah lama (am, pm, ADB) punya benang sendiri. */
    private val cepat = Executors.newSingleThreadExecutor()
    private val lama = Executors.newSingleThreadExecutor()

    private val layar = TextureView(context)
    private val kisi = GridView(context)
    private val info = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER; isClickable = true }
    private val penutup = DriveCover(context) { a -> aksiPenutup(a) }
    private val tombolKembali = tombol("◀ Kembali") { back() }
    private val tombolAplikasi = tombol("▦ Aplikasi") { tampilKisi() }

    private var permukaan: Surface? = null
    @Volatile private var ruang = -1
    private var aplikasi: List<LauncherActivityInfo> = emptyList()
    private var terbuka = false       // aplikasi sedang ditampilkan (bukan kisi)
    private var aman = false          // semua aplikasi yang terlihat boleh tampil saat mobil jalan
    private var kosong = 0            // berapa kali berturut-turut layar virtual tidak berisi aplikasi
    private var peluncuran = 0        // nomor peluncuran terakhir; hasil pemeriksaan sebelum itu diabaikan
    private var meluncurkan = false
    private var memeriksa = false
    private var sentuhGagal = false
    @Volatile private var keyboardBoleh = true
    private var dilepas = false

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.BLACK)
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF1B222B.toInt())
            addView(tombol("⌂ AutoHub") { onExit() }, LayoutParams(-2, -1))
            addView(tombolAplikasi, LayoutParams(-2, -1))
            addView(tombolKembali, LayoutParams(-2, -1))
        }, LayoutParams(-1, dp(44)))
        layar.surfaceTextureListener = this
        layar.setOnTouchListener { _, e -> sentuh(e); true }
        kisi.apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(104)
            verticalSpacing = dp(16)
            setPadding(dp(16), dp(20), dp(16), dp(16))
            setBackgroundColor(0xFF181A2C.toInt())
            setOnItemClickListener { _, _, i, _ -> aplikasi.getOrNull(i)?.let { buka(it) } }
        }
        info.setBackgroundColor(0xFF181A2C.toInt())
        info.setPadding(dp(32), dp(16), dp(32), dp(16))
        addView(FrameLayout(context).apply {
            addView(layar); addView(penutup); addView(kisi); addView(info)
        }, LayoutParams(-1, 0, 1f))
        mulai()
    }

    // ---------------- menyalakan ruang ----------------

    private fun mulai() {
        tampilInfo("Menyalakan Ruang Virtual…")
        jalankan(lama) {
            try {
                RuangLink.pastikanJalan(context.applicationContext, nyalakan = true)
                val u = Ruang.nomor()
                if (u == null) post { perkenalan() } else masuk(u)
            } catch (t: Throwable) { gagal(t.message ?: t.toString()) }
        }
    }

    private fun perkenalan() {
        if (inCar) { tampilInfo("Ruang Virtual belum dibuat. Buka AutoHub di HP, lalu ketuk ikon Ruang Virtual di sana."); return }
        tampilInfo("Ruang Virtual adalah tempat terpisah di HP ini dengan Play Store dan akun Google sendiri. " +
            "Aplikasi yang diunduh di sana tersimpan di ruang itu dan terbuka di dalam layar AutoHub.\n\n" +
            "Netflix tetap memakai Netflix AutoHub, karena Android menghitamkan gambar aplikasi Netflix di layar virtual.",
            "Buat Ruang Virtual") {
            tampilInfo("Membuat Ruang Virtual, sekitar satu menit…")
            jalankan(lama) {
                var catatan = ""
                val u = try { Ruang.siapkan { catatan = it } } catch (t: Throwable) { catatan = t.toString(); null }
                if (u != null) masuk(u) else gagal(catatan)
            }
        }
    }

    /** Di benang lama. */
    private fun masuk(u: Int) {
        Ruang.nyalakan(u)
        ruang = u
        post { if (!dilepas) { info.visibility = GONE; pasang(); tampilKisi(); removeCallbacks(detak); post(detak) } }
    }

    private fun gagal(s: String) {
        Log.w("AutoHub", "RUANG gagal: $s")
        post { tampilInfo(s, "Coba lagi") { mulai() } }
    }

    private fun tampilInfo(teks: String, tombol: String? = null, aksi: () -> Unit = {}) {
        fokusHp(true)
        info.removeAllViews()
        info.addView(TextView(context).apply { text = teks; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER })
        if (tombol != null) info.addView(tombol(tombol, aksi).apply {
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xFF2F80ED.toInt()) }
        }, LayoutParams(-2, dp(56)).apply { topMargin = dp(20) })
        info.visibility = VISIBLE
        info.bringToFront()
        tombolKembali.visibility = GONE; tombolAplikasi.visibility = GONE
    }

    // ---------------- layar virtual ----------------

    private fun pasang() {
        val s = permukaan ?: return
        if (ruang < 0 || !isShown || windowVisibility != VISIBLE) return
        if (RuangLink.diMirroring) return   // sedang tampil di AutoHub Mirroring multi-sentuh
        val w = layar.width; val h = layar.height; val dpi = resources.displayMetrics.densityDpi
        if (w <= 0 || h <= 0) return
        jalankan(cepat) {
            if (!s.isValid) return@jalankan
            pemilik = this
            val r = if (RuangLink.idLayar >= 0) RuangLink.permukaan(s, w, h, dpi)
                else RuangLink.buat(s, w, h, dpi).also { if (it.startsWith("OK ")) RuangLink.idLayar = it.removePrefix("OK ").toInt() }
            Log.i("AutoHub", "RUANG layar ${w}x$h dpi=$dpi id=${RuangLink.idLayar}: $r")
            if (!r.startsWith("OK")) gagal("Layar virtual ditolak HP ini.\n$r") else RuangLink.keyboard(keyboardBoleh)
        }
    }

    override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) { permukaan = Surface(t); pasang() }
    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) = pasang()
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
        val s = permukaan
        permukaan = null
        // Dilepas dari layar virtual dulu, baru dibuang
        val buang = { lepasPermukaan(); s?.release(); t.release() }
        try { cepat.execute(buang) } catch (_: RejectedExecutionException) { Thread(buang).start() }
        return false
    }

    /** Aplikasi berhenti menggambar tapi tidak ditutup, seperti saat pindah aplikasi di HP. */
    private fun lepasPermukaan() {
        if (pemilik !== this) return
        pemilik = null
        if (RuangLink.idLayar >= 0) RuangLink.permukaan(null, 0, 0, 0)
    }

    private fun sentuh(e: MotionEvent) {
        if (!terbuka || (inCar && mengemudi() && !aman)) return
        val salin = MotionEvent.obtain(e)
        jalankan(cepat) {
            val turun = salin.actionMasked == MotionEvent.ACTION_DOWN
            val r = RuangLink.sentuh(salin, turun)
            salin.recycle()
            if (turun && !r.startsWith("OK true") && !sentuhGagal) {
                sentuhGagal = true
                Log.w("AutoHub", "RUANG sentuh: $r")
                post { pesan("Sentuhan ditolak HP. Di Opsi pengembang, nyalakan \"USB debugging (Security settings)\"") }
            }
        }
    }

    // ---------------- daftar aplikasi ----------------

    private fun tampilKisi() {
        if (ruang < 0) return
        terbuka = false
        fokusHp(true)
        val la = context.getSystemService(LauncherApps::class.java)
        val pemilikRuang = la.profiles.firstOrNull { it.hashCode() == ruang }
        aplikasi = (try { pemilikRuang?.let { la.getActivityList(null, it) } } catch (t: Throwable) { Log.w("AutoHub", "RUANG daftar: $t"); null })
            ?.sortedWith(compareBy({ it.componentName.packageName != "com.android.vending" }, { it.label.toString().lowercase() })) ?: emptyList()
        Log.i("AutoHub", "RUANG beranda ${aplikasi.size} aplikasi")
        kisi.adapter = object : BaseAdapter() {
            override fun getCount() = aplikasi.size
            override fun getItem(i: Int) = aplikasi[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, v: View?, induk: ViewGroup?): View = LinearLayout(context).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER
                addView(ImageView(context).apply { setImageDrawable(aplikasi[i].getIcon(0)) }, LayoutParams(dp(60), dp(60)))
                addView(TextView(context).apply {
                    text = aplikasi[i].label; textSize = 14f; gravity = Gravity.CENTER; maxLines = 1; setTextColor(Color.WHITE)
                    ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(4), dp(6), dp(4), 0)
                })
            }
        }
        kisi.visibility = VISIBLE
        kisi.bringToFront()
        tombolKembali.visibility = GONE; tombolAplikasi.visibility = GONE
        perbaruiPenutup()
    }

    /** Dipakai uji otomatis. */
    fun bukaPaket(paket: String) = aplikasi.firstOrNull { it.componentName.packageName == paket }?.let { buka(it) }
        ?: Log.w("AutoHub", "RUANG $paket tidak ada di ruang")

    private fun buka(a: LauncherActivityInfo) {
        val paket = a.componentName.packageName
        if (paket == Ruang.NETFLIX) { onNetflix(); return }
        RuangLink.paketTerakhir = paket
        if (inCar && mengemudi() && !DriveSafeApps.isSafe(context, paket)) { pesan("${a.label} tersedia saat mobil berhenti"); return }
        terbuka = true
        aman = false
        kosong = 0
        meluncurkan = true
        val nomor = ++peluncuran
        kisi.visibility = GONE
        tombolKembali.visibility = VISIBLE; tombolAplikasi.visibility = VISIBLE
        fokusHp(false)
        perbaruiPenutup()
        jalankan(lama) {
            val id = RuangLink.idLayar
            val r = if (id < 0) "GAGAL layar virtual belum ada" else Ruang.buka(ruang, id, a.componentName.flattenToString())
            Log.i("AutoHub", "RUANG buka $paket: $r")
            post {
                if (nomor != peluncuran) return@post
                meluncurkan = false
                if (r.startsWith("GAGAL") || r.contains("Error") || r.contains("Exception")) { pesan("${a.label} tidak bisa dibuka"); tampilKisi() }
            }
        }
    }

    /** true bila Kembali dipakai di dalam ruang; false bila panel boleh ditutup. */
    fun back(): Boolean {
        if (!terbuka) return false
        if (inCar && mengemudi() && !aman) { tampilKisi(); return true }
        jalankan(cepat) { RuangLink.tombol(KeyEvent.KEYCODE_BACK) }
        return true
    }

    // ---------------- pemeriksaan berkala ----------------

    private val detak = object : Runnable {
        override fun run() {
            if (dilepas) return
            if (isShown && windowVisibility == VISIBLE && ruang >= 0) {
                if (pemilik == null && !RuangLink.diMirroring) pasang() // panel di layar lain sudah selesai memakainya
                periksa()
            }
            postDelayed(this, if (inCar && mengemudi()) 300 else 1000)
        }
    }

    /** Aplikasi apa yang sedang terlihat: menentukan penutup, Netflix, dan kembali ke daftar bila semua sudah ditutup. */
    private fun periksa() {
        if (memeriksa) return
        memeriksa = true
        val nomor = peluncuran
        val sedangMeluncur = meluncurkan
        jalankan(cepat) {
            val putus = RuangLink.server == null
            val daftar = RuangLink.tugas()
            post {
                memeriksa = false
                if (dilepas || info.visibility == VISIBLE) return@post
                if (putus) { ruang = -1; gagal("Sambungan Ruang Virtual terputus."); return@post }
                if (!terbuka || nomor != peluncuran) return@post
                val amanBaru = !daftar.isNullOrEmpty() && daftar.all { DriveSafeApps.isSafe(context, it) }
                if (amanBaru != aman) { aman = amanBaru; Log.i("AutoHub", "RUANG terlihat $daftar aman=$aman") }
                perbaruiPenutup()
                if (daftar != null && Ruang.NETFLIX in daftar) { alihkanNetflix(); return@post }
                kosong = if (daftar != null && daftar.isEmpty() && !sedangMeluncur) kosong + 1 else 0
                if (kosong >= 2) tampilKisi()
            }
        }
    }

    /** Netflix dibuka dari dalam ruang (mis. tombol Buka di Play Store): gambarnya hitam, jadi pindah ke Netflix AutoHub. */
    private fun alihkanNetflix() {
        val u = ruang
        jalankan(lama) { Ruang.hentikan(u, Ruang.NETFLIX) }
        Log.i("AutoHub", "RUANG Netflix dialihkan")
        tampilKisi()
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
        if (visibility == VISIBLE) pasang() else jalankan(cepat) { lepasPermukaan() }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (dilepas) return
        if (visibility == VISIBLE) pasang() else jalankan(cepat) { lepasPermukaan() }
    }

    fun release() {
        if (dilepas) return
        dilepas = true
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
        /** Panel yang terakhir memakai layar virtual (HP atau mobil); hanya dia yang boleh melepasnya. */
        @Volatile private var pemilik: RuangPanel? = null
        /** Ruang sedang tampil di layar mobil (Dashboard atau Mirroring multi-sentuh): joystick HP bisa dipakai. */
        fun tampilDiMobil() = RuangLink.idLayar >= 0 && (RuangLink.diMirroring || pemilik?.inCar == true)
        /** Mirroring multi-sentuh mengambil layar virtual; panel yang memakainya berhenti menggambar. */
        fun serahkanKeMirroring() { pemilik = null }
    }
}
