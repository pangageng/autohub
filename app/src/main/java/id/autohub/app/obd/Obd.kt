package id.autohub.app.obd

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import id.autohub.app.hub.Bagian
import id.autohub.app.hub.StatusMobil
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Sambungan ke alat OBD Bluetooth (ELM327). Hidup hanya selama ada yang memakai: layar mobil tersambung, atau layar
 * Data OBD terbuka di HP. Hanya membaca; batasnya dijaga [Elm.hanyaBaca].
 */
object Obd {
    enum class Keadaan { MATI, TANPA_IZIN, BLUETOOTH_MATI, BELUM_DIPILIH, MENYAMBUNG, GAGAL, MENGENALI, MOBIL_DIAM, TERSAMBUNG }
    class Alat(val nama: String, val alamat: String, val mirip: Boolean)

    private val SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val NAMA_OBD = Regex("obd|elm ?327|v-?link|vgate|icar|veepeak|carista|konnwei|scan", RegexOption.IGNORE_CASE)
    private const val TAG = "AutoHub"

    private val utama = Handler(Looper.getMainLooper())
    private val pemakai = HashSet<Any>()
    private val nilai = ConcurrentHashMap<Besaran, Pair<Double, Long>>()
    private val kunci = Object()
    private val isi = PengenalIsi { SystemClock.elapsedRealtime() }
    private var utas: Thread? = null
    @Volatile private var giliran = 0
    @Volatile private var elm: Elm? = null
    @Volatile private var catatan: Map<String, String> = emptyMap()
    @Volatile private var galat = ""
    @Volatile var keadaan = Keadaan.MATI; private set
    @Volatile var mobil: PembacaObd.Mobil? = null; private set
    val pendengar = CopyOnWriteArrayList<() -> Unit>()

    /** Hasil "Cari data bodi" terakhir, dan jawaban mentah sebelumnya per kode untuk menandai yang berubah. */
    @Volatile var bodi: List<HasilBodi> = emptyList(); private set
    @Volatile var bodiSebelum: Map<String, String> = emptyMap(); private set
    @Volatile var bodiKabar = ""; private set
    @Volatile var mencariBodi = false; private set

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("obd", Context.MODE_PRIVATE)
    fun alamat(c: Context): String? = prefs(c).getString("alamat", null)
    fun namaAlat(c: Context): String = prefs(c).getString("nama", null) ?: "Alat OBD"

    fun diizinkan(c: Context) = Build.VERSION.SDK_INT < 31 || c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    private fun adapter(c: Context) = c.getSystemService(BluetoothManager::class.java)?.adapter

    /** Alat Bluetooth yang sudah dipasangkan di HP; yang namanya seperti alat OBD didahulukan. */
    @SuppressLint("MissingPermission")
    fun terpasang(c: Context): List<Alat> {
        if (!diizinkan(c)) return emptyList()
        return try {
            adapter(c)?.bondedDevices.orEmpty().filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
                .map { Alat(it.name ?: it.address, it.address, NAMA_OBD.containsMatchIn(it.name ?: "")) }.sortedBy { !it.mirip }
        } catch (t: Throwable) { Log.w(TAG, "OBD daftar: $t"); emptyList() }
    }

    fun pilih(c: Context, a: Alat?) {
        prefs(c).edit().apply { if (a == null) { remove("alamat"); remove("nama") } else { putString("alamat", a.alamat); putString("nama", a.nama) } }.apply()
        hentikan(); segarkan(c)
    }

    /** Satu-satunya alat OBD yang dipasangkan dipakai langsung tanpa bertanya. */
    fun pilihOtomatis(c: Context) {
        if (alamat(c) == null) terpasang(c).filter { it.mirip }.singleOrNull()?.let { pilih(c, it) }
    }

    fun pakai(c: Context, siapa: Any) { pemakai += siapa; segarkan(c) }
    fun lepas(siapa: Any) { if (pemakai.remove(siapa) && pemakai.isEmpty()) { hentikan(); ubah(Keadaan.MATI) } }

