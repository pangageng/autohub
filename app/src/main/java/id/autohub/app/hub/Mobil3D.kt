package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Arah belok mobil, dihitung dari perubahan arah GPS. Diisi HubScreen dari bacaan lokasi yang sama dengan spedometer.
 */
object ArahBelok {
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

    /** Giroskop HP langsung terasa; GPS terlambat sekitar satu detik, jadi hanya cadangan. */
    fun sudutRoda(): Float {
        if (SystemClock.elapsedRealtime() - pada > BASI_MS) return 0f
        val w = Kemiringan.putar; val v = (Laju.sekarang() ?: 0f) / 3.6f
        return if (w == null || v < 2.5f) roda else (atan(2.75f * (if (abs(w) < .02f) 0f else w) / v) * 2.2f).coerceIn(-.5f, .5f)
    }
}

/**
 * Guncangan jalan dari sensor gerak HP: percepatan tegak lurus tanah (m/s2). Ini guncangan nyata yang dirasakan HP,
 * bukan gerak suspensi tiap roda. Hanya didengarkan selama mobil 3D tampil.
 */
class Guncangan(c: Context) : SensorEventListener {
    private val sm = c.getSystemService(SensorManager::class.java)
    private val g = floatArrayOf(0f, 0f, 9.8f)
    private var hidup = false
    var nilai = 0f; private set

    fun nyala(v: Boolean) {
        if (v == hidup || sm == null) return
        hidup = v; nilai = 0f
        if (!v) { sm.unregisterListener(this); return }
        for (t in intArrayOf(Sensor.TYPE_GRAVITY, Sensor.TYPE_LINEAR_ACCELERATION)) sm.getDefaultSensor(t)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }
    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_GRAVITY) { e.values.copyInto(g, 0, 0, 3); return }
        val l = hypot(hypot(g[0], g[1]), g[2]); if (l < 1f) return
        nilai += ((e.values[0] * g[0] + e.values[1] * g[1] + e.values[2] * g[2]) / l - nilai) * .5f
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}

/** Semua yang digambar pada satu saat. Nama dan artinya sama dengan keadaan() di alat/mobil3d/mobil.js. */
class KeadaanMobil {
    val pintu = FloatArray(4)           // kiri depan, kanan depan, kiri belakang, kanan belakang; 0 tertutup, 1 terbuka
    val jendela = FloatArray(4)
    val jokMaju = floatArrayOf(.5f, .5f); val jokSandar = FloatArray(2); val lipat2 = FloatArray(2)   // pengemudi, samping; baris kedua kiri, kanan
    var tirai = 0f; var gagang = 0f; var lipat = 0f; var kisi = .6f   // gagang pintu keluar, spion terlipat, kisi udara terbuka
    var bagasi = 0f; var sunroof = 0f; var tutup = 0f; var ccs2 = 0f; var v2l = 0f
    var drl = 0f; var dekat = 0f; var jauh = 0f; var rem = 0f; var belakang = 0f; var mundur = 0f; var kabut = 0f; var seinKiri = 0f; var seinKanan = 0f
    var kabin = 0f; var ambien = FloatArray(3); var tembus = 0f
    val orang = FloatArray(5); val sabuk = FloatArray(5) { -1f }   // sabuk: 1 terpasang, 0 tidak, -1 tidak diketahui
    var raih = 0f; var tanganRaih = 1; var raihPintu = 0; var titikRaih = floatArrayOf(.585f, -.06f, 1.10f); var setir = 0f; var toleh = 0f
    var putaran = 0f; var belok = 0f; var jalan = 0f; var geser = 0f; var angguk = 0f; var naik = 0f
    val ayun = FloatArray(4); var polisi = 99f; var lubang = 99f; var angin = 0f; var kap = 0f; var sapu = 0f; var semprot = 0f; var tembusRoda = 0f; var guling = 0f; var denyut = 0f
    var hazard = 0f; var alir = 1f; var visor = 0f; var legrest = 0f; var suara = 0f; var laju = -1f   // alir: sein berurutan 0..1; laju: km/jam, -1 tidak diketahui
    /** AC ke wajah, kaki, baris kedua, kaca depan; tanjak dan miring dalam radian (hidung naik, kanan turun = positif); slip roda depan kiri, kanan. */
    val udara = FloatArray(4); var defog = 0f; val ventilasi = FloatArray(2); val pijat = FloatArray(2); var tanjak = 0f; var miring = 0f
    val slip = FloatArray(2); val putaranSlip = FloatArray(2); var koper = 0f; var ukur = 0f
    var yaw = YAW_DIAM; var pitch = 14f; var jarak = 1f; var pusat = 0f; val fokus = floatArrayOf(0f, 0f, .66f); var malam = 0f
    var cat = floatArrayOf(.60f, .62f, .64f)

    fun salin() = KeadaanMobil().also { k ->
        pintu.copyInto(k.pintu); jendela.copyInto(k.jendela); orang.copyInto(k.orang); sabuk.copyInto(k.sabuk); ayun.copyInto(k.ayun); jokMaju.copyInto(k.jokMaju); jokSandar.copyInto(k.jokSandar); lipat2.copyInto(k.lipat2); fokus.copyInto(k.fokus)
        udara.copyInto(k.udara); ventilasi.copyInto(k.ventilasi); pijat.copyInto(k.pijat); slip.copyInto(k.slip); putaranSlip.copyInto(k.putaranSlip); k.defog = defog; k.tanjak = tanjak; k.miring = miring; k.koper = koper; k.ukur = ukur
        k.tirai = tirai; k.gagang = gagang; k.lipat = lipat; k.kisi = kisi; k.bagasi = bagasi; k.sunroof = sunroof; k.tutup = tutup; k.ccs2 = ccs2; k.v2l = v2l; k.drl = drl; k.dekat = dekat; k.jauh = jauh; k.rem = rem; k.belakang = belakang
        k.mundur = mundur; k.kabut = kabut; k.seinKiri = seinKiri; k.seinKanan = seinKanan; k.kabin = kabin; k.ambien = ambien.clone(); k.tembus = tembus
        k.raih = raih; k.tanganRaih = tanganRaih; k.raihPintu = raihPintu; k.titikRaih = titikRaih; k.setir = setir; k.toleh = toleh; k.putaran = putaran; k.belok = belok
        k.jalan = jalan; k.geser = geser; k.angguk = angguk; k.naik = naik; k.polisi = polisi; k.lubang = lubang; k.angin = angin; k.kap = kap; k.sapu = sapu; k.semprot = semprot; k.tembusRoda = tembusRoda; k.guling = guling; k.denyut = denyut; k.hazard = hazard; k.alir = alir; k.visor = visor; k.legrest = legrest; k.suara = suara; k.laju = laju; k.yaw = yaw; k.pitch = pitch; k.jarak = jarak; k.pusat = pusat
        k.malam = malam; k.cat = cat
    }
    companion object { const val YAW_DIAM = 38f; const val YAW_JALAN = 150f }
}

/**
 * Mobil 3D yang mengikuti mobil sungguhan: melaju, melambat, berhenti, belok, dan guncangan jalan. Digambar dengan OpenGL ES 3
 * di utas sendiri, hanya saat ada yang bergerak. Model dan shader dibuat di alat/mobil3d; gagal menyiapkan gambar tidak
 * mengganggu layar utama, hanya [onGagal] yang dipanggil.
 * Kartu kecil di layar utama memakai [MobilGambar], yang tidak butuh OpenGL.
 */
@SuppressLint("ViewConstructor")
class Mobil3D(context: Context, private val bisaDiputar: Boolean = false, private val onKetuk: () -> Unit = {}, private val onGagal: () -> Unit = {}) : TextureView(context), TextureView.SurfaceTextureListener {
    /** Yang diketuk pengguna. Keadaan nyata dari [StatusMobil], bila ada, selalu didahulukan. */
    class Peragaan {
        private val nyala = BooleanArray(Bagian.entries.size)
        var ambien = 0
        var tembus = false
        /** Jok pengemudi dan sampingnya: 0 biasa, 1 maju, 2 mundur, 3 rebah. */
        val jok = IntArray(2)
        /** true terkunci, false kunci terbuka, null tidak diperagakan. */
        var kunci: Boolean? = null
        /** true terbuka, false tertutup. */
        var kisi: Boolean? = null
        /** Setir: 0 lurus, 1 kiri, 2 kanan. Beban: 0 kosong, 1 lima orang, 2 ditambah bagasi. */
        var setir = 0; var beban = 0
        operator fun get(b: Bagian) = nyala[b.ordinal]
        operator fun set(b: Bagian, v: Boolean) { nyala[b.ordinal] = v }
        fun tutup() { nyala.fill(false); tembus = false; kunci = null; kisi = null; jok.fill(0); setir = 0; beban = 0 }
        /** Ada yang sedang tampil terbuka atau menyala hanya karena diketuk. */
        val ada get() = setir > 0 || beban > 0 || jok.any { it > 0 } || Bagian.entries.any { this[it] && StatusMobil.nyata(it) == null } || (kunci != null && StatusMobil.nyata(Bagian.KUNCI) == null) || (kisi != null && StatusMobil.nyata(Bagian.KISI_UDARA) == null)
    }
    /** Adegan singkat dari tombol "Di jalan"; tidak pernah diputar saat mobil sungguhan berjalan. */
    enum class Adegan(val label: String, val detik: Float) { BELOK_KIRI("Belok kiri", 5f), BELOK_KANAN("Belok kanan", 5f), POLISI_TIDUR("Polisi tidur", 3.6f), LUBANG("Jalan berlubang", 5.2f), MENANJAK("Menanjak", 6f), MENURUN("Menurun", 6f);
        val guncang get() = this == POLISI_TIDUR || this == LUBANG
        val lereng get() = this == MENANJAK || this == MENURUN }

    fun aktif(b: Bagian) = StatusMobil.nyata(b) ?: peragaan[b]
    fun kunci() = StatusMobil.nyata(Bagian.KUNCI) ?: peragaan.kunci
    fun kisi() = StatusMobil.nyata(Bagian.KISI_UDARA) ?: peragaan.kisi

    val peragaan = Peragaan()
    var adegan: Adegan? = null; private set
    private var umurAdegan = 0f
    val memperagakan get() = peragaan.ada || adegan != null
    var onStatus: ((Gerak.Status) -> Unit)? = null
    private val gerak = Gerak {
        // Mobil berjalan: peragaan pintu terbuka bisa disangka sungguhan, jadi selalu ditutup
        if (it.berjalan) { peragaan.tutup(); adegan = null }
        onStatus?.invoke(it)
    }
    val status get() = gerak.status

