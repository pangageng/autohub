package id.autohub.app.mirror

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/** Membuka alamat di Chrome asli (Netflix diterima di sana). */
object ChromeLauncher {
    private val CHROMES = listOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
        "com.brave.browser", "com.kiwibrowser.browser")

    fun installed(context: Context): String? = CHROMES.firstOrNull {
        try { context.packageManager.getPackageInfo(it, 0); true } catch (_: Throwable) { false }
    }

    fun open(context: Context, url: String): Boolean {
        val pkg = installed(context)
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg != null) i.setPackage(pkg)
        return try { context.startActivity(i); true } catch (t: Throwable) {
            Log.w("AutoHub", "Chrome gagal dibuka", t); false
        }
    }
}
