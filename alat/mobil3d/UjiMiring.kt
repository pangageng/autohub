import id.autohub.app.hub.HitungMiring
import java.util.Random
import kotlin.math.*

/** Perjalanan tiruan 12 km untuk HitungMiring: HP terpasang miring sembarang, GPS dan sensor berderau. Jalankan dengan kotlinc bersama HitungMiring.kt. */
fun main() {
    for (benih in 1..8) uji(benih)
}

private fun kali(m: Array<DoubleArray>, v: DoubleArray) = DoubleArray(3) { r -> (0..2).sumOf { m[r][it] * v[it] } }
private fun rot(s: Int, a: Double): Array<DoubleArray> { val c = cos(a); val n = sin(a); return when (s) { 0 -> arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, c, -n), doubleArrayOf(0.0, n, c)); 1 -> arrayOf(doubleArrayOf(c, 0.0, n), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(-n, 0.0, c)); else -> arrayOf(doubleArrayOf(c, -n, 0.0), doubleArrayOf(n, c, 0.0), doubleArrayOf(0.0, 0.0, 1.0)) } }

private fun uji(benih: Int) {
    val r = Random(benih.toLong()); val h = HitungMiring()
    // posisi HP di mobil: sembarang
    val a = r.nextDouble() * 6; val b = r.nextDouble() * 2 - 1; val c = r.nextDouble() * 6
    val hp = { v: DoubleArray -> kali(rot(0, a), kali(rot(1, b), kali(rot(2, c), v))) }
    var s = 0.0; var v = 0.0; var z = 100.0; var t = 0.0; val dt = .06; var gps = 0.0; var derauZ = 0.0
    var pertama = -1.0; var n = 0; var jml = 0.0; var maks = 0.0; var nm = 0; var jm = 0.0; val bocor = DoubleArray(3)
    while (s < 12_000) {
        val lampuMerah = (s % 1500) > 1380
        val tuju = if (lampuMerah) 2.0 else 10 + 6 * sin(s / 700)
        val ac = ((tuju - v) * .5).coerceIn(-2.2, 1.8); v = max(0.0, v + ac * dt); s += v * dt; t += dt
        val tanjak = .09 * sin(s / 260 + benih) + .05 * sin(s / 97); z += v * sin(tanjak) * dt                     // sampai sekitar 8 derajat
        val belok = if (s % 900 > 780) .22 else 0.0; val miring = .02 * sin(s / 180)
        // kerangka mobil: x depan, y kiri, z atas
        // hidung naik: arah atas condong ke belakang mobil; kanan turun: condong ke kiri
        val atas = doubleArrayOf(-sin(tanjak), sin(miring), sqrt(1 - sin(tanjak).pow(2) - sin(miring).pow(2)))
        val lin = doubleArrayOf(ac, v * belok, 0.0)
        for (i in 0..2) bocor[i] += (lin[i] - bocor[i]) * dt / 6                                                     // sensor gravitasi HP tertular percepatan yang lama
        val gr = hp(DoubleArray(3) { atas[it] * 9.81 + bocor[it] * .5 + r.nextGaussian() * .12 })
        h.gravitasi(gr[0].toFloat(), gr[1].toFloat(), gr[2].toFloat(), t)
        val l = hp(DoubleArray(3) { lin[it] - bocor[it] * .5 + r.nextGaussian() * .5 }); h.dorongan(l[0].toFloat(), l[1].toFloat(), l[2].toFloat())
        val w = hp(doubleArrayOf(0.0, 0.0, belok + r.nextGaussian() * .01)); h.giro(w[0].toFloat(), w[1].toFloat(), w[2].toFloat())
        if (t - gps >= 1) { gps = t; derauZ += -derauZ * .05 + r.nextGaussian() * .7; h.lokasi(t, max(0.0, v + r.nextGaussian() * .12), z + derauZ) }   // GPS hanyut beberapa meter
        h.tanjak?.let { if (pertama < 0) pertama = s; val e = abs(it - tanjak); n++; jml += e; maks = max(maks, e) }
        h.miring?.let { nm++; jm += abs(it - miring) }
    }
    val d = 180 / PI
    println("benih $benih: mulai tampil ${pertama.toInt()} m, galat rata-rata %.1f, terbesar %.1f derajat; samping %.1f; n=$n".format(jml / max(1, n) * d, maks * d, jm / max(1, nm) * d))
    check(pertama in 0.0..4000.0 && jml / n * d < 1.5) { "tanjakan tidak cukup teliti" }
    val tukar = hp(doubleArrayOf(9.81, 0.0, 0.0)); h.gravitasi(tukar[0].toFloat(), tukar[1].toFloat(), tukar[2].toFloat(), t + .1)
    check(h.tanjak == null) { "HP dipindah: hasil lama harus dibuang" }
}
