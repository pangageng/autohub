package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.location.Location
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.MotionEvent
import android.view.TextureView
import java.lang.ref.SoftReference
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tan

/**
 * Arah belok mobil, dihitung dari perubahan arah GPS. Diisi HubScreen dari bacaan lokasi yang sama dengan spedometer.
 */
object Arah {
    private const val BASI_MS = 2_500L
    private var arah = 0f
    private var pada = 0L
    private var roda = 0f

    fun catat(l: Location) {
        // Saat pelan atau diam, arah GPS berputar sendiri, jadi tidak dipakai
        if (!l.hasBearing() || !l.hasSpeed() || l.speed < 2.5f) { pada = 0; roda = 0f; return }
        val kini = SystemClock.elapsedRealtime()
        val jeda = (kini - pada) / 1000f
        if (pada > 0 && jeda in 0.2f..BASI_MS / 1000f) {
            val beda = ((l.bearing - arah + 540f) % 360f - 180f) * PI.toFloat() / 180f
            // Sudut roda dari jari-jari belokan (jarak sumbu 2,75 m), dibesarkan supaya terlihat; kiri = positif
            roda = (-atan(2.75f * beda / jeda / l.speed) * 2.2f).coerceIn(-0.5f, 0.5f)
        }
        arah = l.bearing; pada = kini
    }

    fun sudutRoda() = if (SystemClock.elapsedRealtime() - pada > BASI_MS) 0f else roda
}

/** Semua yang digambar pada satu saat. */
class KeadaanMobil {
    val pintu = FloatArray(4)           // kiri depan, kanan depan, kiri belakang, kanan belakang; 0 tertutup, 1 terbuka
    var bagasi = 0f; var sunroof = 0f
    var lampu = 0f; var rem = 0f; var seinKiri = 0f; var seinKanan = 0f
    var putaran = 0f; var belok = 0f; var jalan = 0f; var geser = 0f; var angguk = 0f
    var yaw = YAW_DIAM; var pitch = 14f; var malam = 0f
    var cat = floatArrayOf(.60f, .62f, .64f)
    companion object { const val YAW_DIAM = 38f; const val YAW_JALAN = 150f }
}

/**
 * Mobil 3D yang mengikuti mobil sungguhan: melaju, melambat, berhenti, dan belok. Digambar dengan OpenGL ES 3 di utas
 * sendiri, hanya saat ada yang bergerak. Model dan shader dibuat di alat/mobil3d; gagal menyiapkan gambar tidak
 * mengganggu layar utama, hanya [onGagal] yang dipanggil. [hemat] = untuk kartu kecil: pantulan lebih sederhana, gerak
 * 20 gambar per detik, dan baru disiapkan setelah layar utama selesai tampil supaya sambungan ke mobil tidak tertahan.
 */
@SuppressLint("ViewConstructor")
class Mobil3D(context: Context, private val bisaDiputar: Boolean = false, private val hemat: Boolean = false, private val onGagal: () -> Unit = {}) : TextureView(context), TextureView.SurfaceTextureListener {
    /** Yang diketuk pengguna. Keadaan nyata dari [StatusMobil], bila ada, selalu didahulukan. */
    class Peragaan {
        private val nyala = BooleanArray(Bagian.entries.size)
        operator fun get(b: Bagian) = nyala[b.ordinal]
        operator fun set(b: Bagian, v: Boolean) { nyala[b.ordinal] = v }
        fun tutup() = nyala.fill(false)
        /** Ada yang sedang tampil terbuka atau menyala hanya karena diketuk. */
        val ada get() = Bagian.entries.any { this[it] && StatusMobil.nyata(it) == null }
    }

    fun aktif(b: Bagian) = StatusMobil.nyata(b) ?: peragaan[b]

    enum class Status(val label: String) { TANPA_DATA("Menunggu data kecepatan"), BERHENTI("Berhenti"), MELAJU("Melaju"), MELAMBAT("Melambat") }

