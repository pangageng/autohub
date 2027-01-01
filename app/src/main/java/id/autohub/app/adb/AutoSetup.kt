package id.autohub.app.adb

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Base64
import java.io.File

/** Pekerjaan yang dulu butuh Shizuku + KingInstaller, kini lewat ADB bawaan. */
object AutoSetup {
    const val PLAY_STORE = "com.android.vending"

    /** Skrip: pasang ulang semua APK milik sebuah paket dengan sumber "Play Store". */
    private fun reinstallScript(pkg: String, relaunch: String?): String = """
        P=$pkg
        LOG=/data/local/tmp/autohub_$pkg.log
        echo "mulai ${'$'}(date)" > ${'$'}LOG
        S=${'$'}(pm install-create -r -i $PLAY_STORE --user 0 | grep -o '[0-9][0-9]*' | head -1)
        if [ -z "${'$'}S" ]; then echo "GAGAL: sesi" >> ${'$'}LOG; exit 1; fi
        i=0
        for f in ${'$'}(pm path ${'$'}P | cut -d: -f2); do
          sz=${'$'}(stat -c%s "${'$'}f")
          cat "${'$'}f" | pm install-write -S ${'$'}sz ${'$'}S part${'$'}i.apk - >> ${'$'}LOG 2>&1
          i=${'$'}((i+1))
        done
        pm install-commit ${'$'}S >> ${'$'}LOG 2>&1
        ${if (relaunch != null) afterSelfInstall(pkg) else ""}
        ${if (relaunch != null) "sleep 1; am start -n $relaunch >> \$LOG 2>&1" else ""}
        echo "selesai" >> ${'$'}LOG
    """.trimIndent()

    /** Sesudah AutoHub dipasang ulang: kunci "Setelan terbatas" bisa kembali, jadi dibuka lagi dan layanan sentuh dinyalakan. */
    private fun afterSelfInstall(p: String) = listOf(
        "appops set $p ACCESS_RESTRICTED_SETTINGS allow >> \$LOG 2>&1",
        "pm grant $p android.permission.WRITE_SECURE_SETTINGS >> \$LOG 2>&1",
        "SV=$p/$p.mirror.TouchService; CUR=\$(settings get secure enabled_accessibility_services)",
        "case \"\$CUR\" in *\"\$SV\"*) ;; null|\"\") settings put secure enabled_accessibility_services \"\$SV\" ;; *) settings put secure enabled_accessibility_services \"\$CUR:\$SV\" ;; esac",
        "settings put secure accessibility_enabled 1",
    ).joinToString("\n        ")

    private fun runDetached(adb: AdbManager, script: String, name: String) {
        val b64 = Base64.encodeToString(script.toByteArray(), Base64.NO_WRAP)
        adb.shell("echo $b64 | base64 -d > /data/local/tmp/$name.sh && chmod 755 /data/local/tmp/$name.sh")
        adb.shell("nohup sh /data/local/tmp/$name.sh > /dev/null 2>&1 &")
    }

    private fun runNow(adb: AdbManager, script: String, name: String): String {
        val b64 = Base64.encodeToString(script.toByteArray(), Base64.NO_WRAP)
        adb.shell("echo $b64 | base64 -d > /data/local/tmp/$name.sh && chmod 755 /data/local/tmp/$name.sh")
        return adb.shell("sh /data/local/tmp/$name.sh; cat /data/local/tmp/autohub_*.log 2>/dev/null | tail -5")
    }

    /** Daftarkan AutoHub sendiri. Aplikasi akan tertutup lalu terbuka lagi otomatis. */
    /**
     * Daftarkan AutoHub sendiri ke Android Auto (sumber "Play Store"). Lewat jalur Perbarui: bisa menyalakan Debug
     * nirkabel sendiri, jalan tanpa Wi-Fi bila proses shell Ruang hidup, dan menyalakan Ruang Virtual lagi sesudahnya.
     */
    fun registerSelf(context: Context) = id.autohub.app.update.Updater.daftarUlang(context)

    /** Daftarkan aplikasi lain yang sudah terpasang (misal Fermata, CarStream). */
    fun registerInstalled(context: Context, pkg: String): String {
        val adb = AdbManager.connect(context)
        val out = runNow(adb, reinstallScript(pkg, null), "autohub_app")
        return if (isFromPlayStore(context, pkg)) "Berhasil ✓" else "Belum berhasil:\n$out"
    }

