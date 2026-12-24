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

    /**
     * Layanan sentuh sering berhenti tanpa terlihat (aplikasi dihentikan paksa, HP menghemat baterai, sesudah pembaruan).
     * Bila AutoHub punya izin pengaturan sistem (diberikan saat pemasangan/pembaruan lewat AutoHub), layanan
     * dinyalakan ulang sendiri tanpa pengguna membuka menu Aksesibilitas. Mengembalikan true bila sudah berjalan.
     */
    fun ensure(c: Context): Boolean {
        // Layanan bisa masih tercatat hidup sebentar setelah sistem mematikannya: periksa juga daftar di Setelan
        if (TouchService.instance != null && isEnabled(c)) return true
        val me = component(c).flattenToString()
        return try {
            val cur = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            val others = cur.split(':').filter { it.isNotBlank() && it != "null" && ComponentName.unflattenFromString(it) != component(c) }
            // Lepas lalu pasang lagi supaya sistem mengikat ulang layanannya
            Settings.Secure.putString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
            Settings.Secure.putString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (others + me).joinToString(":"))
            Settings.Secure.putInt(c.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            android.util.Log.i("AutoHub", "layanan sentuh dinyalakan ulang otomatis")
            false
        } catch (t: Throwable) {
            android.util.Log.w("AutoHub", "layanan sentuh tidak bisa dinyalakan otomatis: $t")
            false
        }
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
