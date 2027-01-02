package id.autohub.app.hub

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.car.app.CarContext
import androidx.car.app.media.CarAudioRecord
import id.autohub.app.asisten.Balasan
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Satu komponen "ucapkan" untuk seluruh AutoHub (kolom cari, Chrome, Ruang Virtual):
 * AutoHub yang mendengarkan, lalu hasil teksnya diserahkan ke pemanggil.
 * Harus dipanggil dari thread utama.
 */
object Ucapkan {
    private var aktif: SpeechRecognizer? = null

    /** Diisi layar Dashboard: di mobil dipakai mikrofon mobil, karena HP sering jauh atau mikrofonnya dibisukan di latar. */
    @Volatile var konteksMobil: CarContext? = null
    private var rekaman: AtomicBoolean? = null   // false = perekaman mikrofon mobil harus berhenti
    private var lewatiMobil = false              // mikrofon mobil baru saja gagal: percobaan berikutnya memakai mikrofon HP

    interface Hasil {
        /** Mikrofon benar-benar siap mendengar. */
        fun siap() {}
        fun sebagian(teks: String) {}
        /** Keras suara yang terdengar, 0 sampai 1. */
        fun keras(v: Float) {}
        /** Pengguna selesai bicara; teksnya sedang dibaca. */
        fun selesaiBicara() {}
        fun selesai(teks: String)
        fun gagal(pesan: String)
    }

    // Layanan suara yang tidak menjawab, atau mikrofon yang hening terus, tidak boleh ditunggu selamanya
    private val pewaktu = android.os.Handler(android.os.Looper.getMainLooper())
    private const val BATAS_MOBIL = 1_500L
    private const val BATAS_SIAP = 5_000L
    private const val BATAS_BICARA = 15_000L

    /** Ujung baca pipa mikrofon mobil yang sedang dipakai pengenal suara. */
    private var pipa: ParcelFileDescriptor? = null
    // Terpisah dari pewaktu, yang selalu dikosongkan oleh berhenti()
    private val penutup = android.os.Handler(android.os.Looper.getMainLooper())
    /** Bertambah tiap mulai atau berhenti, supaya persiapan mikrofon mobil yang terlambat selesai diabaikan. */
    private var giliran = 0

    /** Mikrofon sedang dipakai untuk mendengarkan perintah. */
    @Volatile var sibuk = false; private set

    fun berhenti() {
        giliran++
        sibuk = false
        pewaktu.removeCallbacksAndMessages(null)
        rekaman?.set(false); rekaman = null
        lepasFokus()
        try { aktif?.destroy() } catch (_: Throwable) {}
        aktif = null
        // SpeechRecognizer mengirim Intent-nya belakangan lewat Handler. Pipa yang sudah tertutup saat itu membuat AutoHub
        // crash ("Bad file descriptor"), jadi baru ditutup setelah pesan itu pasti lewat.
        pipa?.let { p -> penutup.postDelayed({ tutup(p) }, 2000) }
        pipa = null
    }

    /** Film, musik, dan suara HP lain diam selama mendengarkan, lalu kembali sendiri: suaranya tidak ikut terbaca sebagai perintah. */
    private var fokus: Pair<android.media.AudioManager, android.media.AudioFocusRequest>? = null
    private fun mintaFokus(c: Context) {
        val am = c.applicationContext.getSystemService(android.media.AudioManager::class.java) ?: return
        val r = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener {}.build()
        try { if (am.requestAudioFocus(r) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) fokus = am to r } catch (_: Throwable) {}
    }
    private fun lepasFokus() { fokus?.let { (am, r) -> try { am.abandonAudioFocusRequest(r) } catch (_: Throwable) {} }; fokus = null }

    private fun tutup(p: ParcelFileDescriptor) { try { p.close() } catch (_: Throwable) {} }

