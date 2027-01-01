package id.autohub.app.obd

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream

/** Alat OBD tiruan: menjawab dari tabel "pengirim:perintah", mencatat semua yang diterima. */
private class AlatTiruan(val jawab: Map<String, String>, val cerewet: Boolean = false) {
    val diterima = ArrayList<String>()
    private val keHp = PipedOutputStream()
    private val dariHp = PipedOutputStream()
    private val masuk = PipedInputStream(dariHp, 4096)
    private var kepala = ""
    val elm = Elm(PipedInputStream(keHp, 4096), dariHp) { keHp.close() }
    init {
        Thread {
            val sb = StringBuilder()
            try {
                while (true) {
                    val c = masuk.read(); if (c < 0) break
                    if (c != 13) { sb.append(c.toChar()); continue }
                    val p = sb.toString(); sb.clear(); diterima += p
                    if (p.startsWith("ATSH")) kepala = p.drop(4)
                    if (p == "ATZ") kepala = ""
                    val j = when { p == "ATRV" -> "12.6V"; p.startsWith("AT") -> "OK"; else -> jawab["$kepala:$p"] ?: "NO DATA" }
                    keHp.write(((if (cerewet) "$p\r" else "") + "$j\r\r>").toByteArray()); keHp.flush()
                }
            } catch (_: IOException) {}
        }.apply { isDaemon = true }.start()
    }
}

class ElmTest {
    private val geely = mapOf(
        "D01635:224801" to "1EC6AE8005624801A7C6AAAA", // 42950 / 500 = 85,9 %
        "D01635:224802" to "1EC6AE80056248023F93AAAA", // -10,9 A
        "D01635:224803" to "1EC6AE8005624803AF70AAAA", // 449,12 V
        "D01635:22DD01" to "1EC6AE800662DD01003039AA", // 12345 km
        "D01635:22DD02" to "1EC6AE800462DD0235AAAAAA", // 13,25 V
        "D01635:22EE06" to "1EC6AE800562EE061388AAAA", // 100 %
        "D01635:22496D" to "1EC6AE800762496D000025AC", // 96,44 %
        "D01635:224907" to "1EC6AE80066249070C0D02AA", // 3,330 V
        "D01635:224908" to "1EC6AE80066249082A0CFDAA", // 3,325 V
        "D01635:22489C" to "1EC6AE80037F2231AAAAAAAA", // tidak ada di mobil ini
        "D01650:22EE1F" to "1ECA0E800462EE1F46AAAAAA", // 30 C
        "D01650:22EE06" to "1ECA0E800562EE060078AAAA", // 12 A, kode sama tetapi komputer lain
        "DB33F1:0100" to "18DAF110064100001A0000AA\r18DAF1180641000008000000",
        "DB33F1:010D" to "18DAF11003410D32AAAAAAAA",
    )

    private fun baca(a: AlatTiruan, putaran: Int = 1): Pair<PembacaObd, Map<Besaran, Double>> {
        val n = HashMap<Besaran, Double>()
        val p = PembacaObd(a.elm, { 0L }) { b, v -> n[b] = v }
        p.siapkanAlat()
        if (p.kenali()) repeat(putaran) { assertTrue(p.putaran()) }
        return p to n
    }

    @Test fun geelyTerbaca() {
        for (cerewet in listOf(false, true)) {
            val a = AlatTiruan(geely, cerewet)
            val (p, n) = baca(a, 2)
            assertEquals(PembacaObd.Mobil.GEELY, p.mobil)
            assertEquals(85.9, n[Besaran.BATERAI]!!, 0.01)
            assertEquals(-10.9, n[Besaran.ARUS]!!, 0.001)
            assertEquals(-4.895, n[Besaran.DAYA]!!, 0.01)
            assertEquals(12345.0, n[Besaran.ODOMETER]!!, 0.0)
            assertEquals(13.25, n[Besaran.AKI]!!, 0.0)
            assertEquals(96.44, n[Besaran.KESEHATAN]!!, 0.001)
            assertEquals(5.0, n[Besaran.SEL_SELISIH]!!, 0.001)
            assertEquals(30.0, n[Besaran.SUHU_CHARGER]!!, 0.0)
            assertEquals(12.0, n[Besaran.ARUS_DCDC]!!, 0.0)
            assertEquals(50.0, n[Besaran.KECEPATAN]!!, 0.0)
            assertNull(n[Besaran.BATAS_ISI])
            assertEquals("kode yang ditolak mobil tidak ditanya lagi", 1, a.diterima.count { it == "22489C" })
            assertTrue(a.diterima.filter { !it.startsWith("AT") }.all { it.startsWith("01") || it.startsWith("22") })
        }
    }

    @Test fun mobilUmum() {
        val (p, n) = baca(AlatTiruan(mapOf(":0100" to "7E8 06 41 00 08 18 00 00", ":010C" to "7E8 04 41 0C 0B B8", ":010D" to "7E8 03 41 0D 3C", ":0105" to "7E8 03 41 05 7B")))
        assertEquals(PembacaObd.Mobil.UMUM, p.mobil)
        assertEquals(750.0, n[Besaran.PUTARAN]!!, 0.0)
        assertEquals(60.0, n[Besaran.KECEPATAN]!!, 0.0)
        assertEquals(83.0, n[Besaran.SUHU_PENDINGIN]!!, 0.0)
    }

    @Test fun mobilTidur() = assertNull(baca(AlatTiruan(emptyMap())).first.mobil)