    val peragaan = Peragaan()
    var onStatus: ((Status) -> Unit)? = null
    var status = Status.TANPA_DATA; private set

    private val s = KeadaanMobil()
    private val utama = Handler(Looper.getMainLooper())
    private var pelukis: Pelukis? = null
    private var kmh = 0f
    private var bacaanKmh = 0f
    private var bacaanPada = 0L
    private var percepatan = 0f        // m/s2 dari dua bacaan terakhir
    private var yawTujuan = KeadaanMobil.YAW_DIAM
    private var pitchTujuan = 14f
    private var bebasSampai = 0L       // kamera tetap di sudut pilihan pengguna sampai saat ini
    private var terakhir = 0L
    private var berjalan = false

    private val lajuBaru: () -> Unit = { bacaLaju(); bangun() }
    private val statusBaru: () -> Unit = { onStatus?.invoke(status); bangun() }
    /** Bacaan yang berhenti datang juga harus terlihat: mobil kembali diam, bukan melaju terus. */
    private val periksa = object : Runnable { override fun run() { perbaruiStatus(); bangun(); utama.postDelayed(this, 2000) } }
    private val bingkai = Runnable { langkah() }

    init { isOpaque = false; surfaceTextureListener = this; warnai() }

    fun warnai() {
        s.cat = PilihanMobil.cat(context).linear
        s.malam = if (HomeTheme.isDark(context)) 0.45f else 0f
        bangun(paksa = true)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Laju.pendengar.add(lajuBaru); StatusMobil.pendengar.add(statusBaru); bacaLaju(); periksa.run()
    }