    /** Pasang APK baru dari file dengan sumber "Play Store". */
    fun installApk(context: Context, uri: Uri): String {
        val dir = context.getExternalFilesDir(null) ?: throw IllegalStateException("Penyimpanan tidak tersedia")
        val apk = File(dir, "install.apk")
        context.contentResolver.openInputStream(uri)?.use { input ->
            apk.outputStream().use { input.copyTo(it) }
        } ?: throw IllegalStateException("File tidak bisa dibaca")
        val adb = AdbManager.connect(context)
        val tmp = "/data/local/tmp/autohub_install.apk"
        val out = adb.shell("cp '${apk.absolutePath}' $tmp && pm install -r -i $PLAY_STORE --user 0 $tmp; rm -f $tmp", 600)
        apk.delete()
        return out
    }

    /** Isi applyTweaks sebagai baris skrip shell (dipakai skrip pemasangan: satu perintah ADB, bukan belasan). */
    fun tweakLines(p: String, log: String): String = listOf(
        "dumpsys deviceidle whitelist +$p",
        "cmd appops set $p RUN_ANY_IN_BACKGROUND allow",
        "cmd appops set $p PROJECT_MEDIA allow",
        "pm grant $p android.permission.POST_NOTIFICATIONS",
        "pm grant $p android.permission.ACCESS_FINE_LOCATION",
        "pm grant $p android.permission.BLUETOOTH_CONNECT",
        "pm grant $p com.google.android.gms.permission.CAR_SPEED",
        "pm grant $p android.permission.READ_MEDIA_IMAGES",
        "pm grant $p android.permission.READ_MEDIA_VIDEO",
        "pm grant $p android.permission.READ_MEDIA_AUDIO",
        "appops set $p MANAGE_EXTERNAL_STORAGE allow",
        "appops set $p SYSTEM_ALERT_WINDOW allow",
    ).joinToString("\n") { "$it >> $log 2>&1" }

    /** Pengaturan tambahan agar lancar dan tidak dimatikan sistem. */
    fun applyTweaks(context: Context, adb: AdbManager = AdbManager.connect(context)) {
        val p = context.packageName
        val cmds = listOf(
            "dumpsys deviceidle whitelist +$p",
            "cmd appops set $p RUN_ANY_IN_BACKGROUND allow",
            "cmd appops set $p PROJECT_MEDIA allow",
            "pm grant $p android.permission.POST_NOTIFICATIONS",
            "pm grant $p android.permission.ACCESS_FINE_LOCATION",
            "pm grant $p android.permission.BLUETOOTH_CONNECT",
            "pm grant $p com.google.android.gms.permission.CAR_SPEED",
            "pm grant $p android.permission.READ_MEDIA_IMAGES",
            "pm grant $p android.permission.READ_MEDIA_VIDEO",
            "pm grant $p android.permission.READ_MEDIA_AUDIO",
            "appops set $p MANAGE_EXTERNAL_STORAGE allow",
            "pm grant $p android.permission.WRITE_SECURE_SETTINGS",
            // Buka "Setelan terbatas" Android 13+ agar layanan sentuh mobil bisa dinyalakan
            "appops set $p ACCESS_RESTRICTED_SETTINGS allow",
        )
        for (c in cmds) try { adb.shell("$c 2>&1", 20) } catch (_: Throwable) {}
        // Izin tampil di atas aplikasi lain: agar mirroring bisa dimulai dari layar mobil
        try { adb.shell("appops set $p SYSTEM_ALERT_WINDOW allow 2>&1") } catch (_: Throwable) {}
        // Aktifkan layanan sentuh untuk mirroring tanpa menghapus layanan aksesibilitas lain
        try {
            val svc = "$p/$p.mirror.TouchService"
            val current = adb.shell("settings get secure enabled_accessibility_services").trim()
            val list = current.split(':').filter { it.isNotBlank() && it != "null" }.toMutableList()
            if (svc !in list) list.add(svc)
            adb.shell("settings put secure enabled_accessibility_services '${list.joinToString(":")}'")
            adb.shell("settings put secure accessibility_enabled 1")
        } catch (_: Throwable) {}
    }

    fun isFromPlayStore(context: Context, pkg: String): Boolean = try {
        val pm = context.packageManager
        val installer = if (Build.VERSION.SDK_INT >= 30)
            pm.getInstallSourceInfo(pkg).installingPackageName
        else @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg)
        installer == PLAY_STORE
    } catch (_: Throwable) { false }
}
