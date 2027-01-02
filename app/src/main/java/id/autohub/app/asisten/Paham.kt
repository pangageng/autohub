package id.autohub.app.asisten

/** Perintah mobil yang boleh diucapkan AutoHub. AI hanya boleh memilih dari daftar ini, tidak bisa menulis kalimat sendiri. */
enum class PerintahMobil(val nama: String, val inggris: String, val konfirmasi: String? = null, val hanyaDiam: Boolean = false) {
    AC_NYALA("Nyalakan AC", "Turn on the air conditioning"),
    AC_MATI("Matikan AC", "Turn off the air conditioning"),
    LEBIH_DINGIN("AC lebih dingin", "Lower the temperature"),
    LEBIH_HANGAT("AC lebih hangat", "Raise the temperature"),
    SUHU("Atur suhu AC", "Set the temperature to %d degrees"),
    LAMPU_NYALA("Nyalakan lampu", "Turn on the headlights"),
    LAMPU_MATI("Matikan lampu", "Turn off the headlights", hanyaDiam = true),
    SUNROOF_BUKA("Buka sunroof", "Open the sunroof", "Pastikan tangan dan kepala tidak di celah atap"),
    SUNROOF_TUTUP("Tutup sunroof", "Close the sunroof", "Pastikan tangan dan kepala tidak di celah atap"),
    BAGASI_BUKA("Buka bagasi", "Open the tailgate", "Pastikan area belakang mobil kosong", hanyaDiam = true),
    BAGASI_TUTUP("Tutup bagasi", "Close the tailgate", "Pastikan tidak ada orang atau tangan di pintu belakang", hanyaDiam = true),
    JENDELA_BUKA("Buka semua jendela", "Open all windows", "Pastikan tidak ada tangan di jendela"),
    JENDELA_TUTUP("Tutup semua jendela", "Close all windows", "Pastikan tidak ada tangan di jendela"),
    // Mulai dari sini kalimat Inggrisnya dugaan yang wajar, belum pernah dicoba di Geely EX5
    ANGIN_WAJAH("Arahkan AC ke wajah", "Blow the air to my face"),
    ANGIN_KAKI("Arahkan AC ke kaki", "Blow the air to my feet"),
    ANGIN_WAJAH_KAKI("Arahkan AC ke wajah dan kaki", "Blow the air to my face and feet"),
    ANGIN_KACA_KAKI("Arahkan AC ke kaca depan dan kaki", "Blow the air to the windshield and feet"),
    DEFOG_DEPAN_NYALA("Nyalakan defogger depan", "Turn on the front defogger"),
    DEFOG_DEPAN_MATI("Matikan defogger depan", "Turn off the front defogger"),
    DEFOG_BELAKANG_NYALA("Nyalakan defogger belakang", "Turn on the rear defogger"),
    DEFOG_BELAKANG_MATI("Matikan defogger belakang", "Turn off the rear defogger"),
    DEFOG_SEMUA_NYALA("Nyalakan defogger depan dan belakang", "Turn on the front and rear defogger"),
    DEFOG_SEMUA_MATI("Matikan defogger depan dan belakang", "Turn off the front and rear defogger"),
    VENTILASI_SOPIR_NYALA("Nyalakan ventilasi jok pengemudi", "Turn on the driver seat ventilation"),
    VENTILASI_SOPIR_MATI("Matikan ventilasi jok pengemudi", "Turn off the driver seat ventilation"),
    VENTILASI_PENUMPANG_NYALA("Nyalakan ventilasi jok penumpang depan", "Turn on the passenger seat ventilation"),
    VENTILASI_PENUMPANG_MATI("Matikan ventilasi jok penumpang depan", "Turn off the passenger seat ventilation"),
    VENTILASI_DEPAN_NYALA("Nyalakan ventilasi kedua jok depan", "Turn on the front seat ventilation"),
    VENTILASI_DEPAN_MATI("Matikan ventilasi kedua jok depan", "Turn off the front seat ventilation"),
    PIJAT_SOPIR_NYALA("Nyalakan pijat jok pengemudi", "Turn on the driver seat massage"),
    PIJAT_SOPIR_MATI("Matikan pijat jok pengemudi", "Turn off the driver seat massage"),
    PIJAT_PENUMPANG_NYALA("Nyalakan pijat jok penumpang depan", "Turn on the passenger seat massage"),
    PIJAT_PENUMPANG_MATI("Matikan pijat jok penumpang depan", "Turn off the passenger seat massage"),
    PIJAT_DEPAN_NYALA("Nyalakan pijat kedua jok depan", "Turn on the front seat massage"),
    PIJAT_DEPAN_MATI("Matikan pijat kedua jok depan", "Turn off the front seat massage");

