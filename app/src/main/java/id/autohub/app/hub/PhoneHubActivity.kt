package id.autohub.app.hub

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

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
        intent.getStringExtra("chrome")?.let { hub.showChrome(it) }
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
