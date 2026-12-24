package id.autohub.app.ruang

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.util.Log
import id.autohub.app.adb.AdbManager
import id.autohub.app.adb.PairingStore
import id.autohub.app.update.Updater

/** Sambungan dari aplikasi ke RuangServer. Setiap jawaban diawali "OK " atau "GAGAL ". */
object RuangLink {
    @Volatile var server: IBinder? = null
        private set
    /** Layar virtual yang sedang hidup, -1 bila belum ada. Tetap hidup walau panelnya ditutup. */
    @Volatile var idLayar = -1
    /** Ukuran layar virtual sekarang (piksel), untuk joystick HP yang mengirim sentuhan ke game. */
    @Volatile var lebar = 0
    @Volatile var tinggi = 0
    /** Ruang sedang tampil di AutoHub Mirroring (multi-sentuh) di layar mobil; panel Ruang tidak merebut layarnya. */
    @Volatile var diMirroring = false
    /** Aplikasi terakhir yang dibuka di ruang (nama tata letak joystick). */
    @Volatile var paketTerakhir: String? = null
    private val token = Binder()

    @Synchronized
    fun terima(b: IBinder): IBinder? {
        if (server?.isBinderAlive == true) return null
        idLayar = -1
        server = b
        b.linkToDeath({ if (server === b) { server = null; idLayar = -1; Log.w("AutoHub", "RUANG proses shell berhenti") } }, 0)
        return token
    }

    /**
     * "sleep 2" menahan sesi ADB sampai prosesnya benar-benar terpisah; tanpa itu kadang ikut mati saat sesi ditutup.
     * Android tetap mematikannya bila layanan ADB HP dimulai ulang (mis. setelan USB debugging diubah).
     */
    fun perintahMulai(c: Context) = "CLASSPATH=${c.applicationInfo.sourceDir} nohup setsid app_process /system/bin " +
        "id.autohub.app.ruang.RuangServer ${c.applicationInfo.uid} ${c.packageName}.penghubung ${c.packageName} " +
        "> /data/local/tmp/ruang.log 2>&1 < /dev/null & sleep 2"

    private fun tunggu(detik: Int): Boolean {
        for (i in 1..detik * 4) { if (server?.isBinderAlive == true) return true; Thread.sleep(250) }
        return false
    }

    /**
     * Dipanggil di benang belakang. nyalakan = boleh menyalakan Debug nirkabel sendiri (hanya saat pengguna memintanya).
     * Proses shell dari pemakaian sebelumnya menyambung sendiri dalam beberapa detik, tanpa Wi-Fi.
     */
    fun pastikanJalan(c: Context, nyalakan: Boolean) = synchronized(kunciNyala) { nyala(c, nyalakan) }

    /** Kuncinya harus berbeda dari kunci terima(): sambil menunggu di sini, proses shell masuk lewat terima(). */
    private val kunciNyala = Any()

    private fun nyala(c: Context, nyalakan: Boolean) {
        if (tunggu(4)) return
        jagaAdb(c) // sebelum menyambung, karena layanan ADB bisa dimulai ulang olehnya
        val adb = try { AdbManager.connect(c) } catch (t: Throwable) {
            Log.w("AutoHub", "RUANG sambungan pertama gagal: $t")
            if (!nyalakan) throw t
            if (!PairingStore.isPaired(c)) throw IllegalStateException("AutoHub belum dipasangkan. Di HP, buka AutoHub lalu selesaikan langkah 2 (Wireless debugging).")
            if (!Updater.onWifi(c)) throw IllegalStateException(TANPA_WIFI)
            if (!Updater.enableWirelessDebugging(c)) throw IllegalStateException(TANPA_ADB)
            Thread.sleep(4000)
            try { AdbManager.connect(c) } catch (t2: Throwable) {
                Log.w("AutoHub", "RUANG sambungan kedua gagal: $t2")
                throw IllegalStateException(TANPA_ADB)
            }
        }
        for (coba in 1..3) {
            adb.shell(perintahMulai(c))
            if (tunggu(8)) return
            Log.w("AutoHub", "RUANG izin shell belum menyala, percobaan $coba: " + adb.shell("tail -c 600 /data/local/tmp/ruang.log; ps -A -o PID,NAME,ARGS | grep RuangServer"))
        }
        throw IllegalStateException("Izin shell tidak menyala. Matikan lalu nyalakan Debug nirkabel di Opsi pengembang, lalu coba lagi.")
    }

    /**
     * Debug nirkabel mati sendiri saat Wi-Fi putus (mis. berangkat dengan mobil). Bila USB debugging juga mati, Android
     * menghentikan layanan ADB beserta proses shell kita. Dengan USB debugging menyala, layanan itu tetap hidup.
     */
    private fun jagaAdb(c: Context) {
        try {
            val r = c.contentResolver
            if (Settings.Global.getInt(r, Settings.Global.ADB_ENABLED, 0) == 1) return
            Settings.Global.putInt(r, Settings.Global.ADB_ENABLED, 1)
            Log.i("AutoHub", "RUANG USB debugging dinyalakan supaya izin shell tidak ikut mati")
            Thread.sleep(1500)
        } catch (t: Throwable) { Log.w("AutoHub", "RUANG USB debugging: $t") }
    }

