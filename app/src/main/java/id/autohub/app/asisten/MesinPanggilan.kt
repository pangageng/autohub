package id.autohub.app.asisten

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

/**
 * Pengenal nama panggilan, seluruhnya di HP (sherpa-onnx, model Gigaspeech 3,3 juta parameter, Apache 2.0).
 * Modelnya berbahasa Inggris, jadi nama Indonesia tidak dicocokkan dengan ejaannya, melainkan dengan bunyi yang ditangkap
 * model ini saat nama itu diucapkan: lihat [bunyi].
 */
object MesinPanggilan {
    const val LAJU = 16000
    private const val POTONGAN = 5120
    private val BERKAS = listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")

    private fun map(c: Context): File {
        val d = File(c.noBackupFilesDir, "panggilan")
        d.mkdirs()
        for (b in BERKAS) {
            val f = File(d, b)
            val ukuran = c.assets.open("panggilan/$b").use { it.available().toLong() }
            if (f.length() == ukuran) continue
            val sementara = File(d, "$b.baru")
            c.assets.open("panggilan/$b").use { i -> sementara.outputStream().use { i.copyTo(it) } }
            sementara.renameTo(f)
        }
        return d
    }

    private fun model(d: File) = OnlineModelConfig(
        transducer = OnlineTransducerModelConfig(encoder = "$d/encoder.onnx", decoder = "$d/decoder.onnx", joiner = "$d/joiner.onnx"),
        tokens = "$d/tokens.txt", numThreads = 1)

    /**
     * Potongan bunyi yang ditangkap model dari tiap rekaman 16 kHz, yang tersering dulu. Memblokir.
     * Model membaca suara per potongan 320 ms, dan nama yang sama terdengar lain bila jatuh di tempat lain dalam potongan itu,
     * jadi tiap rekaman didengar pada empat pergeseran.
     */
    fun bunyi(c: Context, rekaman: List<FloatArray>): List<List<String>> {
        val r = OnlineRecognizer(null, OnlineRecognizerConfig(featConfig = FeatureConfig(LAJU, 80, 0f), modelConfig = model(map(c)), enableEndpoint = false))
        try {
            return rekaman.flatMap { x -> (0..3).map { it * POTONGAN / 4 to x } }.map { (geser, x) ->
                val s = r.createStream("")
                try {
                    s.acceptWaveform(FloatArray(LAJU / 2 + geser) + x + FloatArray(LAJU), LAJU)
                    s.inputFinished()
                    while (r.isReady(s)) r.decode(s)
                    r.getResult(s).tokens.map { it.replace(' ', '▁') }.filter { it.isNotBlank() && !it.startsWith("<") }
                } finally { s.release() }
            }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        } finally { r.release() }
    }

    /**
     * Mendengarkan terus-menerus. Dipakai dari satu benang saja. Dua aliran berselisih setengah potongan:
     * pada suara buatan dengan bising 10 dB, yang terdengar naik dari 9 menjadi 10 dari 12 (3 dB: 7 menjadi 8).
     */
    class Pendengar(c: Context, alias: List<List<String>>) {
        private val mesin: KeywordSpotter
        private var aliran: List<com.k2fsa.sherpa.onnx.OnlineStream>
        private var umur = 0L
        private var terakhir = -LAJU * 2L
        init {
            val d = map(c)
            val daftar = File(d, "nama.txt")
            daftar.writeText(alias.joinToString("\n", postfix = "\n") { it.joinToString(" ") + " :$NAIK #$AMBANG @PANGGIL" })
            mesin = KeywordSpotter(null, KeywordSpotterConfig(featConfig = FeatureConfig(LAJU, 80, 0f), modelConfig = model(d), keywordsFile = daftar.path))
            aliran = buka()
        }

        private fun buka() = listOf(0, POTONGAN / 2).map { geser -> mesin.createStream("").also { if (geser > 0) it.acceptWaveform(FloatArray(geser), LAJU) } }

        /** true = nama panggilan baru saja terdengar. */
        fun dengar(x: FloatArray): Boolean {
            var kena = false
            for (a in aliran) {
                a.acceptWaveform(x, LAJU)
                while (mesin.isReady(a)) {
                    mesin.decode(a)
                    if (mesin.getResult(a).keyword.isNotEmpty()) { kena = true; mesin.reset(a) }
                }
            }
            umur += x.size
            if (!kena || umur - terakhir < LAJU * 3 / 2) return false
            terakhir = umur
            return true
        }

        /** Melupakan suara sebelumnya, supaya sisa kalimat lama tidak tersambung dengan yang baru. */
        fun ulang() { aliran.forEach { it.release() }; aliran = buka() }
        fun lepas() { aliran.forEach { it.release() }; mesin.release() }
    }

    // Diukur 2 Jan 2027 dengan suara Indonesia buatan: nilai yang lebih longgar tidak menambah banyak saat bising
    private const val NAIK = "1.5"
    private const val AMBANG = "0.15"
}