    fun bisaCariBodi() = keadaan == Keadaan.TERSAMBUNG && mobil == PembacaObd.Mobil.GEELY

    /** Hanya dipanggil dari tombolnya: sekali tekan = sekali baca. */
    fun cariBodi() {
        if (!bisaCariBodi() || mencariBodi) return
        bodiKabar = "Membaca…"; mencariBodi = true
        synchronized(kunci) { kunci.notifyAll() }
        kabari()
    }

    /** true = pasti berhenti, false = jalan, null = kecepatan tidak diketahui. */
    private fun diam(): Boolean? = listOfNotNull(baca(Besaran.KECEPATAN), id.autohub.app.hub.Laju.sekarang()?.toDouble()).let { l -> if (l.isEmpty()) null else l.all { it < 1 } }

    private fun jalankanCari(c: Context, p: PembacaObd) {
        val lama = bodi.associate { it.alamat + it.kode to it.hex }
        val baru = ArrayList<HasilBodi>()
        val akhir = p.cariBodi(::diam) { baru += it }
        bodiKabar = when (akhir) {
            PembacaObd.AkhirCari.SELESAI -> "${baru.count { it.hex.isNotEmpty() }} dari ${baru.size} kode dijawab mobil"
            PembacaObd.AkhirCari.JALAN -> "Hanya bisa saat parkir. Berhenti dulu, lalu tekan lagi."
            PembacaObd.AkhirCari.LAJU_TIDAK_DIKETAHUI -> "Kecepatan mobil belum terbaca. Sambungkan Android Auto, lalu tekan lagi."
            PembacaObd.AkhirCari.TERGANGGU -> "Jalur data mobil sedang sibuk, pencarian dihentikan."
        }
        Log.i(TAG, "OBD BODI $akhir " + baru.joinToString { it.alamat + it.kode + "=" + it.hex + (it.arti?.let { a -> "($a)" } ?: "") })
        if (akhir == PembacaObd.AkhirCari.SELESAI) {
            bodiSebelum = lama; bodi = baru
            // Disimpan supaya laporan tetap memuatnya sesudah AutoHub ditutup; enam kali baca terakhir cukup untuk membandingkan
            val catat = baru.filter { it.hex.isNotEmpty() }.joinToString(" ") { it.alamat + ":" + it.kode + "=" + it.hex }.ifEmpty { "tidak ada yang dijawab" }
            prefs(c).edit().putString("bodi", ((prefs(c).getString("bodi", null)?.lines().orEmpty()) + catat).takeLast(6).joinToString("\n")).apply()
        }
    }

    /** Coba lagi sekarang, tanpa menunggu jeda. */
    fun cobaLagi(c: Context) { segarkan(c); synchronized(kunci) { kunci.notifyAll() } }

    private fun segarkan(c: Context) {
        if (pemakai.isEmpty() || utas != null) return
        val a = alamat(c) ?: return ubah(if (diizinkan(c)) Keadaan.BELUM_DIPILIH else Keadaan.TANPA_IZIN)
        val no = ++giliran
        val app = c.applicationContext
        utas = Thread({ jalankan(app, a, no) }, "obd").apply { isDaemon = true; start() }
    }

    private fun hentikan() {
        giliran++; utas = null
        synchronized(kunci) { kunci.notifyAll() }
        val e = elm; elm = null
        if (e != null) Thread { try { e.close() } catch (_: Throwable) {} }.start()
        nilai.clear(); mobil = null; isi.lupakan(); batalCari()
    }

    private fun batalCari() { if (mencariBodi) { mencariBodi = false; bodiKabar = "Terputus dari mobil. Tekan lagi setelah tersambung." } }

    fun baca(b: Besaran): Double? {
        val (v, pada) = nilai[b] ?: return null
        return if (SystemClock.elapsedRealtime() - pada <= if (b.cepat) 15_000L else 120_000L) v else null
    }

    fun tulis(b: Besaran): String? = baca(b)?.let { String.format(Locale("id"), "%,.${b.desimal}f", it) + (if (b.satuan == "%") "" else " ") + b.satuan }

