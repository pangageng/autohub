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
        fun selesai(teks: String)
        fun gagal(pesan: String)
    }

    // Layanan suara yang tidak menjawab, atau mikrofon yang hening terus, tidak boleh ditunggu selamanya
    private val pewaktu = android.os.Handler(android.os.Looper.getMainLooper())
    private const val BATAS_SIAP = 5_000L
    private const val BATAS_BICARA = 15_000L

    fun berhenti() { pewaktu.removeCallbacksAndMessages(null); rekaman?.set(false); rekaman = null; try { aktif?.destroy() } catch (_: Throwable) {}; aktif = null }

    fun dengar(c: Context, h: Hasil) {
        if (!SpeechRecognizer.isRecognitionAvailable(c)) { h.gagal("Pengenal suara tidak tersedia di HP ini"); return }
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            h.gagal("Izinkan mikrofon untuk AutoHub di HP (Setelan → Aplikasi → AutoHub → Izin)"); return
        }
        berhenti()
        val r = try { SpeechRecognizer.createSpeechRecognizer(c.applicationContext) } catch (t: Throwable) { h.gagal("Pengenal suara gagal"); return }
        aktif = r
        val dariMobil = if (lewatiMobil) null else mikrofonMobil()
        Log.i("AutoHub", "UCAPKAN mulai, mikrofon ${if (dariMobil != null) "mobil" else "HP"}")
        fun gagal(pesan: String) {
            lewatiMobil = dariMobil != null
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
            override fun onReadyForSpeech(p: Bundle?) { Log.i("AutoHub", "UCAPKAN siap"); if (aktif === r) batas(BATAS_BICARA); h.siap() }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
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

    /** Mikrofon mobil lewat Android Auto, dialirkan ke pengenal suara. null bila tidak tersedia. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun mikrofonMobil(): ParcelFileDescriptor? {
        val mobil = konteksMobil ?: return null
        if (Build.VERSION.SDK_INT < 33) return null
        return try {
            if (mobil.carAppApiLevel < 5) return null
            val rekam = CarAudioRecord.create(mobil)
            rekam.startRecording()
            val (baca, tulis) = ParcelFileDescriptor.createPipe()
            val jalan = AtomicBoolean(true)
            rekaman = jalan
            Thread({
                val isi = ByteArray(CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE)
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(tulis).use { keluar ->
                        while (jalan.get()) {
                            val n = rekam.read(isi, 0, isi.size)
                            if (n < 0) break
                            keluar.write(isi, 0, n)
                        }
                    }
                } catch (t: Throwable) { Log.i("AutoHub", "UCAPKAN rekaman mobil berhenti: $t") }
                try { rekam.stopRecording() } catch (_: Throwable) {}
                try { baca.close() } catch (_: Throwable) {}
            }, "mikrofon-mobil").start()
            baca
        } catch (t: Throwable) { Log.w("AutoHub", "UCAPKAN mikrofon mobil: $t"); null }
    }
}