    override fun onDetachedFromWindow() {
        Laju.pendengar.remove(lajuBaru); StatusMobil.pendengar.remove(statusBaru); utama.removeCallbacks(periksa); tidur()
        pelukis?.selesai(); pelukis = null
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) bangun(paksa = true) else tidur()
    }

    // ---------------- data mobil ----------------

    private fun bacaLaju() {
        val v = Laju.sekarang() ?: return
        val kini = SystemClock.elapsedRealtime()
        val jeda = (kini - bacaanPada) / 1000f
        if (bacaanPada == 0L || jeda > 4f) { percepatan = 0f; bacaanKmh = v; bacaanPada = kini }
        else if (jeda >= 0.4f) { // mobil bisa mengirim banyak bacaan per detik; selisih yang terlalu rapat hanya derau
            percepatan = percepatan * 0.3f + (v - bacaanKmh) / 3.6f / jeda * 0.7f
            bacaanKmh = v; bacaanPada = kini
        }
        perbaruiStatus()
    }

    private fun perbaruiStatus() {
        val v = Laju.sekarang()
        if (SystemClock.elapsedRealtime() - bacaanPada > 4000) percepatan = 0f
        val baru = when {
            v == null -> Status.TANPA_DATA
            v < 1f -> Status.BERHENTI
            percepatan < -0.9f || (status == Status.MELAMBAT && percepatan < -0.4f) -> Status.MELAMBAT
            else -> Status.MELAJU
        }
        if (baru == status) return
        status = baru
        // Mobil berjalan: peragaan pintu terbuka bisa disangka sungguhan, jadi selalu ditutup
        if (baru == Status.MELAJU || baru == Status.MELAMBAT) peragaan.tutup()
        onStatus?.invoke(baru)
        Log.i("AutoHub", "MOBIL3D status $baru")
    }

    // ---------------- kamera ----------------

    fun lihatKe(yaw: Float, pitch: Float) { yawTujuan = yaw; pitchTujuan = pitch; bebasSampai = SystemClock.elapsedRealtime() + 12_000; bangun() }

    fun putar(dx: Float, dy: Float) {
        s.yaw -= dx / max(width, 1) * 220f; s.pitch = (s.pitch + dy / max(height, 1) * 60f).coerceIn(3f, 50f)
        yawTujuan = s.yaw; pitchTujuan = s.pitch; bebasSampai = SystemClock.elapsedRealtime() + 12_000
        bangun(paksa = true)
    }

    private var jariX = 0f; private var jariY = 0f
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!bisaDiputar) return super.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_MOVE) putar(e.x - jariX, e.y - jariY)
        jariX = e.x; jariY = e.y
        return true
    }

    // ---------------- gerak ----------------

    private var perluGambar = true
    fun bangun(paksa: Boolean = false) {
        if (paksa) perluGambar = true
        if (berjalan || pelukis == null || !isShown) return
        berjalan = true; terakhir = 0
        utama.post(bingkai)
    }

    private fun tidur() { berjalan = false; utama.removeCallbacks(bingkai) }

    private fun langkah() {
        if (!berjalan) return
        val p = pelukis
        if (p == null || !isShown || display?.state == Display.STATE_OFF) { tidur(); perluGambar = true; return }
        val kini = SystemClock.uptimeMillis()
        val dt = if (terakhir == 0L) 0.033f else min(0.1f, (kini - terakhir) / 1000f)
        terakhir = kini
        val bergerak = maju(dt)
        if (bergerak || perluGambar) { perluGambar = false; p.gambar(s) }
        if (bergerak) utama.postDelayed(bingkai, max(1L, (if (hemat) 50L else 33L) - (SystemClock.uptimeMillis() - kini))) else tidur()
    }

    /** Memajukan semua gerakan sebanyak dt detik. false = semuanya sudah diam, jadi tidak perlu menggambar lagi. */
    private fun maju(dt: Float): Boolean {
        var gerak = false
        fun ke(kini: Float, tujuan: Float, cepat: Float, halus: Float): Float {
            if (abs(tujuan - kini) < halus) { if (kini != tujuan) gerak = true; return tujuan }
            gerak = true; return kini + (tujuan - kini) * (1 - exp(-cepat * dt))
        }
        fun lurus(kini: Float, buka: Boolean, detik: Float): Float {
            val t = if (buka) 1f else 0f
            if (kini == t) return t
            gerak = true; return if (t > kini) min(t, kini + dt / detik) else max(t, kini - dt / detik)
        }
        kmh = ke(kmh, Laju.sekarang() ?: 0f, 2.5f, 0.15f)
        val jalan = kmh > 0.5f
        s.jalan = ke(s.jalan, if (jalan) 1f else 0f, 3f, 0.01f)
        if (jalan) {
            // Di atas ±12 km/jam putaran dibuat tetap: lebih cepat dari itu velg tampak berputar mundur pada 30 gambar per detik
            val ms = min(kmh / 3.6f, 3.4f)
            s.putaran = (s.putaran + ms / 0.364f * dt) % (2 * PI.toFloat())
            s.geser = (s.geser + min(kmh / 3.6f * 0.6f, 14f) * dt) % 3f
            gerak = true
        }
        s.belok = ke(s.belok, if (jalan) Arah.sudutRoda() else 0f, 3f, 0.004f)
        s.angguk = ke(s.angguk, if (jalan) (-percepatan * 0.009f).coerceIn(-0.022f, 0.03f) else 0f, 4f, 0.0006f)
        if (SystemClock.elapsedRealtime() > bebasSampai) {
            yawTujuan = if (jalan) KeadaanMobil.YAW_JALAN else KeadaanMobil.YAW_DIAM; pitchTujuan = 14f
        }
        val beda = ((yawTujuan - s.yaw + 540f) % 360f + 360f) % 360f - 180f
        s.yaw = ke(s.yaw, s.yaw + beda, 2.2f, 0.2f); s.pitch = ke(s.pitch, pitchTujuan, 2.2f, 0.1f)

        for (i in 0..3) s.pintu[i] = lurus(s.pintu[i], aktif(Bagian.entries[i]), 0.9f)
        s.bagasi = lurus(s.bagasi, aktif(Bagian.BAGASI), 1.6f); s.sunroof = lurus(s.sunroof, aktif(Bagian.SUNROOF), 2.2f)
        s.lampu = lurus(s.lampu, aktif(Bagian.LAMPU), 0.25f); s.rem = lurus(s.rem, aktif(Bagian.REM), 0.12f)
        val kedip = if (SystemClock.uptimeMillis() % 760 < 400) 1f else 0f
        val kiri = aktif(Bagian.SEIN_KIRI); val kanan = aktif(Bagian.SEIN_KANAN)
        if (kiri || kanan) gerak = true
        val k = if (kiri) kedip else 0f; val n = if (kanan) kedip else 0f
        if (k != s.seinKiri || n != s.seinKanan) gerak = true
        s.seinKiri = k; s.seinKanan = n
        return gerak
    }

    // ---------------- permukaan gambar ----------------

    override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
        utama.removeCallbacks(siapkan)
        utama.postDelayed(siapkan, if (hemat) 1500L else 0L)
    }
    private val siapkan = Runnable {
        val t = surfaceTexture
        if (t == null || !isAttachedToWindow || pelukis != null) return@Runnable
        pelukis = Pelukis(context.applicationContext, t, width, height, hemat) { utama.post { pelukis?.selesai(); pelukis = null; tidur(); onGagal() } }
        bangun(paksa = true)
    }
    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) { pelukis?.ukuran(w, h); bangun(paksa = true) }
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
        tidur(); utama.removeCallbacks(siapkan)
        val p = pelukis ?: return true
        pelukis = null; p.selesai(t) // dilepas oleh utas gambar setelah gambar terakhir selesai
        return false
    }
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
}