    @Test fun nilaiMustahilDibuang() {
        val (_, n) = baca(AlatTiruan(mapOf("D01635:224801" to "1EC6AE8005624801FFFFAAAA", "D01635:224803" to "1EC6AE8005624803AF70")))
        assertNull(n[Besaran.BATERAI]); assertEquals(449.12, n[Besaran.TEGANGAN]!!, 0.001)
    }

    @Test fun hanyaPerintahBacaYangLewat() {
        for (p in listOf("2F480101", "3101FF00", "1101", "1003", "2701", "04", "14FFFFFF", "2E4801FFFF", "22480", "224801\r1101", "0100\n04", "ATMA", "ATPP0CSV23", "ATCRA"))
            assertFalse(p, Elm.hanyaBaca(p))
        val semua = GeelyEx5.BATERAI.run { siapkan + sensor.map { it.perintah } } + GeelyEx5.PENGISI.run { siapkan + sensor.map { it.perintah } } + Umum.DI_GEELY + Umum.SENSOR.map { it.perintah }
        semua.forEach { assertTrue(it, Elm.hanyaBaca(it)) }
        val a = AlatTiruan(emptyMap())
        try { a.elm.kirim("1101"); fail() } catch (_: IllegalArgumentException) {}
        assertTrue(a.diterima.isEmpty())
    }

    @Test fun pengisianDikenali() {
        var t = 0L
        val p = PengenalIsi { t }
        p.catat(-7.0); assertEquals(false, p.mengisi(-7.0, 0.0))
        t = 11_000; p.catat(-7.0)
        assertEquals(true, p.mengisi(-7.0, 0.0))
        assertEquals("mengerem panjang", false, p.mengisi(-7.0, 40.0))
        assertNull(p.mengisi(-7.0, null)); assertNull(p.mengisi(null, 0.0))
        p.catat(1.5); assertEquals(false, p.mengisi(1.5, 0.0))
    }

    private val bodi = geely + mapOf(
        "D01D01:2242F2" to "1FA02E80046242F262AAAAAA", // pintu pengemudi terbuka; 1A01 tidak menjawab
        "D01D01:22EFF5" to "1FA02E80037F2231AAAAAAAA",
        "D01D01:22421B" to "1FA02E800762421B00FF00FF",
        "D01A12:224054" to "1F424E800462405407AAAAAA", // jawaban yang artinya tidak dikenal
    )

    private fun cari(a: AlatTiruan, diam: () -> Boolean?): Pair<PembacaObd.AkhirCari, List<HasilBodi>> {
        val (p, _) = baca(a); a.diterima.clear()
        val h = ArrayList<HasilBodi>()
        return p.cariBodi(diam) { h += it } to h
    }

    @Test fun dataBodiDicari() {
        val a = AlatTiruan(bodi)
        val (akhir, h) = cari(a) { true }
        assertEquals(PembacaObd.AkhirCari.SELESAI, akhir)
        assertEquals(21, h.size)
        assertEquals("pintu pengemudi terbuka", h.first { it.kode == "42F2" }.arti)
        assertEquals("1D01", h.first { it.kode == "42F2" }.alamat)
        assertEquals("", h.first { it.kode == "EFF5" }.hex)
        assertEquals("kanan", h.first { it.kode == "421B" }.arti)
        h.first { it.alamat == "1A12" && it.kode == "4054" }.let { assertEquals("07", it.hex); assertNull(it.arti) }
        assertEquals("komputer yang diam hanya ditanya satu kode", 0, a.diterima.count { it == "224048" })
        assertTrue(a.diterima.all { Elm.hanyaBaca(it) })
        // Airbag, rem, setir, dan bantuan mengemudi tidak boleh pernah dituju
        val boleh = setOf("1A01", "1D01", "1A12", "1A13", "1A21", "1A22", "1650")
        assertTrue(DaftarBodi.KOMPUTER.flatMap { it.first }.all { it in boleh })
        assertTrue(a.diterima.filter { it.startsWith("ATSHD0") }.all { it.drop(6) in boleh })
    }

    @Test fun dataBodiHanyaSaatParkir() {
        for ((d, harap) in listOf(false to PembacaObd.AkhirCari.JALAN, null to PembacaObd.AkhirCari.LAJU_TIDAK_DIKETAHUI)) {
            val a = AlatTiruan(bodi)
            val (akhir, h) = cari(a) { d }
            assertEquals(harap, akhir); assertTrue(h.isEmpty())
            assertTrue("tidak ada kode bodi yang dikirim", a.diterima.none { it.startsWith("22") })
        }
        var n = 0
        val a = AlatTiruan(bodi)
        assertEquals(PembacaObd.AkhirCari.JALAN, cari(a) { ++n < 4 }.first)
        assertEquals("berhenti begitu mobil jalan", 3, a.diterima.count { it.startsWith("22") })
    }

    @Test fun dataBodiBerhentiBilaJalurTerganggu() {
        val a = AlatTiruan(bodi + ("D01A01:2242F2" to "CAN ERROR"))
        assertEquals(PembacaObd.AkhirCari.TERGANGGU, cari(a) { true }.first)
        assertEquals(1, a.diterima.count { it.startsWith("22") })
    }

    @Test fun alamatJawabanSesuaiYangTerbukti() {
        assertEquals(GeelyEx5.BATERAI.siapkan, DaftarBodi.arah("1635")); assertEquals(GeelyEx5.PENGISI.siapkan, DaftarBodi.arah("1650"))
    }

    @Test fun putusDiberitahukan() {
        val a = AlatTiruan(emptyMap()); a.elm.kirim("ATRV"); a.elm.close()
        try { repeat(4) { a.elm.kirim("ATRV", 300) }; fail() } catch (_: IOException) {}
    }
}
