package id.autohub.app.adb

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import id.autohub.app.R
import id.autohub.app.setup.MainActivity
import io.github.muntashirakon.adb.android.AdbMdns
import java.net.InetAddress
import java.util.concurrent.Executors

/**
 * Menunggu dialog "Pasangkan perangkat dengan kode pairing" di Wireless debugging,
 * lalu meminta kode lewat notifikasi (dialog tetap terbuka saat notifikasi ditarik).
 */
class PairingService : Service() {

    private var mdns: AdbMdns? = null
    @Volatile private var host: String? = null
    @Volatile private var port: Int = -1
    private val worker = Executors.newSingleThreadExecutor()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CODE -> {
                val code = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_CODE)?.toString()?.filter { it.isDigit() }
                if (code.isNullOrEmpty()) {
                    notifyWaitingCode("Kode kosong. Coba ketik lagi 6 angka kodenya.")
                } else {
                    pair(code)
                }
            }
            ACTION_STOP -> stopSelf()
            else -> start()
        }
        return START_NOT_STICKY
    }

    private fun start() {
        createChannel(this)
        val n = baseBuilder("Mencari kode pairing…",
            "Buka Wireless debugging lalu ketuk \"Pasangkan perangkat dengan kode pairing\".").build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } else {
            startForeground(NOTIF_ID, n)
        }
        PairingState.set(PairingState.Status.SEARCHING, null)
        if (mdns == null) {
            mdns = AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { address: InetAddress?, p: Int ->
                if (address != null && p > 0) {
                    host = address.hostAddress
                    port = p
                    notifyWaitingCode(null)
                }
            }.also { it.start() }
        }
    }

    private fun notifyWaitingCode(error: String?) {
        val remoteInput = RemoteInput.Builder(KEY_CODE).setLabel("Kode pairing (6 angka)").build()
        val replyIntent = Intent(this, PairingService::class.java).setAction(ACTION_CODE)
        val pi = PendingIntent.getService(this, 1, replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val action = NotificationCompat.Action.Builder(0, "Ketik kode", pi)
            .addRemoteInput(remoteInput).build()
        val n = baseBuilder("Dialog pairing ditemukan",
            error ?: "Ketuk \"Ketik kode\" lalu masukkan 6 angka yang tampil di layar.")
            .addAction(action)
            .build()
        nm().notify(NOTIF_ID, n)
        PairingState.set(PairingState.Status.WAITING_CODE, null)
    }

    private fun pair(code: String) {
        nm().notify(NOTIF_ID, baseBuilder("Memasangkan…", "Mohon tunggu sebentar.").build())
        worker.execute {
            try {
                val m = AdbManager.get(this)
                val h = host ?: "127.0.0.1"
                val ok = m.pair(h, port, code)
                if (!ok) throw IllegalStateException("Kode ditolak")
                PairingState.set(PairingState.Status.PAIRED, null)
                PairingStore.setPaired(this, true)
                nm().notify(DONE_ID, baseBuilder("Pairing berhasil ✓",
                    "Kembali ke AutoHub untuk langkah berikutnya.")
                    .setOngoing(false).setAutoCancel(true)
                    .setContentIntent(openApp()).build())
                stopSelf()
            } catch (t: Throwable) {
                PairingState.set(PairingState.Status.FAILED, t.message)
                notifyWaitingCode("Gagal: ${t.message ?: "kode salah"}. Buka ulang dialog pairing dan coba lagi.")
            }
        }
    }


    private fun baseBuilder(title: String, text: String) =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(openApp())

    private fun openApp(): PendingIntent = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun nm() = getSystemService(NotificationManager::class.java)

    override fun onTimeout(startId: Int) {
        PairingState.set(PairingState.Status.FAILED, "Waktu habis. Mulai pairing lagi.")
        stopSelf()
    }

    override fun onDestroy() {
        try { mdns?.stop() } catch (_: Throwable) {}
        mdns = null
        worker.shutdown()
        if (PairingState.status != PairingState.Status.PAIRED) nm().cancel(NOTIF_ID)
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "pairing"
        const val NOTIF_ID = 42
        const val DONE_ID = 43
        const val KEY_CODE = "code"
        const val ACTION_CODE = "id.autohub.app.PAIR_CODE"
        const val ACTION_STOP = "id.autohub.app.PAIR_STOP"

        fun createChannel(ctx: Context) {
            val ch = NotificationChannel(CHANNEL, "Pairing", NotificationManager.IMPORTANCE_HIGH)
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }
}

/** Status pairing untuk ditampilkan di layar setup. */
object PairingState {
    enum class Status { IDLE, SEARCHING, WAITING_CODE, PAIRED, FAILED }
    @Volatile var status = Status.IDLE; private set
    @Volatile var message: String? = null; private set
    var listener: (() -> Unit)? = null
    fun set(s: Status, msg: String?) {
        status = s; message = msg
        android.os.Handler(android.os.Looper.getMainLooper()).post { listener?.invoke() }
    }
}

object PairingStore {
    private fun prefs(c: Context) = c.getSharedPreferences("adb", Context.MODE_PRIVATE)
    fun isPaired(c: Context) = prefs(c).getBoolean("paired", false)
    fun setPaired(c: Context, v: Boolean) = prefs(c).edit().putBoolean("paired", v).apply()
}