    fun kalimat(suhu: Int?) = if (this == SUHU) inggris.format(suhu) else inggris
    fun judul(suhu: Int?) = if (this == SUHU) "$nama ke $suhu°" else nama
}

enum class Layanan(val nama: String, val sebutan: Regex, private val cari: String? = null) {
    NETFLIX("Netflix", Regex("net ?fli(x|ks|k)"), "https://www.netflix.com/search?q="),
    SPOTIFY("Spotify", Regex("s(e)?poti(f|v|p)(y|i|ay)"), "https://open.spotify.com/search/"),
    YOUTUBE_MUSIC("YouTube Music", Regex("you ?tube? (music|musik)|yt music"), "https://music.youtube.com/search?q="),
    YOUTUBE("YouTube", Regex("you ?tube?|yutub|yutup"), "https://m.youtube.com/results?search_query="),
    VIDIO("Vidio", Regex("vidio(?= |$)"), "https://www.vidio.com/search?q="),
    PRIME("Prime Video", Regex("(amazon )?prime( video)?"), "https://www.primevideo.com/search?phrase="),
    DISNEY("Disney+", Regex("disney( ?\\+| plus)?( hotstar)?")),
    HBO("HBO Max", Regex("hbo( ?max| go)?")),
    WETV("WeTV", Regex("we ?tv|wi ?tv")),
    VIU("Viu", Regex("viu|fiu"));

    /** Situs yang alamat pencariannya belum diketahui dicari lewat Google. */
    fun alamat(judulTersandi: String) = if (cari != null) cari + judulTersandi else "https://www.google.com/search?q=" + nama.replace("+", "%2B").replace(" ", "+") + "+" + judulTersandi
}

sealed interface Aksi {
    data class Mobil(val perintah: PerintahMobil, val suhu: Int? = null) : Aksi
    data class Putar(val layanan: Layanan, val judul: String, val musim: Int? = null, val episode: Int? = null,
        /** false = cukup tampilkan hasil pencariannya ("cari X di YouTube"). */
        val langsung: Boolean = true) : Aksi
    data class Tv(val saluran: String) : Aksi
    /** Perintah AutoHub yang sudah ada, dalam kalimat bakunya: "jeda", "navigasi ke monas", "buka galeri". */
    data class Baku(val kalimat: String) : Aksi
    data class Jawab(val teks: String) : Aksi
}

/**
 * Memahami kalimat Indonesia sehari-hari langsung di HP: tanpa internet, tanpa AI, tanpa biaya.
 * null = tidak yakin; pemanggil meneruskannya ke perintah biasa, lalu ke AI bila ada.
 */
object Paham {
    private val GANTI_NAMA = Regex("^(?:ganti|ubah) nama (?:panggilan|asisten|kamu|mu)(?:nya|mu)?(?: kamu)? (?:jadi |menjadi |ke |dengan )?(.+)$|^nama kamu sekarang (.+)$")
    /** "ganti nama panggilan jadi halo mobil" menghasilkan "halo mobil". */
    fun namaBaru(t: String): String? = GANTI_NAMA.find(t)?.let { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }

    const val SUHU_MIN = 16
    const val SUHU_MAKS = 30

