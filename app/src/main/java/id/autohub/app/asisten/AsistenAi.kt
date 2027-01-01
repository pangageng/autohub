package id.autohub.app.asisten

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Kalimat rumit dipahami Gemini (jatah gratis, kunci milik pengguna sendiri). Yang dikirim hanya teks ucapan dan nama saluran TV.
 * Jawabannya harus cocok dengan skema, dan perintah mobil hanya bisa dipilih dari [PerintahMobil].
 */
class AsistenAi(private val kunci: String, private val pangkal: String = "https://generativelanguage.googleapis.com") {
    class Gagal(pesan: String) : Exception(pesan)

    /** Memblokir: panggil di latar. null = AI tidak menemukan perintah yang cocok. */
    fun tanya(ucapan: String, saluran: List<String>): Aksi? {
        val c = URL("$pangkal/v1beta/models/$MODEL:generateContent").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.connectTimeout = 4000; c.readTimeout = 8000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("x-goog-api-key", kunci)
            c.outputStream.use { it.write(permintaan(ucapan, saluran).toString().toByteArray()) }
            val kode = c.responseCode
            if (kode != 200) {
                val isi = c.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                throw Gagal(when {
                    "API_KEY_INVALID" in isi || kode == 401 || kode == 403 -> "Kunci Gemini ditolak. Periksa di Setelan, bagian Asisten suara"
                    kode == 429 -> "Jatah gratis Gemini habis untuk saat ini"
                    else -> "Gemini sedang bermasalah ($kode)"
                })
            }
            return baca(c.inputStream.bufferedReader().use { it.readText() }, saluran)
        } catch (e: Gagal) { throw e
        } catch (e: java.io.IOException) { throw Gagal("Gemini tidak terjangkau, periksa internet HP")
        } catch (e: org.json.JSONException) { throw Gagal("Jawaban Gemini tidak terbaca")
        } finally { c.disconnect() }
    }

    companion object {
        /** Termasuk jatah gratis, dan paling cepat (bawaannya hampir tanpa berpikir). */
        const val MODEL = "gemini-3.5-flash-lite"

        internal fun permintaan(ucapan: String, saluran: List<String>): JSONObject {
            fun teks(s: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", s)))
            fun pilihan(vararg x: String) = JSONObject().put("type", "string").put("enum", JSONArray(x.toList()))
            val sifat = JSONObject()
                .put("aksi", pilihan("mobil", "putar", "tv", "navigasi", "buka", "cari_web", "jeda", "lanjut", "berikutnya", "sebelumnya", "beranda", "jawab", "tidak_tahu"))
                .put("mobil", pilihan(*PerintahMobil.entries.map { it.name }.toTypedArray(), "TIDAK_ADA"))
                .put("layanan", pilihan(*Layanan.entries.map { it.name }.toTypedArray(), "TIDAK_ADA"))
                .put("teks", JSONObject().put("type", "string"))
                .put("suhu", JSONObject().put("type", "integer"))
                .put("musim", JSONObject().put("type", "integer"))
                .put("episode", JSONObject().put("type", "integer"))
            val skema = JSONObject().put("type", "object").put("properties", sifat).put("required", JSONArray(sifat.keys().asSequence().toList()))
            return JSONObject()
                .put("systemInstruction", teks(PETUNJUK + saluran.joinToString(", ")))
                .put("contents", JSONArray().put(teks(ucapan.take(500)).put("role", "user")))
                .put("generationConfig", JSONObject().put("responseFormat", JSONObject().put("text",
                    JSONObject().put("mimeType", "APPLICATION_JSON").put("schema", skema))))
        }

        internal fun baca(jawaban: String, saluran: List<String>): Aksi? {
            val calon = JSONObject(jawaban).optJSONArray("candidates")?.optJSONObject(0) ?: throw Gagal("Gemini tidak menjawab")
            val bagian = calon.optJSONObject("content")?.optJSONArray("parts") ?: throw Gagal("Gemini tidak menjawab")
            val teksJson = (0 until bagian.length()).map { bagian.getJSONObject(it) }.filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") }
            val j = JSONObject(teksJson)
            val teks = j.optString("teks").trim().replace(Regex("\\s+"), " ").take(200)
            fun perlu(buat: (String) -> Aksi) = if (teks.isEmpty()) null else buat(teks)
            return when (j.optString("aksi")) {
                "mobil" -> {
                    val p = PerintahMobil.entries.firstOrNull { it.name == j.optString("mobil") } ?: return null
                    if (p != PerintahMobil.SUHU) Aksi.Mobil(p)
                    else j.optInt("suhu").let { if (it in Paham.SUHU_MIN..Paham.SUHU_MAKS) Aksi.Mobil(p, it) else Aksi.Jawab("Suhu AC bisa ${Paham.SUHU_MIN} sampai ${Paham.SUHU_MAKS} derajat") }
                }
                "putar" -> perlu { s ->
                    Aksi.Putar(Layanan.entries.firstOrNull { it.name == j.optString("layanan") } ?: Layanan.YOUTUBE, s,
                        j.optInt("musim").takeIf { it in 1..99 }, j.optInt("episode").takeIf { it in 1..999 })
                }
                "tv" -> saluran.firstOrNull { it.equals(teks, ignoreCase = true) }?.let { Aksi.Tv(it) }
                "navigasi" -> perlu { Aksi.Baku("navigasi ke $it") }
                "buka" -> perlu { Aksi.Baku("buka $it") }
                "cari_web" -> perlu { Aksi.Baku("cari $it") }
                "jeda", "lanjut", "berikutnya", "sebelumnya", "beranda" -> Aksi.Baku(j.getString("aksi"))
                "jawab" -> perlu { Aksi.Jawab(it) }
                else -> null
            }
        }

        private val PETUNJUK = """
            Kamu asisten suara AutoHub di layar mobil. Ubah satu ucapan pengguna menjadi satu aksi.
            Ucapan berasal dari pengenal suara bahasa Indonesia, jadi bisa berisi kata yang salah dengar, bahasa gaul, atau judul asing yang ditulis menurut bunyinya. Perbaiki judul ke ejaan aslinya bila kamu yakin.

            Aksi:
            - mobil: AC, arah semburan AC (ANGIN), penghilang embun kaca (DEFOG), ventilasi dan pijat jok depan, lampu depan, sunroof, bagasi, atau semua jendela. Pilih kodenya di "mobil"; isi "suhu" untuk SUHU. SOPIR = jok pengemudi, dipakai bila joknya tidak disebut; DEPAN = kedua jok depan. Hanya bila pengguna jelas meminta mobilnya melakukan itu sekarang.
            - putar: film, serial, lagu, atau video. "teks" = judul saja (boleh dengan nama penyanyi), "layanan" = tempat memutarnya. Bila layanan tidak disebut: film dan serial di NETFLIX, lagu di SPOTIFY, lainnya di YOUTUBE. Isi "musim" dan "episode" bila disebut.
            - tv: saluran TV. "teks" harus persis salah satu nama saluran di bawah.
            - navigasi: "teks" = tujuan. buka: "teks" = nama aplikasi. cari_web: "teks" = kata pencarian.
            - jeda, lanjut, berikutnya, sebelumnya, beranda: kendali pemutar dan layar.
            - jawab: pertanyaan singkat yang bisa kamu jawab pasti, di "teks", paling banyak 25 kata bahasa Indonesia. Jangan mengaku sudah melakukan sesuatu.
            - tidak_tahu: maksudnya tidak jelas, lebih dari satu perintah, atau mobil diminta melakukan hal di luar daftar.

            Isian yang tidak dipakai: 0, "", atau TIDAK_ADA.
            Saluran TV:
        """.trimIndent() + " "
    }
}
