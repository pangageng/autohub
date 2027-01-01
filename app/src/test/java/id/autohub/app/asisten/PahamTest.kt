package id.autohub.app.asisten

import id.autohub.app.asisten.PerintahMobil.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PahamTest {
    private val saluran = listOf("RCTI", "Trans TV", "Trans7", "Metro TV", "tvOne", "Kompas TV", "CNN Indonesia", "TVRI", "iNews")
    private fun b(s: String) = Paham.baca(s, saluran)
    private fun mobil(p: PerintahMobil, vararg s: String) = s.forEach { assertEquals(it, Aksi.Mobil(p), b(it)) }

    @Test fun mobilBahasaSehariHari() {
        mobil(AC_NYALA, "Nyalakan AC", "tolong nyalain ac dong", "hidupin AC-nya", "buka ac")
        mobil(AC_MATI, "matiin ac", "AC-nya dimatikan dong")
        mobil(LEBIH_DINGIN, "panas nih", "gerah banget", "dinginkan ac", "AC kurang dingin", "turunin suhunya", "panas nih, dinginkan AC")
        mobil(LEBIH_HANGAT, "aku kedinginan", "AC terlalu dingin", "naikkan suhu", "dingin banget nih")
        mobil(LAMPU_NYALA, "nyalakan lampu", "lampunya dinyalain")
        mobil(SUNROOF_BUKA, "buka sunroof", "bukain sun roof dong", "tolong atapnya dibuka", "buka sanroof")
        mobil(SUNROOF_TUTUP, "tutup sunroof ya", "atap ditutup")
        mobil(BAGASI_BUKA, "buka bagasi", "bukakan pintu belakang")
        mobil(JENDELA_TUTUP, "tutup jendela", "tutupin semua kaca")
        listOf("suhu 24 derajat", "AC dua puluh empat", "atur suhu AC ke dua puluh empat derajat").forEach { assertEquals(it, Aksi.Mobil(SUHU, 24), b(it)) }
    }

    @Test fun mobilTidakSalahTangkap() {
        listOf("jangan buka sunroof", "putar lagu lampu merah", "cari cara buka bagasi", "kenapa ac panas", "buka jendela kiri", "buka jendela sedikit",
            "nyalakan lampu kabin", "navigasi ke bengkel ac", "buka kaca film", "apa itu sunroof", "buka tutup sunroof", "putar panas dalam", "ayam panas", "obat panas dalam", "kopi dingin", "harga sunroof", "sunroof", "ac").forEach {
            assertTrue("$it -> ${b(it)}", b(it) !is Aksi.Mobil)
        }
        assertTrue(b("suhu 50 derajat") is Aksi.Jawab)
        assertTrue(b("nyalakan ac dan tutup jendela") is Aksi.Jawab)
    }

    @Test fun netflix() {
        val x = Aksi.Putar(Layanan.NETFLIX, "stranger things", 2, 3)
        listOf("putar Stranger Things season 2 episode 3 di Netflix", "mainkan stranger things musim dua episode tiga", "buka netflix putar stranger things season dua episode ketiga",
            "aku mau nonton serial stranger things s2e3", "tonton stranger things episode 3 season 2", "nonton film stranger things season ke-2 episode ke-3").forEach { assertEquals(it, x, b(it)) }
        assertEquals(Aksi.Putar(Layanan.NETFLIX, "dua garis biru"), b("putar film Dua Garis Biru"))
        assertEquals(Aksi.Putar(Layanan.NETFLIX, "the raid"), b("putar the raid di netflix dong"))
        assertEquals(Aksi.Putar(Layanan.NETFLIX, "money heist", null, 5), b("lanjutkan nonton money heist episode 5 di netflix"))
    }

    @Test fun layananLain() {
        assertEquals(Aksi.Putar(Layanan.SPOTIFY, "hati-hati di jalan tulus"), b("putar lagu hati-hati di jalan tulus di spotify"))
        assertEquals(Aksi.Putar(Layanan.YOUTUBE, "upin ipin"), b("putar upin ipin di YouTube"))
        assertEquals(Aksi.Putar(Layanan.YOUTUBE_MUSIC, "sheila on 7"), b("puterin sheila on 7 di youtube music"))
        assertEquals(Aksi.Putar(Layanan.WETV, "love between fairy"), b("tonton drama love between fairy di we tv"))
        assertEquals(Aksi.Putar(Layanan.YOUTUBE, "resep rendang", langsung = false), b("cari resep rendang di youtube"))
        assertEquals(Aksi.Putar(Layanan.YOUTUBE, "upin ipin"), Paham.putarBebas("putar upin ipin dong"))
    }

    @Test fun tv() {
        mapOf("nonton RCTI" to "RCTI", "pindah ke trans tujuh" to "Trans7", "ganti channel ke metro tv" to "Metro TV", "buka tv one" to "tvOne", "nonton kompas" to "Kompas TV",
            "putar siaran CNN" to "CNN Indonesia", "buka tvri" to "TVRI").forEach { (s, n) -> assertEquals(s, Aksi.Tv(n), b(s)) }
        assertEquals(Aksi.Baku("buka tv"), b("nonton tv"))
    }

    /** Yang sudah punya jalannya sendiri tidak boleh direbut. */
    @Test fun perintahLamaTetap() = listOf("buka netflix", "buka youtube", "putar lagu separuh aku", "navigasi ke monas", "jeda", "lanjut", "lagu berikutnya",
        "cari resep rendang", "unduh waze", "beranda", "buka file", "putar musik", "buka spotify", "buat perintah santai untuk buka file").forEach { assertNull(it, b(it)) }
}
