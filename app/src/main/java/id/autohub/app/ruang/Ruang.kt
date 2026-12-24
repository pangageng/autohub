package id.autohub.app.ruang

import android.content.Context
import android.os.Build
import android.util.Log

/** Ruang terpisah (profil Android) tempat Play Store dan aplikasinya dipasang. */
object Ruang {
    private const val NAMA = "RuangAutoHub"
    private val INTI = listOf("com.google.android.gsf", "com.google.android.gms", "com.android.vending", "com.google.android.webview")
    const val NETFLIX = "com.netflix.mediaclient"

    val didukung = Build.VERSION.SDK_INT >= 31
    private fun prefs(c: Context) = c.getSharedPreferences("ruang", Context.MODE_PRIVATE)
    /** Ikonnya hanya tampil bila dinyalakan di Setelan. */
    fun aktif(c: Context) = didukung && prefs(c).getBoolean("aktif", false)
    fun setAktif(c: Context, on: Boolean) = prefs(c).edit().putBoolean("aktif", on).apply()

    /** Ruang yang pernah dipakai AutoHub, -1 bila belum pernah. */
    fun tersimpan(c: Context) = prefs(c).getInt("nomor", -1)

    /**
     * Nomor ruang, atau null bila benar-benar tidak ada. Bila daftarnya tidak terbaca, melempar galat: jangan sampai
     * dianggap "belum ada" lalu ruang baru dibuat dan login Google hilang.
     * Ruang lain (Aplikasi ganda, profil kerja) tidak pernah disentuh.
     */
    fun nomor(c: Context): Int? {
        var jawab = ""
        for (i in 1..3) {
            jawab = RuangLink.perintah("pm list users")
            if (jawab.contains("UserInfo{0:")) break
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

    /** Membuat ruang bila belum ada. Ruang yang sudah ada tidak diubah sama sekali. */
    @Synchronized
    fun siapkan(c: Context, lapor: (String) -> Unit): Int? {
        fun jalankan(judul: String, cmd: String): String {
            val r = RuangLink.perintah(cmd)
            Log.i("AutoHub", "RUANG $judul: $r")
            return r
        }
        nomor(c)?.let { return it }
        jalankan("HP", "getprop ro.product.model; getprop ro.build.version.release; getprop ro.mi.os.version.name; pm get-max-users")
        val buat = jalankan("membuat", "pm create-user --profileOf 0 --managed $NAMA")
        val u = nomor(c) ?: run { lapor("HP ini menolak membuat Ruang Virtual.\n${buat.take(300)}"); return null }
        jalankan("menyalakan $u", "am start-user -w $u")
        for (p in INTI) jalankan("memasang $p", "pm install-existing --user $u $p; pm enable --user $u $p")
        jalankan("menandai siap", "settings --user $u put secure user_setup_complete 1")
        val ada = jalankan("Play Store", "pm list packages --user $u com.android.vending").contains("com.android.vending")
        if (!ada) lapor("Play Store tidak bisa dipasang di Ruang Virtual.")
        return if (ada) u else null
    }

    fun nyalakan(u: Int) = RuangLink.perintah("am start-user -w $u")

    fun buka(u: Int, layar: Int, komponen: String): String =
        RuangLink.perintah("am start --user $u --display $layar -f 0x10200000 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n '$komponen'")

    fun hentikan(u: Int, paket: String) = RuangLink.perintah("am force-stop --user $u '$paket'")

    fun hapus(c: Context): String {
        val u = nomor(c) ?: return "OK tidak ada ruang"
        val r = RuangLink.perintah("pm remove-user $u")
        if (r.startsWith("OK") && !r.contains("Error")) prefs(c).edit().remove("nomor").apply()
        return r
    }
}
