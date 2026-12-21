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
        setContentView(hub)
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
