package id.autohub.app.hub

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Derajat tanjakan dan kemiringan samping dari sensor gerak HP, tanpa pernah meminta pengguna menyetel apa pun.
 * HP boleh dipasang dengan posisi apa saja, jadi tiga hal dipelajari sendiri selama mobil berjalan:
 *  1. arah depan mobil: arah dorongan saat mobil dipercepat atau direm (dibandingkan dengan perubahan kecepatan),
 *  2. titik nol tanjakan: dari selisih ketinggian GPS dibagi jarak tempuh, dirata-rata beberapa ratus meter,
 *  3. titik nol miring samping: rata-rata saat jalan lurus.
 * HP yang digeser atau dipegang membuat semuanya dipelajari ulang; sebelum selesai hasilnya null, bukan tebakan.
 * Tidak memakai kelas Android supaya bisa diuji dengan perjalanan tiruan (alat/mobil3d/UjiMiring.kt).
 */
class HitungMiring {
    /** Radian. tanjak: hidung naik = positif; miring: sisi kanan turun = positif. null = belum diketahui. */
    var tanjak: Float? = null; private set
    var miring: Float? = null; private set
    /** rad/s mengelilingi sumbu tegak, kiri = positif. */
    var putar = 0f; private set

    private var g: DoubleArray? = null          // arah atas di kerangka HP, dihaluskan
    private var lambat: DoubleArray? = null     // arah atas 2 detik terakhir, untuk mengenali HP yang dipindah
    private var tG = 0.0
    private val dorong = DoubleArray(3); private var nDorong = 0
    private val jumlah = DoubleArray(3); private var bobot = 0.0
    private var depan: DoubleArray? = null; private var kiri = DoubleArray(3)
    private var vLama = -1.0; private var tLama = 0.0; private var percepatan = 0.0
    private var jarak = 0.0; private var tinggiAwal = Double.NaN; private var mentah = 0.0; private var nMentah = 0
    private var nol = 0.0; private var nNol = 0; private var nolSamping = 0.0; private var nSamping = 0

    fun ulang() {
        tanjak = null; miring = null; depan = null; jumlah.fill(0.0); bobot = 0.0; nNol = 0; nSamping = 0; nol = 0.0; nolSamping = 0.0
        putar = 0f; vLama = -1.0; lupakanPotongan(); dorong.fill(0.0); nDorong = 0; g = null; lambat = null
    }
    private fun lupakanPotongan() { jarak = 0.0; tinggiAwal = Double.NaN; mentah = 0.0; nMentah = 0 }

    /** Arah gravitasi dari HP (mengarah ke atas saat diam), t dalam detik. */
    fun gravitasi(x: Float, y: Float, z: Float, t: Double) {
        val u = satuan(doubleArrayOf(x.toDouble(), y.toDouble(), z.toDouble())) ?: return
        val dt = (t - tG).coerceIn(0.0, 1.0); tG = t
        val l = lambat; val a = g
        if (l == null || a == null) { g = u; lambat = u.clone(); return }
        if (acos(titik(l, u).coerceIn(-1.0, 1.0)) > 14 * PI / 180) { ulang(); g = u; lambat = u.clone(); return }   // jalan tidak berubah secepat ini: HP dipindah
        g = campur(a, u, 1 - exp(-dt / .6)); lambat = campur(l, u, 1 - exp(-dt / 2.0))
        val f = depan ?: return
        if (nNol >= MIN_POTONGAN && abs(percepatan) < .7) tanjak = (kasar(f) + nol).toFloat().coerceIn(-.5f, .5f)
        if (nSamping >= 30 && abs(putar) < .06f && abs(percepatan) < .7) miring = (asin(titik(g!!, kiri).coerceIn(-1.0, 1.0)) - nolSamping).toFloat().coerceIn(-.5f, .5f)
    }

    /** Percepatan tanpa gravitasi, m/s2. */
    fun dorongan(x: Float, y: Float, z: Float) { dorong[0] += x.toDouble(); dorong[1] += y.toDouble(); dorong[2] += z.toDouble(); nDorong++ }

    /** Laju putar giroskop, rad/s. */
    fun giro(x: Float, y: Float, z: Float) {
        val a = g ?: return; val w = doubleArrayOf(x.toDouble(), y.toDouble(), z.toDouble()); val p = titik(a, w)
        val lain = sqrt(maxOf(0.0, titik(w, w) - p * p))
        putar += ((if (lain > .6) 0.0 else p) - putar).toFloat() * .15f        // berputar di sumbu lain: HP sedang dipegang
    }

    /** Dipanggil tiap bacaan GPS. tinggi NaN = tidak ada atau tidak teliti. */
    fun lokasi(t: Double, laju: Double, tinggi: Double) {
        val dt = t - tLama; val v0 = vLama; tLama = t; vLama = laju
        val n = nDorong; val h = if (n > 0) DoubleArray(3) { dorong[it] / n } else null
        dorong.fill(0.0); nDorong = 0
        if (v0 < 0 || dt !in .3..3.0) { percepatan = 0.0; lupakanPotongan(); return }
        percepatan = (laju - v0) / dt
        val atas = g ?: return
        // 1. arah depan
        if (depan == null && h != null && abs(percepatan) > .4) {
            val naik = titik(h, atas); for (i in 0..2) h[i] -= atas[i] * naik
            val besar = sqrt(titik(h, h))
            if (besar > .2) { for (i in 0..2) jumlah[i] += h[i] * percepatan; bobot += besar * abs(percepatan) }
            if (bobot > 8 && sqrt(titik(jumlah, jumlah)) > .75 * bobot) {
                val f = satuan(jumlah.clone())!!; val s = titik(f, atas); for (i in 0..2) f[i] -= atas[i] * s
                depan = satuan(f); kiri = silang(atas, depan!!); lupakanPotongan()
            } else if (bobot > 60) { jumlah.fill(0.0); bobot = 0.0 }          // arahnya tidak pernah cocok: mulai lagi
        }
        val f = depan ?: return
        // 3. titik nol samping
        if (laju > 6 && abs(putar) < .03f) { nSamping++; nolSamping += (asin(titik(atas, kiri).coerceIn(-1.0, 1.0)) - nolSamping) / min(nSamping, 600) }
        // 2. titik nol tanjakan
        if (tinggi.isNaN() || laju < 4) { lupakanPotongan(); return }
        if (tinggiAwal.isNaN()) { tinggiAwal = tinggi; return }
        jarak += (laju + v0) / 2 * dt; mentah += kasar(f); nMentah++
        if (jarak >= 200) {
            val s = (tinggi - tinggiAwal) / jarak
            if (abs(s) < .3) { nNol++; nol += (asin(s) - mentah / nMentah - nol) / min(nNol, 15) }
            lupakanPotongan(); tinggiAwal = tinggi
        }
    }

    private fun kasar(f: DoubleArray) = -asin(titik(g!!, f).coerceIn(-1.0, 1.0))

    private companion object {
        /** 5 potongan x 200 m: kira-kira 1 km pertama dipakai untuk belajar. */
        const val MIN_POTONGAN = 5
        fun titik(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun silang(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun satuan(a: DoubleArray): DoubleArray? { val l = sqrt(titik(a, a)); return if (l < 1e-6) null else DoubleArray(3) { a[it] / l } }
        fun campur(a: DoubleArray, b: DoubleArray, k: Double) = satuan(DoubleArray(3) { a[it] + (b[it] - a[it]) * k }) ?: b
    }
}