    private val ANGKA = mapOf("nol" to 0, "satu" to 1, "dua" to 2, "tiga" to 3, "empat" to 4, "lima" to 5, "enam" to 6, "tujuh" to 7,
        "delapan" to 8, "sembilan" to 9, "sepuluh" to 10, "sebelas" to 11, "pertama" to 1, "kesatu" to 1, "kedua" to 2, "ketiga" to 3,
        "keempat" to 4, "kelima" to 5, "keenam" to 6, "ketujuh" to 7, "kedelapan" to 8, "kesembilan" to 9, "kesepuluh" to 10)

    private val PENGANTAR_ANGKA = setOf("season", "musim", "sison", "episode", "episod", "eps", "ep")

    /**
     * Huruf kecil, tanpa tanda baca, "dua puluh empat" menjadi "24". semua=false: hanya nomor season dan episode,
     * supaya judul seperti "Dua Garis Biru" tetap utuh.
     */
    fun rapikan(s: String, semua: Boolean = true): String {
        val kata = s.lowercase().replace(Regex("[.,!?\"“”°]"), " ").replace(Regex("\\bke-(?=\\d)"), "ke ").trim().split(Regex("\\s+"))
        val out = ArrayList<String>()
        var i = 0
        while (i < kata.size) {
            val sebelum = out.lastOrNull().let { if (it == "ke") out.getOrNull(out.size - 2) else it }
            val n = if (semua || sebelum in PENGANTAR_ANGKA) ANGKA[kata[i]] else null
            val berikut = kata.getOrNull(i + 1)
            when {
                n == null -> out += kata[i]
                berikut == "belas" && n in 2..9 -> { out += "${10 + n}"; i++ }
                berikut == "puluh" && n in 2..9 -> {
                    val satuan = kata.getOrNull(i + 2)?.let { ANGKA[it] }?.takeIf { it in 1..9 }
                    out += "${n * 10 + (satuan ?: 0)}"; i += if (satuan != null) 2 else 1
                }
                else -> out += "$n"
            }
            i++
        }
        return out.joinToString(" ")
    }

    fun baca(ucapan: String, saluran: List<String> = emptyList()): Aksi? {
        fun bersih(semua: Boolean) = rapikan(ucapan, semua).replace(Regex("^((ok|oke|hai|halo|hey) )?auto ?hub "), "").replace(Regex("^(tolong|coba|mohon|dong|eh) "), "")
            .replace(Regex("( (dong|ya|deh|donk|sih|nih|sekarang|please))+$"), "").trim()
        val t = bersih(true)
        if (t.isEmpty()) return null
        return mobil(t) ?: tv(t, saluran) ?: putar(bersih(false))
    }

    // ---------------- mobil ----------------

    private val BUKAN_MOBIL = Regex("^(cari|carikan|putar|putarkan|mainkan|tonton|nonton|setel|play|navigasi|arahkan|rute|antar|youtube|unduh|download|pasang|install|buat|tambah|simpan|hapus)\\b|" +
        "\\b(lagu|film|video|youtube|netflix|spotify|google|situs|aplikasi|cara|kenapa|mengapa|bagaimana|gimana|apa|apakah|berapa|jangan|toko|bengkel|harga)\\b")
    private val AC = Regex("\\b(ac|a c|ase|ace|pendingin)(nya)?\\b")
    private val SUHU = Regex("\\b(suhu|temperatur|derajat)(nya)?\\b")
    private val LAMPU = Regex("\\blampu(nya)?\\b")
    private val LAMPU_LAIN = Regex("\\b(kabin|baca|sein|sen|kabut|hazard|darurat|ambient|dalam|rem|mundur|rumah|merah|hijau|jauh|tembak)\\b")
    private val SUNROOF = Regex("\\b(sun ?roof|san ?ru?oo?f|san ?rup|sun ?rup|atap|panoramic|panoramik)(nya)?\\b")
    private val BAGASI = Regex("\\b(bagasi|pintu belakang|tailgate)(nya)?\\b")
    private val JENDELA = Regex("\\b(jendela|kaca)(nya)?\\b")
    private val JENDELA_SATU = Regex("\\b(kiri|kanan|depan|belakang|sopir|supir|penumpang|spion|film|sedikit|setengah)\\b")
    private const val AKHIR = "(kan|in|lah)?"
    private val BUKA = Regex("\\b(di)?buka$AKHIR\\b")
    private val NYALA = Regex("\\b(di)?(nyalakan|nyalain|nyala|hidupkan|hidupin|idupin|aktifkan|aktifin)\\b")
    private val TUTUP = Regex("\\b(di)?tutup$AKHIR\\b")
    private val MATI = Regex("\\b(di)?(matikan|matiin|mati|padamkan|nonaktifkan)\\b")
    private val DINGINKAN = Regex("\\b(di)?dingin(kan|in)\\b|\\blebih dingin\\b|\\b(kurang|nggak|gak|ga|tidak|enggak|belum) dingin\\b|\\b(turunkan|turunin|kecilkan|rendahkan)\\b.*\\b(suhu|temperatur)|\\b(panas|gerah|kepanasan|sumuk)\\b")
    private val HANGATKAN = Regex("\\b(di)?hangat(kan|in)\\b|\\blebih hangat\\b|\\b(kedinginan|menggigil)\\b|\\b(terlalu|kelewat) dingin\\b|\\bdingin (banget|sekali|amat)\\b|\\b(naikkan|naikan|naikin|tinggikan)\\b.*\\b(suhu|temperatur)")

