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
    const val TERSEDIA = false
    val didukung = Build.VERSION.SDK_INT >= 31
    private fun prefs(c: Context) = c.getSharedPreferences("ruang", Context.MODE_PRIVATE)
    /** Ikonnya hanya tampil bila dinyalakan di Setelan. */
    fun aktif(c: Context) = TERSEDIA && didukung && prefs(c).getBoolean("aktif", false)
    fun setAktif(c: Context, on: Boolean) = prefs(c).edit().putBoolean("aktif", on).apply()

    /** Nomor ruang, atau null bila belum dibuat. Ruang lain (Aplikasi ganda, profil kerja) tidak pernah disentuh. */
    fun nomor(): Int? = Regex("UserInfo\\{(\\d+):$NAMA:").find(RuangLink.perintah("pm list users"))?.groupValues?.get(1)?.toInt()

    @Synchronized
    fun siapkan(lapor: (String) -> Unit): Int? {
        fun jalankan(judul: String, cmd: String): String {
            val r = RuangLink.perintah(cmd)
            Log.i("AutoHub", "RUANG $judul: $r")
            lapor("$judul\n   ${r.take(300)}")
            return r
        }
        jalankan("HP", "getprop ro.product.model; getprop ro.build.version.release; getprop ro.mi.os.version.name; pm get-max-users")
        if (nomor() == null) jalankan("Membuat ruang", "pm create-user --profileOf 0 --managed $NAMA")
        val u = nomor() ?: run { lapor("✗ Ruang terpisah ditolak HP ini"); return null }
        jalankan("Menyalakan ruang $u", "am start-user -w $u")
        for (p in INTI) jalankan("Memasang $p", "pm install-existing --user $u $p; pm enable --user $u $p")
        jalankan("Menandai ruang siap", "settings --user $u put secure user_setup_complete 1")
        val ada = jalankan("Play Store di ruang", "pm list packages --user $u com.android.vending").contains("com.android.vending")
        lapor(if (ada) "✓ Ruang siap" else "✗ Play Store tidak bisa dipasang di ruang")
        return if (ada) u else null
    }

    fun nyalakan(u: Int) = RuangLink.perintah("am start-user -w $u")

    fun buka(u: Int, layar: Int, komponen: String): String =
        RuangLink.perintah("am start --user $u --display $layar -f 0x10200000 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n '$komponen'")

    fun hentikan(u: Int, paket: String) = RuangLink.perintah("am force-stop --user $u '$paket'")

    fun hapus(): String {
        val u = nomor() ?: return "OK tidak ada ruang"
        return RuangLink.perintah("pm remove-user $u")
    }
}
