package id.autohub.app.mirror

import android.content.Context
import android.content.Intent

/**
 * Aplikasi HP yang boleh tetap tampil lewat Mirroring saat mobil berjalan: navigasi, telepon, layar utama HP,
 * dan pemutar audio tanpa video. Daftar ini tetap (tidak bisa ditambah sendiri), aplikasi lain dijeda.
 * YouTube Music sengaja tidak masuk karena bisa memutar video musik.
 */
object DriveSafeApps {
    private val SAFE = setOf(
        // navigasi
        "com.google.android.apps.maps", "com.waze", "com.here.app.maps", "com.sygic.aura", "net.osmand", "net.osmand.plus",
        "ru.yandex.yandexnavi", "com.mapfactor.navigator", "com.tomtom.gplay.navapp", "cz.aponia.bor3",
        // telepon
        "com.google.android.dialer", "com.android.dialer", "com.android.incallui", "com.android.server.telecom",
        "com.google.android.contacts", "com.android.contacts", "com.samsung.android.dialer",
        // audio tanpa video
        "com.spotify.music", "deezer.android.app", "com.soundcloud.android", "com.amazon.mp3", "com.apple.android.music",
        "com.joox.app", "com.moonvideo.android.resso", "com.miui.player", "com.sec.android.app.music",
        "au.com.shiftyjelly.pocketcasts", "com.audible.application", "com.google.android.apps.podcasts",
        "com.castbox.audiobook.radio.podcast", "radio.fm.onlineradio", "com.maxxt.pcradio",
    )
    /** Jendela sementara (tirai notifikasi, keyboard) tidak mengubah aplikasi yang sedang dipakai. */
    private val TRANSIENT = setOf("com.android.systemui", "android", "com.miui.securitycenter")

    fun isTransient(c: Context, pkg: String): Boolean = pkg in TRANSIENT || isKeyboard(c, pkg)

    fun isSafe(c: Context, pkg: String?): Boolean {
        if (pkg == null) return false
        if (pkg in SAFE) return true
        return pkg == homePackage(c)
    }

    private fun homePackage(c: Context): String? = try {
        c.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
    } catch (_: Throwable) { null }

    private fun isKeyboard(c: Context, pkg: String): Boolean = try {
        c.getSystemService(android.view.inputmethod.InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == pkg }
    } catch (_: Throwable) { false }

    fun label(c: Context, pkg: String?): String = try {
        if (pkg == null) "Aplikasi ini" else c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Throwable) { "Aplikasi ini" }
}
