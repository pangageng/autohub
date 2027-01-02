package id.autohub.app.asisten

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Nada dan kalimat balasan asisten, supaya keadaannya jelas tanpa melihat layar. */
object Balasan {
    /** Frekuensi berurutan: naik = silakan atau berhasil, turun = gagal. */
    enum class Nada(internal val hz: IntArray, internal val ms: Int) {
        PANGGIL(intArrayOf(660, 880), 90), DENGAR(intArrayOf(880), 110), PROSES(intArrayOf(587, 587), 60),
        BERHASIL(intArrayOf(659, 784, 1047), 90), GAGAL(intArrayOf(440, 311), 160)
    }

    private val utama = Handler(Looper.getMainLooper())
    private val sifat = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    /** "suara" (nada dan kalimat), "nada", atau "diam". */
    fun cara(c: Context) = c.getSharedPreferences("asisten", Context.MODE_PRIVATE).getString("balasan", "suara")!!
    fun setCara(c: Context, v: String) = c.getSharedPreferences("asisten", Context.MODE_PRIVATE).edit().putString("balasan", v).apply()

    private const val LAJU = 22050
    internal fun gelombang(n: Nada): ShortArray {
        val per = LAJU * n.ms / 1000
        return ShortArray(per * n.hz.size) { i ->
            val k = i % per; val sampul = min(1.0, min(k, per - k) / (LAJU * 0.012))
            (sin(2 * PI * n.hz[i / per] * k / LAJU) * sampul * 0.35 * Short.MAX_VALUE).toInt().toShort()
        }
    }

    fun nada(c: Context, n: Nada) {
        Log.i("AutoHub", "NADA $n")
        if (cara(c) == "diam") return
        try {
            val s = gelombang(n)
            val t = AudioTrack.Builder().setAudioAttributes(sifat).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(s.size * 2)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(LAJU).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).build()
            t.write(s, 0, s.size); t.play()
            utama.postDelayed({ t.release() }, s.size * 1000L / LAJU + 600)
        } catch (e: Throwable) { Log.w("AutoHub", "NADA gagal: $e") }
    }

    private var tts: TextToSpeech? = null
    private var siap = false
    private var bisa = true
    private var giliran = 0
    private var fokus: Pair<AudioManager, AudioFocusRequest>? = null
    private var sesudah: (() -> Unit)? = null

    /** Dinyalakan lebih dulu: mesin suara butuh sekitar satu detik saat pertama dipakai. */
    fun siapkan(c0: Context, lalu: () -> Unit = {}) {
        if (siap || !bisa) { lalu(); return }
        if (tts != null) { utama.postDelayed(lalu, 400); return }
        val c = c0.applicationContext
        tts = TextToSpeech(c) { h -> utama.post {
            val t = tts ?: return@post
            bisa = h == TextToSpeech.SUCCESS && t.setLanguage(Locale("id", "ID")) >= TextToSpeech.LANG_AVAILABLE
            if (!bisa) Log.i("AutoHub", "BALASAN suara Indonesia tidak ada di HP, hanya nada")
            t.setAudioAttributes(sifat)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { utama.post { tuntas(id) } }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) { utama.post { tuntas(id) } }
            })
            siap = bisa
            lalu()
        } }
    }

    fun kalimat(a: Aksi.Putar) = (if (a.langsung) "Baik, memutar " else "Baik, mencari ") + a.judul +
        (a.musim?.let { " season $it" } ?: "") + (a.episode?.let { " episode $it" } ?: "") + " di ${a.layanan.nama}"

    /** [selesai] selalu dipanggil sekali di thread utama, juga bila suaranya dimatikan atau tidak tersedia. */
    fun ucap(c: Context, teks: String, selesai: () -> Unit = {}) {
        berhenti()
        val ini = ++giliran
        if (cara(c) != "suara" || !bisa) { selesai(); return }
        sesudah = selesai
        // Mesin suara yang macet tidak boleh menahan asisten
        utama.postDelayed({ tuntas("$ini") }, 1500L + teks.length * 130L)
        siapkan(c) {
            val t = tts
            if (ini != giliran) return@siapkan
            if (!siap || t == null) { tuntas("$ini"); return@siapkan }
            val am = c.applicationContext.getSystemService(AudioManager::class.java)
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(sifat).setOnAudioFocusChangeListener({}, utama).build()
            am.requestAudioFocus(r); fokus = am to r
            Log.i("AutoHub", "BALASAN ${teks.length} huruf")
            t.speak(teks, TextToSpeech.QUEUE_FLUSH, Bundle(), "$ini")
        }
    }

    private fun tuntas(id: String?) {
        if (id != "$giliran") return
        giliran++
        fokus?.let { (am, r) -> am.abandonAudioFocusRequest(r) }; fokus = null
        sesudah?.let { sesudah = null; it() }
    }

    fun berhenti() {
        giliran++; sesudah = null
        try { if (siap) tts?.stop() } catch (_: Throwable) {}
        fokus?.let { (am, r) -> am.abandonAudioFocusRequest(r) }; fokus = null
    }
}