    private val KELUHAN = ("panas gerah kepanasan sumuk kedinginan menggigil dingin dinginkan dinginin hangatkan hangatin lebih terlalu kurang agak banget sekali amat " +
        "aku saya kita kok di sini mobil mobilnya udara udaranya dong nih").split(' ').toSet()

    private val ANGIN = Regex("\\b(angin|udara|sembur(an|kan|in)?|(h)?embus(an|kan|in)?|tiup(an|kan|in)?)(nya)?\\b")
    private val KE_WAJAH = Regex("\\b(wajah|muka|badan|dada|atas)(ku|nya)?\\b")
    private val KE_KAKI = Regex("\\b(kaki|bawah)(ku|nya)?\\b")
    private val KACA = Regex("\\b(kaca|windshield)(nya)?\\b")
    private val DEFOG = Regex("\\b(d[ei] ?f(o|ro)(g+|s|st)(er|ing)?|anti ?embun|(ber|meng|peng)?embun(nya)?|pemanas kaca)\\b")
    private val BEREMBUN = Regex("\\b(berembun|mengembun|berkabut|buram)\\b")
    private val HILANGKAN = Regex("\\b(di)?(hilang|bersih|buang)(kan|in)\\b")
    private val JOK = Regex("\\b(jok|kursi|seat|tempat duduk)(nya|ku)?\\b")
    private val PIJAT = Regex("\\b(pijat(an|nya)?|pijit(an|nya)?|massage|masase)\\b")
    private val VENTILASI = Regex("\\b(ventilasi|ventilated|ventilation|kipas|angin|pendingin|ac|dingin(kan|in))(nya)?\\b")
    private val SOPIR = Regex("\\b(sopir|supir|pengemudi|driver|kanan|saya|aku|jokku|kursiku)\\b") // setir kanan
    private val PENUMPANG = Regex("\\b(penumpang|kiri|sebelah)\\b")
    private val KEDUA = Regex("\\b(depan|2|kedua|semua|berdua)\\b")
    private val BELAKANG = Regex("\\bbelakang\\b")

