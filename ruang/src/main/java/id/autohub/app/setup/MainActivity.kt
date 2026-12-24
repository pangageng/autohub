package id.autohub.app.setup

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import id.autohub.app.adb.PairingService
import id.autohub.app.adb.PairingState
import id.autohub.app.adb.PairingStore
import id.autohub.app.ruang.Ruang
import id.autohub.app.ruang.RuangActivity
import id.autohub.app.ruang.RuangLink
import kotlin.concurrent.thread

/** Tiga langkah: pasangkan, siapkan ruang, buka ruang. Laporan di bawah bisa disalin. */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var laporan: TextView
    private val tombol = mutableListOf<Button>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = (16 * resources.displayMetrics.density).toInt()
        val isi = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(p, p, p, p); fitsSystemWindows = true }
        isi.addView(TextView(this).apply { text = "Ruang Virtual (uji)"; textSize = 24f })
        status = TextView(this).apply { setPadding(0, p, 0, p) }
        isi.addView(status)
        fun tambah(t: String, aksi: () -> Unit) = isi.addView(Button(this).apply {
            text = t; isAllCaps = false; setOnClickListener { aksi() }; tombol.add(this)
        })
        tambah("1. Pasangkan Wireless debugging") {
            startForegroundService(Intent(this, PairingService::class.java))
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) } catch (_: Throwable) {
                pesan("Buka Setelan > Opsi Pengembang secara manual")
            }
        }
        tambah("2. Siapkan Ruang Virtual") { kerja { Ruang.siapkan(::lapor) } }
        tambah("3. Buka Ruang Virtual") { buka(false) }
        tambah("Salin laporan") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("laporan", laporan.text))
            pesan("Laporan disalin")
        }
        tambah("Hapus Ruang Virtual") {
            AlertDialog.Builder(this).setTitle("Hapus Ruang Virtual?")
                .setMessage("Semua aplikasi, login, dan data di dalam Ruang Virtual ikut terhapus. Aplikasi biasa di HP tidak terpengaruh.")
                .setPositiveButton("Hapus") { _, _ -> kerja { lapor("Menghapus: " + Ruang.hapus()) } }
                .setNegativeButton("Batal", null).show()
        }
        laporan = TextView(this).apply { textSize = 12f; setTextIsSelectable(true) }
        isi.addView(laporan)
        setContentView(ScrollView(this).apply { addView(isi) })
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        if (b == null && intent.getBooleanExtra("uji", false)) uji()
    }

    override fun onResume() { super.onResume(); PairingState.listener = { render() }; render() }
    override fun onPause() { PairingState.listener = null; super.onPause() }

    private fun render() {
        status.text = when {
            PairingState.status == PairingState.Status.SEARCHING -> "⏳ Di Opsi Pengembang: nyalakan Wireless debugging, lalu ketuk \"Pasangkan perangkat dengan kode pairing\"."
            PairingState.status == PairingState.Status.WAITING_CODE -> "🔔 Tarik notifikasi, ketuk \"Ketik kode\", isi 6 angka."
            PairingState.status == PairingState.Status.FAILED -> "⚠️ ${PairingState.message ?: "Gagal"}"
            PairingStore.isPaired(this) -> "✓ Sudah dipasangkan. Lanjut ke langkah 2, lalu 3."
            else -> "Mulai dari langkah 1. Wi-Fi harus menyala, dan \"USB debugging (Security settings)\" harus aktif di Opsi Pengembang."
        }
    }

    private fun kerja(aksi: () -> Unit) {
        tombol.forEach { it.isEnabled = false }
        thread {
            try { RuangLink.pastikanJalan(this); aksi() } catch (t: Throwable) { lapor("✗ ${t.message ?: t}") }
            runOnUiThread { tombol.forEach { it.isEnabled = true } }
        }
    }

    private fun buka(uji: Boolean) = kerja {
        val u = Ruang.nomor() ?: throw IllegalStateException("Ruang belum disiapkan. Jalankan langkah 2 dulu.")
        Ruang.nyalakan(u)
        runOnUiThread { startActivity(Intent(this, RuangActivity::class.java).putExtra("ruang", u).putExtra("uji", uji)) }
    }

    /** Dipakai uji emulator: perintah mulai dijalankan dari luar, lalu langkah 2 dan 3 berjalan sendiri. */
    private fun uji() {
        Log.i("AutoHub", "RUANG MULAI ${RuangLink.perintahMulai(this)}")
        thread {
            for (i in 1..240) { if (RuangLink.server != null) break; Thread.sleep(250) }
            if (Ruang.siapkan(::lapor) != null) runOnUiThread { buka(true) }
        }
    }

    private fun lapor(s: String) = runOnUiThread { laporan.append(s + "\n") }
    private fun pesan(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
