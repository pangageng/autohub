package id.autohub.app.ruang

import android.content.Context
import android.os.Build
import android.util.Log

/** Ruang terpisah (profil Android) tempat Play Store dan aplikasinya dipasang. */
object Ruang {
    private const val NAMA = "RuangAutoHub"
    private val INTI = listOf("com.google.android.gsf", "com.google.android.gms", "com.android.vending", "com.google.android.webview")
    const val NETFLIX = "com.netflix.mediaclient"

    /** Disembunyikan dari pengguna sampai lolos uji berulang (pilihan pengguna 24 Des: rilis sentuhan dulu). Uji otomatis tetap jalan. */
    const val TERSEDIA = true
    val didukung = Build.VERSION.SDK_INT >= 31
    private fun prefs(c: Context) = c.getSharedPreferences("ruang", Context.MODE_PRIVATE)
    /** Ikonnya hanya tampil bila dinyalakan di Setelan. */
    fun aktif(c: Context) = TERSEDIA && didukung && prefs(c).getBoolean("aktif", false)
    fun setAktif(c: Context, on: Boolean) = prefs(c).edit().putBoolean("aktif", on).apply()

    /** Ruang yang pernah dipakai AutoHub, -1 bila belum pernah. */
    fun tersimpan(c: Context) = prefs(c).getInt("nomor", -1)

    /** Sudah ada akun Google di ruang? null bila tidak bisa dibaca. Hanya jumlahnya yang dibaca, bukan nama akunnya. */
    fun adaAkun(u: Int): Boolean? = Regex("Accounts: (\\d+)")
        .find(RuangLink.perintah("dumpsys account | grep -A 1 'UserInfo{$u:' | grep -m 1 -o 'Accounts: [0-9]*'"))?.let { it.groupValues[1] != "0" }

    /** Tidak pernah dibuka di ruang: AutoHub sendiri, Netflix (gambarnya hitam di sana), dan aplikasi uji Ruang Virtual yang lama. */
    val DI_LUAR = setOf("id.autohub.app", NETFLIX, "id.autohub.ruang")

    /** Aplikasi ini sudah terpasang di ruang. */
    fun ada(c: Context, paket: String): Boolean = aktif(c) && try {
        val la = c.getSystemService(android.content.pm.LauncherApps::class.java)
        la.profiles.firstOrNull { it.hashCode() == tersimpan(c) }?.let { la.getActivityList(paket, it).isNotEmpty() } ?: false
    } catch (_: Throwable) { false }

    /**
     * Nomor ruang, atau null bila benar-benar tidak ada. Bila daftarnya tidak terbaca, melempar galat: jangan sampai
     * dianggap "belum ada" lalu ruang baru dibuat dan login Google hilang.
     * Ruang lain (Aplikasi ganda, profil kerja) tidak pernah disentuh.
     */
    fun nomor(c: Context): Int? {
        var jawab = ""
        for (i in 1..3) {
            RuangLink.langkah = "Membaca daftar ruang"
            jawab = RuangLink.perintah("timeout 15 pm list users")
            if (jawab.contains("UserInfo{0:")) break
            if (RuangLink.server == null) try { RuangLink.pastikanJalan(c.applicationContext, nyalakan = false) } catch (t: Throwable) { Log.w("AutoHub", "RUANG $t") }
            Thread.sleep(1000)
        }
        if (!jawab.contains("UserInfo{0:")) throw IllegalStateException("Daftar ruang di HP tidak terbaca, coba lagi.\n${jawab.take(200)}")
        val semua = Regex("UserInfo\\{(\\d+):([^:}]*):").findAll(jawab).associate { it.groupValues[1].toInt() to it.groupValues[2] }
        val lama = tersimpan(c)
        // Ruang yang tersimpan tetap dipakai walau HP mengganti namanya
        val u = lama.takeIf { it > 0 && it in semua } ?: semua.entries.firstOrNull { it.value == NAMA }?.key
        Log.i("AutoHub", "RUANG daftar=$semua tersimpan=$lama dipakai=$u")
        if (u != null && u != lama) prefs(c).edit().putInt("nomor", u).apply()
        return u
    }