    private val s = KeadaanMobil()
    private val guncangan = Guncangan(context)
    private val utama = Handler(Looper.getMainLooper())
    private var pelukis: Pelukis? = null
    private var kmh = 0f
    private var yawTujuan = KeadaanMobil.YAW_DIAM
    private var pitchTujuan = 14f
    private var jarakTujuan = 1f
    private val fokusTujuan = floatArrayOf(0f, 0f, .66f)
    private var bebasSampai = 0L       // kamera tetap di sudut pilihan pengguna sampai saat ini
    private var raihSampai = 0L
    private var tembusSampai = 0L
    private var kedipKunci = 0L        // lampu sein berkedip saat kunci dibuka (2x) atau ditutup (1x)
    private var vNaik = 0f; private var vAngguk = 0f; private var ayunan = 0f   // badan mobil di atas pegas
    private var vGuling = 0f; private var rodaSampai = 0L
    private var fasaWiper = 0f; private var umurAir = 0f
    private var turunD = 0f; private var turunB = 0f; private var derajat = 0   // badan turun karena beban (m), di depan dan belakang
    private var terakhir = 0L
    private var berjalan = false
    /** HP sedang memutar suara dan tersambung ke mobil, jadi speaker mobil berbunyi. Diisi pemilik tampilan. */
    var suaraHp = false; set(v) { if (field != v) { field = v; bangun() } }
    /** Bagian bawah layar yang tertutup tombol (0..1): mobil digeser ke atas supaya tetap utuh. */
    var tertutup = 0f; set(v) { field = v; bangun() }

    private val lajuBaru: () -> Unit = { gerak.baca(); bangun() }
    private val lama = arrayOfNulls<Boolean>(Bagian.entries.size)
    private val statusBaru: () -> Unit = {
        // Yang berubah di mobil sungguhan langsung diperlihatkan kameranya
        for (b in Bagian.entries) { val n = StatusMobil.nyata(b); val l = lama[b.ordinal]; lama[b.ordinal] = n; if (n != null && n != l && (n || l != null)) tunjukkan(b) }
        onStatus?.invoke(status); bangun()
    }
    /** Bacaan yang berhenti datang juga harus terlihat: mobil kembali diam, bukan melaju terus. */
    private val periksa = object : Runnable { override fun run() { gerak.periksa(); bangun(); utama.postDelayed(this, 2000) } }
    private val bingkai = Runnable { langkah() }

    init { isOpaque = false; surfaceTextureListener = this; for (b in Bagian.entries) lama[b.ordinal] = StatusMobil.nyata(b); warnai() }

