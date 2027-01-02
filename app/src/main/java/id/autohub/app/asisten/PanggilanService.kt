package id.autohub.app.asisten

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import id.autohub.app.R
import id.autohub.app.hub.Ucapkan
import id.autohub.app.ruang.RuangLink

/**
 * Menunggu nama panggilan lewat mikrofon HP, hanya selama AutoHub tampil di mobil dan pengguna menyalakannya.
 * Suaranya dicocokkan di HP, tidak disimpan dan tidak dikirim. Mikrofon mobil tidak dipakai:
 * Android Auto menyediakannya untuk sekali bicara, bukan untuk direkam terus.
 */
class PanggilanService : Service() {
    @Volatile private var jalan = false
    private var benang: Thread? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOMOR, catatan(this, false), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(NOMOR, catatan(this, false))
        } catch (t: Throwable) {
            // Android hanya mengizinkan mikrofon bila layanan ini dinyalakan dari layar, notifikasi, atau izin shell
            Log.i("AutoHub", "PANGGILAN mikrofon ditolak Android: ${t.javaClass.simpleName}")
            try { if (Build.VERSION.SDK_INT >= 34) startForeground(NOMOR, catatan(this, false), ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE) } catch (_: Throwable) {}
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            ditolak(applicationContext)
            return START_NOT_STICKY
        }
        if (!boleh(this) || !diMobil) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        getSystemService(NotificationManager::class.java).cancel(NOMOR_AJAK)
        contoh = this
        if (!jalan) { jalan = true; benang = Thread({ dengarkan() }, "panggilan").also { it.start() } }
        return START_NOT_STICKY
    }

    override fun onDestroy() { jalan = false; benang?.interrupt(); if (contoh === this) { contoh = null; keadaan = Keadaan.MATI }; super.onDestroy() }

    @SuppressLint("MissingPermission")
    private fun dengarkan() {
        var rekam: AudioRecord? = null
        var telinga: MesinPanggilan.Pendengar? = null
        var versi = -1
        val isi = ShortArray(MesinPanggilan.LAJU / 10)
        var adaSuara = 0L; var terakhir = 0L
        fun lepas() { rekam?.let { try { it.stop() } catch (_: Throwable) {}; it.release() }; rekam = null }
        try {
            while (jalan) {
                if (telinga == null || versi != versiNama) {
                    versi = versiNama; telinga?.lepas()
                    telinga = MesinPanggilan.Pendengar(this, Panggilan.alias(this))
                    Log.i("AutoHub", "PANGGILAN siap, ${Panggilan.alias(this).size} bunyi")
                }
                // Mikrofon diserahkan selama AutoHub mendengarkan perintah
                if (jeda || Ucapkan.sibuk) { lepas(); keadaan = Keadaan.JEDA; Thread.sleep(150); continue }
                val r = rekam ?: AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, MesinPanggilan.LAJU, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, MesinPanggilan.LAJU).also { rekam = it; it.startRecording(); telinga.ulang(); adaSuara = SystemClock.uptimeMillis() }
                val n = r.read(isi, 0, isi.size)
                if (n <= 0) { Log.i("AutoHub", "PANGGILAN mikrofon putus ($n)"); lepas(); Thread.sleep(1000); continue }
                val kini = SystemClock.uptimeMillis()
                var puncak = 0
                for (k in 0 until n) puncak = maxOf(puncak, kotlin.math.abs(isi[k].toInt()))
                if (puncak > 0) adaSuara = kini
                // Nol terus = Android membisukan mikrofon ini karena aplikasi lain (mis. telepon) memakainya
                val baru = if (kini - adaSuara > 3000) Keadaan.DIBISUKAN else Keadaan.SIAGA
                if (baru != keadaan) { keadaan = baru; Log.i("AutoHub", "PANGGILAN $baru") }
                if (telinga.dengar(FloatArray(n) { isi[it] / 32768f }) && kini - terakhir > 2000) { terakhir = kini; terpanggil() }
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) { Log.w("AutoHub", "PANGGILAN berhenti: $t"); utama.post { stopSelf() }
        } finally { lepas(); telinga?.lepas(); if (contoh == null || contoh === this) keadaan = Keadaan.MATI }
    }

    enum class Keadaan { MATI, SIAGA, JEDA, DIBISUKAN, DITOLAK }

    companion object {
        private const val NOMOR = 71
        private const val NOMOR_AJAK = 72
        private val utama = Handler(Looper.getMainLooper())
        @Volatile var keadaan = Keadaan.MATI; private set
        /** Mikrofon dipinjam sebentar oleh bagian lain AutoHub. */
        @Volatile var jeda = false
        @Volatile private var versiNama = 0
        private var diMobil = false
        private var lewatShell = false
        /** Layanan yang sudah berjalan. Yang baru akan menyala memeriksa sendiri apakah masih diperlukan. */
        private var contoh: PanggilanService? = null

        /** Dipanggil di thread utama saat namanya terdengar. Diisi layar mobil. */
        var onDipanggil: (() -> Unit)? = null

        internal fun terpanggil() { Log.i("AutoHub", "PANGGILAN terdengar"); utama.post { onDipanggil?.invoke() } }

        fun boleh(c: Context) = Panggilan.aktif(c) && c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        fun mobil(c: Context, tersambung: Boolean) { diMobil = tersambung; lewatShell = false; sesuaikan(c) }
        fun muatUlang(c: Context) { versiNama++; sesuaikan(c) }

        fun sesuaikan(c0: Context) {
            val c = c0.applicationContext
            val i = Intent(c, PanggilanService::class.java)
            if (!diMobil || !boleh(c)) { contoh?.stopSelf(); c.getSystemService(NotificationManager::class.java).cancel(NOMOR_AJAK); return }
            if (keadaan != Keadaan.MATI && keadaan != Keadaan.DITOLAK) return
            try { c.startForegroundService(i) } catch (t: Throwable) { Log.i("AutoHub", "PANGGILAN tidak boleh dinyalakan: ${t.javaClass.simpleName}"); ditolak(c) }
        }

        /** Jalan lain: izin shell Ruang Virtual bila sedang menyala, lalu notifikasi yang tinggal diketuk sekali. */
        private fun ditolak(c: Context) {
            keadaan = Keadaan.DITOLAK
            if (!lewatShell && RuangLink.server != null) {
                lewatShell = true
                Thread {
                    Log.i("AutoHub", "PANGGILAN lewat shell: " + RuangLink.perintah("am start-foreground-service --user 0 -n ${c.packageName}/.asisten.PanggilanService").take(120))
                    Thread.sleep(3000)
                    if (keadaan == Keadaan.DITOLAK && diMobil) ajak(c)
                }.start()
                return
            }
            ajak(c)
        }

        private fun ajak(c: Context) {
            try { c.getSystemService(NotificationManager::class.java).notify(NOMOR_AJAK, catatan(c, true)) } catch (_: Throwable) {}
        }

        private fun catatan(c: Context, ajak: Boolean): Notification {
            val saluran = if (ajak) "panggilan_ajak" else "panggilan"
            c.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(saluran, "Panggilan asisten", if (ajak) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_LOW))
            val nama = Panggilan.namaTampil(c)
            val b = Notification.Builder(c, saluran).setSmallIcon(R.drawable.ic_aa_mic)
            if (ajak) b.setContentTitle("Ketuk untuk menyalakan panggilan “$nama”").setContentText("Android meminta satu ketukan di HP sebelum mikrofon boleh dipakai").setAutoCancel(true)
                .setContentIntent(PendingIntent.getForegroundService(c, 1, Intent(c, PanggilanService::class.java), PendingIntent.FLAG_IMMUTABLE))
            else b.setContentTitle("Siaga: panggil “$nama”").setContentText("Mikrofon HP aktif. Suara diproses di HP, tidak disimpan").setOngoing(true)
            return b.build()
        }
    }
}