    /** Perintah yang aman diulang. Bila izin shell mati di tengah jalan, dinyalakan lagi lalu perintahnya diulang. */
    private fun jalankan(c: Context, judul: String, cmd: String): String {
        var r = ""
        val mulai = android.os.SystemClock.uptimeMillis()
        for (coba in 1..3) {
            if (android.os.SystemClock.uptimeMillis() - mulai > 40_000) break // layar sudah berhenti menunggu
            Log.i("AutoHub", "RUANG langkah $judul")
            RuangLink.langkah = judul.replaceFirstChar { it.uppercase() }
            r = RuangLink.perintah(cmd)
            Log.i("AutoHub", "RUANG $judul: $r")
            if (r.startsWith("OK")) return r
            if (r.contains(RuangServer.TERLALU_LAMA)) throw IllegalStateException("HP tidak menjawab saat $judul.")
            RuangLink.pastikanJalan(c.applicationContext, nyalakan = true)
        }
        throw IllegalStateException("Izin shell terus berhenti saat $judul.\n${r.take(200)}")
    }

    /** Membuat ruang bila belum ada. */
    @Synchronized
    fun siapkan(c: Context): Int {
        nomor(c)?.let { return it }
        jalankan(c, "HP", "getprop ro.product.model; getprop ro.build.version.release; getprop ro.mi.os.version.name; pm get-max-users")
        // Tidak lewat jalankan(): kalau jawabannya hilang, dilihat dulu apakah ruangnya sudah terlanjur dibuat
        var buat = ""
        for (coba in 1..2) {
            buat = RuangLink.perintah("pm create-user --profileOf 0 --managed $NAMA")
            Log.i("AutoHub", "RUANG membuat: $buat")
            if (!buat.startsWith("OK")) RuangLink.pastikanJalan(c.applicationContext, nyalakan = true)
            nomor(c)?.let { return it }
            if (buat.startsWith("OK")) break
        }
        throw IllegalStateException("HP ini menolak membuat Ruang Virtual.\n${buat.take(300)}")
    }

    /**
     * Menyalakan ruang dan memastikan Play Store ada. Ruang yang penyiapannya terputus dilanjutkan;
     * ruang yang sudah lengkap tidak diubah sama sekali.
     */
    @Synchronized
    fun lengkapi(c: Context, u: Int) {
        val keadaan = menyala(u) { judul, cmd -> jalankan(c, judul, cmd) }
        if (keadaan != MENYALA) throw IllegalStateException("HP belum membuka Ruang Virtual. Isinya tetap aman.\n" +
            "Kunci layar HP, buka lagi dengan PIN atau pola (bukan sidik jari), lalu coba lagi.\n\nKeadaan ruang $u: $keadaan")
        val ada = jalankan(c, "memeriksa isi $u", "pm list packages -e --user $u | grep -xE 'package:(android|com.android.vending|com.google.android.gms)'")
        if (!ada.contains("package:android")) throw IllegalStateException("Isi Ruang Virtual tidak terbaca, coba lagi.\n${ada.take(200)}")
        if (ada.contains("vending") && ada.contains("gms")) return
        for (p in INTI) jalankan(c, "memasang $p", "pm install-existing --user $u $p; pm enable --user $u $p")
        jalankan(c, "menandai siap", "settings --user $u put secure user_setup_complete 1")
        if (!jalankan(c, "Play Store", "pm list packages -e --user $u com.android.vending").contains("com.android.vending"))
            throw IllegalStateException("Play Store tidak bisa dipasang di Ruang Virtual.")
    }