/** Warna bodi yang dijual untuk EX5 Max, dan pilihan tampil atau tidaknya mobil di layar utama. */
object PilihanMobil {
    class Cat(val id: String, val nama: String, val layar: Int, val linear: FloatArray)
    val CAT = listOf(
        Cat("putih", "Putih", 0xFFF2F3F5.toInt(), floatArrayOf(.60f, .62f, .64f)),
        Cat("perak", "Perak", 0xFFB4B9C0.toInt(), floatArrayOf(.30f, .32f, .35f)),
        Cat("abu", "Abu-abu", 0xFF6C737C.toInt(), floatArrayOf(.095f, .11f, .13f)),
        Cat("hitam", "Hitam", 0xFF15171A.toInt(), floatArrayOf(.006f, .0065f, .008f)),
        Cat("hijau", "Hijau toska", 0xFF5E9C95.toInt(), floatArrayOf(.10f, .28f, .26f)),
    )
    private fun prefs(c: Context) = c.getSharedPreferences("mobil3d", Context.MODE_PRIVATE)
    fun cat(c: Context) = prefs(c).getString("cat", "putih").let { id -> CAT.firstOrNull { it.id == id } ?: CAT[0] }
    fun setCat(c: Context, id: String) = prefs(c).edit().putString("cat", id).apply()
    fun tampil(c: Context) = prefs(c).getBoolean("tampil", true)
    fun setTampil(c: Context, v: Boolean) = prefs(c).edit().putBoolean("tampil", v).apply()
}