    fun warnai() {
        s.cat = PilihanMobil.cat(context).linear
        bangun(paksa = true)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Laju.pendengar.add(lajuBaru); StatusMobil.pendengar.add(statusBaru); gerak.baca(); periksa.run()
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

    // ---------------- peragaan ----------------

    private fun tertahan(b: Bagian) = status.berjalan || StatusMobil.nyata(b) != null

    /** Tombol satu bagian diketuk. false = keadaannya dibaca dari mobil atau mobil sedang jalan, jadi tidak bisa diperagakan. */
    fun ketuk(b: Bagian): Boolean {
        if (tertahan(b)) return false
        val p = peragaan; val i = Bagian.KURSI.indexOf(b)
        adegan = null
        when {
            i >= 0 -> when { // kosong, duduk dengan sabuk, duduk tanpa sabuk
                !p[b] -> { p[b] = true; p[Bagian.SABUK[i]] = true; if (i in 2..3) p[Bagian.LIPAT_KIRI] = false; if (i == 4) p[Bagian.LIPAT_KANAN] = false }
                p[Bagian.SABUK[i]] -> p[Bagian.SABUK[i]] = false
                else -> p[b] = false
            }
            b == Bagian.JOK_PENGEMUDI_MAJU -> p.jok[0] = (p.jok[0] + 1) % 4
            b == Bagian.JOK_DEPAN_MAJU -> p.jok[1] = (p.jok[1] + 1) % 4
            b == Bagian.KUNCI -> { p.kunci = when (p.kunci) { null -> false; false -> true; else -> null }; kedipKunci = SystemClock.elapsedRealtime() }
            b == Bagian.KISI_UDARA -> p.kisi = when (p.kisi) { null -> true; true -> false; else -> null }
            b == Bagian.SETIR -> p.setir = (p.setir + 1) % 3
            b == Bagian.BEBAN -> { p.beban = (p.beban + 1) % 3; if (p.beban < 2) for (n in 0..4) { p[Bagian.KURSI[n]] = p.beban > 0; p[Bagian.SABUK[n]] = p.beban > 0 }; if (p.beban > 0) { p[Bagian.LIPAT_KIRI] = false; p[Bagian.LIPAT_KANAN] = false } }
            b == Bagian.AMBIENT -> if (!p[b]) { p[b] = true; p.ambien = 0 } else if (p.ambien < AMBIEN.size - 1) p.ambien++ else p[b] = false
            else -> p[b] = !p[b]
        }
        // Sandaran hanya bisa dilipat bila kursinya kosong
        if (p[Bagian.LIPAT_KIRI]) { p[Bagian.KURSI_BELAKANG_KIRI] = false; p[Bagian.KURSI_BELAKANG_TENGAH] = false }
        if (p[Bagian.LIPAT_KANAN]) p[Bagian.KURSI_BELAKANG_KANAN] = false
        // Colokan hanya bisa masuk bila tutupnya terbuka, dan hanya satu yang muat
        if (p[Bagian.COLOK_CCS2] && b == Bagian.COLOK_CCS2) { p[Bagian.COLOK_V2L] = false; p[Bagian.TUTUP_CHARGER] = true }
        if (p[Bagian.COLOK_V2L] && b == Bagian.COLOK_V2L) { p[Bagian.COLOK_CCS2] = false; p[Bagian.TUTUP_CHARGER] = true }
        if (!p[Bagian.TUTUP_CHARGER]) { p[Bagian.COLOK_CCS2] = false; p[Bagian.COLOK_V2L] = false }
        tunjukkan(b); bangun(); return true
    }

    fun ketuk(a: Adegan): Boolean {
        if (status.berjalan) return false
        peragaan.tutup(); adegan = a; umurAdegan = 0f
        if (a.guncang) lihatKe(62f, 9f, .86f) else if (a.lereng) lihatKe(94f, 7f, 1.1f) else lihatKe(if (a == Adegan.BELOK_KIRI) 146f else 158f, 30f, .78f, 0f, 0f, .85f)
        return true
    }

    fun tembusPandang() { peragaan.tembus = !peragaan.tembus; bangun() }

    /** Kamera menuju bagian itu dan pengemudi menggerakkan tangannya ke tombol atau gagangnya. */
    private fun tunjukkan(b: Bagian) {
        lihatKe(b.yaw, b.pitch, b.jarak, b.x, b.y, b.z)
        val r = RAIH[b] ?: return
        s.tanganRaih = r.tangan; s.raihPintu = r.pintu; s.titikRaih = r.titik; raihSampai = SystemClock.elapsedRealtime() + 1500
    }

    /** Tulisan kemiringan jalan, atau null bila datar atau belum diketahui. */
    fun lereng(): String? {
        val t = (s.tanjak * 180 / PI).toFloat().roundToInt(); val m = (s.miring * 180 / PI).toFloat().roundToInt()
        return listOfNotNull(if (abs(t) < 2) null else (if (t > 0) "menanjak " else "menurun ") + "${abs(t)}°", if (abs(m) < 3) null else "miring ${if (m > 0) "kanan" else "kiri"} ${abs(m)}°").joinToString(" · ").ifEmpty { null }
    }
    /** Perkiraan turunnya badan mobil karena beban peragaan, dalam milimeter. */
    fun turunMm() = ((beban().let { it[0] + it[1] }) / 2 * 1000).roundToInt()
    private fun beban(): FloatArray {
        // 70 kg per orang, 100 kg di bagasi; dibagi ke kedua sumbu menurut letaknya. Kekakuan pegas 62 N/mm per sumbu adalah perkiraan
        var d = 0f; var b = 0f
        for (n in 0..4) if (aktif(Bagian.KURSI[n])) { d += if (n < 2) 36f else 14f; b += if (n < 2) 34f else 56f }
        if (peragaan.beban == 2) { d -= 10f; b += 110f }
        return floatArrayOf(d * 9.81f / 62_000f, b * 9.81f / 62_000f)
    }

    // ---------------- kamera ----------------

    fun lihatKe(yaw: Float, pitch: Float, jarak: Float = 1f, x: Float = 0f, y: Float = 0f, z: Float = .66f) {
        yawTujuan = yaw; pitchTujuan = pitch; jarakTujuan = jarak; fokusTujuan[0] = x; fokusTujuan[1] = y; fokusTujuan[2] = z
        bebasSampai = SystemClock.elapsedRealtime() + 12_000; bangun()
    }

    fun putar(dx: Float, dy: Float) {
        jarakTujuan = 1f; fokusTujuan[0] = 0f; fokusTujuan[1] = 0f; fokusTujuan[2] = .66f   // diputar bebas: seluruh mobil selalu masuk layar
        s.yaw -= dx / max(width, 1) * 220f; s.pitch = (s.pitch + dy / max(height, 1) * 60f).coerceIn(3f, 70f)
        yawTujuan = s.yaw; pitchTujuan = s.pitch; bebasSampai = SystemClock.elapsedRealtime() + 12_000
        bangun(paksa = true)
    }

    private var jariX = 0f; private var jariY = 0f; private var tekanX = 0f; private var tekanY = 0f; private var digeser = false
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!bisaDiputar) return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { tekanX = e.x; tekanY = e.y; digeser = false }
            MotionEvent.ACTION_MOVE -> {
                if (!digeser && hypot(e.x - tekanX, e.y - tekanY) > 12 * resources.displayMetrics.density) digeser = true
                if (digeser) putar(e.x - jariX, e.y - jariY)
            }
            MotionEvent.ACTION_UP -> if (!digeser) onKetuk()
        }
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

    private fun tidur() { berjalan = false; utama.removeCallbacks(bingkai); guncangan.nyala(false) }

    private fun langkah() {
        if (!berjalan) return
        val p = pelukis
        if (p == null || !isShown || display?.state == Display.STATE_OFF) { tidur(); perluGambar = true; return }
        val kini = SystemClock.uptimeMillis()
        val dt = if (terakhir == 0L) 0.033f else min(0.1f, (kini - terakhir) / 1000f)
        terakhir = kini
        val bergerak = maju(dt)
        if (bergerak || perluGambar) { perluGambar = false; p.gambar(s) }
        if (bergerak) utama.postDelayed(bingkai, max(1L, 33L - (SystemClock.uptimeMillis() - kini))) else tidur()
    }

    /** Memajukan semua gerakan sebanyak dt detik. false = semuanya sudah diam, jadi tidak perlu menggambar lagi. */
    private fun maju(dt: Float): Boolean {
        var ada = false
        val jam = SystemClock.elapsedRealtime()
        fun ke(kini: Float, tujuan: Float, cepat: Float, halus: Float): Float {
            if (abs(tujuan - kini) < halus) { if (kini != tujuan) ada = true; return tujuan }
            ada = true; return kini + (tujuan - kini) * (1 - exp(-cepat * dt))
        }
        fun lurus(kini: Float, buka: Boolean, detik: Float): Float {
            val t = if (buka) 1f else 0f
            if (kini == t) return t
            ada = true; return if (t > kini) min(t, kini + dt / detik) else max(t, kini - dt / detik)
        }
        // Adegan peragaan singkat
        var belokAdegan = 0f
        adegan?.let { a ->
            umurAdegan += dt; ada = true
            if (umurAdegan >= a.detik) { adegan = null; onStatus?.invoke(status) }
            else if (!a.guncang && !a.lereng) belokAdegan = (if (a == Adegan.BELOK_KIRI) .44f else -.44f) * sin(PI.toFloat() * umurAdegan / a.detik)
        }
        val a = adegan
        s.polisi = if (a == Adegan.POLISI_TIDUR) 5.2f - 3.4f * umurAdegan else 99f
        s.lubang = if (a == Adegan.LUBANG) 3.4f - 2.2f * umurAdegan else 99f

        kmh = ke(kmh, when (a) { null -> Laju.sekarang() ?: 0f; Adegan.POLISI_TIDUR -> 12.2f; Adegan.LUBANG -> 7.9f; else -> 22f }, 2.5f, 0.15f)
        val jalan = kmh > 0.5f
        guncangan.nyala(a == null && status.berjalan && kmh > 5f)
        s.jalan = ke(s.jalan, if (jalan) 1f else 0f, 3f, 0.01f)
        if (jalan) {
            // Di atas ±12 km/jam putaran dibuat tetap: lebih cepat dari itu velg tampak berputar mundur pada 30 gambar per detik
            val ms = min(kmh / 3.6f, 3.4f) * if (StatusMobil.nyata(Bagian.MUNDUR) == true) -1 else 1
            s.putaran = (s.putaran + ms / 0.352f * dt) % (2 * PI.toFloat())
            s.geser = (s.geser + min(abs(ms) * if (a?.guncang == true) 1f else max(1f, kmh / 20f), 14f) * sign(ms) * dt + 3f) % 3f
            ada = true
        }
        val setirNyata = StatusMobil.nyataPosisi(Bagian.SETIR)
        s.belok = ke(s.belok, if (a != null) belokAdegan else if (setirNyata != null) .5f - setirNyata else if (peragaan.setir > 0) (if (peragaan.setir == 1) .44f else -.44f) else if (jalan) ArahBelok.sudutRoda() else 0f, 3f, 0.004f)
        s.setir = -s.belok * 2.7f
        // Kemiringan jalan: nyata dari sensor HP selama melaju dan sesudah berhenti, atau adegan peragaan
        s.tanjak = ke(s.tanjak, if (a != null) (if (a == Adegan.MENANJAK) .21f else if (a == Adegan.MENURUN) -.21f else 0f) * min(1f, max(0f, (a.detik - 1f - umurAdegan) * 2)) else Kemiringan.tanjak?.takeIf { abs(it) > .017f } ?: 0f, 2.2f, .002f)
        s.miring = ke(s.miring, if (a != null) 0f else Kemiringan.miring?.takeIf { abs(it) > .026f } ?: 0f, 2f, .002f)
        val drj = (s.tanjak * 180 / PI).toFloat().roundToInt() * 100 + (s.miring * 180 / PI).toFloat().roundToInt(); if (drj != derajat) { derajat = drj; onStatus?.invoke(status) }
        for (i in 0..1) { s.slip[i] = lurus(s.slip[i], aktif(if (i == 0) Bagian.SLIP_KIRI else Bagian.SLIP_KANAN), .3f); if (s.slip[i] > 0) { ada = true; s.putaranSlip[i] = (s.putaranSlip[i] + 21f * s.slip[i] * dt) % (2 * PI.toFloat()) } }
        s.toleh = ke(s.toleh, if (jalan) s.belok * 1.1f else if (jam < raihSampai) (if (s.tanganRaih > 0) .45f else -.55f) else 0f, 5f, 0.01f)

        // Suspensi: tinggi tiap roda, lalu badan mobil mengikutinya di atas pegas
        for (i in 0..3) {
            val d = (s.polisi - if (i < 2) 1.378f else -1.372f) / .36f
            var l = 0f
            if (a == Adegan.LUBANG) for (q in LUBANG) if (q[1] > 0 == (i % 2 == 0)) { val e = (s.lubang + q[0] - if (i < 2) 1.378f else -1.372f) / .36f; l = max(l, 1 - e * e) }
            s.ayun[i] = if (a == Adegan.POLISI_TIDUR) .055f * max(0f, 1 - d * d) else if (a == Adegan.LUBANG) -.075f * l else (guncangan.nilai * .012f).coerceIn(-.06f, .06f)
        }
        // Spatbor memudar sebentar supaya pegasnya terlihat bekerja, juga saat HP merasakan guncangan jalan yang keras
        if (a == null && abs(guncangan.nilai) > 1.8f) rodaSampai = jam + 2500
        s.tembusRoda = lurus(s.tembusRoda, a?.guncang == true || peragaan.beban > 0 || jam < rodaSampai, .5f); if (jam < rodaSampai) ada = true
        val miring = ((s.ayun[0] + s.ayun[2]) - (s.ayun[1] + s.ayun[3])) / 3.2f
        vGuling += (miring - s.guling) * 110f * dt - vGuling * min(1f, 7f * dt); s.guling += vGuling * dt
        if (abs(s.guling) < 4e-4f && abs(vGuling) < 3e-3f && miring == 0f) { s.guling = 0f; vGuling = 0f } else ada = true
        val depan = (s.ayun[0] + s.ayun[1]) / 2; val blkg = (s.ayun[2] + s.ayun[3]) / 2
        val bb = beban(); turunD = ke(turunD, bb[0], 2f, 2e-4f); turunB = ke(turunB, bb[1], 2f, 2e-4f); val turun = -(turunD + turunB) / 2; val dongak = (turunD - turunB) / 2.75f
        vNaik += ((depan + blkg) / 2 + turun - s.naik) * 130f * dt - vNaik * min(1f, 7f * dt); s.naik += vNaik * dt
        val condong = dongak + (blkg - depan) / 2.75f + if (jalan) (-gerak.percepatan * 0.009f).coerceIn(-0.022f, 0.03f) * (if (a == null) 1 else 0) else 0f
        vAngguk += (condong - ayunan) * 130f * dt - vAngguk * min(1f, 8f * dt); ayunan += vAngguk * dt; s.angguk = ayunan
        if (abs(s.naik - turun) < 4e-4f && abs(vNaik) < 3e-3f && depan == 0f && blkg == 0f) { s.naik = turun; vNaik = 0f } else ada = true
        if (abs(ayunan - dongak) < 4e-4f && abs(vAngguk) < 3e-3f && condong == dongak) { ayunan = dongak; vAngguk = 0f; s.angguk = dongak } else ada = true

        if (jam > bebasSampai) {
            // Di tanjakan dilihat dari samping, supaya kemiringannya terlihat
            val lereng = abs(s.tanjak) > if (yawTujuan == 94f) .035f else .06f
            yawTujuan = if (lereng) 94f else if (jalan) KeadaanMobil.YAW_JALAN else KeadaanMobil.YAW_DIAM; pitchTujuan = if (lereng) 7f else 14f; jarakTujuan = if (lereng) 1.1f else 1f
            fokusTujuan[0] = 0f; fokusTujuan[1] = 0f; fokusTujuan[2] = .66f
        }
        val beda = ((yawTujuan - s.yaw + 540f) % 360f + 360f) % 360f - 180f
        s.yaw = ke(s.yaw, s.yaw + beda, 2.2f, 0.2f); s.pitch = ke(s.pitch, pitchTujuan, 2.2f, 0.1f); s.jarak = ke(s.jarak, jarakTujuan * (1 + tertutup * .35f), 2.4f, .003f); s.pusat = ke(s.pusat, tertutup, 4f, .003f)
        for (i in 0..2) s.fokus[i] = ke(s.fokus[i], fokusTujuan[i], 2.4f, .003f)

        for (i in 0..3) { s.pintu[i] = lurus(s.pintu[i], aktif(Bagian.entries[i]), 0.9f); s.jendela[i] = lurus(s.jendela[i], aktif(Bagian.entries[Bagian.JENDELA_DEPAN_KIRI.ordinal + i]), 2f) }
        val kunci = kunci()
        s.tirai = lurus(s.tirai, aktif(Bagian.SUNSHADE), 2.4f); s.gagang = lurus(s.gagang, kunci == false, .5f); s.lipat = lurus(s.lipat, aktif(Bagian.SPION_TERLIPAT) || kunci == true, 1.4f)
        s.kisi = ke(s.kisi, when (kisi()) { null -> .6f; true -> 1f; else -> 0f }, 3.5f, .01f)
        s.angin = lurus(s.angin, kisi() != null, .4f); if (s.angin > 0) ada = true
        s.bagasi = lurus(s.bagasi, aktif(Bagian.BAGASI), 1.6f); s.sunroof = lurus(s.sunroof, aktif(Bagian.SUNROOF), 2.2f)   // sunshade ikut terbuka sebesar sunroof, lihat lukis()
        s.kap = lurus(s.kap, aktif(Bagian.KAP_MESIN), 1.3f)
        // Semprot: air 1,4 detik, lalu disapu tiga kali. Bilah selalu menyelesaikan sapuannya sampai kembali parkir
        val air = aktif(Bagian.WASHER); if (air) { umurAir += dt; ada = true } else umurAir = 0f
        if (peragaan[Bagian.WASHER] && umurAir > 5f) { peragaan[Bagian.WASHER] = false; onStatus?.invoke(status) }
        s.semprot = lurus(s.semprot, air && umurAir < 1.4f, .15f)
        if (aktif(Bagian.WIPER) || (air && umurAir > .5f) || fasaWiper > 0f) {
            ada = true; val f = fasaWiper + dt / 1.45f
            fasaWiper = if (f < 1f) f else if (aktif(Bagian.WIPER) || (air && umurAir < 4f)) f - 1f else 0f
        }
        s.sapu = .5f - .5f * cos(2 * PI.toFloat() * fasaWiper)
        val dekat = aktif(Bagian.LAMPU); val jauh = aktif(Bagian.LAMPU_JAUH)
        s.dekat = lurus(s.dekat, dekat, .25f); s.jauh = lurus(s.jauh, jauh, .2f); s.drl = lurus(s.drl, aktif(Bagian.DRL) || dekat || jauh, .25f); s.belakang = lurus(s.belakang, dekat || jauh || aktif(Bagian.KABUT_BELAKANG), .25f)
        s.mundur = lurus(s.mundur, aktif(Bagian.MUNDUR), .15f); s.kabut = lurus(s.kabut, aktif(Bagian.KABUT_BELAKANG), .2f); s.rem = lurus(s.rem, aktif(Bagian.REM), 0.12f)
        val kedip = if (SystemClock.uptimeMillis() % 760 < 400) 1f else 0f
        val hazard = aktif(Bagian.HAZARD) || (StatusMobil.nyata(Bagian.SEIN_KIRI) == true && StatusMobil.nyata(Bagian.SEIN_KANAN) == true)
        val kiri = hazard || aktif(Bagian.SEIN_KIRI) || a == Adegan.BELOK_KIRI; val kanan = hazard || aktif(Bagian.SEIN_KANAN) || a == Adegan.BELOK_KANAN
        if (kiri || kanan) ada = true
        val k = if (kiri) kedip else 0f; val n = if (kanan) kedip else 0f
        val sejak = jam - kedipKunci; val kk = if (kunci != null && sejak < (if (kunci) 300 else 900)) { ada = true; if (sejak % 600 < 300) 1f else 0f } else 0f
        if (k != s.seinKiri || n != s.seinKanan) ada = true
        s.seinKiri = max(k, kk); s.seinKanan = max(n, kk); s.hazard = if (hazard) kedip else 0f
        s.alir = if (kiri || kanan) min(1f, SystemClock.uptimeMillis() % 760 / 260f) else 1f       // DRL bawah menyala berurutan
        s.laju = Laju.sekarang() ?: -1f

        // AC dan jok
        val ac = booleanArrayOf(aktif(Bagian.AC_WAJAH), aktif(Bagian.AC_KAKI), aktif(Bagian.AC_BELAKANG), aktif(Bagian.DEFOG_DEPAN)); for (i in 0..3) { s.udara[i] = lurus(s.udara[i], ac[i], .4f); if (s.udara[i] > 0) ada = true }
        s.defog = lurus(s.defog, aktif(Bagian.DEFOG_BELAKANG), 1.2f)
        val vt = booleanArrayOf(aktif(Bagian.VENTILASI_PENGEMUDI), aktif(Bagian.VENTILASI_DEPAN)); val pj = booleanArrayOf(aktif(Bagian.PIJAT_PENGEMUDI), aktif(Bagian.PIJAT_DEPAN)); val jokHidup = vt.any { it } || pj.any { it }
        for (i in 0..1) { s.ventilasi[i] = lurus(s.ventilasi[i], vt[i], .4f); s.pijat[i] = lurus(s.pijat[i], pj[i], .4f); if (s.ventilasi[i] > 0 || s.pijat[i] > 0) ada = true }
        s.koper = lurus(s.koper, peragaan.beban == 2, .6f); s.ukur = lurus(s.ukur, peragaan.beban > 0, .5f)

        // Isi kabin
        val kabin = aktif(Bagian.LAMPU_KABIN); val ambien = aktif(Bagian.AMBIENT)
        s.kabin = lurus(s.kabin, kabin, .4f)
        val visor = aktif(Bagian.LAMPU_VISOR); val layar = aktif(Bagian.LAYAR_DASBOR); val speaker = aktif(Bagian.SPEAKER); val legrest = aktif(Bagian.LEG_REST)
        s.visor = lurus(s.visor, visor, .7f); s.legrest = lurus(s.legrest, legrest, 1.8f); s.suara = lurus(s.suara, speaker || suaraHp, .4f)
        for (i in 0..2) s.ambien[i] = ke(s.ambien[i], if (ambien) AMBIEN[peragaan.ambien].second[i] else 0f, 4f, .01f)
        for (i in 0..1) {
            val mj = if (i == 0) Bagian.JOK_PENGEMUDI_MAJU else Bagian.JOK_DEPAN_MAJU; val sd = if (i == 0) Bagian.JOK_PENGEMUDI_SANDAR else Bagian.JOK_DEPAN_SANDAR
            val tm = StatusMobil.nyataPosisi(mj) ?: when (peragaan.jok[i]) { 1 -> 1f; 2, 3 -> 0f; else -> .5f }; val ts = StatusMobil.nyataPosisi(sd) ?: if (peragaan.jok[i] == 3) 1f else 0f
            if (s.jokMaju[i] != tm) { ada = true; s.jokMaju[i] += (tm - s.jokMaju[i]).coerceIn(-dt / 2.4f, dt / 2.4f) }
            if (s.jokSandar[i] != ts) { ada = true; s.jokSandar[i] += (ts - s.jokSandar[i]).coerceIn(-dt / 2.4f, dt / 2.4f) }
            s.lipat2[i] = lurus(s.lipat2[i], aktif(if (i == 0) Bagian.LIPAT_KIRI else Bagian.LIPAT_KANAN), 1.1f)
        }
        val berisi = jokHidup || ac.any { it } || peragaan.setir > 0 || Bagian.KURSI.any { aktif(it) } || peragaan.jok.any { it > 0 } || visor || layar || speaker || legrest || s.lipat2.any { it > 0 }
        if (abs(s.belok) > .05f && jalan) tembusSampai = jam + 1800
        // Bodi tembus pandang hanya saat ada yang perlu dilihat di dalam
        val lihatDalam = peragaan.tembus || kabin || ambien || berisi || jam < tembusSampai
        if (jam < tembusSampai || jam < raihSampai || (s.suara > 0 && s.tembus > 0)) ada = true   // gelombang suara hanya digambar saat kabin terlihat
        s.tembus = lurus(s.tembus, lihatDalam, .6f)
        for (i in 0..4) {
            val duduk = aktif(Bagian.KURSI[i]) || (i == 0 && StatusMobil.nyata(Bagian.KURSI_PENGEMUDI) == null && (jalan || jam < raihSampai + 400 || (lihatDalam && !layar && !jokHidup) || s.tirai > 0))   // pengemudi tidak menutupi layar spedometer yang sedang dilihat
            s.orang[i] = lurus(s.orang[i], duduk, .35f)
            val b = Bagian.SABUK[i]; s.sabuk[i] = if (StatusMobil.nyata(b) != null || peragaan[Bagian.KURSI[i]]) (if (aktif(b)) 1f else 0f) else -1f
            if (s.sabuk[i] == 0f && s.tembus > .5f) ada = true  // tanda merah berdenyut
        }
        s.raih = lurus(s.raih, jam < raihSampai, .35f)
        s.malam = ke(s.malam, max(if (HomeTheme.isDark(context)) .45f else 0f, if (kabin || ambien || jauh || visor || speaker) .8f else 0f), 3f, .01f)

        // Pengisian daya
        val ccs2 = aktif(Bagian.COLOK_CCS2); val v2l = aktif(Bagian.COLOK_V2L) && !ccs2
        s.tutup = lurus(s.tutup, aktif(Bagian.TUTUP_CHARGER) || ccs2 || v2l || s.ccs2 > 0 || s.v2l > 0, .7f)
        s.ccs2 = lurus(s.ccs2, ccs2 && s.tutup > .9f && s.v2l == 0f, .8f); s.v2l = lurus(s.v2l, v2l && s.tutup > .9f && s.ccs2 == 0f, .8f)
        if (s.ccs2 > 0 || s.v2l > 0) ada = true
        s.denyut = (s.denyut + dt * .55f) % 1f
        return ada
    }

    // ---------------- permukaan gambar ----------------

    override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
        utama.removeCallbacks(siapkan)
        utama.post(siapkan)
    }
    private val siapkan = Runnable {
        val t = surfaceTexture
        if (t == null || !isAttachedToWindow || pelukis != null) return@Runnable
        ukuranGambar(t, width, height)
        pelukis = Pelukis(context.applicationContext, t, width / KECIL, height / KECIL) { utama.post { pelukis?.selesai(); pelukis = null; tidur(); onGagal() } }
        bangun(paksa = true)
    }
    /** Emulator tanpa GPU (hanya untuk uji) menggambar sepertiga ukuran; HP sungguhan selalu ukuran penuh. */
    private fun ukuranGambar(t: SurfaceTexture, w: Int, h: Int) { if (KECIL > 1) t.setDefaultBufferSize(w / KECIL, h / KECIL) }
    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) { ukuranGambar(t, w, h); pelukis?.ukuran(w / KECIL, h / KECIL); bangun(paksa = true) }
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
        tidur(); utama.removeCallbacks(siapkan)
        val p = pelukis ?: return true
        pelukis = null; p.selesai(t) // dilepas oleh utas gambar setelah gambar terakhir selesai
        return false
    }
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}

    /** tangan: 1 kiri, -1 kanan; pintu: 0 titik di kabin, 1..4 titik ikut pintu itu. */
    private class Raih(val tangan: Int, val pintu: Int, vararg val titik: Float)
    companion object {
        val AMBIEN = listOf("biru" to floatArrayOf(.08f, .42f, 1f), "ungu" to floatArrayOf(.55f, .12f, 1f), "merah" to floatArrayOf(1f, .07f, .05f), "hijau" to floatArrayOf(.08f, .9f, .35f), "putih" to floatArrayOf(.8f, .8f, .75f))
        private val KECIL get() = if (Log.isLoggable("Mobil3D", Log.DEBUG)) 3 else 1
        private val LAYAR = Raih(1, 0, .575f, -.10f, 1.09f); private val TUAS_KIRI = Raih(1, 0, .47f, -.22f, .99f); private val KACA = Raih(-1, 0, .30f, -.76f, .87f); private val ATAP = Raih(1, 0, .28f, -.04f, 1.49f)
        private val RAIH = mapOf(
            Bagian.PINTU_DEPAN_KANAN to Raih(-1, 2, .32f, -.80f, .88f), Bagian.JENDELA_DEPAN_KIRI to KACA, Bagian.JENDELA_DEPAN_KANAN to KACA, Bagian.JENDELA_BELAKANG_KIRI to KACA, Bagian.JENDELA_BELAKANG_KANAN to KACA,
            Bagian.SUNROOF to ATAP, Bagian.SUNSHADE to ATAP, Bagian.LAMPU_KABIN to ATAP, Bagian.HAZARD to ATAP, Bagian.LAMPU_VISOR to Raih(1, 0, .30f, -.24f, 1.38f), Bagian.SPEAKER to LAYAR, Bagian.BAGASI to LAYAR, Bagian.AMBIENT to LAYAR, Bagian.TUTUP_CHARGER to LAYAR, Bagian.KABUT_BELAKANG to TUAS_KIRI,
            Bagian.DRL to TUAS_KIRI, Bagian.LAMPU to TUAS_KIRI, Bagian.LAMPU_JAUH to TUAS_KIRI, Bagian.SEIN_KIRI to TUAS_KIRI, Bagian.SEIN_KANAN to TUAS_KIRI, Bagian.MUNDUR to Raih(-1, 0, .47f, -.58f, .99f))
    }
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