    /** Dicoba diam-diam saat AutoHub dibuka di HP, supaya di mobil (tanpa Wi-Fi) sudah siap. */
    fun siapkanDiam(c: Context) {
        val app = c.applicationContext
        if (!Ruang.aktif(app) || server != null) return
        Thread { try { pastikanJalan(app, nyalakan = false) } catch (t: Throwable) { Log.i("AutoHub", "RUANG belum siap: ${t.message}") } }.start()
    }

    private const val TANPA_WIFI = "Ruang Virtual perlu dinyalakan lagi, dan itu butuh Wi-Fi sebentar (Wi-Fi rumah atau hotspot). Biasanya hanya setelah HP dimulai ulang atau setelan USB debugging berubah."
    private const val TANPA_ADB = "Debug nirkabel HP belum menyala. Di HP: Setelan → Setelan tambahan → Opsi pengembang → Debug nirkabel, nyalakan, lalu coba lagi."

    private fun panggil(kode: Int, oneway: Boolean = false, isi: (Parcel) -> Unit = {}): String {
        val s = server ?: return "GAGAL belum tersambung"
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(RuangServer.DESCRIPTOR)
            isi(data)
            s.transact(kode, data, if (oneway) null else reply, if (oneway) IBinder.FLAG_ONEWAY else 0)
            if (oneway) return "OK "
            reply.readException()
            reply.readString() ?: ""
        } catch (t: Throwable) { "GAGAL $t" } finally { data.recycle(); reply.recycle() }
    }

    fun buat(s: Surface, w: Int, h: Int, dpi: Int) = panggil(RuangServer.BUAT) {
        lebar = w; tinggi = h
        s.writeToParcel(it, 0); it.writeInt(w); it.writeInt(h); it.writeInt(dpi)
    }
    fun permukaan(s: Surface?, w: Int, h: Int, dpi: Int) = panggil(RuangServer.PERMUKAAN) {
        it.writeInt(if (s != null) 1 else 0)
        if (s != null) { lebar = w; tinggi = h }
        if (s != null) { s.writeToParcel(it, 0); it.writeInt(w); it.writeInt(h); it.writeInt(dpi) }
    }
    /** Sentuhan dalam koordinat layar virtual. Boleh banyak jari (satu MotionEvent), juga gerakan stik SOURCE_JOYSTICK. */
    fun sentuh(e: MotionEvent, tunggu: Boolean) = panggil(RuangServer.SENTUH, !tunggu) { e.writeToParcel(it, 0) }
    /** Tekan atau lepas satu tombol, mis. KEYCODE_BUTTON_A dengan SOURCE_GAMEPAD. */
    fun kunci(e: KeyEvent) = panggil(RuangServer.KUNCI, oneway = true) { e.writeToParcel(it, 0) }
    /** Ketuk satu tombol (tekan lalu lepas). */
    fun tombol(kode: Int) = panggil(RuangServer.TOMBOL) { it.writeInt(kode) }
    fun perintah(cmd: String) = panggil(RuangServer.PERINTAH) { it.writeString(cmd) }
    class Tugas(val terlihat: Boolean, val paket: String, val id: Int)

    /** Aplikasi yang terbuka di layar virtual, terbaru dulu; null bila tidak bisa diketahui. */
    fun tugas(): List<Tugas>? = panggil(RuangServer.TUGAS).let { r ->
        if (!r.startsWith("OK ")) return null
        r.removePrefix("OK ").split('\n').filter { it.isNotBlank() }.map { it.split('|').let { b -> Tugas(b[0] == "1", b[1], b[2].toInt()) } }
    }
    fun tutupTugas(id: Int) = panggil(RuangServer.TUTUP_TUGAS) { it.writeInt(id) }
    /** Catatan per detik: apakah aplikasi yang terlihat benar-benar bekerja atau dibekukan HP. */
    fun denyut() = panggil(RuangServer.DENYUT)
    fun lanjutkan(u: Int) = panggil(RuangServer.LANJUTKAN) { it.writeInt(u) }
    fun keyboard(boleh: Boolean) = panggil(RuangServer.KEYBOARD) { it.writeInt(if (boleh) 1 else 0) }
}

class RuangProvider : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val uid = Binder.getCallingUid()
        if (uid != 2000 && uid != 0) throw SecurityException("hanya untuk proses shell")
        val b = extras?.getBinder("binder") ?: return null
        // Proses shell dari versi AutoHub sebelumnya ditolak (lalu berhenti sendiri)
        if (extras.getString("apk") != context!!.applicationInfo.sourceDir) return null
        return RuangLink.terima(b)?.let { Bundle().apply { putBinder("aplikasi", it) } }
    }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