/** Utas OpenGL milik satu tampilan. Urutan gambar dan rumusnya sama dengan alat/mobil3d/mobil.js. */
private class Pelukis(private val c: Context, private val tekstur: SurfaceTexture, @Volatile private var w: Int, @Volatile private var h: Int, private val hemat: Boolean, private val gagal: () -> Unit) {
    private val utas = HandlerThread("mobil3d", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val tangan = Handler(utas.looper)
    private var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
    private var srf: EGLSurface = EGL14.EGL_NO_SURFACE
    private var prog = 0
    private val u = HashMap<String, Int>()
    private val jala = HashMap<String, IntArray>() // vao, jumlah indeks
    private var kosong = 0
    private var rusak = false
    @Volatile private var menunggu = false

    init { jalankan { siapkan() } }

    private fun jalankan(kerja: () -> Unit) {
        tangan.post {
            if (rusak) return@post
            try { kerja() } catch (t: Throwable) { rusak = true; Log.e("AutoHub", "MOBIL3D gagal", t); gagal() }
        }
    }

    fun ukuran(w: Int, h: Int) { this.w = w; this.h = h }

    fun gambar(s: KeadaanMobil) {
        if (menunggu) return // HP sedang sibuk: lewati gambar ini, jangan menumpuk antrean
        menunggu = true
        val k = KeadaanMobil().also { k ->
            s.pintu.copyInto(k.pintu); k.bagasi = s.bagasi; k.sunroof = s.sunroof; k.lampu = s.lampu; k.rem = s.rem; k.seinKiri = s.seinKiri; k.seinKanan = s.seinKanan
            k.putaran = s.putaran; k.belok = s.belok; k.jalan = s.jalan; k.geser = s.geser; k.angguk = s.angguk; k.yaw = s.yaw; k.pitch = s.pitch; k.malam = s.malam; k.cat = s.cat
        }
        jalankan { menunggu = false; if (w > 0 && h > 0) { lukis(k, w, h); if (!EGL14.eglSwapBuffers(dpy, srf)) throw IllegalStateException("swap ${EGL14.eglGetError()}") } }
    }

    fun selesai(lepas: SurfaceTexture? = null) {
        tangan.post {
            try {
                if (dpy != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (srf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, srf)
                    if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx) // ikut membuang jala dan peta
                }
            } catch (_: Throwable) {}
            rusak = true
            try { lepas?.release() } catch (_: Throwable) {}
        }
        utas.quitSafely()
    }

