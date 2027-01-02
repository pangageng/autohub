package id.autohub.app.asisten

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Nama panggilan asisten ("hai auto", bisa diganti) dan bunyi yang mewakilinya. */
object Panggilan {
    const val BAWAAN = "hai auto"
    private fun prefs(c: Context) = c.getSharedPreferences("asisten", Context.MODE_PRIVATE)
    private val utama by lazy { Handler(Looper.getMainLooper()) }

    /** Mati sampai pengguna menyalakannya: selama aktif, mikrofon HP mendengarkan terus. */
    fun aktif(c: Context) = prefs(c).getBoolean("panggilan", false)
    fun setAktif(c: Context, v: Boolean) { prefs(c).edit().putBoolean("panggilan", v).apply(); PanggilanService.sesuaikan(c) }

    fun nama(c: Context) = prefs(c).getString("nama", BAWAAN)!!
    fun namaTampil(c: Context) = nama(c).split(' ').joinToString(" ") { it.replaceFirstChar { h -> h.uppercase() } }

    fun alias(c: Context): List<List<String>> = ((prefs(c).getString("alias", null) ?: ALIAS_BAWAAN) + "\n" + (prefs(c).getString("aliasLatih", null) ?: ""))
        .lines().filter { it.isNotBlank() }.map { it.split(' ') }.distinct()

    /** Huruf kecil tanpa tanda baca. */
    internal fun rapikan(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{Nd} ]"), " ").trim().replace(Regex("\\s+"), " ")

    /** null = boleh dipakai. Nama pendek terlalu sering mirip obrolan biasa. */
    internal fun salah(nama: String): String? = when {
        Regex("[aeiou]+").findAll(nama).count() < 3 -> "Nama terlalu pendek. Pakai minimal tiga suku kata, misalnya “hai auto” atau “halo mobil”"
        nama.length > 30 -> "Nama terlalu panjang. Pakai dua atau tiga kata saja"
        else -> null
    }

    internal fun cukup(bunyi: List<String>) = bunyi.size >= 3 && bunyi.joinToString("").count { it.isLetter() } >= 5

    /** Mengganti nama. [selesai] di thread utama: pesan hasilnya, dan apakah berhasil. */
    fun ganti(c0: Context, teks: String, selesai: (String, Boolean) -> Unit) {
        val c = c0.applicationContext
        val nama = rapikan(teks)
        salah(nama)?.let { selesai(it, false); return }
        fun simpan(alias: String?) {
            prefs(c).edit().putString("nama", nama).putString("alias", alias).remove("aliasLatih").apply()
            PanggilanService.muatUlang(c)
        }
        if (nama == BAWAAN) { simpan(null); selesai("Sekarang panggil saya “$nama”", true); return }
        Thread {
            val bunyi = try { MesinPanggilan.bunyi(c, ucapkanNama(c, nama)).filter { cukup(it) }.take(10) } catch (t: Throwable) { Log.w("AutoHub", "PANGGILAN nama gagal: $t"); emptyList() }
            Log.i("AutoHub", "PANGGILAN nama baru, ${bunyi.size} bunyi")
            utama.post {
                if (bunyi.isEmpty()) selesai("Nama itu sulit dikenali. Coba nama lain, misalnya “halo mobil”", false)
                else { simpan(bunyi.joinToString("\n") { it.joinToString(" ") }); selesai("Sekarang panggil saya “$nama”", true) }
            }
        }.start()
    }

