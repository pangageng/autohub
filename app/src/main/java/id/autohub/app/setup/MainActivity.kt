package id.autohub.app.setup

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import id.autohub.app.adb.AutoSetup
import id.autohub.app.adb.PairingService
import id.autohub.app.adb.PairingState
import id.autohub.app.adb.PairingStore
import id.autohub.app.hub.PhoneHubActivity
import java.util.concurrent.Executors

/** Panduan pemasangan satu layar: semua langkah ada di sini. */
class MainActivity : AppCompatActivity() {

    private val io = Executors.newSingleThreadExecutor()
    private lateinit var list: LinearLayout

    private val pickApk = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runTask("Memasang APK…") { AutoSetup.installApk(this, uri) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(list); gulir = this })
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (android.os.Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        requestPermissions(perms.toTypedArray(), 1)
    }

    override fun onResume() {
        super.onResume()
        PairingState.listener = { render() }
        render()
        // Dibuka dari "Buka langkah pemasangan": langsung tampilkan langkah 2
        if (intent?.getIntExtra("langkah", 0) == 2) {
            intent.removeExtra("langkah")
            list.post { list.getChildAt(posLangkah2)?.let { gulir?.smoothScrollTo(0, it.top) } }
        }
        // Sentuhan layar mobil: nyalakan sendiri setiap AutoHub dibuka, atau tunjukkan langkahnya
        id.autohub.app.mirror.TouchFix.check(this)
    }

    override fun onPause() {
        PairingState.listener = null
        super.onPause()
    }

    private var gulir: ScrollView? = null
    private var posLangkah2 = -1

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun render() {
        list.removeAllViews()
        list.addView(text("AutoHub", 28f, bold = true))
        list.addView(text("YouTube, Netflix, browser, dan mirroring di Android Auto. " +
                "Ikuti langkah di bawah sekali saja, sebaiknya di rumah dan tersambung Wi-Fi.", 15f, Color.LTGRAY))
        list.addView(button("🎬  Mode Penumpang: tonton di HP ini", true) {
            startActivity(Intent(this, PhoneHubActivity::class.java))
        }.apply { textSize = 18f })
        list.addView(text("Untuk penumpang selama perjalanan: YouTube, Netflix, TV dan video diputar di layar HP ini, " +
                "suaranya keluar lewat speaker mobil saat HP tersambung Android Auto. Layar mobil tetap aman untuk pengemudi.", 14f, Color.LTGRAY))

        val devOn = Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        val paired = PairingStore.isPaired(this)
        val registered = AutoSetup.isFromPlayStore(this, packageName)

        step(1, "Aktifkan Opsi Pengembang", devOn,
            "Buka Tentang ponsel, lalu ketuk \"Versi OS\" 7 kali sampai muncul tulisan Anda sudah menjadi pengembang.",
            "Buka Tentang ponsel") {
            open(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
        }

        val pairingInfo = when (PairingState.status) {
            PairingState.Status.SEARCHING -> "\n\n⏳ Menunggu dialog pairing dibuka…"
            PairingState.Status.WAITING_CODE -> "\n\n🔔 Tarik notifikasi ke bawah, ketuk \"Ketik kode\", masukkan 6 angka."
            PairingState.Status.FAILED -> "\n\n⚠️ ${PairingState.message ?: "Gagal"}"
            else -> ""
        }
        posLangkah2 = list.childCount
        step(2, "Pasangkan Wireless debugging", paired,
            "Ketuk tombol di bawah. Di Opsi Pengembang, aktifkan \"Wireless debugging\", " +
                    "masuk ke dalamnya, lalu ketuk \"Pasangkan perangkat dengan kode pairing\". " +
                    "Kode diketik lewat notifikasi AutoHub, jadi dialognya jangan ditutup." + pairingInfo,
            if (paired) "Pasangkan ulang" else "Mulai pairing", enabled = devOn) {
            startForegroundService(Intent(this, PairingService::class.java))
            open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }

        step(3, "Daftarkan AutoHub ke Android Auto", registered,
            "AutoHub memasang ulang dirinya dengan tanda \"dari Play Store\" agar muncul di Android Auto. " +
                    "Layar akan tertutup sebentar lalu terbuka lagi. Wireless debugging harus masih aktif.",
            if (registered) "Daftarkan ulang" else "Daftarkan sekarang", enabled = paired) {
            runTask("Mendaftarkan… aplikasi akan terbuka lagi sendiri") {
                AutoSetup.registerSelf(this); "Memproses…"
            }
        }

        step(4, "Izinkan di Android Auto", null,
            "Buka setelan Android Auto, gulir ke bawah dan ketuk \"Versi\" 10 kali. Lalu menu ⋮ → " +
                    "Setelan developer → centang \"Sumber tidak dikenal\". Setelah itu sambungkan ke mobil: " +
                    "ikon AutoHub muncul di layar mobil.",
            "Buka setelan Android Auto") { openAndroidAuto() }

        val touchOn = id.autohub.app.mirror.TouchHelp.isEnabled(this)
        val overlayOn = Settings.canDrawOverlays(this)
        step(5, "Mirroring: izinkan kontrol dari layar mobil", touchOn && overlayOn,
            "Hanya untuk Mirroring: layar mobil bisa disentuh, dan layar ponsel otomatis mendatar. " +
                    (if (paired) "Ketuk tombol di bawah, semuanya diatur otomatis."
                     else "Aktifkan \"AutoHub sentuh mobil\" di Aksesibilitas, lalu izinkan \"Tampil di atas aplikasi lain\".") +
                    "\n\nSentuhan: ${if (touchOn) "aktif ✓" else "belum aktif"} · Tampil di atas: ${if (overlayOn) "aktif ✓" else "belum aktif"}",
            if (touchOn && overlayOn) "Periksa ulang" else "Aktifkan") {
            if (paired) runTask("Mengatur…") { AutoSetup.applyTweaks(this); "Selesai. Kembali ke layar ini untuk melihat statusnya." }
            else if (!touchOn) open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            else open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        val chromeReady = id.autohub.app.linux.LinuxRuntime(this).isInstalled
        step(6, "Netflix: pasang Chrome komputer", chromeReady,
            "Netflix diputar oleh Google Chrome versi komputer (Linux) yang berjalan di dalam AutoHub, cara yang sama dengan Velvet. " +
                    "Dipasang sekali (unduhan ±300 MB, beberapa menit, pakai Wi-Fi). Setelah itu login Netflix sekali; login tersimpan untuk di mobil." +
                    "\n\nStatus: ${if (chromeReady) "terpasang ✓" else "belum dipasang"}",
            if (chromeReady) "Buka Netflix" else "Pasang & buka Netflix") {
            startActivity(Intent(this, PhoneHubActivity::class.java).putExtra("chrome", "https://www.netflix.com/browse"))
        }

        step(7, "Coba di ponsel", null,
            "Tampilan yang sama dengan di layar mobil, untuk login Google, YouTube, dan Netflix lebih dulu. " +
                    "Login tersimpan dan ikut dipakai di mobil.",
            "Buka AutoHub") { startActivity(Intent(this, PhoneHubActivity::class.java)) }

        list.addView(text("Aplikasi lain (pengganti KingInstaller)", 18f, bold = true).apply { setPadding(0, dp(24), 0, dp(4)) })
        list.addView(button("Pasang file APK untuk Android Auto", paired) {
            pickApk.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
        })
        list.addView(button("Daftarkan aplikasi yang sudah terpasang", paired) { pickInstalled() })
        list.addView(text("Diagnosa", 18f, bold = true).apply { setPadding(0, dp(24), 0, dp(4)) })
        list.addView(text("Jika ada error (misalnya Netflix), coba putar dulu sampai error muncul, " +
                "lalu ketuk tombol ini. File laporan tersimpan di folder Download.", 14f, Color.LTGRAY))
        list.addView(button("Buat laporan diagnosa", true) {
            runTask("Membuat laporan…") { "Tersimpan di Download: " + id.autohub.app.diag.Report.save(this) }
        })
        list.addView(button("Terapkan ulang pengaturan anti-mati", paired) {
            runTask("Menerapkan…") { AutoSetup.applyTweaks(this); "Selesai ✓" }
        })
    }

    private fun pickInstalled() {
        val pm = packageManager
        val apps = pm.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 && it.packageName != packageName }
            .map { it to pm.getApplicationLabel(it).toString() }
            .sortedBy { it.second.lowercase() }
        val labels = apps.map { (info, label) ->
            (if (AutoSetup.isFromPlayStore(this, info.packageName)) "✓ " else "") + label
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Pilih aplikasi")
            .setItems(labels) { _, i ->
                val pkg = apps[i].first.packageName
                runTask("Mendaftarkan ${apps[i].second}…") { AutoSetup.registerInstalled(this, pkg) }
            }.show()
    }

    private fun runTask(progress: String, block: () -> String) {
        Toast.makeText(this, progress, Toast.LENGTH_SHORT).show()
        io.execute {
            val result = try { block() } catch (t: Throwable) { "Gagal: ${t.message}" }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                AlertDialog.Builder(this).setMessage(result).setPositiveButton("OK", null).show()
                render()
            }
        }
    }

    private fun openAndroidAuto() {
        val gearhead = "com.google.android.projection.gearhead"
        val tries = listOf(
            Intent().setComponent(ComponentName(gearhead, "com.google.android.apps.auto.carservice.service.impl.CarSettingsActivity")),
            Intent("com.google.android.projection.gearhead.SETTINGS").setPackage(gearhead),
            packageManager.getLaunchIntentForPackage(gearhead),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$gearhead")),
        )
        for (i in tries) {
            if (i == null) continue
            try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Throwable) {}
        }
        Toast.makeText(this, "Android Auto tidak ditemukan", Toast.LENGTH_LONG).show()
    }

    private fun open(i: Intent) {
        try { startActivity(i) } catch (_: Throwable) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    // ---------- tampilan sederhana ----------

    private fun step(n: Int, title: String, done: Boolean?, body: String, action: String,
                     enabled: Boolean = true, onClick: () -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(if (done == true) 0xFF16301F.toInt() else 0xFF1C232C.toInt())
            }
        }
        val mark = when (done) { true -> "✅"; false -> "⬜"; null -> "ℹ️" }
        card.addView(text("$mark  Langkah $n · $title", 17f, bold = true))
        card.addView(text(body, 14f, Color.LTGRAY).apply { setPadding(0, dp(6), 0, dp(8)) })
        card.addView(button(action, enabled, onClick))
        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }

    private fun text(s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun button(s: String, enabled: Boolean, onClick: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; isEnabled = enabled
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

}