    /** Arah AC, defogger, dan jok depan. Diperiksa sebelum AC dan jendela karena kata "AC" dan "kaca" juga dipakai di sini. */
    private fun nyaman(t: String, buka: Boolean, tutup: Boolean): Aksi? {
        fun pilih(nyala: PerintahMobil, mati: PerintahMobil) = if (buka) Aksi.Mobil(nyala) else if (tutup) Aksi.Mobil(mati) else null
        val jok = JOK.containsMatchIn(t); val pijat = PIJAT.containsMatchIn(t)
        if (pijat || jok && VENTILASI.containsMatchIn(t)) {
            val nyala = buka || !pijat && !tutup && DINGINKAN.containsMatchIn(t)
            if (!nyala && !tutup) return null
            if (pijat && jok && Regex("\\b(ventilasi|ventilated|kipas)\\b").containsMatchIn(t)) return SATU_DULU
            if (BELAKANG.containsMatchIn(t)) return Aksi.Jawab(if (pijat) "Pijat hanya ada di jok depan" else "Ventilasi hanya ada di jok depan")
            val sopir = SOPIR.containsMatchIn(t); val penumpang = PENUMPANG.containsMatchIn(t)
            // Tanpa menyebut jok mana, yang dimaksud jok pengemudi
            val siapa = if (sopir && penumpang || !sopir && !penumpang && KEDUA.containsMatchIn(t)) "DEPAN" else if (penumpang) "PENUMPANG" else "SOPIR"
            return Aksi.Mobil(PerintahMobil.valueOf("${if (pijat) "PIJAT" else "VENTILASI"}_${siapa}_${if (nyala) "NYALA" else "MATI"}"))
        }
        val kacaBuram = KACA.containsMatchIn(t) && BEREMBUN.containsMatchIn(t)
        if (DEFOG.containsMatchIn(t) || kacaBuram) {
            val nyala = !tutup && (buka || kacaBuram || HILANGKAN.containsMatchIn(t))
            if (!nyala && !tutup) return null
            val belakang = BELAKANG.containsMatchIn(t)
            val mana = if (belakang && Regex("\\bdepan\\b").containsMatchIn(t)) "SEMUA" else if (belakang) "BELAKANG" else "DEPAN"
            return Aksi.Mobil(PerintahMobil.valueOf("DEFOG_${mana}_${if (nyala) "NYALA" else "MATI"}"))
        }
        if (!AC.containsMatchIn(t) && !ANGIN.containsMatchIn(t) || tutup || Regex("\\d|\\bbelakang\\b").containsMatchIn(t)) return null
        val wajah = KE_WAJAH.containsMatchIn(t); val kaki = KE_KAKI.containsMatchIn(t); val kaca = KACA.containsMatchIn(t)
        return when {
            kaca && wajah -> null
            kaca && kaki -> Aksi.Mobil(PerintahMobil.ANGIN_KACA_KAKI)
            wajah && kaki -> Aksi.Mobil(PerintahMobil.ANGIN_WAJAH_KAKI)
            wajah -> Aksi.Mobil(PerintahMobil.ANGIN_WAJAH)
            kaki -> Aksi.Mobil(PerintahMobil.ANGIN_KAKI)
            kaca && !buka -> Aksi.Mobil(PerintahMobil.DEFOG_DEPAN_NYALA)
            else -> null
        }
    }

    private val SATU_DULU = Aksi.Jawab("Ucapkan satu perintah mobil dulu, lalu lanjutkan yang berikutnya")