    fun dengar(c: Context, h: Hasil) {
        if (!SpeechRecognizer.isRecognitionAvailable(c)) { h.gagal("Pengenal suara tidak tersedia di HP ini"); return }
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            h.gagal("Izinkan mikrofon untuk AutoHub di HP (Setelan → Aplikasi → AutoHub → Izin)"); return
        }
        berhenti()
        sibuk = true
        mintaFokus(c)
        val mobil = konteksMobil
        if (lewatiMobil || mobil == null || Build.VERSION.SDK_INT < 33) { lewatiMobil = false; mulai(c, h, null); return }
        // Mobil bisa menolak mikrofonnya: dipakai hanya bila suaranya benar-benar mengalir, selain itu langsung mikrofon HP
        val ini = giliran
        val jalan = AtomicBoolean(true)
        rekaman = jalan
        var diputuskan = false
        fun putuskan(baca: ParcelFileDescriptor?) {
            if (diputuskan || ini != giliran) { jalan.set(false); baca?.let { tutup(it) }; return }
            diputuskan = true
            if (baca == null) jalan.set(false)
            mulai(c, h, baca)
        }
        Thread({ rekamMobil(mobil, jalan) { baca -> penutup.post { putuskan(baca) } } }, "mikrofon-mobil").start()
        pewaktu.postDelayed({ putuskan(null) }, BATAS_MOBIL)
    }

    private fun mulai(c: Context, h: Hasil, dariMobil: ParcelFileDescriptor?) {
        pipa = dariMobil
        val r = try { SpeechRecognizer.createSpeechRecognizer(c.applicationContext) } catch (t: Throwable) { berhenti(); h.gagal("Pengenal suara gagal"); return }
        aktif = r
        Log.i("AutoHub", "UCAPKAN mulai, mikrofon ${if (dariMobil != null) "mobil" else "HP"}")
        fun gagal(pesan: String) {
            lewatiMobil = dariMobil != null
            Balasan.nada(c, Balasan.Nada.GAGAL)
            h.gagal(if (dariMobil != null) "Suara dari mikrofon mobil tidak terbaca. Coba lagi, sekarang memakai mikrofon HP" else pesan)
        }
        fun batas(ms: Long, pesan: String = "Suara tidak terdengar, coba lagi") {
            pewaktu.removeCallbacksAndMessages(null)
            pewaktu.postDelayed({
                if (aktif === r) { Log.i("AutoHub", "UCAPKAN batas waktu"); berhenti(); gagal(pesan) }
            }, ms)
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (aktif === r) berhenti()
                Log.i("AutoHub", "UCAPKAN hasil=${t?.length ?: 0} huruf")
                if (t.isNullOrBlank()) gagal("Suara tidak terdengar, coba lagi") else h.selesai(t)
            }
            override fun onPartialResults(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) { if (aktif === r) batas(BATAS_BICARA); h.sebagian(it) } }
            }
            override fun onError(e: Int) {
                if (aktif === r) berhenti()
                Log.i("AutoHub", "UCAPKAN galat=$e")
                gagal(if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) "Suara tidak terdengar, coba lagi" else "Pengenal suara gagal ($e)")
            }
            override fun onReadyForSpeech(p: Bundle?) {
                Log.i("AutoHub", "UCAPKAN siap")
                if (aktif !== r) return
                batas(BATAS_BICARA); Balasan.nada(c, Balasan.Nada.DENGAR); h.siap()
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) { if (aktif === r) h.keras(((v + 2) / 12).coerceIn(0f, 1f)) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { if (aktif === r) { Balasan.nada(c, Balasan.Nada.PROSES); h.selesaiBicara() } }
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        val niat = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        if (dariMobil != null && Build.VERSION.SDK_INT >= 33) niat
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, dariMobil)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, CarAudioRecord.AUDIO_CONTENT_SAMPLING_RATE)
        batas(BATAS_SIAP, "Mikrofon tidak merespons, coba lagi")
        r.startListening(niat)
    }

    /**
     * Mikrofon mobil lewat Android Auto, dialirkan ke pengenal suara. [siap] dipanggil sekali: dengan ujung baca pipa
     * setelah potongan suara pertama diterima, atau null bila mobil tidak memberi suara. Ujung baca milik penerimanya;
     * benang ini hanya menutup ujung tulis.
     */
    @android.annotation.SuppressLint("MissingPermission")
    private fun rekamMobil(mobil: CarContext, jalan: AtomicBoolean, siap: (ParcelFileDescriptor?) -> Unit) {
        var rekam: CarAudioRecord? = null
        var diserahkan = false
        try {
            if (mobil.carAppApiLevel >= 5) {
                val m = CarAudioRecord.create(mobil)
                rekam = m
                m.startRecording()
                val isi = ByteArray(CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE)
                var n = m.read(isi, 0, isi.size)
                if (n > 0 && jalan.get()) {
                    val (baca, tulis) = ParcelFileDescriptor.createPipe()
                    diserahkan = true
                    siap(baca)
                    ParcelFileDescriptor.AutoCloseOutputStream(tulis).use { keluar ->
                        while (jalan.get() && n >= 0) {
                            keluar.write(isi, 0, n)
                            n = m.read(isi, 0, isi.size)
                        }
                    }
                }
            }
        } catch (t: Throwable) { Log.i("AutoHub", "UCAPKAN mikrofon mobil berhenti: $t") }
        if (!diserahkan) { Log.i("AutoHub", "UCAPKAN mobil tidak memberi suara"); siap(null) }
        try { rekam?.stopRecording() } catch (_: Throwable) {}
    }
}