    private fun siapkan() {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(dpy, IntArray(2), 0, IntArray(2), 1)) { "EGL" }
        fun pilih(msaa: Int): EGLConfig? {
            val a = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 24, EGL14.EGL_SAMPLE_BUFFERS, if (msaa > 0) 1 else 0, EGL14.EGL_SAMPLES, msaa, EGL14.EGL_NONE)
            val o = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
            return if (EGL14.eglChooseConfig(dpy, a, 0, o, 0, 1, n, 0) && n[0] > 0) o[0] else null
        }
        val cfg = pilih(4) ?: pilih(0) ?: error("tanpa OpenGL ES 3")
        ctx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(ctx != EGL14.EGL_NO_CONTEXT) { "konteks" }
        srf = EGL14.eglCreateWindowSurface(dpy, cfg, tekstur, intArrayOf(EGL14.EGL_NONE), 0)
        check(srf != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(dpy, srf, srf, ctx)) { "permukaan" }

        prog = GLES30.glCreateProgram()
        for ((jenis, nama) in listOf(GLES30.GL_VERTEX_SHADER to "mobil.vert", GLES30.GL_FRAGMENT_SHADER to "mobil.frag")) {
            val sh = GLES30.glCreateShader(jenis)
            GLES30.glShaderSource(sh, c.assets.open("mobil3d/$nama").use { it.readBytes().decodeToString() })
            GLES30.glCompileShader(sh)
            val ok = IntArray(1); GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "$nama: ${GLES30.glGetShaderInfoLog(sh)}" }
            GLES30.glAttachShader(prog, sh); GLES30.glDeleteShader(sh)
        }
        GLES30.glLinkProgram(prog)
        val ok = IntArray(1); GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { GLES30.glGetProgramInfoLog(prog) }
        GLES30.glUseProgram(prog)

        val d = model(c).duplicate().order(ByteOrder.LITTLE_ENDIAN)
        fun nama(): String { val b = ByteArray(8); d.get(b); return b.decodeToString().trimEnd('\u0000') }
        fun potong(n: Int): ByteBuffer { val lim = d.limit(); d.limit(d.position() + n); val p = d.slice(); d.position(d.limit()); d.limit(lim); return p }
        d.position(4)
        repeat(d.int) {
            val n = nama(); val nv = d.int; val ni = d.int
            val vao = IntArray(1); val vbo = IntArray(2)
            GLES30.glGenVertexArrays(1, vao, 0); GLES30.glGenBuffers(2, vbo, 0); GLES30.glBindVertexArray(vao[0])
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0]); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, nv * 12, potong(nv * 12), GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, vbo[1]); GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, ni * 2, potong(ni * 2), GLES30.GL_STATIC_DRAW)
            d.position((d.position() + 3) and 3.inv())
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_SHORT, false, 12, 0)
            GLES30.glVertexAttribPointer(1, 1, GLES30.GL_SHORT, false, 12, 6)
            GLES30.glVertexAttribPointer(2, 3, GLES30.GL_BYTE, true, 12, 8)
            for (i in 0..2) GLES30.glEnableVertexAttribArray(i)
            jala[n] = intArrayOf(vao[0], ni)
        }
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        repeat(d.int) { i ->
            val n = nama(); val tw = d.int; val th = d.int; val t = IntArray(1)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i); GLES30.glGenTextures(1, t, 0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0])
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, tw, th, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, potong(tw * th * 4))
            for (p in intArrayOf(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_LINEAR)
            for (p in intArrayOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glUniform1i(id("u" + n.replaceFirstChar { it.uppercase() }), i)
        }
        val v = IntArray(1); GLES30.glGenVertexArrays(1, v, 0); kosong = v[0]
        val e = GLES30.glGetError(); check(e == 0) { "GL $e" }
        Log.i("AutoHub", "MOBIL3D siap ${w}x$h ${GLES30.glGetString(GLES30.GL_RENDERER)}")
    }

    private fun id(n: String) = u.getOrPut(n) { GLES30.glGetUniformLocation(prog, n) }
    private fun f(n: String, v: Float) = GLES30.glUniform1f(id(n), v)
    private fun i(n: String, v: Int) = GLES30.glUniform1i(id(n), v)
    private fun v3(n: String, v: FloatArray) = GLES30.glUniform3f(id(n), v[0], v[1], v[2])

    private fun benda(nama: String, m: FloatArray) {
        val j = jala[nama] ?: return
        GLES30.glUniformMatrix4fv(id("uModel"), 1, false, m, 0)
        GLES30.glBindVertexArray(j[0]); GLES30.glDrawElements(GLES30.GL_TRIANGLES, j[1], GLES30.GL_UNSIGNED_SHORT, 0)
    }

    private fun lukis(s: KeadaanMobil, w: Int, h: Int) {
        GLES30.glViewport(0, 0, w, h)
        GLES30.glDepthMask(true); GLES30.glClearColor(0f, 0f, 0f, 0f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val rad = PI.toFloat() / 180f
        val aspek = w.toFloat() / h; val ya = s.yaw * rad; val pi = s.pitch * rad; val fov = 26f * rad
        // Jarak kamera supaya seluruh mobil muat di kartu tegak maupun layar lebar
        val lebar = .92f * (abs(sin(ya)) * 2.45f + abs(cos(ya)) * 1.1f) + .25f
        val jr = max(lebar / aspek, 1.18f) / tan(fov / 2) + 1.2f
        val mata = floatArrayOf(jr * cos(pi) * cos(ya), jr * cos(pi) * sin(ya), .62f + jr * sin(pi))
        val dpn = satuan(floatArrayOf(-mata[0], -mata[1], .62f - mata[2])); val knn = satuan(silang(dpn, floatArrayOf(0f, 0f, 1f))); val ats = silang(knn, dpn)
        val pandang = floatArrayOf(knn[0], ats[0], -dpn[0], 0f, knn[1], ats[1], -dpn[1], 0f, knn[2], ats[2], -dpn[2], 0f, -titik(knn, mata), -titik(ats, mata), titik(dpn, mata), 1f)
        val t = 1 / tan(fov / 2)
        val proyeksi = floatArrayOf(t / aspek, 0f, 0f, 0f, 0f, t, 0f, 0f, 0f, 0f, -61f / 59f, -1f, 0f, 0f, -120f / 59f, 0f)
        GLES30.glUniformMatrix4fv(id("uVP"), 1, false, kali(proyeksi, pandang), 0)
        v3("uMata", mata); v3("uKanan", knn); v3("uAtas", ats); v3("uCat", s.cat)
        v3("uCahaya", satuan(floatArrayOf(.35f, if (mata[1] > 0) .45f else -.45f, .85f)))
        f("uJalan", s.jalan); f("uGeser", s.geser); f("uMalam", s.malam)
        GLES30.glUniform4f(id("uLampu"), s.lampu, s.lampu, s.rem, s.lampu); GLES30.glUniform2f(id("uSein"), s.seinKiri, s.seinKanan)
        GLES30.glUniform1fv(id("uBuka"), 7, floatArrayOf(0f, s.pintu[0], s.pintu[1], s.pintu[2], s.pintu[3], s.bagasi, s.sunroof), 0)

        val badan = rantai(geser(0f, 0f, .35f), putar(s.angguk, 0f, 1f, 0f), geser(0f, 0f, -.35f))
        fun engsel(x: Float, y: Float, a: Float) = rantai(badan, geser(x, y, 0f), putar(a, 0f, 0f, 1f), geser(-x, -y, 0f))
        val mp = arrayOf(engsel(.95f, .90f, -s.pintu[0] * 1.1f), engsel(.95f, -.90f, s.pintu[1] * 1.1f), engsel(-.085f, .92f, -s.pintu[2] * 1.15f), engsel(-.085f, -.92f, s.pintu[3] * 1.15f))
        val bagian = ArrayList<Pair<Int, FloatArray>>(); bagian += 0 to badan
        for (n in 0..3) if (s.pintu[n] > 0) bagian += (n + 1) to mp[n]
        if (s.bagasi > 0) bagian += 5 to rantai(badan, geser(-1.80f, 0f, 1.505f), putar(s.bagasi * 1.35f, 0f, 1f, 0f), geser(1.80f, 0f, -1.505f))
        if (s.sunroof > 0) {
            val naik = min(1f, s.sunroof * 4)
            bagian += 6 to rantai(badan, geser(-.60f * max(0f, (s.sunroof - .15f) / .85f), 0f, .030f * naik), geser(-.05f, 0f, 1.6f), putar(.010f * naik, 0f, 1f, 0f), geser(.05f, 0f, -1.6f))
        }

        fun padat(ringkas: Boolean) {
            i("uMode", 2); f("uMasuk", 0f)
            if (!ringkas) { benda("kabin", badan); benda("ceruk", badan); benda("rel", badan) }
            benda("spion", mp[0]); benda("spion", kali(mp[1], skala(1f, -1f, 1f)))
            for ((x, y) in RODA) benda("roda", rantai(geser(x, y, .364f), putar(if (x > 0) s.belok else 0f, 0f, 0f, 1f), putar(s.putaran, 0f, 1f, 0f), skala(1f, sign(y), 1f)))
            i("uMode", 0)
            for ((b, m) in bagian) {
                i("uBagian", b)
                // Beberapa lapis ke dalam memberi tebal pada pintu dan kusen; hanya perlu saat ada yang terbuka
                for (l in if (b == 6 || ringkas) TIPIS else if (bagian.size > 1) TEBAL else BIASA) { f("uMasuk", l); benda("kulit", m) }
            }
            f("uMasuk", 0f)
        }
        fun kaca() { i("uMode", 1); for ((b, m) in bagian) { i("uBagian", b); benda("kulit", m) } }

        GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glDisable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        f("uCermin", 1f); padat(hemat)
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glDepthMask(false); kaca(); GLES30.glDepthMask(true); GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT); f("uCermin", 0f)
        GLES30.glDepthMask(false); i("uMode", 3); GLES30.glBindVertexArray(kosong); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDepthMask(true); GLES30.glDisable(GLES30.GL_BLEND); padat(false)
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glDepthMask(false); kaca()

        i("uMode", 4); GLES30.glBindVertexArray(kosong)
        fun pendar(x: Float, y: Float, z: Float, r: Float, cr: Float, cg: Float, cb: Float, k: Float) {
            if (k <= .01f) return
            val q = floatArrayOf(badan[0] * x + badan[8] * z + badan[12], y, badan[2] * x + badan[10] * z + badan[14])
            val a = satuan(floatArrayOf(mata[0] - q[0], mata[1] - q[1], mata[2] - q[2])); val kuat = max(0f, a[0] * sign(x))
            if (kuat < .02f) return
            GLES30.glUniform4f(id("uTitik"), q[0] + a[0] * .12f, q[1] + a[1] * .12f, q[2] + a[2] * .12f, r)
            GLES30.glUniform3f(id("uCat"), cr * k * kuat, cg * k * kuat, cb * k * kuat)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
        for (y in floatArrayOf(.74f, -.74f)) {
            val sein = if (y > 0) s.seinKiri else s.seinKanan
            pendar(2.15f, y, .81f, .34f, 1f, .96f, .88f, s.lampu * .6f); pendar(2.13f, y, .84f, .30f, .8f, .9f, 1f, s.lampu * .25f)
            pendar(-2.20f, y, .99f, .36f, 1f, .05f, .05f, s.rem * .55f * if (s.bagasi > 0) .3f else 1f)
            pendar(2.08f, y * 1.1f, .84f, .30f, 1f, .45f, .03f, sein * .7f); pendar(-2.16f, y * 1.1f, .99f, .30f, 1f, .45f, .03f, sein * .7f)
        }
        GLES30.glDepthMask(true); GLES30.glDisable(GLES30.GL_BLEND)
    }

    private companion object {
        val RODA = listOf(1.378f to .815f, 1.378f to -.815f, -1.372f to .81f, -1.372f to -.81f)
        val TIPIS = floatArrayOf(0f); val BIASA = floatArrayOf(0f, .03f); val TEBAL = floatArrayOf(0f, .008f, .018f, .030f, .045f)

        private var simpanan = SoftReference<ByteBuffer>(null)
        /** Model 9 MB dibaca sekali; dilepas sendiri bila memori HP menipis. */
        @Synchronized fun model(c: Context): ByteBuffer = simpanan.get() ?: c.assets.open("mobil3d/ex5.bin").use { it.readBytes() }.let { b ->
            ByteBuffer.allocateDirect(b.size).apply { put(b); flip() }
        }.also { simpanan = SoftReference(it) }

        fun titik(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun silang(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun satuan(a: FloatArray): FloatArray { val l = hypot(hypot(a[0], a[1]), a[2]); return floatArrayOf(a[0] / l, a[1] / l, a[2] / l) }
        fun kali(a: FloatArray, b: FloatArray) = FloatArray(16).also { android.opengl.Matrix.multiplyMM(it, 0, a, 0, b, 0) }
        fun rantai(vararg m: FloatArray) = m.reduce { a, b -> kali(a, b) }
        fun geser(x: Float, y: Float, z: Float) = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, x, y, z, 1f)
        fun skala(x: Float, y: Float, z: Float) = floatArrayOf(x, 0f, 0f, 0f, 0f, y, 0f, 0f, 0f, 0f, z, 0f, 0f, 0f, 0f, 1f)
        fun putar(a: Float, x: Float, y: Float, z: Float): FloatArray {
            val c = cos(a); val s = sin(a); val t = 1 - c
            return floatArrayOf(t * x * x + c, t * x * y + s * z, t * x * z - s * y, 0f, t * x * y - s * z, t * y * y + c, t * y * z + s * x, 0f, t * x * z + s * y, t * y * z - s * x, t * z * z + c, 0f, 0f, 0f, 0f, 1f)
        }
    }
}
