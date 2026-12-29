package id.autohub.app.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Base64
import id.autohub.app.adb.AdbManager
import id.autohub.app.adb.AutoSetup
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Pembaruan dari dalam aplikasi.
 * - Info versi diambil dari repo publik khusus unduhan (tanpa token di APK).
 * - Hanya versi yang sudah dipromosikan (lolos uji) yang ada di sana.
 * - APK dicek: sidik SHA-256, nama paket, versi lebih baru, dan tanda tangan harus sama dengan AutoHub terpasang.
 * - Dipasang lewat ADB bawaan dengan sumber "Play Store", sama seperti pemasangan awal,
 *   supaya AutoHub tetap muncul di Android Auto dan data (login) tetap tersimpan.
 */
object Updater {
    const val INFO_URL = "https://github.com/pangageng/autohub-update/releases/latest/download/update.json"
    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L

    data class Info(val code: Int, val name: String, val notes: String, val apkUrl: String, val sha256: String, val size: Long)

    private fun prefs(c: Context) = c.getSharedPreferences("update", Context.MODE_PRIVATE)

    fun currentCode(c: Context): Int = info(c.packageManager, c.packageName).longVersionCode.toInt()
    fun currentName(c: Context): String = info(c.packageManager, c.packageName).versionName ?: "?"