    /**
     * Tanpa "-w": di POCO F6 (HyperOS) perintah itu tertahan lebih dari 60 detik. Keadaannya dilihat sendiri, dan
     * ruang yang sudah menyala tidak dinyalakan lagi.
     */
    private fun menyala(u: Int, jalan: (String, String) -> String): String {
        var keadaan = ""
        var catatan = ""
        val batas = android.os.SystemClock.uptimeMillis() + 40_000
        for (i in 0..20) {
            if (android.os.SystemClock.uptimeMillis() > batas) break
            val r = jalan("keadaan $u", "timeout 8 am get-started-user-state $u")
            if (r.contains(MENYALA)) return MENYALA
            keadaan = r.removePrefix("OK ").take(120)
            if (r.startsWith("GAGAL")) return keadaan
            if (i == 0 || i == 10) {
                val jeda = RuangLink.lanjutkan(u)
                Log.i("AutoHub", "RUANG jeda $u: $jeda")
                catatan = "$jeda; " + jalan("menyalakan $u", "timeout 10 am start-user $u").take(120)
            }
            Thread.sleep(1000)
        }
        return "$keadaan\n$catatan"
    }

    private const val MENYALA = "RUNNING_UNLOCKED"

    /** Untuk layar mobil: tanpa mengulang; penjaga di sana yang menyambungkan lagi. */
    fun nyalakan(u: Int) = menyala(u) { _, cmd -> RuangLink.perintah(cmd) } == MENYALA

    fun buka(u: Int, layar: Int, komponen: String): String =
        RuangLink.perintah("am start --user $u --display $layar -f 0x10200000 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n '$komponen'")

    /** Aplikasi di ruang yang membuka alamat ini, atau null bila alamatnya tidak boleh diteruskan. */
    fun pembuka(url: String): String? {
        val a = android.net.Uri.parse(url)
        return when (a.scheme?.lowercase()) {
            "market" -> "com.android.vending"
            "http", "https" -> if (a.host == "play.google.com") "com.android.vending" else "com.android.chrome"
            else -> null
        }
    }

    /** Membuka alamat web atau Play Store di ruang. Alamatnya masuk ke perintah shell, jadi tanda kutip dan spasi disandikan. */
    fun lihat(u: Int, layar: Int, url: String): String {
        val paket = pembuka(url) ?: return "GAGAL alamat tidak didukung"
        val aman = url.filter { it.code > 32 && it.code != 127 }.replace("'", "%27")
        return RuangLink.perintah("am start --user $u --display $layar -f 0x10000000 -a android.intent.action.VIEW -d '$aman' -p $paket")
    }

    /** Untuk laporan diagnosa: apa yang membebani HP dan bagaimana sistem memperlakukan aplikasi di ruang. */
    fun keadaanUntukLaporan(c: Context): String {
        if (RuangLink.server == null) return "izin shell tidak tersambung"
        val u = tersimpan(c)
        val paket = RuangLink.paketTerakhir?.takeIf { it.matches(Regex("[A-Za-z0-9_.]+")) }
        val perintah = listOf(
            "am get-started-user-state $u",
            "ps -A -o PID,ETIME,ARGS | grep [R]uangServer",
            "top -b -n 2 -d 2 -m 18 -o PID,USER,PCY,%CPU,RES,CMDLINE | tail -19",
            "dumpsys power | grep -m 6 -E 'mWakefulness=|Display Power|mLowPowerMode|mBatterySaver'",
            "dumpsys audio | grep -A 8 'Audio Focus stack' | cut -c1-220",
            // Pembekuan oleh HP (bawaan Android atau HyperOS) untuk aplikasi di ruang
            "logcat -d -t 6000 | grep -iE 'greez|millet|freez|froze' | tail -25 | cut -c1-220",
            // Aplikasi apa saja di HP yang tertutup dan sebabnya (crash, macet, atau kehabisan memori)
            "logcat -d -b events | grep -E 'am_crash|am_anr|am_kill' | tail -40 | cut -c1-200",
            "dumpsys dropbox --print data_app_crash | grep -E '^(Process|Package):|Exception|Error:' | tail -24 | cut -c1-200",
            "grep -E 'MemTotal|MemAvailable|SwapFree' /proc/meminfo",
            "dumpsys battery | grep -E 'powered|level|temperature|current|voltage'",
            "dumpsys thermalservice | grep -m 12 -E 'Status|Temperature'",
            "dumpsys display | grep AutoHubRuang | cut -c1-500 | head -3",
            // cpuset memperlihatkan apakah HP menaruh aplikasi ruang di inti lambat (background)
            "for p in \$(ps -A -o PID,USER | grep u${u}_ | awk '{print \$1}' | head -40); do echo \$p \$(cat /proc/\$p/cmdline | tr '\\0' ' ' | cut -c1-60) \$(cat /proc/\$p/cpuset) \$(cat /proc/\$p/oom_score_adj); done",
        ) + (paket?.let { listOf("dumpsys gfxinfo $it --user $u | grep -E 'Total frames|Janky|percentile' | head -12") } ?: emptyList())
        return "Denyut aplikasi di ruang:\n" + RuangLink.denyut().takeLast(7000) + "\n" + perintah.joinToString("\n") { "\$ ${it.take(90)}\n" + RuangLink.perintah(it).take(6000) }
    }