/** Lubang jalan pada adegan peragaan: jarak di belakang lubang pertama, dan letak kiri/kanan. */
private val LUBANG = arrayOf(floatArrayOf(0f, .80f), floatArrayOf(1.7f, -.80f), floatArrayOf(3.1f, .80f))

/** Utas OpenGL milik satu tampilan. Urutan gambar dan rumusnya sama dengan alat/mobil3d/mobil.js. */
private class Pelukis(private val c: Context, private val tekstur: SurfaceTexture, @Volatile private var w: Int, @Volatile private var h: Int, private val gagal: () -> Unit) {
    private val utas = HandlerThread("mobil3d", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val tangan = Handler(utas.looper)
    private var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
    private var srf: EGLSurface = EGL14.EGL_NO_SURFACE
    // Satu program tiap jenis gambar (MODE di shader), supaya tiap benda hanya menjalankan hitungan yang dipakainya.
    // Nilai uniform disimpan di sini dan baru dikirim ke program yang sedang dipakai, hanya bila berubah.
    private class Nilai(var a: FloatArray, val bulat: Boolean) { var versi = 1; val letak = IntArray(5) { -2 }; val terkirim = IntArray(5) }
    private val program = IntArray(5)
    private val nilai = HashMap<String, Nilai>()
    private var kini = 0
    private var dasborLalu = 0L; private var bingkaiLalu = 0L; private var lamaBingkai = 33L
    private val jala = HashMap<String, IntArray>() // vao, jumlah indeks
    private var kosong = 0
    private var buram = 0; private var tLayar = 0; private var fbo = 0; private var giliran = false; private var catLayar: FloatArray? = null
    private var rusak = false
    @Volatile private var menunggu = false
    @Volatile private var berhenti = false

    init { jalankan { siapkan() } }

    private fun jalankan(kerja: () -> Unit) {
        tangan.post {
            if (rusak || berhenti) return@post
            try { kerja() } catch (t: Throwable) { rusak = true; if (!berhenti) { Log.e("AutoHub", "MOBIL3D gagal", t); gagal() } }
        }
    }

    fun ukuran(w: Int, h: Int) { this.w = w; this.h = h }

    fun gambar(s: KeadaanMobil) {
        if (menunggu) return // HP sedang sibuk: lewati gambar ini, jangan menumpuk antrean
        menunggu = true
        val k = s.salin()
        jalankan { menunggu = false; if (w > 0 && h > 0) { gambarSemua(k); if (!EGL14.eglSwapBuffers(dpy, srf)) throw IllegalStateException("swap ${EGL14.eglGetError()}") } }
    }

    fun selesai(lepas: SurfaceTexture? = null) {
        berhenti = true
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
        val cfg = (if (PAKSA) null else pilih(4)) ?: pilih(0) ?: error("tanpa OpenGL ES 3")
        ctx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(ctx != EGL14.EGL_NO_CONTEXT) { "konteks" }
        srf = EGL14.eglCreateWindowSurface(dpy, cfg, tekstur, intArrayOf(EGL14.EGL_NONE), 0)
        check(srf != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(dpy, srf, srf, ctx)) { "permukaan" }

        // Tanpa GPU sungguhan satu gambar bisa makan belasan detik dan menahan seluruh layar HP
        val gpu = GLES30.glGetString(GLES30.GL_RENDERER).orEmpty()
        check(PAKSA || listOf("swiftshader", "llvmpipe", "softpipe").none { gpu.contains(it, true) }) { "tanpa GPU: $gpu" }

        for (k in program.indices) {
            val prog = GLES30.glCreateProgram(); program[k] = prog
            for ((jenis, nama) in listOf(GLES30.GL_VERTEX_SHADER to "mobil.vert", GLES30.GL_FRAGMENT_SHADER to "mobil.frag")) {
                val sh = GLES30.glCreateShader(jenis)
                GLES30.glShaderSource(sh, c.assets.open("mobil3d/$nama").use { it.readBytes().decodeToString() }.replaceFirst("\n", "\n#define MODE $k\n"))
                GLES30.glCompileShader(sh)
                val ok = IntArray(1); GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, ok, 0)
                check(ok[0] != 0) { "$nama $k: ${GLES30.glGetShaderInfoLog(sh)}" }
                GLES30.glAttachShader(prog, sh); GLES30.glDeleteShader(sh)
            }
            GLES30.glLinkProgram(prog)
            val ok = IntArray(1); GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, ok, 0)
            check(ok[0] != 0) { GLES30.glGetProgramInfoLog(prog) }
        }
        nilai.clear(); kini = 0; GLES30.glUseProgram(program[0])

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
            if (n[0] == 'n') GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RG16F, tw, th, 0, GLES30.GL_RG, GLES30.GL_HALF_FLOAT, potong(tw * th * 4)) // arah permukaan
            else GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, tw, th, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, potong(tw * th * 4))
            for (p in intArrayOf(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_LINEAR)
            for (p in intArrayOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_CLAMP_TO_EDGE)
            i("u" + n.replaceFirstChar { it.uppercase() }, i)
        }
        // gambar mobil untuk kedua layar dasbor: kiri 640x448 layar tengah, kanan 384x448 layar spedometer
        val t = IntArray(2); GLES30.glGenTextures(2, t, 0); buram = t[0]; tLayar = t[1]
        for (n in 0..1) {
            pasang(t[n]); GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, if (n == 0) 1 else 1024, if (n == 0) 1 else 448, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            for (p in intArrayOf(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_LINEAR)
            for (p in intArrayOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_CLAMP_TO_EDGE)
        }
        i("uLayar", 15)
        val rb = IntArray(1); GLES30.glGenRenderbuffers(1, rb, 0); GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb[0]); GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, 1024, 448)
        val fb = IntArray(1); GLES30.glGenFramebuffers(1, fb, 0); fbo = fb[0]; GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tLayar, 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, rb[0])
        check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "layar dasbor" }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val v = IntArray(1); GLES30.glGenVertexArrays(1, v, 0); kosong = v[0]
        val e = GLES30.glGetError(); check(e == 0) { "GL $e" }
        Log.i("AutoHub", "MOBIL3D siap ${w}x$h $gpu")
    }

    private fun kirim(n: String, q: Nilai) {
        if (q.letak[kini] == -2) q.letak[kini] = GLES30.glGetUniformLocation(program[kini], n)
        val l = q.letak[kini]; if (l < 0 || q.terkirim[kini] == q.versi) return
        q.terkirim[kini] = q.versi; val a = q.a
        when {
            q.bulat -> GLES30.glUniform1i(l, a[0].toInt())
            a.size == 1 -> GLES30.glUniform1f(l, a[0])
            a.size == 2 -> GLES30.glUniform2f(l, a[0], a[1])
            a.size == 3 -> GLES30.glUniform3f(l, a[0], a[1], a[2])
            a.size == 4 -> GLES30.glUniform4f(l, a[0], a[1], a[2], a[3])
            a.size == 16 -> GLES30.glUniformMatrix4fv(l, 1, false, a, 0)
            else -> GLES30.glUniform1fv(l, a.size, a, 0)
        }
    }
    private fun isi(n: String, a: FloatArray, bulat: Boolean = false) {
        val q = nilai[n]
        if (q == null) { val baru = Nilai(a.copyOf(), bulat); nilai[n] = baru; kirim(n, baru); return }
        if (!q.a.contentEquals(a)) { a.copyInto(q.a); q.versi++ }
        kirim(n, q)
    }
    private fun f(n: String, vararg v: Float) = isi(n, v)
    private fun i(n: String, v: Int) = isi(n, floatArrayOf(v.toFloat()), true)
    private fun v3(n: String, v: FloatArray) = isi(n, v)
    private fun mode(k: Int) { if (k != kini) { kini = k; GLES30.glUseProgram(program[k]); for ((n, q) in nilai) kirim(n, q) } }

    private fun benda(nama: String, m: FloatArray) {
        val j = jala[nama] ?: return
        isi("uModel", m)
        GLES30.glBindVertexArray(j[0]); GLES30.glDrawElements(GLES30.GL_TRIANGLES, j[1], GLES30.GL_UNSIGNED_SHORT, 0)
    }

    // ---- orang: lengan dua ruas dari bahu ke tangan, siku ditarik ke arah [siku] ----
    private fun acuan(x: FloatArray, t: FloatArray): FloatArray { val y = satuan(silang(floatArrayOf(.01f, .02f, 1f), x)); val z = silang(x, y); return floatArrayOf(x[0], x[1], x[2], 0f, y[0], y[1], y[2], 0f, z[0], z[1], z[2], 0f, t[0], t[1], t[2], 1f) }
    private fun rentang(a: FloatArray, b: FloatArray, nama: String = "ruas") {
        val d = kurang(b, a); val l = panjang(d)
        f("uUkur", l, 1f, 1f); benda(nama, acuan(satuan(d), a)); f("uUkur", 1f, 1f, 1f)
    }
    private fun lengan(bahu: FloatArray, ke: FloatArray, siku: FloatArray) {
        var tuju = ke; val d = kurang(tuju, bahu); var l = panjang(d); val x = satuan(d)
        if (l > LENGAN * 1.98f) { l = LENGAN * 1.98f; tuju = tambah(bahu, x, l) }
        val t = satuan(tambah(siku, x, -titik(siku, x)))
        val e = tambah(tambah(bahu, x, l / 2), t, sqrt(max(0f, LENGAN * LENGAN - l * l / 4)))
        rentang(bahu, e); rentang(e, tuju); benda("sendi", geser(bahu[0], bahu[1], bahu[2])); benda("sendi", kali(geser(e[0], e[1], e[2]), skala(.92f, .92f, .92f)))
        benda("tangan", acuan(satuan(kurang(tuju, e)), tuju))
    }

    private fun pasang(t: Int) { GLES30.glActiveTexture(GLES30.GL_TEXTURE15); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t) }

    /** Layar dasbor digambar bergantian, hanya saat isi kabin terlihat (atau warna bodi berubah), dan lebih jarang di HP yang lambat. */
    private fun gambarSemua(s: KeadaanMobil) {
        val baru = catLayar !== s.cat; val saat = SystemClock.uptimeMillis()
        lamaBingkai = (lamaBingkai * 3 + (saat - bingkaiLalu).coerceIn(16, 1500)) / 4; bingkaiLalu = saat
        if (baru || (s.tembus > .01f || s.sunroof > 0 || s.pintu.any { it > 0 }) && saat - dasborLalu >= max(100L, lamaBingkai * 6)) {
            dasborLalu = saat; catLayar = s.cat; pasang(buram); GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo); giliran = !giliran
            val k = s.salin().apply { tembus = 0f; tembusRoda = 0f; jarak = 1f; pusat = 0f; fokus[0] = 0f; fokus[1] = 0f; fokus[2] = .66f; orang.fill(0f); angin = 0f; malam = 0f; polisi = 99f; lubang = 99f; tanjak = 0f; miring = 0f }
            if (baru || giliran) { k.yaw = 146f; k.pitch = 24f; lukis(k, 640, 448, 0) }
            if (baru || !giliran) { k.yaw = 40f; k.pitch = 22f; lukis(k, 384, 448, 640) }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }
        pasang(tLayar); lukis(s, w, h, -1)
    }

    /** kiri < 0: gambar utama. Selain itu: gambar kecil untuk layar dasbor, mulai dari titik itu. */
    private fun lukis(s: KeadaanMobil, w: Int, h: Int, kiri: Int) {
        val kecil = kiri >= 0
        GLES30.glViewport(max(0, kiri), 0, w, h); if (kecil) { GLES30.glEnable(GLES30.GL_SCISSOR_TEST); GLES30.glScissor(kiri, 0, w, h) }
        GLES30.glDepthMask(true); if (kecil) GLES30.glClearColor(.15f, .19f, .29f, 1f) else GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT); GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        val rad = PI.toFloat() / 180f
        val aspek = w.toFloat() / h; val ya = s.yaw * rad; val pi = s.pitch * rad; val fov = 26f * rad
        // Jarak kamera supaya seluruh mobil muat di layar tegak maupun mendatar; dari dekat (jarak < .5) yang dilihat hanya satu bagian
        val lebar = .92f * (abs(sin(ya)) * 2.45f + abs(cos(ya)) * 1.1f) + .25f
        val tinggi = .92f * (sin(pi) * (abs(cos(ya)) * (2.45f + s.bagasi * .5f) + abs(sin(ya)) * 1.1f) + cos(pi) * .85f)
        val jr = max(max(lebar / aspek.pow(((s.jarak - .2f) / .3f).coerceIn(0f, 1f)), 1.18f), tinggi) / tan(fov / 2) * s.jarak + 1.2f
        // tanjakan: jalan dan mobil dimiringkan bersama, jadi arah kamera diubah ke ruang yang miring itu
        val lereng = kali(putar(-s.tanjak, 0f, 1f, 0f), putar(s.miring, 1f, 0f, 0f))
        fun balik(a: FloatArray) = FloatArray(3) { lereng[it * 4] * a[0] + lereng[it * 4 + 1] * a[1] + lereng[it * 4 + 2] * a[2] }
        var mata = floatArrayOf(s.fokus[0] + jr * cos(pi) * cos(ya), s.fokus[1] + jr * cos(pi) * sin(ya), s.fokus[2] + jr * sin(pi))
        val dpn = satuan(kurang(s.fokus, mata)); var knn = satuan(silang(dpn, floatArrayOf(0f, 0f, 1f))); var ats = silang(knn, dpn)
        val pandang = floatArrayOf(knn[0], ats[0], -dpn[0], 0f, knn[1], ats[1], -dpn[1], 0f, knn[2], ats[2], -dpn[2], 0f, -titik(knn, mata), -titik(ats, mata), titik(dpn, mata), 1f)
        val t = 1 / tan(fov / 2)
        val proyeksi = floatArrayOf(t / aspek, 0f, 0f, 0f, 0f, t, 0f, 0f, 0f, -s.pusat, -60.4f / 59.6f, -1f, 0f, 0f, -48f / 59.6f, 0f)
        isi("uVP", rantai(proyeksi, pandang, lereng)); mata = balik(mata); knn = balik(knn); ats = balik(ats)
        v3("uMata", mata); v3("uKanan", knn); v3("uAtas", ats); v3("uCat", s.cat); f("uUkur", 1f, 1f, 1f)
        v3("uCahaya", satuan(floatArrayOf(.35f, if (mata[1] > 0) .45f else -.45f, .85f)))
        f("uJalan", s.jalan); f("uGeser", s.geser); f("uMalam", s.malam); f("uTembus", s.tembus); f("uKisi", s.kisi); f("uTirai", s.tirai)
        f("uLampu", s.drl, s.dekat, s.rem, s.belakang); f("uLampu2", s.jauh, s.mundur, s.kabut, s.kabin); v3("uAmbien", s.ambien)
        f("uSein", s.seinKiri, s.seinKanan);
        f("uTembusRoda", s.tembusRoda); f("uLampu3", s.visor, min(1f, s.bagasi * 6), s.hazard, s.suara); f("uAlir", s.alir); f("uLaju", s.laju); f("uDefog", s.defog)

        // badan mengangguk saat melambat atau dipercepat, naik turun mengikuti jalan
        val badan = rantai(geser(0f, 0f, .35f + s.naik), putar(s.angguk, 0f, 1f, 0f), putar(s.guling, 1f, 0f, 0f), geser(0f, 0f, -.35f))
        fun engsel(x: Float, y: Float, a: Float) = rantai(badan, geser(x, y, 0f), putar(a, 0f, 0f, 1f), geser(-x, -y, 0f))
        val mp = arrayOf(engsel(.87f, .90f, -s.pintu[0] * 1.1f), engsel(.87f, -.90f, s.pintu[1] * 1.1f), engsel(-.172f, .91f, -s.pintu[2] * 1.15f), engsel(-.172f, -.91f, s.pintu[3] * 1.15f))
        val belakang = rantai(badan, geser(-1.68f, 0f, 1.56f), putar(s.bagasi * 1.30f, 0f, 1f, 0f), geser(1.68f, 0f, -1.56f))
        // bagian, letak, sisi: 1 kiri, -1 kanan, 0 keduanya
        val bagian = ArrayList<Triple<Int, FloatArray, Int>>(); bagian += Triple(0, badan, 0)
        for (n in 0..3) if (s.pintu[n] > 0) bagian += Triple(if (n < 2) 1 else 2, mp[n], if (n % 2 == 0) 1 else -1)
        if (s.bagasi > 0) bagian += Triple(5, belakang, 0)
        if (s.sunroof > 0) {
            val naik = min(1f, s.sunroof * 4)
            bagian += Triple(6, rantai(badan, geser(-.62f * max(0f, (s.sunroof - .15f) / .85f), 0f, .034f * naik), geser(.16f, 0f, 1.6f), putar(.010f * naik, 0f, 1f, 0f), geser(-.16f, 0f, -1.6f)), 0)
        }
        if (s.tutup > 0) bagian += Triple(7, engsel(1.315f, -.925f, s.tutup * 1.6f), -1)
        if (s.kap > 0) bagian += Triple(8, rantai(badan, geser(1.04f, 0f, 1.07f), putar(-s.kap * .88f, 0f, 1f, 0f), geser(-1.04f, 0f, -1.07f)), 0)
        val setir = rantai(badan, geser(.50f, -.40f, .965f), putar(-.42f, 0f, 1f, 0f), putar(s.setir, 1f, 0f, 0f))

        fun jok(n: Int) = kali(badan, geser(.10f + (s.jokMaju[n] - .5f) * .28f, if (n == 0) -.40f else .40f, 0f))
        fun sandar(n: Int) = rantai(jok(n), geser(-.17f, 0f, .60f), putar(-s.jokSandar[n] * .95f, 0f, 1f, 0f))
        fun tempat(n: Int) = if (n == 5) sandar(0) else if (n > 0) mp[n - 1] else badan
        /** Kulit hanya separuh kiri; sisi kanan = jala yang sama dicerminkan, dengan keadaan sisi itu. Kedua sisi jadi pasti sama di GPU mana pun. */
        fun kulitDua(m: FloatArray, sisi: Int) {
            for (k in 0..1) if (sisi == 0 || (sisi < 0) == (k == 1)) {
                isi("uBuka", floatArrayOf(0f, s.pintu[k], s.pintu[2 + k], 0f, 0f, s.bagasi, s.sunroof, k * s.tutup, s.kap))
                f("uJendela", s.jendela[k], s.jendela[2 + k]); f("uKanan1", k.toFloat()); f("uSeinSisi", if (k == 1) s.seinKanan else s.seinKiri)
                benda("kulit", if (k == 1) kali(m, CERMIN) else m)
            }
        }
        var cermin = false   // pantulan di lantai dan gambar kecil tidak memerlukan tebal pintu
        fun kulit(luar: Boolean) {
            for ((b, m, sisi) in bagian) {
                i("uBagian", b)
                // Beberapa lapis ke dalam memberi tebal pada pintu dan kusen; hanya perlu saat ada yang terbuka
                for (l in if (luar || b == 6) TIPIS else if (b == 7 || b == 8) PELAT else if (!kecil && !cermin && bagian.size > 1) TEBAL else BIASA) { f("uMasuk", l); kulitDua(m, sisi) }
            }
            f("uMasuk", 0f)
        }
        fun padat() {
            mode(2); f("uMasuk", 0f)
            benda("kabin", badan); if (s.tembusRoda < .5f) benda("ceruk", badan); benda("rel", badan); benda("sirip", belakang); if (s.koper > 0) benda("koper", rantai(badan, geser(-1.68f, 0f, .645f), skala(s.koper, s.koper, s.koper), geser(1.68f, 0f, -.645f))); if (s.kap > 0) benda("mesin", badan)
            if (s.tembus < .6f) {
                val pj = .06f + 1.42f * (1 - max(s.tirai, s.sunroof * .48f)); val dasar = kali(badan, geser(-1.29f, 0f, 0f))
                f("uUkur", pj, 1f, 1f); benda("tirai", dasar); f("uUkur", 1f, 1f, 1f); benda("tiraib", kali(dasar, geser(pj, 0f, 0f))) }; benda("setir", setir)
            for (n in 0..1) {
                benda("jok", jok(n)); benda("sandar", sandar(n)); benda("visor", rantai(badan, geser(.33f, if (n == 0) -.38f else .38f, 1.512f), putar(-s.visor * 1.75f, 0f, 1f, 0f)))
                benda(if (n == 0) "sandar2l" else "sandar2r", rantai(badan, geser(-1.05f, 0f, .66f), putar(s.lipat2[n] * 1.72f, 0f, 1f, 0f)))
            }
            f("uUkur", 1f, 1f, 1 + .75f * s.legrest); benda("legrest", rantai(jok(1), geser(.25f, 0f, .485f), putar(-s.legrest * 1.22f, 0f, 1f, 0f))); f("uUkur", 1f, 1f, 1f)
            benda("ambpintu", mp[0]); benda("ambpintu", kali(mp[1], CERMIN))
            if (s.tembus > .01f || s.suara > .01f) for (q in SPEAKER) {
                val z = satuan(floatArrayOf(q[4], q[5], q[6])); val x = satuan(silang(floatArrayOf(.01f, .02f, 1f), z)); val y = silang(z, x); val r = q[3]
                benda("speaker", kali(tempat(q[7].toInt()), floatArrayOf(x[0] * r, x[1] * r, x[2] * r, 0f, y[0] * r, y[1] * r, y[2] * r, 0f, z[0] * r, z[1] * r, z[2] * r, 0f, q[0], q[1], q[2], 1f)))
            }
            val m1 = kali(mp[1], CERMIN); val m3 = kali(mp[3], CERMIN); val lp = rantai(geser(.70f, .885f, 0f), putar(s.lipat * 1.15f, 0f, 0f, 1f), geser(-.70f, -.885f, 0f))
            benda("spion", kali(mp[0], lp)); benda("spion", kali(m1, lp))
            if (s.gagang > 0) { val g = geser(0f, .034f * s.gagang, 0f); benda("gagangd", kali(mp[0], g)); benda("gagangd", kali(m1, g)); benda("gagangb", kali(mp[2], g)); benda("gagangb", kali(m3, g)) }
            benda("lisd", mp[0]); benda("lisd", m1); benda("lisb", mp[2]); benda("lisb", m3)
            for (n in 0..3) { // kedua sisi memakai velg yang sama arahnya, jadi roda kanan diputar balik, bukan dicerminkan
                val x = if (n < 2) 1.378f else -1.372f; val y = (if (n < 2) .815f else .81f) * if (n % 2 == 0) 1 else -1
                benda("roda", rantai(geser(x, y, .350f + s.ayun[n]), putar((if (x > 0) s.belok else 0f) + if (y > 0) 0f else PI.toFloat(), 0f, 0f, 1f), (s.putaran + if (n < 2) s.putaranSlip[n] else 0f).let { putar(if (y > 0) it else -it, 0f, 1f, 0f) }))
            }
            // suspensi: peredam, pegas, dan lengan bawah; ujung bawah ikut roda, ujung atas ikut bodi
            if (s.tembusRoda > .01f) for (n in 0..3) {
                val x = if (n < 2) 1.378f else -1.372f; val t = if (n % 2 == 0) 1f else -1f
                val a = floatArrayOf(x, t * .60f, .40f + s.ayun[n]); val b = ubah(badan, x, t * .56f, .90f); val p = .66f * (b[2] - a[2]); val bw = floatArrayOf(x, t * .68f, .27f + s.ayun[n])
                rentang(a, b, "batang"); rentang(bw, ubah(badan, x - .10f, t * .28f, .27f), "batang"); rentang(bw, ubah(badan, x + .14f, t * .28f, .27f), "batang")
                f("uUkur", 1f, 1f, p / .30f); benda("pegas", geser(x, t * .575f, b[2] - p)); f("uUkur", 1f, 1f, 1f)
            }
            // wiper: dua bilah menyusuri lengkung kaca depan
            for (wp in WIPER) {
                val a = wp[3] + (wp[4] - wp[3]) * s.sapu
                fun q(r: Float, naik: Float) = kacaDepan(wp[0] - .85f * r * sin(a), wp[1] + r * cos(a), naik).let { ubah(badan, it[0], it[1], it[2]) }
                rentang(q(0f, .025f), q(wp[2] * .55f, .045f), "bilah")
                for (n in 0..3) rentang(q(wp[2] * (.14f + .215f * n), .012f), q(wp[2] * (.14f + .215f * (n + 1)), .012f), "bilah")
            }
            if (s.lubang < 50) for (q in LUBANG) if (abs(s.lubang + q[0]) < 7) benda("lubang", geser(s.lubang + q[0], q[1], 0f))
            if (abs(s.polisi) < 7) benda("polisi", geser(s.polisi, 0f, 0f))
            if (s.tutup > 0) {
                benda("port", kali(badan, geser(1.145f, -.845f, .868f)))
                if (s.ccs2 > 0) { f("uCat", .70f, .72f, .74f); benda("ccs2", kali(badan, geser(1.145f, -.845f - (1 - s.ccs2) * .45f, .868f))) }
                if (s.v2l > 0) { f("uCat", .07f, .28f, .55f); benda("v2l", kali(badan, geser(1.145f, -.845f - (1 - s.v2l) * .45f, .868f))) }
            }
            for (n in 0..4) {
                val o = s.orang[n]; if (o < .01f) continue
                val k = KURSI[n]; val dasar = kali(if (n < 2) jok(n) else kali(badan, geser(k[0], k[1], k[2])), skala(o, o, o))
                val m = rantai(dasar, geser(-.10f, 0f, .70f), putar(if (n < 2) -s.jokSandar[n] * .95f else 0f, 0f, 1f, 0f), geser(.10f, 0f, -.70f), putar(if (n == 0) s.setir * .03f else 0f, 1f, 0f, 0f))
                v3("uCat", BAJU[n]); benda("orang", m); benda("paha", dasar); benda("betis", rantai(dasar, geser(.33f, 0f, .73f), putar(if (n == 1) -s.legrest * .78f else 0f, 0f, 1f, 0f))); benda("kepala", rantai(m, geser(-.205f, 0f, 1.17f), putar(if (n == 0) s.toleh else 0f, 0f, 0f, 1f)))
                if (n > 0) benda("lengan", m) else if (o > .99f) for (sisi in intArrayOf(1, -1)) {
                    val pegang = ubah(setir, -.02f, sisi * .173f, .0456f); val r = if (s.tanganRaih == sisi) s.raih else 0f
                    val tuju = if (r > 0) ubah(if (s.raihPintu > 0) mp[s.raihPintu - 1] else badan, s.titikRaih[0], s.titikRaih[1], s.titikRaih[2]).let { q -> FloatArray(3) { pegang[it] + (q[it] - pegang[it]) * r } } else pegang
                    lengan(ubah(m, -.205f, sisi * .20f, 1.125f), tuju, floatArrayOf(-.1f, sisi * .55f, -1f))
                }
                if (s.sabuk[n] > .01f) { f("uCat", .06f, .62f, .34f); benda("sabuk", if (k[1] < 0) kali(m, CERMIN) else m) }
            }
            v3("uCat", s.cat); mode(0)
            if (s.tembus <= .01f && s.tembusRoda <= .01f) kulit(false) else { // tembus pandang: hanya lapisan terdepan yang terlihat
                GLES30.glColorMask(false, false, false, false); kulit(true); GLES30.glColorMask(true, true, true, true)
                GLES30.glDepthFunc(GLES30.GL_LEQUAL); GLES30.glEnable(GLES30.GL_BLEND); kulit(true); GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDepthFunc(GLES30.GL_LESS)
            }
        }
        fun kaca() { mode(1); for ((b, m, sisi) in bagian) if (b < 7) { i("uBagian", b); kulitDua(m, sisi) } }

        GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glDisable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        if (!kecil) { f("uCermin", 1f); cermin = true; padat(); cermin = false; GLES30.glEnable(GLES30.GL_BLEND); GLES30.glDepthMask(false); kaca(); GLES30.glDepthMask(true); GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT) }
        f("uCermin", 0f); GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glDepthMask(false); mode(3); GLES30.glBindVertexArray(kosong); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDepthMask(true); GLES30.glDisable(GLES30.GL_BLEND); padat()
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glDepthMask(false); kaca()

        // pendar lampu: arah (ax, ay) menentukan dari sisi mana cahayanya terlihat
        mode(4); f("uMasuk", 0f); GLES30.glBindVertexArray(kosong)
        fun pendar(x: Float, y: Float, z: Float, r: Float, c: FloatArray, k: Float, ax: Float = 0f, ay: Float = 0f) {
            if (k <= .01f) return
            val q = ubah(badan, x, y, z); val a = satuan(kurang(mata, q)); val kuat = if (ax != 0f || ay != 0f) max(0f, a[0] * ax + a[1] * ay) else 1f
            if (kuat < .02f) return
            f("uTitik", q[0] + a[0] * .12f, q[1] + a[1] * .12f, q[2] + a[2] * .12f, r)
            f("uCat", c[0] * k * kuat, c[1] * k * kuat, c[2] * k * kuat)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
        for (y in floatArrayOf(1f, -1f)) {
            val sein = if (y > 0) s.seinKiri else s.seinKanan
            pendar(1.994f, y * .844f, .86f, .30f, PUTIH, s.dekat * .6f, .9f, y * .4f); pendar(2.04f, y * .809f, .858f, .48f, BIRU, s.jauh * .95f, .95f, y * .3f); pendar(2.02f, y * .74f, .89f, .30f, BIRU, s.drl * .2f * (1 - sein), .9f, y * .4f)
            pendar(-2.02f, y * .84f, 1.03f, .34f, MERAH, s.rem * .55f * if (s.bagasi > 0) .3f else 1f, -.9f, y * .4f); pendar(-2.143f, y * .70f, 1.04f, .30f, BIRU, s.mundur * .6f * if (s.bagasi > 0) .2f else 1f, -1f)
            pendar(-2.236f, y * .68f, .675f, .32f, MERAH, s.kabut * .6f, -1f)
            pendar(2.05f, y * .78f, .50f, .36f, ORANYE, sein * .55f * s.alir, .8f, y * .5f); pendar(2.05f, y * .78f, .50f, .30f, BIRU, s.drl * .16f * (1 - sein), .9f, y * .4f); pendar(1.95f, y * .84f, .91f, .28f, ORANYE, sein * .6f, .8f, y * .5f); pendar(-1.97f, y * .87f, 1.05f, .28f, ORANYE, sein * .6f, -.8f, y * .5f)
            if (s.pintu[if (y > 0) 0 else 1] == 0f && s.lipat < .1f) pendar(.70f, y * 1.09f, 1.165f, .14f, ORANYE, sein * .6f, .5f, y * .7f)
        }
        // aliran udara di depan grille: masuk ke radiator saat kisi terbuka, dibelokkan ke atas kap saat tertutup
        if (s.angin > .01f) for (j in -3..3) for (q in 0..6) {
            val d = (s.denyut + q / 7f + abs(j) * .13f) % 1f; val y = j * .13f; val t = min(1f, d / .55f); val n = max(0f, (d - .55f) / .45f)
            val kuat = .7f * s.angin * sin(PI.toFloat() * min(1f, d * 1.02f)) * (1 - n * s.kisi); val r = .035f + .02f * (1 - n)
            if (n <= 0f) pendar(3.15f - .95f * t, y, .40f, r, UDARA, kuat) else {
                val x = 2.36f - .9f * n * n; val w = y * (1 + n); val z = .40f + .80f * sqrt(n)
                pendar(x + (2.20f - .10f * n - x) * s.kisi, w + (y - w) * s.kisi, z + (.385f - z) * s.kisi, r, UDARA, kuat)
            }
        }
        // air dari dua nosel menuju kaca depan
        if (s.semprot > .01f) for (y in floatArrayOf(-.34f, .30f)) for (j in 0..2) for (n in 0..5) {
            val d = (s.denyut * 2.5f + n / 6f) % 1f; val a = kacaDepan(1.20f, y, .01f); val b = kacaDepan(.74f - .05f * j, y + (j - 1) * .17f, .01f)
            pendar(a[0] + (b[0] - a[0]) * d, a[1] + (b[1] - a[1]) * d, a[2] + (b[2] - a[2]) * d + .32f * d * (1 - d), .045f + .07f * d, AIR, .75f * s.semprot * (1 - d * .5f))
        }
        // arus listrik di kabel: menuju mobil saat mengisi, keluar saat V2L
        if (s.ccs2 == 1f || s.v2l == 1f) for (n in 0..2) {
            var d = (s.denyut + n / 3f) % 1f; if (s.ccs2 == 1f) d = 1 - d
            val jalur = if (s.ccs2 == 1f) KABEL_CCS2 else KABEL_V2L; val q = d * 3; val r = min(2, q.toInt()); val l = q - r; val a = jalur[r]; val b = jalur[r + 1]
            pendar(a[0] + (b[0] - a[0]) * l, a[1] + (b[1] - a[1]) * l, a[2] + (b[2] - a[2]) * l, .11f, if (s.ccs2 == 1f) HIJAU else LISTRIK, .8f * sqrt(max(0f, sin(PI.toFloat() * d))))
        }
        // kursi terisi yang sabuknya diketahui tidak terpasang
        if (s.tembus > .5f) for (n in 0..4) if (s.orang[n] > .9f && s.sabuk[n] == 0f)
            pendar(KURSI[n][0] + .03f, KURSI[n][1], .98f, .16f, MERAH, (.35f + .25f * sin(s.denyut * 4 * PI.toFloat())) * s.tembus)
        // gelombang suara keluar dari tiap speaker; lampu visor dan lampu bagasi
        if (s.suara * s.tembus > .01f) {
            f("uMasuk", 1f); GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            SPEAKER.forEachIndexed { n, p ->
                val q = ubah(tempat(p[7].toInt()), p[0], p[1], p[2]); val a = satuan(kurang(mata, q))
                for (j in 0..1) {
                    val d = (s.denyut * 2 + j / 2f + n * .13f) % 1f; val k = 2.2f * s.suara * s.tembus * (1 - d)
                    f("uTitik", q[0] + a[0] * .05f, q[1] + a[1] * .05f, q[2] + a[2] * .05f, p[3] * (1 + 2.2f * d) + .03f * d)
                    f("uCat", .30f * k, .80f * k, k); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
                }
            }
            f("uMasuk", 0f); GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }
        for (y in floatArrayOf(.43f, -.43f)) pendar(.34f, y, 1.40f, .16f, PUTIH, s.visor * .9f * max(s.tembus, .25f))
        pendar(-1.80f, .57f, .90f, .30f, PUTIH, min(1f, s.bagasi * 6) * .7f, -.9f, -.5f)
        // semburan AC, asap, dan garis ukur: butir yang menutupi benda di belakangnya, terlihat menembus bodi
        val sisi = if (mata[1] > 0) 1f else -1f; val pi2 = PI.toFloat()
        fun biji(x: Float, y: Float, z: Float, r: Float, c: FloatArray, k: Float) {
            if (k <= .01f) return
            f("uTitik", x, y, z, r); f("uCat", c[0] * k, c[1] * k, c[2] * k); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
        fun alur(a: FloatArray, b: FloatArray, n: Int, kuat: Float, naik: Float) {
            if (kuat > .01f) for (j in 0 until n) {
                val d = (s.denyut * 2 + j.toFloat() / n + a[1] * 1.7f + 2) % 1f; val q = ubah(badan, a[0] + (b[0] - a[0]) * d, a[1] + (b[1] - a[1]) * d, a[2] + (b[2] - a[2]) * d + naik * 4 * d * (1 - d))
                biji(q[0], q[1], q[2], .016f + .030f * d, DINGIN, kuat * sin(pi2 * min(1f, d * 1.02f)))
            }
        }
        f("uMasuk", 2f); GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        for (y in floatArrayOf(-1f, 1f)) {
            for (g in floatArrayOf(.10f, .60f)) alur(floatArrayOf(.66f, y * g, .95f), floatArrayOf(0f, y * (.40f + (g - .35f) * .3f), 1.12f), 9, .8f * s.udara[0], .03f)
            for (g in floatArrayOf(-.09f, .09f)) alur(floatArrayOf(.64f, y * .40f + g, .66f), floatArrayOf(.40f, y * .40f + g, .24f), 7, .8f * s.udara[1], .04f)
            alur(floatArrayOf(-.18f, y * .07f, .58f), floatArrayOf(-.74f, y * .36f, .98f), 10, .8f * s.udara[2], .03f)
            for (g in floatArrayOf(.12f, .34f, .56f)) alur(kacaDepan(1f, y * g, -.05f), kacaDepan(.40f, y * g * .88f, -.05f), 9, .8f * s.udara[3], 0f)
        }
        // jok: udara keluar dari dudukan dan sandaran (ventilasi), titik pijat di sandaran menekan bergantian
        for (n in 0..1) {
            val dudukan = jok(n); val punggung = sandar(n)
            if (s.ventilasi[n] > .01f) for (y in floatArrayOf(-.14f, 0f, .14f)) for (j in 0..2) for (l in 0..1) {
                val d = (s.denyut * 1.5f + l * .5f + j * .31f + (y + .14f) * 2.1f) % 1f; val k = .85f * s.ventilasi[n] * sin(pi2 * d); val r = .014f + .018f * d; val z = .10f + j * .18f
                val p = ubah(dudukan, -.08f + j * .13f, y, .61f + .22f * d); biji(p[0], p[1], p[2], r, DINGIN, k)
                val q = ubah(punggung, -.055f - (z - .26f) * .26f + .20f * d, y, z + .05f * d); biji(q[0], q[1], q[2], r, DINGIN, k)
            }
            if (s.pijat[n] > .01f) {
                f("uMasuk", 1f)
                for (j in 0..3) for (y in floatArrayOf(-.09f, .09f)) {
                    val z = .04f + j * .145f; val t2 = (s.denyut * 2 + 1 - j * .22f) % 1f; val q = ubah(punggung, -.05f - (z - .26f) * .26f, y, z); val a = satuan(kurang(mata, q))
                    biji(q[0] + a[0] * .05f, q[1] + a[1] * .05f, q[2] + a[2] * .05f, .05f + .07f * t2, HANGAT, 2.4f * s.pijat[n] * max(0f, 1 - t2 * 1.4f))
                }
                f("uMasuk", 2f)
            }
        }
        // tidak ikut badan mobil: asap ban slip, garis ukur jarak ke tanah, dan garis mendatar pembanding tanjakan
        for (n in 0..1) if (s.slip[n] > .01f) {
            val y = if (n == 0) .815f else -.815f
            f("uMasuk", 1f); biji(1.378f, y * 1.22f, .35f, .50f + .03f * sin(s.denyut * 25), ORANYE, 1.3f * s.slip[n]); f("uMasuk", 2f); GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            for (j in 0..13) {
                val d = (s.denyut * 2 + j / 14f) % 1f; val g = sin(j * 7.3f)
                biji(1.12f - 1.10f * d, y * 1.15f + g * (.05f + .20f * d), .07f + .40f * d * d + .06f * abs(g), .10f + .24f * d, ASAP, .42f * s.slip[n] * (1 - d))
            }
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        }
        if (s.ukur > .01f) {
            val z = .172f + s.naik
            for (j in 0..8) biji(0f, sisi * 1.06f, z * j / 8, .014f, UKUR, s.ukur)
            for (j in -12..12) { biji(j * .03f, sisi * 1.06f, .004f, .014f, UKUR, s.ukur); biji(j * .03f, sisi * 1.06f, z, .014f, UKUR, s.ukur) }
        }
        if (abs(s.tanjak) > .02f) {
            val a = sign(s.tanjak); val r = balik(floatArrayOf(a, 0f, 0f)); val k = min(1f, abs(s.tanjak) * 20)
            for (j in 0..47) biji(-a * 2.35f + r[0] * j * .1f, sisi * 1.05f + r[1] * j * .1f, r[2] * j * .1f + .01f, .020f, KUNING, k)
        }
        f("uMasuk", 0f); GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true); GLES30.glDisable(GLES30.GL_BLEND)
    }

    private companion object {
        /** Hanya untuk uji di emulator: adb shell setprop log.tag.Mobil3D DEBUG */
        val PAKSA get() = Log.isLoggable("Mobil3D", Log.DEBUG)
        const val LENGAN = .30f
        val KURSI = arrayOf(floatArrayOf(.10f, -.40f, 0f), floatArrayOf(.10f, .40f, 0f), floatArrayOf(-.83f, .42f, .025f), floatArrayOf(-.83f, 0f, .025f), floatArrayOf(-.83f, -.42f, .025f))
        val BAJU = arrayOf(floatArrayOf(.16f, .30f, .52f), floatArrayOf(.55f, .24f, .22f), floatArrayOf(.22f, .42f, .33f), floatArrayOf(.58f, .46f, .20f), floatArrayOf(.40f, .30f, .50f))
        val MERAH = floatArrayOf(1f, .05f, .05f); val ORANYE = floatArrayOf(1f, .45f, .03f); val PUTIH = floatArrayOf(1f, .97f, .9f); val BIRU = floatArrayOf(.8f, .9f, 1f); val HIJAU = floatArrayOf(.1f, 1f, .45f); val LISTRIK = floatArrayOf(.15f, .6f, 1f)
        val KABEL_CCS2 = arrayOf(floatArrayOf(1.145f, -1.09f, .81f), floatArrayOf(1.165f, -1.225f, .45f), floatArrayOf(1.205f, -1.305f, .17f), floatArrayOf(1.395f, -1.545f, .11f))
        val KABEL_V2L = arrayOf(floatArrayOf(1.145f, -1.085f, .858f), floatArrayOf(1.145f, -1.175f, .668f), floatArrayOf(1.175f, -1.245f, .318f), floatArrayOf(1.165f, -1.395f, .113f))
        val CERMIN = skala(1f, -1f, 1f)
        /** Speaker Flyme Sound: 4 woofer, 4 tweeter, 5 mid-range, 1 subwoofer, 2 di sandaran kepala pengemudi. Letaknya perkiraan. x, y, z, jari-jari, arah, ikut: 0 bodi, 1..4 pintu, 5 sandaran pengemudi. */
        val SPEAKER = arrayOf(
            floatArrayOf(.52f, .815f, .50f, .082f, 0f, -1f, 0f, 1f), floatArrayOf(.52f, -.815f, .50f, .082f, 0f, 1f, 0f, 2f), floatArrayOf(-.62f, .815f, .52f, .075f, 0f, -1f, 0f, 3f), floatArrayOf(-.62f, -.815f, .52f, .075f, 0f, 1f, 0f, 4f),
            floatArrayOf(.84f, .64f, 1.10f, .026f, -.7f, -.6f, .4f, 0f), floatArrayOf(.84f, -.64f, 1.10f, .026f, -.7f, .6f, .4f, 0f), floatArrayOf(-.30f, .80f, 1.00f, .024f, 0f, -1f, 0f, 3f), floatArrayOf(-.30f, -.80f, 1.00f, .024f, 0f, 1f, 0f, 4f),
            floatArrayOf(.84f, 0f, 1.085f, .045f, -.5f, 0f, .87f, 0f), floatArrayOf(.66f, .81f, .80f, .042f, -.3f, -1f, 0f, 1f), floatArrayOf(.66f, -.81f, .80f, .042f, -.3f, 1f, 0f, 2f), floatArrayOf(-1.62f, .60f, 1.08f, .045f, .6f, -.8f, 0f, 0f), floatArrayOf(-1.62f, -.60f, 1.08f, .045f, .6f, .8f, 0f, 0f),
            floatArrayOf(-1.72f, -.575f, .80f, .11f, 0f, 1f, 0f, 0f), floatArrayOf(-.20f, .10f, .655f, .028f, 1f, .25f, 0f, 5f), floatArrayOf(-.20f, -.10f, .655f, .028f, 1f, -.25f, 0f, 5f))
        val DINGIN = floatArrayOf(.16f, .55f, 1f); val HANGAT = floatArrayOf(1f, .55f, .22f); val UKUR = floatArrayOf(.25f, 1f, .62f); val KUNING = floatArrayOf(1f, .78f, .22f); val ASAP = floatArrayOf(.62f, .65f, .70f)
        val UDARA = floatArrayOf(.35f, .75f, 1f)
        val AIR = floatArrayOf(.55f, .78f, 1f)
        /** Wiper mobil setir kanan: poros kanan (pengemudi) dan tengah; x, y, panjang, sudut parkir, sudut terjauh. */
        val WIPER = arrayOf(floatArrayOf(1.03f, -.60f, .64f, -.20f, 1.45f), floatArrayOf(1.19f, .08f, .46f, .26f, 1.70f))
        private val KACA = arrayOf(floatArrayOf(.28f, 1.582f), floatArrayOf(.42f, 1.524f), floatArrayOf(.61f, 1.428f), floatArrayOf(.82f, 1.302f), floatArrayOf(1f, 1.187f), floatArrayOf(1.1f, 1.125f), floatArrayOf(1.2f, 1.108f), floatArrayOf(1.5f, 1.082f))
        /** Titik di kaca depan, dinaikkan sedikit dari permukaannya. */
        fun kacaDepan(x: Float, y: Float, naik: Float): FloatArray {
            var n = 0; while (n < KACA.size - 2 && x > KACA[n + 1][0]) n++
            val a = KACA[n]; val b = KACA[n + 1]; val t = (x - a[0]) / (b[0] - a[0])
            return floatArrayOf(x + naik * .5f, y, a[1] + (b[1] - a[1]) * t - (.055f + .0375f * max(0f, x - .4f)) * (abs(y) / .8f).pow(2.4f) + naik * .85f)
        }
        val TIPIS = floatArrayOf(0f); val PELAT = floatArrayOf(0f, .008f); val BIASA = floatArrayOf(0f, .03f); val TEBAL = floatArrayOf(0f, .008f, .018f, .030f, .045f)

        private var simpanan = SoftReference<ByteBuffer>(null)
        /** Model 17 MB dibaca sekali; dilepas sendiri bila memori HP menipis. */
        @Synchronized fun model(c: Context): ByteBuffer = simpanan.get() ?: c.assets.open("mobil3d/ex5.bin").use { it.readBytes() }.let { b ->
            ByteBuffer.allocateDirect(b.size).apply { put(b); flip() }
        }.also { simpanan = SoftReference(it) }

        fun titik(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun silang(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun panjang(a: FloatArray) = hypot(hypot(a[0], a[1]), a[2])
        fun kurang(a: FloatArray, b: FloatArray) = floatArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])
        fun tambah(a: FloatArray, b: FloatArray, k: Float) = floatArrayOf(a[0] + b[0] * k, a[1] + b[1] * k, a[2] + b[2] * k)
        fun ubah(m: FloatArray, x: Float, y: Float, z: Float) = floatArrayOf(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14])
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