    private fun info(pm: PackageManager, pkg: String): PackageInfo =
        if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        else @Suppress("DEPRECATION") pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)

    private fun parse(s: String): Info? = try {
        val j = JSONObject(s)
        Info(j.getInt("versionCode"), j.getString("versionName"), j.optString("notes"), j.getString("apk"),
            j.getString("sha256").lowercase(), j.optLong("size"))
    } catch (_: Throwable) { null }

    /** Versi baru yang belum diabaikan pengguna (dari pemeriksaan terakhir), atau null. */
    fun pending(c: Context): Info? {
        val i = parse(prefs(c).getString("info", null) ?: return null) ?: return null
        if (i.code <= currentCode(c) || i.code == prefs(c).getInt("skip", -1)) return null
        return i
    }

    fun due(c: Context) = System.currentTimeMillis() - prefs(c).getLong("checked", 0) > CHECK_EVERY_MS

    /** Periksa versi terbaru. Panggil di luar thread utama. */
    fun check(c: Context): Info? {
        val text = get(INFO_URL).toString(Charsets.UTF_8)
        if (parse(text) == null) throw IllegalStateException("Info pembaruan tidak terbaca")
        prefs(c).edit().putString("info", text).putLong("checked", System.currentTimeMillis()).apply()
        return pending(c)
    }

    /** "Nanti": versi ini tidak ditawarkan lagi di layar utama (masih bisa dari Setelan). */
    fun skip(c: Context, i: Info) = prefs(c).edit().putInt("skip", i.code).apply()

    private fun open(url: String): HttpURLConnection {
        var u = url
        repeat(6) {
            val con = (URL(u).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "AutoHub-updater")
            }
            val code = con.responseCode
            if (code in 300..399) { u = URL(URL(u), con.getHeaderField("Location")).toString(); con.disconnect(); return@repeat }
            if (code != 200) { con.disconnect(); throw IllegalStateException("Server menjawab $code") }
            return con
        }
        throw IllegalStateException("Terlalu banyak pengalihan")
    }

    private fun get(url: String): ByteArray = open(url).let { con -> con.inputStream.use { it.readBytes() }.also { con.disconnect() } }

    /** Unduh lalu periksa APK. Mengembalikan file yang siap dipasang. */
    fun download(c: Context, i: Info, progress: (Int) -> Unit): File {
        val dir = c.getExternalFilesDir(null) ?: throw IllegalStateException("Penyimpanan tidak tersedia")
        val apk = File(dir, "update.apk")
        val md = MessageDigest.getInstance("SHA-256")
        val con = open(i.apkUrl)
        val total = if (con.contentLengthLong > 0) con.contentLengthLong else i.size
        con.inputStream.use { input ->
            apk.outputStream().use { out ->
                val buf = ByteArray(64 * 1024); var got = 0L; var last = -1
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); md.update(buf, 0, n); got += n
                    if (total > 0) { val p = (got * 100 / total).toInt(); if (p != last) { last = p; progress(p) } }
                }
            }
        }
        con.disconnect()
        val sum = md.digest().joinToString("") { "%02x".format(it) }
        if (sum != i.sha256) { apk.delete(); throw SecurityException("File unduhan rusak atau tidak cocok, dibatalkan") }
        verify(c, apk, i)
        return apk
    }

    private fun verify(c: Context, apk: File, i: Info) {
        val pm = c.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val arch = (if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
            else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(apk.path, flags))
            ?: run { apk.delete(); throw SecurityException("File bukan aplikasi yang sah") }
        fun signers(p: PackageInfo) = p.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet() ?: emptySet()
        val mine = signers(info(pm, c.packageName))
        when {
            arch.packageName != c.packageName -> SecurityException("Bukan AutoHub")
            arch.longVersionCode.toInt() != i.code || i.code <= currentCode(c) -> SecurityException("Versi tidak lebih baru")
            mine.isEmpty() || signers(arch) != mine -> SecurityException("Tanda tangan tidak cocok dengan AutoHub terpasang")
            else -> null
        }?.let { apk.delete(); throw it }
    }

    /**
     * Pasang lewat ADB bawaan (sumber "Play Store"). AutoHub tertutup sebentar lalu terbuka lagi di HP.
     * Kalau Wireless debugging mati, coba nyalakan sendiri (butuh izin dari pemasangan awal) dan HP harus tersambung Wi-Fi.
     */
    /**
     * Cek cepat SEBELUM mengunduh (hemat kuota, tidak menunggu lama): Wi-Fi ada dan Debug nirkabel bisa disambung.
     * Paling lama sekitar 15 detik; gagal = pesan jelas, tidak ada yang diunduh.
     */
    fun siapPasang(c: Context) {
        if (lewatShell()) { android.util.Log.i("AutoHub", "pembaruan: lewat proses shell Ruang Virtual (tanpa Wi-Fi)"); return }
        if (!onWifi(c)) throw IllegalStateException(NO_WIFI)
        try {
            id.autohub.app.adb.Batas.tunggu<Unit>(25, "Debug nirkabel") {
                // Debug nirkabel jelas mati: langsung dinyalakan, tidak menunggu pencarian alamat yang pasti gagal
                val menyala = Settings.Global.getInt(c.contentResolver, "adb_wifi_enabled", 0) == 1
                if (!menyala && !nyalakanDebug(c)) throw IllegalStateException(NO_ADB)
                var akhir: Throwable? = null
                for (coba in 1..3) {
                    try { AdbManager.connect(c); return@tunggu } catch (e: Throwable) { akhir = e }
                    if (coba == 1 && menyala && !enableWirelessDebugging(c)) throw IllegalStateException(NO_ADB)
                    Thread.sleep(1500)
                }
                throw akhir ?: IllegalStateException(NO_ADB)
            }
        } catch (e: Throwable) {
            android.util.Log.w("AutoHub", "pembaruan: cek awal gagal: $e")
            throw IllegalStateException(NO_ADB)
        }
    }

    fun install(c: Context, apk: File) = id.autohub.app.adb.Batas.tunggu(45, "Pemasangan") { installInner(c, apk) }

    /**
     * Proses shell Ruang Virtual tetap hidup tanpa Wi-Fi (setelah dinyalakan sekali lewat Debug nirkabel). Bila ada,
     * pemasangan berjalan lewat proses itu, jadi bisa dengan data seluler atau saat tersambung ke mobil.
     */
    fun lewatShell(): Boolean = try { id.autohub.app.ruang.RuangLink.perintah("id -u").trim() == "OK 2000" } catch (_: Throwable) { false }

    private fun installInner(c: Context, apk: File) {
        if (lewatShell()) {
            val b64 = Base64.encodeToString(skrip(c, apk).toByteArray(), Base64.NO_WRAP)
            val r1 = id.autohub.app.ruang.RuangLink.perintah("echo $b64 | base64 -d > /data/local/tmp/autohub_update.sh && chmod 755 /data/local/tmp/autohub_update.sh && echo siap")
            if (r1.trim().endsWith("siap")) {
                id.autohub.app.ruang.RuangLink.perintah("nohup sh /data/local/tmp/autohub_update.sh > /dev/null 2>&1 < /dev/null &")
                android.util.Log.i("AutoHub", "pembaruan: dipasang lewat proses shell Ruang")
                return
            }
            android.util.Log.w("AutoHub", "pembaruan: proses shell gagal menulis skrip: $r1")
        }
        if (!onWifi(c)) throw IllegalStateException(NO_WIFI)
        val adb = try { AdbManager.connect(c) } catch (e: Throwable) {
            android.util.Log.w("AutoHub", "pembaruan: sambungan pertama gagal: $e")
            // Debug nirkabel dimatikan lalu dinyalakan lagi agar HP mengumumkan alamatnya ulang (HyperOS kadang diam)
            if (!enableWirelessDebugging(c)) throw IllegalStateException(NO_ADB)
            Thread.sleep(4000)
            try { AdbManager.connect(c) } catch (e2: Throwable) {
                android.util.Log.w("AutoHub", "pembaruan: sambungan kedua gagal: $e2")
                throw IllegalStateException(NO_ADB)
            }
        }
        // Satu perintah ADB saja (menulis + menjalankan skrip), berbatas 10 detik. Pustaka ADB kadang menggantung
        // walau perintahnya sudah jalan di HP, jadi sebelum mengulang, log skrip diperiksa supaya tidak jalan dua kali.
        // (Uji Debug nirkabel sungguhan: belasan perintah applyTweaks terpisah membuat pemasangan menggantung 45 dtk.)
        val b64 = Base64.encodeToString(skrip(c, apk).toByteArray(), Base64.NO_WRAP)
        val f = "/data/local/tmp/autohub_update.sh"
        // trap HUP + setsid: tanpa itu skrip ikut mati (SIGHUP) saat sesi shell ADB ditutup (terbukti di uji)
        val cmd = "trap '' HUP; rm -f /data/local/tmp/autohub_update.log; echo $b64 | base64 -d > $f && chmod 755 $f && (setsid nohup sh $f > /dev/null 2>&1 < /dev/null &) ; sleep 2; echo dimulai"
        var sambungan = adb
        for (coba in 1..3) {
            try {
                if (sambungan.shell(cmd, 10).contains("dimulai")) { android.util.Log.i("AutoHub", "pembaruan: skrip dimulai lewat ADB (coba $coba)"); return }
            } catch (e: Throwable) { android.util.Log.w("AutoHub", "pembaruan: perintah ADB menggantung (coba $coba): $e") }
            try { sambungan = AdbManager.connect(c) } catch (_: Throwable) {}
            val log = try { sambungan.shell("cat /data/local/tmp/autohub_update.log 2>/dev/null", 6) } catch (_: Throwable) { "" }
            if (log.contains("mulai")) { android.util.Log.i("AutoHub", "pembaruan: skrip ternyata sudah berjalan"); return }
        }
        throw IllegalStateException(NO_ADB)
    }

    private fun skrip(c: Context, apk: File): String {
        val p = c.packageName
        val tmp = "/data/local/tmp/autohub_update.apk"
        // Proses shell Ruang Virtual berhenti begitu APK lama hilang. Tanpa Wi-Fi hanya skrip ini yang bisa menyalakannya lagi.
        val mulaiRuang = if (id.autohub.app.ruang.Ruang.aktif(c) || id.autohub.app.ruang.RuangLink.server != null)
            id.autohub.app.ruang.RuangLink.perintahMulai(c, "\"${'$'}BARU\"") else ":"
        val script = """
            trap '' HUP
            LOG=/data/local/tmp/autohub_update.log
            echo "mulai ${'$'}(date)" > ${'$'}LOG
            ${AutoSetup.tweakLines(p, "\$LOG")}
            cp '${apk.absolutePath}' $tmp >> ${'$'}LOG 2>&1
            pm install -r -i ${AutoSetup.PLAY_STORE} --user 0 $tmp >> ${'$'}LOG 2>&1
            rm -f $tmp '${apk.absolutePath}'
            BARU=${'$'}(pm path --user 0 $p | grep '/base.apk' | head -1 | cut -d: -f2)
            nyalakan() { $mulaiRuang; }
            ganti() { [ -n "${'$'}BARU" ] && [ "${'$'}BARU" != '${c.applicationInfo.sourceDir}' ]; }
            ganti && nyalakan
            # Sesudah pembaruan: buka lagi kunci "Setelan terbatas" dan nyalakan lagi layanan sentuh mobil
            appops set $p ACCESS_RESTRICTED_SETTINGS allow >> ${'$'}LOG 2>&1
            pm grant $p android.permission.WRITE_SECURE_SETTINGS >> ${'$'}LOG 2>&1
            S=$p/$p.mirror.TouchService
            CUR=${'$'}(settings get secure enabled_accessibility_services)
            case "${'$'}CUR" in *"${'$'}S"*) ;; null|"") settings put secure enabled_accessibility_services "${'$'}S" ;; *) settings put secure enabled_accessibility_services "${'$'}CUR:${'$'}S" ;; esac
            settings put secure accessibility_enabled 1
            sleep 1; am start -n $p/.setup.MainActivity >> ${'$'}LOG 2>&1
            # Proses shell baru ditolak atau gagal menyala: dicoba sekali lagi setelah AutoHub terbuka
            sleep 3; ganti && ! pgrep -f 'ruang.[R]uangServer' > /dev/null && nyalakan
            echo "selesai" >> ${'$'}LOG
        """.trimIndent()
        return script
    }

    /**
     * Android Auto hanya menampilkan aplikasi yang tercatat dipasang dari Play Store. Setelah AutoHub dipasang dari
     * berkas APK (pemasang paket HP), catatan itu hilang dan ikon AutoHub lenyap dari Android Auto. Daftar ulang =
     * memasang ulang APK yang sama dengan sumber "Play Store", lewat jalur Perbarui (proses shell Ruang atau ADB).
     */
    private val sedangDaftar = java.util.concurrent.atomic.AtomicBoolean(false)

    fun daftarUlang(c: Context) {
        // Satu kali jalan: persiapan otomatis dan dialog bisa memanggil bersamaan (yang kedua menghapus skrip yang pertama)
        if (!sedangDaftar.compareAndSet(false, true)) { android.util.Log.i("AutoHub", "DAFTAR-ULANG sudah berjalan"); return }
        try { daftarUlangSekali(c) } catch (t: Throwable) { sedangDaftar.set(false); throw t }
        // Berhasil dimulai: AutoHub akan tertutup sendiri; kunci dilepas setelah 3 menit bila ternyata tidak
        Thread { Thread.sleep(180_000); sedangDaftar.set(false) }.start()
    }

    private fun daftarUlangSekali(c: Context) {
        siapPasang(c)
        val dir = c.getExternalFilesDir(null) ?: throw IllegalStateException("Penyimpanan tidak tersedia")
        val apk = File(dir, "daftar.apk")
        File(c.applicationInfo.sourceDir).inputStream().use { i -> apk.outputStream().use { i.copyTo(it) } }
        android.util.Log.i("AutoHub", "DAFTAR-ULANG ke Android Auto (sumber sebelumnya bukan Play Store)")
        install(c, apk)
    }

    /** Isi log skrip pemasangan (/data/local/tmp hanya terbaca shell): lewat proses shell Ruang, atau ADB. */
    fun bacaLog(c: Context): String? {
        val cmd = "cat /data/local/tmp/autohub_update.log 2>/dev/null"
        try {
            val r = id.autohub.app.ruang.RuangLink.perintah(cmd)
            if (r.startsWith("OK")) return r.removePrefix("OK").trim()
        } catch (_: Throwable) {}
        return try { id.autohub.app.adb.Batas.tunggu(8, "Log pemasangan") { AdbManager.connect(c).shell(cmd, 6) } } catch (_: Throwable) { null }
    }

    /** Alasan gagal yang bisa dipahami dari log pm install; null = belum ada kegagalan. */
    fun alasanGagal(log: String): String? {
        val m = Regex("Failure \\[([A-Z_]+)").find(log)?.groupValues?.get(1)
        if (m == null) {
            if (Regex("cp: .*(No such file|Permission denied)").containsMatchIn(log)) return "Berkas unduhan tidak bisa dibaca saat memasang. Ketuk Perbarui lagi."
            return null
        }
        return when (m) {
            "INSTALL_FAILED_USER_RESTRICTED" -> "HP menolak pemasangan lewat Debug. Di HP: Setelan → Setelan tambahan → Opsi pengembang → nyalakan \"Instal via USB\", lalu ketuk Perbarui lagi."
            "INSTALL_FAILED_INSUFFICIENT_STORAGE" -> "Penyimpanan HP penuh. Kosongkan sekitar 500 MB, lalu ketuk Perbarui lagi."
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE", "INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES" -> "Versi baru ditandatangani berbeda dari yang terpasang ($m). Pakai tautan APK langsung."
            "INSTALL_FAILED_VERSION_DOWNGRADE" -> "Versi di HP sudah lebih baru."
            "INSTALL_FAILED_ABORTED" -> "Pemasangan dibatalkan HP. Ketuk Perbarui lagi; bila HP menampilkan pertanyaan, pilih Izinkan."
            else -> "Pemasangan ditolak HP ($m)."
        }
    }

    fun enableWirelessDebugging(c: Context): Boolean = try {
        Settings.Global.putInt(c.contentResolver, "adb_wifi_enabled", 0)
        try { Thread.sleep(1500) } finally {
            // Walau tersela (batas waktu), Debug nirkabel jangan tertinggal dalam keadaan MATI
            Settings.Global.putInt(c.contentResolver, "adb_wifi_enabled", 1)
        }
        true
    } catch (_: Throwable) { false }

    private fun nyalakanDebug(c: Context): Boolean = try {
        Settings.Global.putInt(c.contentResolver, "adb_wifi_enabled", 1); Thread.sleep(1500); true
    } catch (_: Throwable) { false }

    fun onWifi(c: Context): Boolean = try {
        val cm = c.getSystemService(android.net.ConnectivityManager::class.java)
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
    } catch (_: Throwable) { true }

    const val NO_WIFI = "Sambungkan HP ke Wi-Fi dulu (Wi-Fi rumah atau hotspot HP lain), lalu ketuk Perbarui lagi. Tanpa Wi-Fi, pemasangan hanya bisa bila Ruang Virtual sudah pernah dinyalakan sejak HP terakhir dinyalakan ulang."
    const val NO_ADB = "Debug nirkabel HP belum menyala. Di HP: Setelan → Setelan tambahan → Opsi pengembang → Debug nirkabel, nyalakan, lalu ketuk Perbarui lagi."
}
