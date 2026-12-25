package id.autohub.app.hub

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Satu komponen "ucapkan" untuk seluruh AutoHub (kolom cari, Chrome, Ruang Virtual):
 * AutoHub yang mendengarkan, lalu hasil teksnya diserahkan ke pemanggil.
 * Harus dipanggil dari thread utama.
 */
object Ucapkan {
    private var aktif: SpeechRecognizer? = null

    interface Hasil {
        /** Mikrofon benar-benar siap mendengar. */
        fun siap() {}
        fun sebagian(teks: String) {}
        fun selesai(teks: String)
        fun gagal(pesan: String)
    }

    fun berhenti() { try { aktif?.destroy() } catch (_: Throwable) {}; aktif = null }

    fun dengar(c: Context, h: Hasil) {
        if (!SpeechRecognizer.isRecognitionAvailable(c)) { h.gagal("Pengenal suara tidak tersedia di HP ini"); return }
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            h.gagal("Izinkan mikrofon untuk AutoHub di HP (Setelan → Aplikasi → AutoHub → Izin)"); return
        }
        berhenti()
        val r = try { SpeechRecognizer.createSpeechRecognizer(c.applicationContext) } catch (t: Throwable) { h.gagal("Pengenal suara gagal"); return }
        aktif = r
        Log.i("AutoHub", "UCAPKAN mulai")
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (aktif === r) berhenti()
                Log.i("AutoHub", "UCAPKAN hasil=${t?.length ?: 0} huruf")
                if (t.isNullOrBlank()) h.gagal("Suara tidak terdengar, coba lagi") else h.selesai(t)
            }
            override fun onPartialResults(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) h.sebagian(it) }
            }
            override fun onError(e: Int) {
                if (aktif === r) berhenti()
                Log.i("AutoHub", "UCAPKAN galat=$e")
                h.gagal(if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) "Suara tidak terdengar, coba lagi" else "Pengenal suara gagal ($e)")
            }
            override fun onReadyForSpeech(p: Bundle?) { Log.i("AutoHub", "UCAPKAN siap"); h.siap() }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }
}