    /**
     * true = mobil sedang diisi (colokan pasti terpasang dan tutupnya terbuka), false = tidak, null = tidak diketahui.
     * false tidak berarti colokan terlepas. Dipanggil di utas utama.
     */
    fun mengisi(): Boolean? = isi.mengisi(baca(Besaran.DAYA), baca(Besaran.KECEPATAN) ?: id.autohub.app.hub.Laju.sekarang()?.toDouble())

    /** Ringkasan satu baris untuk layar lain, null bila belum ada data. */
    fun ringkas(): String? = listOfNotNull(tulis(Besaran.BATERAI)?.let { "🔋 $it" }, tulis(Besaran.DAYA)).joinToString(" · ").ifEmpty { null }

    fun keterangan(c: Context): String = when (keadaan) {
        Keadaan.MATI -> "Belum tersambung"
        Keadaan.TANPA_IZIN -> "Izinkan \"Perangkat di sekitar\" untuk AutoHub di HP"
        Keadaan.BLUETOOTH_MATI -> "Nyalakan Bluetooth di HP"
        Keadaan.BELUM_DIPILIH -> "Pilih alat OBD"
        Keadaan.MENYAMBUNG -> "Menyambung ke ${namaAlat(c)}…"
        Keadaan.GAGAL -> "${namaAlat(c)} belum tersambung. Tutup Car Scanner dan Infocar, karena alat ini hanya melayani satu aplikasi. AutoHub mencoba lagi sendiri."
        Keadaan.MENGENALI -> "Tersambung ke ${namaAlat(c)}, mengenali mobil…"
        Keadaan.MOBIL_DIAM -> "Alat tersambung, tetapi mobil tidak menjawab. Nyalakan mobil."
        Keadaan.TERSAMBUNG -> "Membaca dari mobil (${mobil?.label ?: ""}) lewat ${namaAlat(c)}" + if (mengisi() == true) "  ·  ⚡ Sedang diisi" else ""
    }

    /** Untuk laporan diagnosa: jawaban mentah terakhir. Nomor rangka tidak pernah ditanyakan. */
    fun laporan(c: Context): String = buildString {
        appendLine("keadaan=$keadaan mobil=$mobil alat=${namaAlat(c)} galat=$galat")
        Besaran.entries.forEach { b -> nilai[b]?.let { appendLine("${b.label}: ${it.first} ${b.satuan}") } }
        prefs(c).getString("bodi", null)?.let { appendLine("cari data bodi, lama ke baru:"); appendLine(it) }
        appendLine("jawaban mentah:")
        val k = catatan; synchronized(k) { k.forEach { (p, j) -> appendLine("$p -> $j") } }
    }

    private fun ubah(k: Keadaan) {
        if (keadaan != k) Log.i(TAG, "OBD $k")
        keadaan = k; kabari()
    }

    private fun kabari() { utama.post { keMobil3D(); pendengar.forEach { it() } } }

    /** Tidak sedang mengisi belum tentu kabelnya dilepas, jadi hanya keadaan mengisi yang diteruskan. */
    private fun keMobil3D() {
        val isi = if (mengisi() == true) true else null
        StatusMobil.catat(Bagian.TUTUP_CHARGER, isi); StatusMobil.catat(Bagian.COLOK_CCS2, isi)
    }

    // ---------------- utas OBD ----------------

