package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import id.autohub.app.asisten.Aksi
import id.autohub.app.asisten.AsistenAi
import id.autohub.app.asisten.Balasan
import id.autohub.app.asisten.Paham
import id.autohub.app.asisten.Panggilan
import id.autohub.app.asisten.PanggilanService
import id.autohub.app.asisten.SetelanAsisten
import id.autohub.app.asisten.SuaraMobil
import id.autohub.app.music.MusicLibrary
import id.autohub.app.ruang.Ruang

/**
 * Cari dari layar utama: satu kolom untuk semua kebutuhan. Yang sudah ada langsung dibuka (ikon AutoHub,
 * aplikasi HP, lagu di HP); yang belum ada langsung dicarikan (YouTube, web, Play Store untuk diunduh).
 * Input dari keyboard (HP: keyboard HP; mobil: keyboard AutoHub) atau suara.
 */
@SuppressLint("ViewConstructor")
class SearchPanel(
    context: Context,
    private val inCar: Boolean,
    private val homeApps: () -> List<HomeApp>,
    private val actions: Actions,
) : LinearLayout(context) {

    interface Actions {
        fun openPhoneApp(pkg: String, label: String)
        fun playSong(mediaId: String)
        fun searchYouTube(q: String)
        fun searchWeb(q: String)
        fun searchPlayStore(q: String)
        fun close()
        fun notice(msg: String)
        fun driving(): Boolean
        fun media(cmd: String)
        fun navigate(place: String)
        fun home()
        fun putar(a: Aksi.Putar)
        fun tv(saluran: String)
        fun tutupPapan()
        fun bukaPapan()
    }

    private class Result(val icon: Drawable?, val glyph: String, val title: String, val sub: String, val go: () -> Unit)

    val input = EditText(context)
    private val list = LinearLayout(context)
    private val mic = TextView(context)
    private var results: List<Result> = emptyList()
    // Daftar aplikasi, ikon, dan lagu dimuat di latar sekali, lalu disimpan: mengetik harus seketika
    @Volatile private var launcherApps: List<Pair<String, String>>? = null
    private val ikonApp = java.util.concurrent.ConcurrentHashMap<String, android.graphics.drawable.Drawable>()
    private val latar = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var putaran = 0
    private var hasilUntuk = ""
    private var ketikPada = 0L
    private val jalankanCari = Runnable { refresh() }
    private fun diLatar(f: () -> Unit) { try { latar.execute(f) } catch (_: java.util.concurrent.RejectedExecutionException) {} }

    init {
        orientation = VERTICAL
        setBackgroundColor(0xF20D1117.toInt())
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(6))
        }
        bar.addView(TextView(context).apply {
            text = "←"; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setOnClickListener { actions.close() }
        }, LayoutParams(dp(48), dp(48)))
        input.apply {
            hint = "Cari aplikasi, lagu, video, situs…"
            setHintTextColor(0x99FFFFFF.toInt()); setTextColor(Color.WHITE); textSize = 18f; isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(18), 0, dp(18), 0)
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0x2EFFFFFF) }
            // Di mobil keyboard HP tidak boleh muncul: huruf datang dari keyboard AutoHub
            if (inCar) { showSoftInputOnFocus = false; isFocusable = false; setOnClickListener { actions.bukaPapan() } }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    // Huruf tampil seketika; hasil dihitung sesudah jeda singkat, di latar, pencarian lama dibatalkan
                    ketikPada = android.os.SystemClock.uptimeMillis()
                    removeCallbacks(tutupSendiri)
                    removeCallbacks(jalankanCari); postDelayed(jalankanCari, 120)
                }
            })
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { enter(); true } else false
            }
        }
        bar.addView(input, LayoutParams(0, dp(48), 1f))
        mic.apply {
            text = "🎤"; textSize = 22f; gravity = Gravity.CENTER; tag = "mic"
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x40FFFFFF) }
            setOnClickListener { listen() }
        }
        bar.addView(mic, LayoutParams(dp(48), dp(48)).apply { leftMargin = dp(10) })
        addView(bar, LayoutParams(-1, -2))
        list.orientation = VERTICAL
        addView(ScrollView(context).apply { addView(list, LayoutParams(-1, -2)) }, LayoutParams(-1, 0, 1f))
        refresh()
        diLatar {
            val a = loadLauncherApps(); launcherApps = a
            try { MusicLibrary.songs(context) } catch (_: Throwable) {}
            Log.i("AutoHub", "CARI siap: ${a.size} aplikasi")
        }
        if (!inCar) post {
            if (noAutoKeys) return@post   // dibuka lewat mikrofon atau perintah sudah dijalankan: keyboard tidak perlu muncul
            input.requestFocus()
            context.getSystemService(InputMethodManager::class.java)?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    val query: String get() = input.text.toString()

    /** Huruf dari keyboard AutoHub (layar mobil). */
    fun type(s: String) { input.append(s) }
    fun backspace() { val t = input.text; if (t.isNotEmpty()) t.delete(t.length - 1, t.length) }

    fun enter() {
        val q = query.trim()
        if (q.isEmpty()) return
        if (command(q)) return
        hasilSekarang(q).firstOrNull()?.go?.invoke()
    }

    private fun refresh() {
        val q = query.trim()
        val gen = ++putaran
        if (q.isEmpty()) { tampilkan(q, ArrayList()); return }
        diLatar {
            val out = hitung(q) { gen != putaran } ?: return@diLatar
            post { if (gen == putaran) tampilkan(q, out) }
        }
    }

    /** Hasil pencarian untuk q. Bisa di latar (batal() = pencarian sudah usang) atau langsung (perintah suara, Enter). */
    private fun hitung(q: String, batal: () -> Boolean = { false }): ArrayList<Result>? {
        val lq = q.lowercase()
        val out = ArrayList<Result>()
        val tiles = try { homeApps().filter { it.id != "add" && it.label.lowercase().contains(lq) } } catch (_: Throwable) { emptyList() }
        tiles.take(6).forEach { a -> out += Result(a.image, a.glyph, a.label, "Buka di AutoHub", a.action) }
        val tileLabels = tiles.map { it.label.lowercase() }.toSet()
        if (batal()) return null
        val apps = launcherApps ?: loadLauncherApps().also { launcherApps = it }
        apps.filter { it.second.lowercase().contains(lq) && it.second.lowercase() !in tileLabels }.take(6).forEach { (pkg, label) ->
            if (batal()) return null
            val web = AppWeb.url(pkg)
            val ikon = ikonApp[pkg] ?: PhoneApps.icon(context, pkg)?.also { ikonApp[pkg] = it }
            out += Result(ikon, "📱", label,
                if (web != null) "Buka di AutoHub" else if (pkg !in Ruang.DI_LUAR && (Ruang.ada(context, pkg) || Ruang.aktif(context) && Ruang.tersimpan(context) > 0)) "Buka di Ruang Virtual" else if (inCar) "Buka lewat Mirroring" else "Buka aplikasi HP") { actions.openPhoneApp(pkg, label) }
        }
        try {
            MusicLibrary.songs(context).filter { it.title.lowercase().contains(lq) || it.artist.lowercase().contains(lq) }.take(5).forEach { s ->
                out += Result(null, "🎵", s.title, "Putar lagu · ${s.artist}") { actions.playSong("${MusicLibrary.ALL}|${s.id}") }
            }
        } catch (_: Throwable) {}
        out += Result(null, "▶", "Cari \"$q\" di YouTube", "Video", { actions.searchYouTube(q) })
        out += Result(null, "🌐", "Cari \"$q\" di web", "Google", { actions.searchWeb(q) })
        out += Result(null, "⬇", "Cari aplikasi \"$q\" untuk diunduh", "Play Store", { actions.searchPlayStore(q) })
        return out
    }

    /** Hasil yang pasti milik q saat ini (dihitung langsung bila hasil di latar belum selesai). */
    private fun hasilSekarang(q: String): List<Result> {
        if (hasilUntuk == q) return results
        removeCallbacks(jalankanCari); putaran++
        val out = hitung(q) ?: ArrayList()
        tampilkan(q, out)
        return out
    }

    private fun tampilkan(q: String, out: ArrayList<Result>) {
        if (q.lowercase().startsWith("buat perintah")) out.clear()
        results = out; hasilUntuk = q
        list.removeAllViews()
        if (out.isEmpty()) list.addView(TextView(context).apply {
            text = if (inCar && actions.driving()) "Mengetik tersedia saat mobil berhenti. Ketuk 🎤 untuk mencari dengan suara."
                else "Ketik atau ketuk 🎤 lalu ucapkan yang dicari: nama aplikasi, lagu, video, atau alamat situs."
            textSize = 16f; setTextColor(0xB3FFFFFF.toInt()); setPadding(dp(24), dp(24), dp(24), dp(24))
        })
        out.forEach { r -> list.addView(row(r)) }
        if (q.isEmpty()) list.addView(row(Result(null, "🗣", "Lihat daftar perintah suara", "Atau ucapkan \"sebutkan voice command\"") { showHelp() }))
        if (q.lowercase().startsWith("buat perintah")) list.addView(TextView(context).apply {
            text = "Lanjutkan: buat perintah <ucapan> untuk <perintah>, lalu Enter.\nContoh: buat perintah santai untuk putar lagu jazz"
            textSize = 15f; setTextColor(0xB3FFFFFF.toInt()); setPadding(dp(24), dp(16), dp(24), dp(16))
        })
        // Siaga: kapan dan bagaimana memanggilnya
        if (q.isEmpty() && inCar) {
            val nama = Panggilan.namaTampil(context)
            if (!Panggilan.aktif(context)) list.addView(row(Result(null, "👋", "Aktifkan panggilan “$nama”", "Mikrofon HP siaga selama tersambung ke mobil. Suaranya diproses di HP") { aktifkanPanggilan() }))
            else list.addView(row(Result(null, "👋", "Siaga: panggil “$nama” kapan saja", when (PanggilanService.keadaan) {
                PanggilanService.Keadaan.DITOLAK -> "Belum aktif: ketuk notifikasi AutoHub di HP sekali"
                PanggilanService.Keadaan.DIBISUKAN -> "Mikrofon HP sedang dipakai aplikasi lain"
                else -> "Ganti namanya: ucapkan “ganti nama panggilan jadi …”"
            }) { lisan = true; dipanggil() }))
        }
        if (ketikPada > 0) { Log.i("AutoHub", "CARI hasil tampil ${android.os.SystemClock.uptimeMillis() - ketikPada} ms sesudah huruf terakhir"); ketikPada = 0 }
    }

    private fun row(r: Result): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10))
        isClickable = true; setOnClickListener { hideKeys(); r.go() }
        if (r.icon != null) addView(ImageView(context).apply { setImageDrawable(r.icon) }, LayoutParams(dp(40), dp(40)))
        else addView(TextView(context).apply {
            text = r.glyph; textSize = 22f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0x26FFFFFF) }
        }, LayoutParams(dp(40), dp(40)))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL; setPadding(dp(14), 0, 0, 0)
            addView(TextView(context).apply { text = r.title; textSize = 17f; setTextColor(Color.WHITE); maxLines = 1 })
            addView(TextView(context).apply { text = r.sub; textSize = 13f; setTextColor(0x99FFFFFF.toInt()); maxLines = 1 })
        }, LayoutParams(0, -2, 1f))
    }

    private fun loadLauncherApps(): List<Pair<String, String>> = try {
        val pm = context.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
    } catch (_: Throwable) { emptyList() }

    // ---------------- suara ----------------

    private val kartu = KartuSuara(context)
    /** Perintah terakhir datang dari suara, jadi dijawab juga dengan suara. */
    private var lisan = false

    /** Kartu keadaan menggantikan daftar hasil pencarian. */
    private fun keadaan(k: KeadaanSuara, judul: String = k.judul, ket: String? = null, vararg tombol: Pair<String, () -> Unit>) {
        hideKeys(); actions.tutupPapan()
        removeCallbacks(tutupSendiri)
        removeCallbacks(jalankanCari); putaran++
        hasilUntuk = "\u0000"; results = emptyList()
        if (kartu.parent == null || list.childCount != 1) { list.removeAllViews(); list.addView(kartu, LayoutParams(-1, -2)) }
        kartu.tampil(k, judul, ket, *tombol)
    }

    private val tutupSendiri = Runnable { if (!dilepas) actions.close() }

    /** Nama panggilan terdengar: dijawab dulu, baru mendengarkan, supaya pengguna tahu kapan harus bicara. */
    fun dipanggil() {
        keadaan(KeadaanSuara.MENYIAPKAN, "Ya?")
        Balasan.nada(context, Balasan.Nada.PANGGIL)
        Balasan.ucap(context, "Ya?") { if (!dilepas) listen() }
    }

    private fun listen() {
        Balasan.berhenti()
        lisan = true
        mic.text = "⏳"
        keadaan(KeadaanSuara.MENYIAPKAN)
        Balasan.siapkan(context)
        Ucapkan.dengar(context, object : Ucapkan.Hasil {
            override fun siap() { mic.text = "🔴"; keadaan(KeadaanSuara.MENDENGARKAN, ket = CONTOH[contohKe++ % CONTOH.size]) }
            override fun sebagian(teks: String) { if (kartu.keadaan == KeadaanSuara.MENDENGARKAN) kartu.teks("“$teks”") }
            override fun keras(v: Float) = kartu.keras(v)
            override fun selesaiBicara() { keadaan(KeadaanSuara.MEMPROSES) }
            override fun selesai(teks: String) {
                done()
                keadaan(KeadaanSuara.MEMPROSES, ket = "“$teks”")
                // Satu putaran gambar dulu, supaya yang didengar sempat terlihat sebelum perintahnya dijalankan
                postDelayed({ if (!dilepas) paham(teks) }, 350)
            }
            override fun gagal(pesan: String) { done(); gagalBicara(pesan) }
        })
    }

    private fun gagalBicara(pesan: String) {
        val takTerdengar = pesan.startsWith("Suara tidak terdengar")
        val judul = if (takTerdengar) "Saya tidak mendengar apa-apa" else "Belum berhasil"
        keadaan(KeadaanSuara.GAGAL, judul, if (takTerdengar) "Ketuk Coba lagi, lalu bicara setelah bunyi “ting”" else pesan, "🎤  Coba lagi" to { listen() }, "Tutup" to { actions.close() })
        Balasan.ucap(context, if (takTerdengar) "Maaf, saya tidak mendengar apa-apa" else pesan)
        // Tanpa menyentuh layar: kembali siaga di halaman semula
        postDelayed(tutupSendiri, 12_000)
    }

    /** Kalimat singkat tentang apa yang dikerjakan. Yang diketik tidak dijawab dengan suara. */
    private fun balas(teks: String) {
        if (!lisan) return
        Log.i("AutoHub", "SUARA keadaan=BERHASIL")
        Balasan.nada(context, Balasan.Nada.BERHASIL)
        Balasan.ucap(context.applicationContext, teks)
    }

    private val saluran by lazy { TvPanel.daftar(context).map { it.name } }
    private var giliranAi = 0
    private var dilepas = false

    /** Ucapan bebas: perintah yang dikenal HP, lalu AI (bila ada kuncinya), lalu pencarian biasa. */
    fun paham(ucapan: String) {
        // Nama panggilannya ikut terucap: "hai auto, putar musik"
        val teks = ucapan.trim().let { u -> val n = Panggilan.nama(context); if (u.length > n.length + 1 && u.startsWith(n, ignoreCase = true)) u.drop(n.length).trim(' ', ',') else u }
        lisan = true
        sudahDibalas = false
        if (command(teks)) { if (!sudahDibalas) balas("Baik, $teks"); return }
        fun tanpaAi() {
            val a = Paham.putarBebas(teks)
            if (a != null) { jalankan(a); return }
            balas("Saya belum mengenal perintah itu. Ini hasil pencariannya")
            input.setText(""); input.append(teks)
        }
        if (!SetelanAsisten.adaKunci(context)) { tanpaAi(); return }
        val ini = ++giliranAi
        keadaan(KeadaanSuara.MEMPROSES, ket = "“$teks”")
        diLatar {
            var gagal: String? = null
            val a = try {
                AsistenAi(SetelanAsisten.kunci(context) ?: throw AsistenAi.Gagal("Kunci Gemini tidak terbaca, isi lagi di Setelan")).tanya(teks, saluran)
            } catch (e: Exception) { gagal = (e as? AsistenAi.Gagal)?.message ?: "Gemini gagal"; Log.i("AutoHub", "ASISTEN gagal: ${e.javaClass.simpleName}"); null }
            post {
                if (ini != giliranAi || dilepas) return@post
                done()
                gagal?.let { actions.notice(it) }
                if (a == null || !jalankan(a)) tanpaAi()
            }
        }
    }

    private var sudahDibalas = false
    private fun jawab(teks: String) { sudahDibalas = true; balas(teks) }

    /** false = bukan perintah yang bisa dijalankan. */
    private fun jalankan(a: Aksi, depth: Int = 0): Boolean {
        Log.i("AutoHub", "ASISTEN aksi=${a.javaClass.simpleName}")
        when (a) {
            is Aksi.Mobil -> mintaMobil(a)
            is Aksi.Putar -> { jawab(Balasan.kalimat(a)); actions.putar(a) }
            is Aksi.Tv -> { jawab("Baik, membuka ${a.saluran}"); actions.tv(a.saluran) }
            is Aksi.Baku -> return runCommand(a.kalimat, depth + 1, baku = true).also { if (it && !sudahDibalas) jawab("Baik, ${a.kalimat}") }
            is Aksi.Jawab -> { keadaan(KeadaanSuara.BERHASIL, a.teks, null, "🎤  Tanya lagi" to { listen() }, "Tutup" to { actions.close() }); jawab(a.teks) }
        }
        return true
    }

    private fun mintaMobil(a: Aksi.Mobil) {
        val p = a.perintah
        val judul = p.judul(a.suhu)
        fun boleh() = !(p.hanyaDiam && actions.driving())
        Log.i("AutoHub", "ASISTEN mobil=$p konfirmasi=${p.konfirmasi != null}")
        sudahDibalas = true
        if (!boleh()) { tolak(judul); return }
        if (p.konfirmasi != null) {
            keadaan(KeadaanSuara.MENUNGGU, "$judul?", "⚠ ${p.konfirmasi}", "Ya, jalankan" to { ucapMobil(a) }, "Batal" to { actions.close() })
            if (lisan) Balasan.ucap(context, "$judul? ${p.konfirmasi}. Ketuk Ya untuk melanjutkan")
        }
        else ucapMobil(a)
    }

    private fun tolak(judul: String) {
        keadaan(KeadaanSuara.GAGAL, "$judul tidak dijalankan", "Perintah ini hanya saat mobil berhenti.", "Tutup" to { actions.close() })
        Balasan.nada(context, Balasan.Nada.GAGAL)
        if (lisan) Balasan.ucap(context, "Maaf, perintah ini hanya bisa saat mobil berhenti")
    }

    private fun ucapMobil(a: Aksi.Mobil) {
        Balasan.berhenti()
        val p = a.perintah
        val kalimat = p.kalimat(a.suhu)
        val boleh = { !(p.hanyaDiam && actions.driving()) }
        if (!boleh()) { tolak(p.judul(a.suhu)); return }
        keadaan(KeadaanSuara.MEMPROSES, p.judul(a.suhu), "AutoHub sedang meminta mobil: “Hi Geely, $kalimat”", "Hentikan" to { SuaraMobil.berhenti(); actions.close() })
        SuaraMobil.ucapkan(context, kalimat, boleh) { gagal ->
            if (dilepas) return@ucapkan
            // AutoHub tidak bisa membaca keadaan AC, sunroof, dan lainnya: jangan mengaku sudah berhasil
            keadaan(if (gagal == null) KeadaanSuara.BERHASIL else KeadaanSuara.GAGAL, gagal ?: "Sudah saya sampaikan ke mobil", "Kalau mobil belum menjalankannya, ucapkan sendiri:\n“Hi Geely, $kalimat”",
                "Ulangi" to { mintaMobil(a) }, "Selesai" to { actions.close() })
            if (gagal == null) balas("Sudah saya sampaikan ke mobil") else { Balasan.nada(context, Balasan.Nada.GAGAL); if (lisan) Balasan.ucap(context, gagal) }
            if (lisan) postDelayed(tutupSendiri, 15_000)
        }
    }

    /**
     * Perintah suara tanpa AI (seperti perintah suara bawaan mobil): kata kunci tetap, jalan walau tanpa internet
     * ke Claude. Contoh: "buka Netflix", "putar lagu Separuh Aku", "putar Upin Ipin di YouTube", "cari resep",
     * "navigasi ke Monas", "jeda", "lanjut", "lagu berikutnya", "beranda". Selain itu jadi kata pencarian.
     */
    fun command(raw: String, depth: Int = 0): Boolean {
        val ok = runCommand(raw, depth)
        // Perintah yang membuka sesuatu menutup keyboard HP; daftar perintah tetap boleh diketik
        if (ok && !helpShownNow) hideKeys()
        helpShownNow = false
        return ok
    }
    private var helpShownNow = false
    private var noAutoKeys = false
    private fun hideKeys() {
        noAutoKeys = true
        input.clearFocus()
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun runCommand(raw: String, depth: Int = 0, baku: Boolean = false): Boolean {
        var t = raw.trim().lowercase().replace(Regex("[.,!?]"), "").replace(Regex("\\s+"), " ")
        // Kata pembuka/penutup yang wajar diucapkan
        t = t.removePrefix("ok autohub ").removePrefix("hai autohub ").removePrefix("autohub ").removePrefix("tolong ").removePrefix("coba ")
            .removeSuffix(" dong").removeSuffix(" ya").removeSuffix(" sekarang").trim()
        // Perintah buatan pengguna (dicek paling awal)
        if (depth < 3) VoiceCommands.custom(context)[t]?.let { return command(it, depth + 1) }
        Paham.namaBaru(t)?.let { gantiNama(it); return true }
        when (t) {
            "aktifkan panggilan", "nyalakan panggilan", "aktifkan nama panggilan" -> { sudahDibalas = true; aktifkanPanggilan(); return true }
            "matikan panggilan", "nonaktifkan panggilan" -> { Panggilan.setAktif(context, false); actions.notice("Panggilan dimatikan"); return true }
        }
        // Kalimat sehari-hari: mobil, film, lagu, saluran TV. Hasil AI (baku) tidak dibaca ulang supaya tidak berputar
        if (!baku) Paham.baca(raw, saluran)?.let { return jalankan(it, depth) }
        // Daftar perintah untuk dipelajari
        if (t in setOf("sebutkan voice command", "voice command", "daftar perintah", "perintah apa saja", "bantuan", "sebutkan perintah", "help")) { showHelp(); return true }
        // Tambah perintah sendiri: "buat perintah <ucapan> untuk <perintah>"
        Regex("^(?:buat|tambah|simpan) perintah (.+?) (?:untuk|jadi|artinya) (.+)$").find(t)?.let { m ->
            VoiceCommands.add(context, m.groupValues[1], m.groupValues[2])
            actions.notice("Perintah \"${m.groupValues[1]}\" disimpan: ${m.groupValues[2]}")
            showHelp(); return true
        }
        fun after(vararg w: String): String? = w.firstNotNullOfOrNull { k -> if (t.startsWith("$k ")) t.removePrefix("$k ").trim() else null }
        when (t) {
            "jeda", "pause", "stop", "berhenti", "hentikan musik", "jeda musik" -> { actions.media("pause"); return true }
            "lanjut", "lanjutkan", "play", "putar", "putar musik", "mainkan" -> { actions.media("play"); return true }
            "berikutnya", "lagu berikutnya", "next", "selanjutnya", "lagu selanjutnya" -> { actions.media("next"); return true }
            "sebelumnya", "lagu sebelumnya", "previous", "kembali ke lagu sebelumnya" -> { actions.media("prev"); return true }
            "beranda", "home", "layar utama", "kembali ke beranda" -> { actions.home(); return true }
        }
        after("navigasi ke", "arahkan ke", "rute ke", "antar ke", "pergi ke")?.let { actions.navigate(it); return true }
        after("putar lagu", "mainkan lagu", "setel lagu")?.let { q ->
            val songs = try { MusicLibrary.songs(context).filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) } } catch (_: Throwable) { emptyList() }
            if (songs.isNotEmpty()) actions.playSong("${MusicLibrary.ALL}|${songs[0].id}") else actions.searchYouTube(q)
            return true
        }
        Regex("^(?:putar|tonton|mainkan|setel) (.+) di youtube$").find(t)?.let { actions.searchYouTube(it.groupValues[1]); return true }
        after("cari di youtube", "youtube")?.let { actions.searchYouTube(it); return true }
        after("unduh", "download", "pasang aplikasi", "install")?.let { actions.searchPlayStore(it); return true }
        after("buka", "jalankan", "open")?.let { q ->
            input.setText(q)
            val r = hasilSekarang(q.trim()).firstOrNull()
            if (r != null && !r.title.startsWith("Cari")) { r.go(); return true }
            return false
        }
        after("cari", "carikan", "search")?.let { actions.searchWeb(it); return true }
        return false
    }


    /** Daftar perintah yang bisa diucapkan, plus perintah buatan sendiri (bisa dihapus). Ketuk untuk mencoba. */
    private fun showHelp() {
        input.setText("")
        list.removeAllViews()
        fun head(s: String) = list.addView(TextView(context).apply { text = s; textSize = 14f; setTextColor(0xFF8FB8FF.toInt()); setPadding(dp(20), dp(16), dp(20), dp(4)) })
        head("PERINTAH SUARA (ketuk 🎤 lalu ucapkan; ketuk contoh untuk mencoba)")
        VoiceCommands.BUILT_IN.forEach { (say, what) ->
            list.addView(row(Result(null, "🗣", say, what) { if (!command(say)) { input.setText(say) } }))
        }
        head("PERINTAH BUATAN SENDIRI")
        val mine = VoiceCommands.custom(context)
        if (mine.isEmpty()) list.addView(TextView(context).apply {
            text = "Belum ada. Ucapkan atau ketik: \"buat perintah pulang untuk navigasi ke rumah\" lalu Enter."
            textSize = 15f; setTextColor(0xB3FFFFFF.toInt()); setPadding(dp(20), dp(6), dp(20), dp(6))
        })
        mine.forEach { (say, cmd) ->
            list.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(row(Result(null, "⭐", say, cmd) { command(say) }), LayoutParams(0, -2, 1f))
                addView(TextView(context).apply {
                    text = "🗑"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                    setOnClickListener { VoiceCommands.remove(context, say); showHelp() }
                }, LayoutParams(dp(56), dp(56)))
            })
        }
        list.addView(row(Result(null, "＋", "Tambah perintah sendiri", "Isi: buat perintah <ucapan> untuk <perintah>") {
            input.setText("buat perintah "); input.setSelection(input.text.length)
            if (!inCar) { input.requestFocus(); context.getSystemService(InputMethodManager::class.java)?.showSoftInput(input, 0) }
        }))
        helpShown = true; helpShownNow = true
    }
    private var helpShown = false

    private fun aktifkanPanggilan() {
        Panggilan.setAktif(context, true)
        if (!PanggilanService.boleh(context)) { actions.notice("Izinkan mikrofon untuk AutoHub di HP (Setelan → Aplikasi → AutoHub → Izin)"); return }
        keadaan(KeadaanSuara.BERHASIL, "Panggil “${Panggilan.namaTampil(context)}” kapan saja", "Bisa dari Netflix, YouTube, atau game, tanpa menekan tombol. Bila ada notifikasi AutoHub di HP, ketuk sekali.", "Mengerti" to { actions.close() })
        Balasan.nada(context, Balasan.Nada.BERHASIL)
    }

    private fun gantiNama(nama: String) {
        sudahDibalas = true
        keadaan(KeadaanSuara.MEMPROSES, "Mempelajari nama “$nama”…")
        Panggilan.ganti(context, nama) { pesan, ok ->
            if (dilepas) return@ganti
            keadaan(if (ok) KeadaanSuara.BERHASIL else KeadaanSuara.GAGAL, pesan, null, "Selesai" to { actions.close() })
            Balasan.nada(context, if (ok) Balasan.Nada.BERHASIL else Balasan.Nada.GAGAL)
            if (lisan) Balasan.ucap(context, pesan)
        }
    }

    private fun done() { mic.text = "🎤"; input.hint = "Cari aplikasi, lagu, video, situs…" }

    fun release() {
        dilepas = true; giliranAi++
        removeCallbacks(tutupSendiri)
        SuaraMobil.berhenti()
        Ucapkan.berhenti()
        if (kartu.keadaan != KeadaanSuara.MEMPROSES && kartu.keadaan != KeadaanSuara.BERHASIL) Balasan.berhenti()
        latar.shutdownNow()
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
    }

    private companion object {
        val CONTOH = listOf("Contoh: “putar lagu Tulus di Spotify”", "Contoh: “panas nih, dinginkan AC”", "Contoh: “nonton RCTI”", "Contoh: “navigasi ke Monas”")
        var contohKe = 0
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

/** Perintah suara: daftar bawaan untuk dipelajari dan perintah buatan pengguna (prefs "voicecmd"). */
object VoiceCommands {
    val BUILT_IN = listOf(
        "buka netflix" to "Membuka aplikasi atau pintasan di AutoHub",
        "putar lagu separuh aku" to "Memutar lagu di HP; kalau tidak ada, mencarinya di YouTube",
        "putar upin ipin di youtube" to "Mencari video di YouTube",
        "navigasi ke monas" to "Membuka petunjuk arah di Google Maps",
        "panas nih dinginkan ac" to "Meminta mobil lewat suara (juga: suhu 24 derajat, buka sunroof, tutup bagasi, nyalakan lampu)",
        "putar stranger things season 2 episode 3 di netflix" to "Memutar film, season, dan episode tertentu di Netflix",
        "putar lagu tulus di spotify" to "Memutar lagu di Spotify, YouTube Music, atau YouTube",
        "nonton rcti" to "Membuka saluran TV",
        "jeda" to "Menjeda musik atau video",
        "lanjut" to "Melanjutkan musik",
        "lagu berikutnya" to "Lagu berikutnya (juga: lagu sebelumnya)",
        "cari resep rendang" to "Mencari di web",
        "unduh waze" to "Mencari aplikasi untuk diunduh di Play Store",
        "beranda" to "Kembali ke layar utama AutoHub",
        "buka joystick" to "HP jadi joystick untuk game yang tampil di layar mobil (di HP)",
        "ganti nama panggilan jadi halo mobil" to "Mengganti nama untuk memanggil asisten",
        "buat perintah pulang untuk navigasi ke rumah" to "Membuat perintah sendiri",
    )
    private fun prefs(c: Context) = c.getSharedPreferences("voicecmd", Context.MODE_PRIVATE)
    fun custom(c: Context): Map<String, String> = prefs(c).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap().toSortedMap()
    fun add(c: Context, say: String, cmd: String) = prefs(c).edit().putString(say.trim().lowercase(), cmd.trim()).apply()
    fun remove(c: Context, say: String) = prefs(c).edit().remove(say).apply()
}
