package id.autohub.app.diag

import android.content.ContentValues
import android.content.Context
import android.media.MediaDrm
import android.os.Build
import android.provider.MediaStore
import android.webkit.WebView
import java.util.UUID

/** Laporan diagnosa: info DRM ponsel + log AutoHub, disimpan ke folder Download. */
object Report {
    private val WIDEVINE = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)

    fun build(context: Context): String {
        val sb = StringBuilder()
        sb.appendLine("AutoHub laporan ${java.util.Date()}")
        sb.appendLine("Ponsel: ${Build.MANUFACTURER} ${Build.MODEL} Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        try {
            val pkg = WebView.getCurrentWebViewPackage()
            sb.appendLine("WebView: ${pkg?.packageName} ${pkg?.versionName}")
        } catch (_: Throwable) {}
        try {
            val d = MediaDrm(WIDEVINE)
            for (p in listOf("vendor", "version", "securityLevel", "systemId", "hdcpLevel", "maxHdcpLevel", "oemCryptoApiVersion")) {
                sb.appendLine("Widevine $p: " + try { d.getPropertyString(p) } catch (_: Throwable) { "-" })
            }
            if (Build.VERSION.SDK_INT >= 28) {
                sb.appendLine("Widevine connectedHdcp: ${try { d.connectedHdcpLevel } catch (_: Throwable) { "-" }}")
            }
            d.close()
        } catch (t: Throwable) { sb.appendLine("Widevine tidak tersedia: ${t.message}") }
        if (id.autohub.app.ruang.Ruang.aktif(context)) {
            sb.appendLine().appendLine("---- Ruang Virtual ----")
            sb.appendLine(try { id.autohub.app.ruang.Ruang.keadaanUntukLaporan(context) } catch (t: Throwable) { "gagal: $t" })
        }
        if (id.autohub.app.obd.Obd.alamat(context) != null) sb.appendLine().appendLine("---- OBD ----").appendLine(id.autohub.app.obd.Obd.laporan(context))
        sb.appendLine().appendLine("---- suara (siapa memegang fokus suara) ----")
        sb.appendLine(try { suara(context) } catch (t: Throwable) { "tidak terbaca: ${t.message}" })
        sb.appendLine()
        sb.appendLine("---- log ----")
        try {
            val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "3000"))
            val text = p.inputStream.bufferedReader().readText()
            val keep = Regex("AutoHub|chromium|cr_|MediaDrm|Widevine|drm|EME|MediaCodec|ExoPlayer|AndroidRuntime", RegexOption.IGNORE_CASE)
            text.lineSequence().filter { keep.containsMatchIn(it) }.forEach { sb.appendLine(it) }
        } catch (t: Throwable) { sb.appendLine("log gagal: ${t.message}") }
        try {
            val crash = java.io.File(context.getExternalFilesDir(null), "crash.txt")
            if (crash.exists()) { sb.appendLine("---- crash ----"); sb.appendLine(crash.readText().takeLast(20000)) }
        } catch (_: Throwable) {}
        return sb.toString()
    }

    /**
     * Fokus suara semua aplikasi, lewat izin shell (Wireless debugging) bila tersambung: menunjukkan aplikasi mana
     * yang merebut suara bila musik/video berhenti berulang. Log aplikasi lain tidak terbaca tanpa izin shell.
     */
    private fun suara(c: Context): String {
        val adb = id.autohub.app.adb.AdbManager.connect(c)
        val stack = adb.shell("dumpsys audio | sed -n '/Audio Focus stack/,/^$/p' | head -40", 15)
        val riwayat = adb.shell("logcat -d -v time -t 6000 | grep -iE 'MediaFocusControl|requestAudioFocus|abandonAudioFocus|AudioFocus' | tail -120", 15)
        val sesi = adb.shell("dumpsys media_session | grep -iE 'package=|state=PlaybackState' | head -40", 15)
        return "$stack\n-- riwayat fokus --\n$riwayat\n-- sesi media --\n$sesi"
    }

    /** Simpan ke Download/AutoHub-laporan-*.txt, kembalikan nama file. */
    fun save(context: Context): String {
        val name = "AutoHub-laporan-${System.currentTimeMillis() / 1000}.txt"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Tidak bisa membuat file")
        context.contentResolver.openOutputStream(uri)!!.use { it.write(build(context).toByteArray()) }
        return name
    }
}
