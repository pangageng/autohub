package id.autohub.app.mirror

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import id.autohub.app.R

/** Layanan latar depan yang wajib ada selama layar ponsel ditampilkan di mobil. */
class MirrorService : Service() {
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            MirrorController.stop(); stopSelf(); return START_NOT_STICKY
        }
        instance = this
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Mirroring", NotificationManager.IMPORTANCE_LOW))
        val stopPi = PendingIntent.getService(this, 2,
            Intent(this, MirrorService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Layar ponsel tampil di mobil")
            .setContentText("Ketuk Berhenti untuk mengakhiri mirroring.")
            .addAction(0, "Berhenti", stopPi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(ID, n)

        @Suppress("DEPRECATION")
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "AutoHub:mirror")
            .also { it.acquire(4 * 60 * 60 * 1000L) }

        val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_DATA)
        if (code == Activity.RESULT_OK && data != null) {
            val mp = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
            if (mp != null) MirrorController.start(this, mp) else stopSelf()
        } else stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try { wake?.release() } catch (_: Throwable) {}
        instance = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "mirror"
        const val ID = 77
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "id.autohub.app.MIRROR_STOP"
        @Volatile var instance: MirrorService? = null

        fun stop(context: Context) {
            instance?.let { it.stopForeground(STOP_FOREGROUND_REMOVE); it.stopSelf() }
        }
    }
}
