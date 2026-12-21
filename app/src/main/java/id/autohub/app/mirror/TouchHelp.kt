package id.autohub.app.mirror

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationCompat
import id.autohub.app.R

/** Memeriksa & membantu mengaktifkan layanan sentuh (aksesibilitas) AutoHub. */
object TouchHelp {
    fun component(c: Context) = ComponentName(c.packageName, "${c.packageName}.mirror.TouchService")

    fun isEnabled(c: Context): Boolean {
        val list = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = component(c)
        return list.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private var lastWarn = 0L

    /** Notifikasi di ponsel: sentuhan dari layar mobil belum aktif. */
    fun warn(c: Context) {
        val now = System.currentTimeMillis()
        if (now - lastWarn < 30_000) return
        lastWarn = now
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("touch", "Sentuhan mobil", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(c, 3,
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(88, NotificationCompat.Builder(c, "touch")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Sentuhan layar mobil belum aktif")
            .setContentText("Ketuk, lalu aktifkan \"AutoHub sentuh mobil\" di Aksesibilitas.")
            .setContentIntent(pi).setAutoCancel(true).build())
    }
}