    private fun mobil(t0: String): Aksi? {
        // "arahkan ke monas" itu navigasi, "arahkan AC ke kaki" bukan
        val t = if (AC.containsMatchIn(t0) || ANGIN.containsMatchIn(t0)) t0.removePrefix("arahkan ") else t0
        if (BUKAN_MOBIL.containsMatchIn(t)) return null
        val jumlahKata = t.split(' ').size
        if (jumlahKata > 10) return null
        val ac = AC.containsMatchIn(t); val suhu = SUHU.containsMatchIn(t)
        val benda = listOf(ac || suhu, LAMPU.containsMatchIn(t), SUNROOF.containsMatchIn(t), BAGASI.containsMatchIn(t), JENDELA.containsMatchIn(t))
        val b = BUKA.containsMatchIn(t) || NYALA.containsMatchIn(t); val m = TUTUP.containsMatchIn(t) || MATI.containsMatchIn(t)
        if (!(b && m)) nyaman(t, b, m)?.let { a ->
            val lain = benda[1] || benda[2] || benda[3] || Regex("\\b(jendela|suhu)\\b").containsMatchIn(t) || Regex("\\bdan (ac|nyalakan ac|matikan ac)$").containsMatchIn(t)
            return if (lain) SATU_DULU else a
        }
        if (benda.count { it } > 1) return SATU_DULU
        val buka = BUKA.containsMatchIn(t) || NYALA.containsMatchIn(t)
        val tutup = TUTUP.containsMatchIn(t) || MATI.containsMatchIn(t)
        if (buka && tutup) return null
        fun pilih(a: PerintahMobil, b: PerintahMobil) = if (buka) Aksi.Mobil(a) else if (tutup) Aksi.Mobil(b) else null
        if (benda[1]) return if (LAMPU_LAIN.containsMatchIn(t)) null else pilih(PerintahMobil.LAMPU_NYALA, PerintahMobil.LAMPU_MATI)
        if (benda[2]) return pilih(PerintahMobil.SUNROOF_BUKA, PerintahMobil.SUNROOF_TUTUP)
        if (benda[3]) return pilih(PerintahMobil.BAGASI_BUKA, PerintahMobil.BAGASI_TUTUP)
        // Hanya semua jendela sekaligus yang kalimatnya diketahui: permintaan satu jendela tidak boleh membuka semuanya
        if (benda[4]) return if (JENDELA_SATU.containsMatchIn(t)) null else pilih(PerintahMobil.JENDELA_BUKA, PerintahMobil.JENDELA_TUTUP)
        // Tanpa menyebut AC, hanya keluhan murni: "panas nih" ya, "ayam panas" tidak
        if (!benda[0] && t.split(' ').any { it !in KELUHAN }) return null
        if (benda[0]) Regex("\\b(\\d{1,2})\\b").find(t)?.let { m ->
            val n = m.groupValues[1].toInt()
            return if (n in SUHU_MIN..SUHU_MAKS) Aksi.Mobil(PerintahMobil.SUHU, n) else Aksi.Jawab("Suhu AC bisa $SUHU_MIN sampai $SUHU_MAKS derajat")
        }
        val hangat = HANGATKAN.containsMatchIn(t); val dingin = DINGINKAN.containsMatchIn(t)
        if (hangat != dingin) return Aksi.Mobil(if (hangat) PerintahMobil.LEBIH_HANGAT else PerintahMobil.LEBIH_DINGIN)
        return if (ac && !hangat) pilih(PerintahMobil.AC_NYALA, PerintahMobil.AC_MATI) else null
    }

    // ---------------- saluran TV ----------------