    private fun jalankan(c: Context, alamat: String, no: Int) {
        fun masih() = giliran == no
        fun status(k: Keadaan) { if (masih()) ubah(k) }
        fun tidur(ms: Long) { synchronized(kunci) { if (masih()) kunci.wait(ms) } }
        var jeda = 5_000L
        while (masih()) {
            if (!alamat.startsWith("tcp:")) {
                if (!diizinkan(c)) { status(Keadaan.TANPA_IZIN); tidur(3_000); continue }
                if (adapter(c)?.isEnabled != true) { status(Keadaan.BLUETOOTH_MATI); tidur(3_000); continue }
            }
            if (keadaan != Keadaan.GAGAL) status(Keadaan.MENYAMBUNG)
            var e: Elm? = null
            try {
                e = sambung(c, alamat)
                if (!masih()) break
                elm = e; catatan = e.catatan
                status(Keadaan.MENGENALI)
                val p = PembacaObd(e, { SystemClock.elapsedRealtime() }) { b, v ->
                    if (masih()) { if (b == Besaran.DAYA) isi.catat(v); nilai[b] = v to SystemClock.elapsedRealtime(); Log.d(TAG, "OBD ${b.name}=$v") }
                }
                p.siapkanAlat()
                jeda = 5_000L
                var kosong = 0
                while (masih()) {
                    if (p.mobil == null || kosong >= 3) {
                        if (p.kenali()) { kosong = 0; mobil = p.mobil; status(Keadaan.TERSAMBUNG) }
                        else {
                            status(Keadaan.MOBIL_DIAM)
                            tungguMobil(e, ::masih, ::tidur)
                            continue
                        }
                    }
                    if (p.putaran()) kosong = 0 else kosong++
                    if (p.mobil == PembacaObd.Mobil.UMUM && nilai[Besaran.AKI] == null) e.teganganColokan()?.let { if (wajar(Besaran.AKI, it)) nilai[Besaran.AKI] = it to SystemClock.elapsedRealtime() }
                    if (mencariBodi) { jalankanCari(c, p); if (masih()) mencariBodi = false }
                    if (masih()) kabari()
                    if (!mencariBodi) tidur(700)
                }
            } catch (t: Throwable) {
                // Alasan asli hanya untuk laporan; pengguna melihat langkah yang bisa dilakukan
                galat = t.toString(); if (masih()) Log.w(TAG, "OBD $t")
            } finally {
                try { e?.close() } catch (_: Throwable) {}
                if (elm === e) elm = null
            }
            if (!masih()) break
            nilai.clear(); mobil = null; isi.lupakan(); batalCari(); status(Keadaan.GAGAL)
            tidur(jeda); jeda = (jeda * 2).coerceAtMost(60_000L)
        }
    }

    /** Mobil tidur: jangan dibangunkan terus supaya aki 12 volt tidak terkuras. Tegangan naik = mobil dinyalakan. */
    private fun tungguMobil(e: Elm, masih: () -> Boolean, tidur: (Long) -> Unit) {
        val awal = e.teganganColokan()
        val mulai = SystemClock.elapsedRealtime()
        while (masih()) {
            val sebelum = SystemClock.elapsedRealtime()
            tidur(10_000)
            if (!masih() || SystemClock.elapsedRealtime() - sebelum < 9_000) return // "Coba lagi" diketuk
            val v = e.teganganColokan()
            if (v != null && awal != null && v - awal > 0.5 || SystemClock.elapsedRealtime() - mulai > 60_000) return
        }
    }

    @SuppressLint("MissingPermission")
    private fun sambung(c: Context, alamat: String): Elm {
        if (alamat.startsWith("tcp:")) { // dipakai uji otomatis: alat OBD tiruan
            val (h, p) = alamat.removePrefix("tcp:").split(':')
            val s = Socket().apply { connect(InetSocketAddress(h, p.toInt()), 5000) }
            return Elm(s.getInputStream(), s.getOutputStream()) { s.close() }
        }
        val d = adapter(c)?.getRemoteDevice(alamat) ?: throw IOException("Bluetooth tidak ada")
        // Alat murah sering menolak cara pertama, jadi tiga cara dicoba berurutan
        val cara = listOf<() -> BluetoothSocket>(
            { d.createRfcommSocketToServiceRecord(SPP) },
            { d.createInsecureRfcommSocketToServiceRecord(SPP) },
            { d.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(d, 1) as BluetoothSocket },
        )
        var gagal: Throwable? = null
        for (buat in cara) {
            var s: BluetoothSocket? = null
            try { s = buat(); s.connect(); val t = s; return Elm(t.inputStream, t.outputStream) { t.close() } }
            catch (t: Throwable) { gagal = t; try { s?.close() } catch (_: Throwable) {} }
        }
        throw IOException("tidak bisa menyambung: $gagal")
    }
}
