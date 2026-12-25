package id.autohub.app.car

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Ikon Mirroring di Android Auto. Hanya satu yang tampil (bukan dua tombol untuk hal yang sama):
 *  - "multi": jalur seperti Fermata, sentuhan banyak jari (bawaan)
 *  - "standar": jalur resmi, hanya ketuk/geser (cadangan bila jalur multi-sentuh bermasalah)
 *  - "off": hanya ikon Dashboard
 * Diterapkan ulang setiap AutoHub dibuka, jadi ikon yang sempat mati dari versi lama menyala lagi sendiri.
 */
object MirrorIcons {
    private fun prefs(c: Context) = c.getSharedPreferences("aa", Context.MODE_PRIVATE)

    /** Bawaan "standar": ikon multi-sentuh (jalur SDK lama) belum terbukti tampil di Android Auto mobil pengguna. */
    fun mode(c: Context): String = prefs(c).getString("mirrorIcon", null) ?: "standar"

    fun setMode(c: Context, m: String) { prefs(c).edit().putString("mirrorIcon", m).apply(); apply(c) }

    fun apply(c: Context) {
        val m = mode(c)
        set(c, MirrorTouchCarService::class.java, m == "multi")
        set(c, MirrorCarAppService::class.java, m == "standar")
    }

    private fun set(c: Context, cls: Class<*>, on: Boolean) {
        val comp = ComponentName(c, cls)
        val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        try {
            if (c.packageManager.getComponentEnabledSetting(comp) != want)
                c.packageManager.setComponentEnabledSetting(comp, want, PackageManager.DONT_KILL_APP)
        } catch (t: Throwable) { android.util.Log.w("AutoHub", "ikon Mirroring: $t") }
    }
}
