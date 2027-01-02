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

    @Test fun namaPanggilan() {
        assertEquals("halo mobil", Paham.namaBaru("ganti nama panggilan jadi halo mobil"))
        assertEquals("hai naga", Paham.namaBaru("ubah nama asisten menjadi hai naga"))
        assertEquals("oke bunga", Paham.namaBaru("nama kamu sekarang oke bunga"))
        listOf("ganti lagu", "nyalakan lampu", "buka sunroof", "putar lagu nama kamu").forEach { assertNull(it, Paham.namaBaru(it)) }
        assertEquals("hai auto", Panggilan.rapikan(" Hai,  Auto! "))
        listOf("hai auto", "halo mobil", "hai naga", "oke bunga").forEach { assertNull(it, Panggilan.salah(it)) }
        listOf("hai", "bro", "hai bos").forEach { assertTrue(it, Panggilan.salah(it) != null) }
        assertTrue(Panggilan.cukup(listOf("▁HIGH", "▁OUT", "D", "O")))
        assertTrue(!Panggilan.cukup(listOf("▁HI", "▁OUT")))
    }

    @Test fun wavKe16k() {
        val n = 2205
        val b = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(22050).putInt(44100).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        repeat(n) { b.putShort(16384) }
        val x = Panggilan.wav(b.array())!!
        assertEquals(1600, x.size); assertEquals(0.5f, x[800], 0.001f)
        assertNull(Panggilan.wav(ByteArray(10)))
    }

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

    @Test fun arahAcDefoggerDanJok() {
        mobil(ANGIN_KAKI, "arahkan AC ke kaki", "semburan ac ke bawah dong", "anginnya ke kaki aja")
        mobil(ANGIN_WAJAH, "arahkan angin ke wajah", "AC-nya ke muka", "tiupkan AC ke badan")
        mobil(ANGIN_WAJAH_KAKI, "arahkan ac ke wajah dan kaki")
        mobil(ANGIN_KACA_KAKI, "semburkan ac ke kaca depan dan kaki")
        mobil(DEFOG_DEPAN_NYALA, "nyalakan defogger depan", "nyalain defoger", "kaca depan berembun", "hilangkan embun di kaca", "arahkan ac ke kaca depan", "nyalakan defroster depan")
        mobil(DEFOG_DEPAN_MATI, "matikan defogger", "matiin defogger depan")
        mobil(DEFOG_BELAKANG_NYALA, "nyalakan defogger belakang", "kaca belakang berembun", "hidupkan pemanas kaca belakang")
        mobil(DEFOG_BELAKANG_MATI, "matikan defogger belakang")
        mobil(DEFOG_SEMUA_NYALA, "nyalakan defogger depan dan belakang")
        mobil(VENTILASI_SOPIR_NYALA, "nyalakan ventilasi jok", "dinginkan jok saya", "nyalakan kipas kursi sopir", "nyalakan ventilated seat", "nyalain ac jok")
        mobil(VENTILASI_PENUMPANG_NYALA, "nyalakan ventilasi jok penumpang", "nyalakan ventilasi kursi kiri")
        mobil(VENTILASI_DEPAN_NYALA, "nyalakan ventilasi jok depan", "nyalakan ventilasi kedua jok")
        mobil(VENTILASI_SOPIR_MATI, "matikan ventilasi jok")
        mobil(PIJAT_SOPIR_NYALA, "nyalakan pijat", "aktifkan kursi pijat", "tolong nyalain pijatnya dong", "nyalakan massage seat")
        mobil(PIJAT_PENUMPANG_NYALA, "nyalakan pijat jok penumpang depan")
        mobil(PIJAT_DEPAN_MATI, "matikan pijat jok depan")
        mobil(PIJAT_SOPIR_MATI, "matikan pijat")
        listOf("arahkan ke kaki gunung salak", "navigasi ke tempat pijat", "cari kursi pijat", "tempat pijat", "pijat refleksi", "jangan nyalakan pijat", "jalan berkabut", "jok",
            "nyalakan pemanas jok", "mundurkan jok", "buka kaca film", "putar lagu angin", "harga defogger", "buka kaca belakang", "nyalakan lampu kabut", "nyalakan pijat jok belakang",
            "arahkan ac ke kaki dan buka sunroof", "nyalakan ventilasi dan pijat jok", "putar embun pagi", "defogger itu apa", "kaki saya dingin").forEach { assertTrue("$it -> ${b(it)}", b(it) !is Aksi.Mobil) }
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