    /** Nama itu diucapkan mesin suara Indonesia di HP dengan beberapa nada dan kecepatan, tanpa terdengar. Memblokir. */
    private fun ucapkanNama(c: Context, nama: String): List<FloatArray> {
        val siap = CountDownLatch(1); var hasil = TextToSpeech.ERROR
        val t = TextToSpeech(c) { hasil = it; siap.countDown() }
        try {
            if (!siap.await(12, TimeUnit.SECONDS) || hasil != TextToSpeech.SUCCESS) return emptyList()
            if (t.setLanguage(Locale("id", "ID")) < TextToSpeech.LANG_AVAILABLE) { Log.i("AutoHub", "PANGGILAN suara Indonesia tidak ada di HP"); return emptyList() }
            return listOf(1f to 1f, 0.85f to 1f, 1f to 1.25f, 1.1f to 0.85f, 0.9f to 1.1f).mapIndexedNotNull { i, (laju, nada) ->
                val f = File(c.cacheDir, "nama$i.wav"); val jadi = CountDownLatch(1)
                t.setSpeechRate(laju); t.setPitch(nada)
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { jadi.countDown() }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { f.delete(); jadi.countDown() }
                })
                t.synthesizeToFile(nama, Bundle(), f, "$i")
                if (!jadi.await(10, TimeUnit.SECONDS)) return@mapIndexedNotNull null
                try { wav(f.readBytes()) } catch (_: Throwable) { null } finally { f.delete() }
            }
        } finally { t.shutdown() }
    }

    /** WAV PCM 16 bit menjadi satu kanal 16 kHz. */
    internal fun wav(b: ByteArray): FloatArray? {
        val b0 = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        if (b.size < 44 || String(b, 0, 4) != "RIFF") return null
        var p = 12; var kanal = 1; var laju = 0
        while (p + 8 <= b.size) {
            val jenis = String(b, p, 4, Charsets.ISO_8859_1); val isi = p + 8
            val n = b0.getInt(p + 4).let { if (it < 0 || it > b.size - isi) b.size - isi else it }
            if (jenis == "fmt ") { if (b0.getShort(isi).toInt() != 1 || b0.getShort(isi + 14).toInt() != 16) return null; kanal = b0.getShort(isi + 2).toInt(); laju = b0.getInt(isi + 4) }
            if (jenis == "data") {
                if (laju <= 0 || kanal <= 0) return null
                val jumlah = n / 2 / kanal
                if (jumlah == 0) return null
                fun ambil(i: Int) = b0.getShort(isi + i.coerceIn(0, jumlah - 1) * 2 * kanal) / 32768f
                return FloatArray((jumlah.toLong() * MesinPanggilan.LAJU / laju).toInt()) { k ->
                    val x = k.toDouble() * laju / MesinPanggilan.LAJU; val i = x.toInt(); val d = (x - i).toFloat()
                    ambil(i) * (1 - d) + ambil(i + 1) * d
                }
            }
            p = isi + n + (n and 1)
        }
        return null
    }

    /**
     * Pengguna mengucapkan namanya tiga kali, supaya logatnya sendiri ikut dikenali. Rekaman hanya di memori.
     * [langkah] dipanggil sebelum tiap rekaman; [selesai] sekali, semuanya di thread utama.
     */
    @SuppressLint("MissingPermission")
    fun latih(c0: Context, langkah: (Int) -> Unit, selesai: (String, Boolean) -> Unit) {
        val c = c0.applicationContext
        PanggilanService.jeda = true
        Thread {
            var pesan = "Mikrofon HP tidak bisa dipakai. Periksa izin mikrofon AutoHub"; var ok = false
            try {
                val rekaman = (1..3).map { i ->
                    utama.post { langkah(i) }; Thread.sleep(300)
                    Balasan.nada(c, Balasan.Nada.DENGAR); Thread.sleep(350)
                    rekam(2500)
                }
                val bunyi = MesinPanggilan.bunyi(c, rekaman).filter { cukup(it) }.take(10)
                Log.i("AutoHub", "PANGGILAN latihan, ${bunyi.size} bunyi")
                if (bunyi.isEmpty()) pesan = "Suaranya belum jelas. Coba lagi di tempat yang lebih tenang, dekat HP"
                else {
                    prefs(c).edit().putString("aliasLatih", bunyi.joinToString("\n") { it.joinToString(" ") }).apply()
                    pesan = "Suara Anda sudah dikenali untuk “${nama(c)}”"; ok = true
                }
            } catch (t: Throwable) { Log.w("AutoHub", "PANGGILAN latihan gagal: $t") }
            utama.post { PanggilanService.jeda = false; if (ok) PanggilanService.muatUlang(c); selesai(pesan, ok) }
        }.start()
    }

    @SuppressLint("MissingPermission")
    private fun rekam(ms: Int): FloatArray {
        val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, MesinPanggilan.LAJU, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, MesinPanggilan.LAJU * 2)
        try {
            r.startRecording()
            val s = ShortArray(MesinPanggilan.LAJU * ms / 1000); var n = 0
            while (n < s.size) { val k = r.read(s, n, s.size - n); if (k <= 0) throw java.io.IOException("mikrofon $k"); n += k }
            return FloatArray(n) { s[it] / 32768f }
        } finally { try { r.stop() } catch (_: Throwable) {}; r.release() }
    }

    /** Bunyi "hai auto" dari suara Indonesia, supaya langsung bisa dipakai tanpa persiapan. */
    private const val ALIAS_BAWAAN = "▁HIGH ▁OUT D O\n▁HIGH ▁OUT LE\n▁HIGH ▁OUT HO\n▁HIGH ▁A L T HO UGH\n▁HIGH ▁OUT HO O\n▁HIGH ▁OUT HO O D\n▁HI ▁OUT D O\n▁HIGH ▁OUT PO\n▁HA I ▁A U T O"
}
