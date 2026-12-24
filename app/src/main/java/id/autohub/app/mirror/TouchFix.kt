package id.autohub.app.mirror

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import id.autohub.app.adb.AdbManager
import id.autohub.app.adb.AutoSetup
import id.autohub.app.adb.PairingStore
import id.autohub.app.update.Updater

/**
 * Sentuhan layar mobil memakai layanan aksesibilitas "AutoHub sentuh mobil". Android 13+ (dan HyperOS)
 * bisa mengunci layanan itu ("Setelan terbatas") dan sistem kadang mematikannya sesudah pembaruan.
 * Saat AutoHub dibuka di HP: nyalakan sendiri bila bisa (izin sistem, lalu Debug nirkabel); kalau tetap mati,
 * tampilkan langkah yang jelas dengan tombol yang langsung membuka halaman yang tepat.
 */
object TouchFix {
    private var shownThisLaunch = false

    fun check(a: Activity) {
        val app = a.applicationContext
        if (TouchService.instance != null && TouchHelp.isEnabled(app)) return
        TouchHelp.ensure(app)
        val main = Handler(Looper.getMainLooper())
        main.postDelayed({
            if ((TouchService.instance != null && TouchHelp.isEnabled(app)) || a.isFinishing) return@postDelayed
            Thread {
                // Izin sistem hilang atau setelan terkunci lagi (mis. sesudah pembaruan): buka lewat Debug nirkabel
                var fixed = false
                if (PairingStore.isPaired(app) && Updater.onWifi(app)) try {
                    AutoSetup.applyTweaks(app, AdbManager.connect(app))
                    Thread.sleep(2500)
                    fixed = TouchService.instance != null && TouchHelp.isEnabled(app)
                    Log.i("AutoHub", "SENTUH-PERBAIKI lewat Debug nirkabel: aktif=$fixed")
                } catch (t: Throwable) { Log.w("AutoHub", "SENTUH-PERBAIKI Debug nirkabel gagal: $t") }
                val canWrite = app.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == android.content.pm.PackageManager.PERMISSION_GRANTED
                Log.i("AutoHub", "SENTUH-PERBAIKI aktif=${TouchService.instance != null} terdaftar=${TouchHelp.isEnabled(app)} izinSistem=$canWrite")
                if (!fixed && !(TouchService.instance != null && TouchHelp.isEnabled(app))) main.post { if (!a.isFinishing) showSteps(a) }
            }.start()
        }, 2500)
    }

    /** Dua langkah, masing-masing satu tombol. */
    fun showSteps(a: Activity) {
        if (shownThisLaunch) return
        shownThisLaunch = true
        AlertDialog.Builder(a)
            .setTitle("Sentuhan layar mobil belum aktif")
            .setMessage("Supaya layar mobil bisa disentuh saat Mirroring:\n\n" +
                "1. Ketuk \"Info aplikasi\", lalu ketuk ⋮ di pojok kanan atas dan pilih \"Izinkan setelan terbatas\".\n\n" +
                "2. Kembali ke sini, ketuk \"Aksesibilitas\", pilih \"AutoHub sentuh mobil\", lalu nyalakan.\n\n" +
                "Cukup sekali. Kalau HP tersambung Wi-Fi, AutoHub mencoba membukanya sendiri setiap kali dibuka.")
            .setPositiveButton("Info aplikasi") { _, _ ->
                shownThisLaunch = false
                try { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}"))) } catch (_: Throwable) {}
            }
            .setNeutralButton("Aksesibilitas") { _, _ ->
                try { a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Throwable) {}
            }
            .setNegativeButton("Nanti", null)
            .show()
    }
}
