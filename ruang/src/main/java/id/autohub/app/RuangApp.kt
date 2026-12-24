package id.autohub.app

import android.app.Application
import android.util.Log
import org.conscrypt.Conscrypt
import java.security.Security

class RuangApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try { Security.insertProviderAt(Conscrypt.newProvider(), 1) } catch (t: Throwable) { Log.w("AutoHub", "Conscrypt gagal dimuat", t) }
    }
}