    private val KATA_TV = Regex("^(aku |saya )?(mau |ingin |pengen |pengin )?(buka|bukakan|nonton|tonton|lihat|putar|putarkan|setel|pindah|pindahkan|ganti|gantikan)( ke)?( siaran| saluran| channel| chanel| kanal| tv| televisi)*( ke)? ")
    private fun samakan(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun tv(t: String, saluran: List<String>): Aksi? {
        if (Regex("^(aku |saya )?(mau |ingin |pengen )?(nonton|tonton|lihat|putar|setel|buka) (tv|televisi|siaran tv)$").matches(t)) return Aksi.Baku("buka tv")
        val m = KATA_TV.find(t) ?: return null
        val n = samakan(t.substring(m.range.last + 1).replace(Regex("^(siaran|saluran|channel|chanel) "), "").replace(Regex(" (live|langsung)$"), ""))
        if (n.length < 3) return null
        // "buka tv one": kata tv bisa jadi bagian nama salurannya
        val awalTv = Regex("\\btv\\b").containsMatchIn(m.value)
        return saluran.firstOrNull { val b = samakan(it); b == n || b == n + "tv" || b == n + "indonesia" || awalTv && b == "tv$n" }?.let { Aksi.Tv(it) }
    }

    // ---------------- film, serial, lagu, video ----------------

    private val MINTA_PUTAR = Regex("^(aku |saya )?(mau |ingin |pengen |pengin )?(buka |bukakan )?(putar|putarkan|puterin|puter|mainkan|mainin|tonton|nonton|tontonkan|setel|setelkan|play|dengar|dengarkan|dengerin|lihat|lanjutkan|lanjutin) ")
    private val MUSIM = Regex("\\b(?:season|musim|sison)(?: ke)? ?(\\d{1,2})\\b")
    private val EPISODE = Regex("\\b(?:episode|episod|eps|ep)(?: ke)? ?(\\d{1,3})\\b")
    private val MUSIM_RINGKAS = Regex("\\bs(\\d{1,2}) ?e(\\d{1,3})\\b")
    private val PENGISI = Regex("^(?:(?:film|filmnya|serial|series|seri|drama|drakor|anime|video|lagu|lagunya|musik|playlist|yang|berjudul|judulnya|judul|dari) )+")

    private fun putar(t0: String): Aksi? {
        var t = t0
        val layanan = Layanan.entries.firstOrNull { l -> Regex("\\b(?:di|lewat|pakai|dari|buka|ke) (?:aplikasi )?(?:${l.sebutan.pattern})(?= |$)").containsMatchIn(t) }
        var diminta = false
        if (layanan != null) {
            // "buka netflix putar X" dan "putar X di netflix" menjadi "putar X"
            val potong = Regex("(?:^| )(?:di|lewat|pakai|dari|buka|ke) (?:aplikasi )?(?:${layanan.sebutan.pattern})(?= |$)")
            t = t.replaceFirst(potong, " ").trim().replace(Regex("^(lalu|terus|dan|kemudian) "), "")
            Regex("^(cari|carikan|cariin) ").find(t)?.let { c ->
                val dicari = t.substring(c.range.last + 1).replace(PENGISI, "").trim()
                return if (dicari.length < 2) null else Aksi.Putar(layanan, dicari, langsung = false)
            }
        }
        // "lanjutkan nonton X": dua kata perintah berurutan
        repeat(2) { MINTA_PUTAR.find(t)?.let { diminta = true; t = t.substring(it.range.last + 1).trim() } }
        if (!diminta) return null
        var musim = MUSIM.find(t)?.groupValues?.get(1)?.toInt()
        var episode = EPISODE.find(t)?.groupValues?.get(1)?.toInt()
        MUSIM_RINGKAS.find(t)?.let { musim = it.groupValues[1].toInt(); episode = it.groupValues[2].toInt() }
        val jenis = Regex("^(?:yang )?(film|filmnya|serial|series|seri|drama|drakor|anime|lagu|lagunya|musik|playlist|video)\\b").find(t)?.groupValues?.get(1)
        val judul = t.replace(MUSIM_RINGKAS, " ").replace(MUSIM, " ").replace(EPISODE, " ").replace(Regex("\\s+"), " ").trim()
            .replace(PENGISI, "").replace(Regex(" (dan|yang)$"), "").trim()
        if (judul.length < 2 || judul in setOf("musik", "lagu", "film", "video", "serial", "playlist", "berikutnya", "sebelumnya", "selanjutnya")) return null
        val dipakai = layanan ?: when {
            musim != null || episode != null || jenis in setOf("film", "filmnya", "serial", "series", "seri", "drama", "drakor") -> Layanan.NETFLIX
            else -> return null // "putar lagu X" punya jalannya sendiri (lagu di HP dulu); tanpa petunjuk lain, biar AI atau YouTube
        }
        return Aksi.Putar(dipakai, judul, musim, episode)
    }

    /** Jalan terakhir tanpa AI: "putar upin ipin" dicarikan di YouTube. */
    fun putarBebas(ucapan: String): Aksi? {
        val t = rapikan(ucapan, semua = false).replace(Regex("^(tolong|coba) "), "").replace(Regex("( (dong|ya|deh|nih|sekarang))+$"), "")
        val m = MINTA_PUTAR.find(t) ?: return null
        val judul = t.substring(m.range.last + 1).replace(PENGISI, "").trim()
        return if (judul.length < 2 || t.startsWith("lihat") || t.startsWith("lanjut")) null else Aksi.Putar(Layanan.YOUTUBE, judul)
    }
}