    /** Halaman aplikasi di Setelan, di layar HP yang sebenarnya: izin ditekan sendiri oleh pengguna di sana. */
    fun bukaIzinDiHp(u: Int, paket: String): String =
        RuangLink.perintah("am start --user $u --display 0 -f 0x10008000 -a android.settings.APPLICATION_DETAILS_SETTINGS -d 'package:$paket'")

    /** Aplikasi yang sudah ada di HP dipasang juga di ruang, tanpa mengunduh. Login dan datanya tidak ikut. null = berhasil. */
    fun tambahDariHp(u: Int, paket: String): String? {
        val r = RuangLink.perintah("pm install-existing --user $u '$paket'; pm list packages -e --user $u '$paket'")
        Log.i("AutoHub", "RUANG tambah $paket: $r")
        return if (r.lineSequence().any { it.trim().endsWith("package:$paket") }) null else r.take(160)
    }

    /** Hasil ucapan: di Play Store langsung dicari, di aplikasi lain ditulis di kolom yang sedang dipilih. */
    fun tulis(u: Int, layar: Int, teks: String, diToko: Boolean): String {
        if (diToko) return RuangLink.perintah("am start --user $u --display $layar -f 0x10000000 -a android.intent.action.VIEW " +
            "-d 'market://search?q=${android.net.Uri.encode(teks)}&c=apps' -p com.android.vending")
        val aman = java.text.Normalizer.normalize(teks, java.text.Normalizer.Form.NFD).filter { it.isLetterOrDigit() && it.code < 128 || it in " .,?!-" }.trim()
        if (aman.isEmpty()) return "GAGAL teks kosong"
        return RuangLink.perintah("input -d $layar text '${aman.replace(" ", "%s")}'")
    }

    /** Teks dari keyboard HP (remote): semua tanda baca ikut, termasuk @ untuk email. Huruf beraksen menjadi huruf biasa. */
    fun ketik(layar: Int, teks: String): String {
        val aman = java.text.Normalizer.normalize(teks, java.text.Normalizer.Form.NFD).filter { it.code in 32..126 }
        if (aman.isEmpty()) return "GAGAL teks kosong"
        return RuangLink.perintah("input -d $layar text '${aman.replace("'", "'\\''").replace(" ", "%s")}'")
    }

    fun hentikan(u: Int, paket: String) = RuangLink.perintah("am force-stop --user $u '$paket'")

    fun hapus(c: Context): String {
        val u = nomor(c) ?: return "OK tidak ada ruang"
        val r = RuangLink.perintah("pm remove-user $u")
        if (r.startsWith("OK") && !r.contains("Error")) prefs(c).edit().remove("nomor").apply()
        return r
    }
}
