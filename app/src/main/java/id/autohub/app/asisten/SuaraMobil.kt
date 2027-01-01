package id.autohub.app.asisten

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.util.Locale

/**
 * Mengucapkan "Hi Geely" lalu perintah bahasa Inggrisnya, supaya asisten bawaan mobil yang menjalankannya. Android Auto
 * tidak memberi aplikasi HP jalan lain ke AC, lampu, sunroof, atau bagasi.
 * Bawaannya lewat speaker HP: suara dari speaker mobil biasanya disaring mobil dari mikrofonnya sendiri.
 * Harus dipanggil dari thread utama.
 */
object SuaraMobil {
    private val utama = Handler(Looper.getMainLooper())
    private var giliran = 0
    private var tts: TextToSpeech? = null
    private var pemutar: MediaPlayer? = null
    private var lepas: (() -> Unit)? = null

    /** Ditulis menurut bunyinya: mesin suara Inggris membaca "Geely" dengan g keras. */
    private const val PANGGILAN = "Hi, Jeely"
    private const val JEDA = 1200L

    fun berhenti() {
        giliran++
        utama.removeCallbacksAndMessages(null)
        try { pemutar?.release() } catch (_: Throwable) {}
        pemutar = null
        try { tts?.shutdown() } catch (_: Throwable) {}
        tts = null
        lepas?.invoke(); lepas = null
    }

    /** [selesai] dipanggil sekali: null bila kalimatnya sudah diucapkan, atau pesan kegagalan. */
    fun ucapkan(c0: Context, kalimat: String, boleh: () -> Boolean = { true }, selesai: (String?) -> Unit) {
        berhenti()
        val c = c0.applicationContext
        val ini = giliran
        fun akhir(pesan: String?) { if (ini != giliran) return; berhenti(); Log.i("AutoHub", "MOBIL ucap selesai: ${pesan ?: "ok"}"); selesai(pesan) }
        utama.postDelayed({ akhir("Suara Inggris di HP tidak merespons") }, 15_000)
        val berkas = listOf(PANGGILAN, kalimat).mapIndexed { i, s -> s to File(c.cacheDir, "ucap$i.wav") }
        var mesin: TextToSpeech? = null
        mesin = TextToSpeech(c) { hasil ->
            utama.post {
                val t = mesin
                if (ini != giliran || t == null) return@post
                if (hasil != TextToSpeech.SUCCESS) { akhir("HP ini tidak punya mesin suara"); return@post }
                if (t.setLanguage(Locale.US) < TextToSpeech.LANG_AVAILABLE) { akhir("Suara bahasa Inggris belum terpasang di HP (Setelan HP, Text-to-speech)"); return@post }
                t.setSpeechRate(0.9f)
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { if (id == "1") utama.post { if (ini == giliran) putar(c, ini, berkas.map { it.second }, boleh) { akhir(it) } } }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { utama.post { akhir("Suara Inggris gagal dibuat") } }
                })
                berkas.forEachIndexed { i, (s, f) -> t.synthesizeToFile(s, Bundle(), f, "$i") }
            }
        }
        tts = mesin
    }

    private fun putar(c: Context, ini: Int, berkas: List<File>, boleh: () -> Boolean, akhir: (String?) -> Unit) {
        val am = c.getSystemService(AudioManager::class.java)
        val lewatHp = SetelanAsisten.lewat(c) == "hp"
        // Alarm: volumenya terpisah dari volume media, jadi suara mobil tidak ikut berubah
        val sifat = AudioAttributes.Builder().setUsage(if (lewatHp) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        // Musik dijeda dulu supaya mobil bisa mendengar
        val fokus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).setAudioAttributes(sifat).setOnAudioFocusChangeListener({}, utama).build()
        am.requestAudioFocus(fokus)
        val lama = am.getStreamVolume(AudioManager.STREAM_ALARM)
        if (lewatHp) try { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) } catch (_: Throwable) {}
        lepas = {
            if (lewatHp) try { am.setStreamVolume(AudioManager.STREAM_ALARM, lama, 0) } catch (_: Throwable) {}
            am.abandonAudioFocusRequest(fokus)
        }
        val speaker = if (lewatHp) am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } else null
        fun mainkan(i: Int) {
            if (ini != giliran) return
            // Mobil bisa mulai berjalan di antara panggilan dan perintahnya
            if (!boleh()) { akhir("Dibatalkan: mobil mulai berjalan"); return }
            try {
                pemutar?.release()
                val p = MediaPlayer()
                pemutar = p
                p.setAudioAttributes(sifat)
                p.setDataSource(berkas[i].path)
                if (speaker != null) p.setPreferredDevice(speaker)
                p.setOnErrorListener { _, a, b -> akhir("Suara gagal diputar ($a/$b)"); true }
                p.setOnCompletionListener { if (i < berkas.lastIndex) utama.postDelayed({ mainkan(i + 1) }, JEDA) else akhir(null) }
                p.prepare(); p.start()
                utama.postDelayed({ if (pemutar === p) Log.i("AutoHub", "MOBIL ucap bagian $i, keluar di ${try { p.routedDevice?.type } catch (_: Throwable) { null }} (speaker HP = ${AudioDeviceInfo.TYPE_BUILTIN_SPEAKER})") }, 200)
            } catch (t: Throwable) { akhir("Suara gagal diputar: ${t.message}") }
        }
        mainkan(0)
    }
}
