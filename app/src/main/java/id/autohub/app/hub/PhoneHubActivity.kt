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
        val perms = if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf(
            android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO,
            android.Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        requestPermissions(perms, 2)
        setContentView(hub)
        // Mode Penumpang: layar HP tetap menyala selama menonton
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        intent.getStringExtra("chrome")?.let { hub.showChrome(it) }
        intent.getStringExtra("panel")?.let { hub.openNamed(it) }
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

    override fun onDestroy() {
        hub.destroy()
        super.onDestroy()
    }
}
