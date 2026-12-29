package id.autohub.app.hub

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import id.autohub.app.music.MusicControl
import id.autohub.app.music.MusicLibrary

/** AutoHub di ponsel: untuk login dan mencoba sebelum dipakai di mobil. */
class PhoneHubActivity : AppCompatActivity() {
    private lateinit var hub: HubView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hub = HubView(this, inCar = false)
        val perms = if (android.os.Build.VERSION.SDK_INT >= 34) arrayOf(
            android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO,
            android.Manifest.permission.READ_MEDIA_AUDIO, android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        else if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf(
            android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO,
            android.Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        requestPermissions(perms + android.Manifest.permission.RECORD_AUDIO, 2)
        // Keyboard HP: AutoHub sendiri yang mengatur ruang untuk keyboard (halaman Chrome menyusut di atasnya)
        val root = android.widget.FrameLayout(this)
        root.addView(hub, android.widget.FrameLayout.LayoutParams(-1, -1))
        window.setDecorFitsSystemWindows(false)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        root.setOnApplyWindowInsetsListener { v, ins ->
            val b = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            ins
        }
        setContentView(root)
        // Mode Penumpang: layar HP tetap menyala selama menonton
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        id.autohub.app.ruang.RuangLink.siapkanDiam(this)
        // Sentuhan layar mobil: nyalakan sendiri, atau tunjukkan langkahnya (tidak saat uji otomatis)
        if (intent.extras == null || intent.extras!!.isEmpty) id.autohub.app.mirror.TouchFix.check(this)
        if (intent.extras == null || intent.extras!!.isEmpty) periksaTerdaftar()
        intent.getStringExtra("chrome")?.let { hub.showChrome(it) }
        // Android membuat ulang layar ini (mis. tema HP berganti): kembali ke aplikasi di Ruang Virtual yang tadi terbuka
        if (savedInstanceState != null && id.autohub.app.ruang.RuangPanel.perluLanjut()) hub.openNamed("ruang")
        else intent.getStringExtra("panel")?.let { hub.openNamed(it) }
        intent.getStringExtra("cmd")?.let { c -> hub.postDelayed({ hub.testCommand(c) }, 4000) }
        if (intent.getBooleanExtra("focus", false)) focusTest(intent.getLongExtra("focusAt", 35_000L))
        if (intent.getBooleanExtra("play", false)) Thread {
            // Uji otomatis: catat isi pustaka lalu putar lagu pertama
            val ctx = applicationContext
            val all = MusicLibrary.children(ctx, MusicLibrary.ALL)
            val folders = MusicLibrary.children(ctx, MusicLibrary.FOLDERS)
            val pls = MusicLibrary.children(ctx, MusicLibrary.PLAYLISTS)
            val plItems = pls.firstOrNull()?.let { MusicLibrary.children(ctx, it.mediaId).size } ?: 0
            android.util.Log.i("AutoHubDiag", "DIAG MUSIK semua=${all.size} folder=${folders.size} playlist=${pls.size} isiPlaylist=$plItems")
            all.firstOrNull()?.let { first -> runOnUiThread { MusicControl.playId(ctx, first.mediaId) } }
        }.start()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!hub.goBack()) finish()
            }
        })
    }

    /** Uji otomatis: aktifkan kolom teks pertama, seperti pengguna menyentuh kolom email. */
    private var focusTesting = false
    private fun focusTest(after: Long) {
        focusTesting = true
        hub.postDelayed({
            id.autohub.app.linux.LinuxSession.evaluate(id.autohub.app.diag.DiagnosticActivity.FOCUS_FIRST_JS) { r ->
                android.util.Log.i("AutoHubDiag", "KETIK HP fokus=$r") }
        }, after)
        hub.postDelayed({
            id.autohub.app.linux.LinuxSession.evaluate("(document.activeElement||{}).value") { v ->
                android.util.Log.i("AutoHubDiag", "KETIK HP isi kolom=[$v]") }
        }, after + 14_000L)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (focusTesting) focusTest(30_000L)
    }

    override fun onDestroy() {
        if (isChangingConfigurations) hub.ingatRuang()
        hub.destroy()
        super.onDestroy()
    }

    /**
     * Ikon AutoHub hilang dari Android Auto setelah dipasang dari berkas APK (sumber bukan Play Store).
     * Tawarkan daftar ulang satu ketuk, langsung di AutoHub, tanpa aplikasi pemasang lain.
     */
    private fun periksaTerdaftar() {
        if (id.autohub.app.adb.AutoSetup.isFromPlayStore(this, packageName)) return
        if (!id.autohub.app.adb.PairingStore.isPaired(this)) return
        android.util.Log.w("AutoHub", "DAFTAR-ULANG diperlukan: sumber pemasangan bukan Play Store")
        android.app.AlertDialog.Builder(this)
            .setTitle("AutoHub belum muncul di Android Auto")
            .setMessage("Ini terjadi setelah AutoHub dipasang dari berkas APK. Ketuk Daftarkan: AutoHub tertutup sebentar lalu terbuka lagi, dan ikonnya kembali di Android Auto. Butuh Wi-Fi, atau Ruang Virtual yang sudah menyala.")
            .setPositiveButton("Daftarkan") { _, _ ->
                android.widget.Toast.makeText(this, "Mendaftarkan… AutoHub akan tertutup sebentar", android.widget.Toast.LENGTH_LONG).show()
                Thread {
                    try { id.autohub.app.update.Updater.daftarUlang(this) }
                    catch (t: Throwable) { runOnUiThread { android.app.AlertDialog.Builder(this).setTitle("Belum bisa mendaftarkan").setMessage(t.message ?: t.toString()).setPositiveButton("OK", null).show() } }
                }.start()
            }
            .setNegativeButton("Nanti", null)
            .show()
    }
}
