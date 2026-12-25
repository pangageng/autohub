package id.autohub.app.car

import android.annotation.SuppressLint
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
 * Mendengarkan ucapan lalu memberi teksnya. Di mobil dipakai mikrofon mobil (HP sering jauh atau di saku); bila mikrofon itu
 * tidak tersedia atau tidak menghasilkan teks, percobaan berikutnya memakai mikrofon HP.
 */
class Dengar(private val c: Context, private val hasil: (teks: String?, salah: String?) -> Unit) {
    private var pengenal: SpeechRecognizer? = null
    private val merekam = AtomicBoolean(false)
    private var selesai = false

    fun mulai() {
        if (!SpeechRecognizer.isRecognitionAvailable(c)) { akhiri(null, "Pengenal suara tidak tersedia di HP ini"); return }
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            akhiri(null, "Izinkan mikrofon untuk AutoHub di HP (Setelan > Aplikasi > AutoHub > Izin)"); return
        }
        val niat = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
        val dariMobil = if (lewatiMobil) null else mikrofonMobil()
        if (dariMobil != null && Build.VERSION.SDK_INT >= 33) niat
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, dariMobil)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, CarAudioRecord.AUDIO_CONTENT_SAMPLING_RATE)
        Log.i("AutoHub", "DENGAR mulai, mikrofon ${if (dariMobil != null) "mobil" else "HP"}")
        val r = SpeechRecognizer.createSpeechRecognizer(c.applicationContext)
        pengenal = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                if (t.isNullOrEmpty()) gagal(dariMobil != null, SpeechRecognizer.ERROR_NO_MATCH) else { lewatiMobil = false; akhiri(t, null) }
            }
            override fun onError(e: Int) = gagal(dariMobil != null, e)
            override fun onPartialResults(b: Bundle?) {}
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        r.startListening(niat)
    }

    private fun gagal(mobil: Boolean, kode: Int) {
        Log.w("AutoHub", "DENGAR gagal $kode mikrofonMobil=$mobil")
        lewatiMobil = mobil
        val sepi = kode == SpeechRecognizer.ERROR_NO_MATCH || kode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        akhiri(null, when {
            mobil -> "Suara dari mikrofon mobil tidak terbaca. Coba sekali lagi, sekarang memakai mikrofon HP"
            sepi -> "Suara tidak terdengar mikrofon HP. Coba lagi lebih dekat ke HP"
            else -> "Pengenal suara gagal ($kode)"
        })
    }

    private fun akhiri(teks: String?, salah: String?) {
        if (selesai) return
        batal()
        hasil(teks, salah)
    }

    fun batal() {
        selesai = true
        merekam.set(false)
        try { pengenal?.destroy() } catch (_: Throwable) {}
        pengenal = null
    }

    /** Mikrofon mobil lewat Android Auto, dialirkan ke pengenal suara. null bila tidak tersedia. */
    @SuppressLint("MissingPermission")
    private fun mikrofonMobil(): ParcelFileDescriptor? {
        val mobil = konteksMobil ?: return null
        if (Build.VERSION.SDK_INT < 33) return null
        return try {
            if (mobil.carAppApiLevel < 5) return null
            val rekam = CarAudioRecord.create(mobil)
            val (baca, tulis) = ParcelFileDescriptor.createPipe()
            rekam.startRecording()
            merekam.set(true)
            Thread({
                val isi = ByteArray(CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE)
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(tulis).use { keluar ->
                        while (merekam.get()) {
                            val n = rekam.read(isi, 0, isi.size)
                            if (n < 0) break
                            keluar.write(isi, 0, n)
                        }
                    }
                } catch (t: Throwable) { Log.i("AutoHub", "DENGAR rekaman berhenti: $t") }
                try { rekam.stopRecording() } catch (_: Throwable) {}
                try { baca.close() } catch (_: Throwable) {}
            }, "mikrofon-mobil").start()
            baca
        } catch (t: Throwable) { Log.w("AutoHub", "DENGAR mikrofon mobil: $t"); null }
    }

    companion object {
        /** Diisi layar Dashboard selama tersambung ke mobil. */
        @Volatile var konteksMobil: CarContext? = null
        private var lewatiMobil = false
    }
}
