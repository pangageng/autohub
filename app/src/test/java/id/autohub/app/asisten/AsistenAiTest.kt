package id.autohub.app.asisten

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Gemini tiruan di komputer uji: memeriksa permintaan yang dikirim dan semua bentuk jawaban. */
class AsistenAiTest {
    private val saluran = listOf("RCTI", "tvOne")

    private fun jawab(vararg isi: Pair<String, Any>) = JSONObject().put("candidates", JSONArray().put(JSONObject().put("content",
        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", JSONObject(isi.toMap()).toString())))))).toString()

    private fun server(kode: Int, isi: String, uji: (String) -> Unit) {
        var kunci: String? = null; var alamat = ""
        val s = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val t = Thread {
            s.accept().use { k ->
                val m = k.getInputStream().buffered()
                val kepala = StringBuilder()
                while (!kepala.endsWith("\r\n\r\n")) kepala.append(m.read().toChar())
                alamat = kepala.split(' ')[1]
                kunci = Regex("(?i)x-goog-api-key: (.*)\r").find(kepala)?.groupValues?.get(1)
                JSONObject(String(m.readNBytes(Regex("(?i)content-length: (\\d+)").find(kepala)!!.groupValues[1].toInt())))
                val b = isi.toByteArray()
                k.getOutputStream().apply { write("HTTP/1.1 $kode X\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
            }
        }.apply { start() }
        try { uji("http://127.0.0.1:${s.localPort}") } finally { t.join(3000); s.close() }
        assertEquals("rahasia", kunci)
        assertEquals("/v1beta/models/${AsistenAi.MODEL}:generateContent", alamat)
    }

    private fun tanya(vararg isi: Pair<String, Any>): Aksi? { var a: Aksi? = null; server(200, jawab(*isi)) { u -> a = AsistenAi("rahasia", u).tanya("x", saluran) }; return a }
    private fun gagal(kode: Int, isi: String): String { var p = ""; server(kode, isi) { u -> try { AsistenAi("rahasia", u).tanya("x", saluran); fail() } catch (e: AsistenAi.Gagal) { p = e.message!! } }; return p }

    @Test fun jawabanMenjadiAksi() {
        assertEquals(Aksi.Mobil(PerintahMobil.SUNROOF_BUKA), tanya("aksi" to "mobil", "mobil" to "SUNROOF_BUKA"))
        assertEquals(Aksi.Mobil(PerintahMobil.SUHU, 22), tanya("aksi" to "mobil", "mobil" to "SUHU", "suhu" to 22))
        assertTrue(tanya("aksi" to "mobil", "mobil" to "SUHU", "suhu" to 0) is Aksi.Jawab)
        assertNull(tanya("aksi" to "mobil", "mobil" to "Open the door and drive"))
        assertEquals(Aksi.Putar(Layanan.NETFLIX, "Stranger Things", 2, 3), tanya("aksi" to "putar", "layanan" to "NETFLIX", "teks" to "Stranger Things", "musim" to 2, "episode" to 3))
        assertEquals(Aksi.Putar(Layanan.YOUTUBE, "Upin Ipin"), tanya("aksi" to "putar", "layanan" to "TIDAK_ADA", "teks" to "Upin Ipin", "musim" to 0, "episode" to 0))
        assertEquals(Aksi.Tv("tvOne"), tanya("aksi" to "tv", "teks" to "TVONE"))
        assertNull(tanya("aksi" to "tv", "teks" to "HBO"))
        assertEquals(Aksi.Baku("navigasi ke Monas"), tanya("aksi" to "navigasi", "teks" to "Monas"))
        assertEquals(Aksi.Baku("jeda"), tanya("aksi" to "jeda"))
        assertNull(tanya("aksi" to "tidak_tahu"))
    }

    @Test fun kegagalanDijelaskan() {
        assertTrue("ditolak" in gagal(400, """{"error":{"details":[{"reason":"API_KEY_INVALID"}]}}"""))
        assertTrue("Jatah" in gagal(429, "{}"))
        assertTrue("bermasalah" in gagal(503, "gangguan"))
        assertTrue("tidak terbaca" in gagal(200, "bukan json"))
        assertTrue("tidak menjawab" in gagal(200, """{"promptFeedback":{"blockReason":"OTHER"}}"""))
        try { AsistenAi("x", "http://127.0.0.1:1").tanya("x", saluran); fail() } catch (e: AsistenAi.Gagal) { assertTrue("internet" in e.message!!) }
    }

    @Test fun permintaanBerisiSkema() {
        val p = AsistenAi.permintaan("putar apa saja", saluran)
        val skema = p.getJSONObject("generationConfig").getJSONObject("responseFormat").getJSONObject("text").getJSONObject("schema")
        assertEquals(PerintahMobil.entries.size + 1, skema.getJSONObject("properties").getJSONObject("mobil").getJSONArray("enum").length())
        assertTrue("tvOne" in p.getJSONObject("systemInstruction").toString())
        java.io.File("build/permintaan-gemini.json").writeText(p.toString())
    }
}
