package id.autohub.app.hub

import id.autohub.app.asisten.AsistenAi
import id.autohub.app.asisten.Balasan
import id.autohub.app.asisten.Panggilan
import id.autohub.app.asisten.PerintahMobil
import id.autohub.app.asisten.SetelanAsisten
import id.autohub.app.asisten.SuaraMobil
import id.autohub.app.ruang.bukaLangkahPemasangan
import id.autohub.app.car.MirrorIcons
import id.autohub.app.ruang.Ruang
import id.autohub.app.update.Updater
import id.autohub.app.car.MirrorCarAppService
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Urutan dan ikon yang disembunyikan di layar utama. */
object HomeLayout {
    private fun p(c: Context) = HomeTheme.prefs(c)
    fun order(c: Context): List<String> = p(c).getString("order", "")!!.split('\n').filter { it.isNotBlank() }
    fun hidden(c: Context): Set<String> = p(c).getStringSet("hidden", emptySet()) ?: emptySet()

    fun arrange(c: Context, all: List<HomeApp>): List<HomeApp> {
        val o = order(c)
        return all.sortedBy { a -> o.indexOf(a.id).let { if (it < 0) 1000 + all.indexOf(a) else it } }
    }

    fun visible(c: Context, all: List<HomeApp>): List<HomeApp> = hidden(c).let { h -> arrange(c, all).filter { it.id !in h } }

    fun move(c: Context, all: List<HomeApp>, id: String, d: Int) {
        val ids = arrange(c, all).map { it.id }.toMutableList()
        val i = ids.indexOf(id); val j = i + d
        if (i < 0 || j !in ids.indices) return
        ids[i] = ids[j].also { ids[j] = ids[i] }
        p(c).edit().putString("order", ids.joinToString("\n")).apply()
    }

    fun toggle(c: Context, id: String) {
        val h = HashSet(hidden(c))
        if (!h.remove(id)) h.add(id)
        p(c).edit().putStringSet("hidden", h).apply()
    }
}

/**
 * ⚙️ Setelan, bisa dibuka dari layar mobil (tanpa menyentuh HP), bentuknya seperti menu Setelan di HP:
 * judul bagian, lalu pilihan besar yang tinggal diketuk.
 */
@SuppressLint("ViewConstructor")
class SettingsPanel(
    context: Context,
    private val allApps: () -> List<HomeApp>,
    private val onPickWallpaper: () -> Unit,
    private val onReport: () -> Unit,
    private val onCheckUpdate: () -> Unit = {},
    private val onHapusRuang: () -> Unit = {},
    /** Halaman pertama: "utama", atau "tema" bila dibuka langsung dari menu ⋮. */
    private val awal: String = "utama",
    private val onKembali: () -> Unit = {},
    private val diMobil: Boolean = false,
) : LinearLayout(context) {
    private val body = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(40)) }
    private var page = awal

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF101418.toInt())
        addView(ScrollView(context).apply { addView(body) }, LayoutParams(-1, -1))
        render()
    }

    fun back(): Boolean { if (page == awal) return false; page = "utama"; render(); return true }

    fun refresh() = render()

    private fun render() {
        body.removeAllViews()
        if (page == "ikon") { renderIcons(); return }
        if (page == "tema") { renderTema(); return }
        title("⚙️  Setelan")
        section("Layar utama")
        row("🎨  Tema tampilan  ›") { page = "tema"; render() }
        row("☰  Atur urutan dan ikon yang tampil  ›") { page = "ikon"; render() }
        if (HomeTheme.style(context) == HomeTheme.STYLE_DINAMIS) {
            section("Mobil 3D di layar utama")
            choices(listOf("on" to "🚙 Tampilkan", "off" to "Tanpa mobil 3D"), if (PilihanMobil.tampil(context)) "on" else "off") {
                PilihanMobil.setTampil(context, it == "on"); render()
            }
        }
        section("Chrome komputer (Netflix, TV, Chrome)")
        val chrome = context.getSharedPreferences("chrome", Context.MODE_PRIVATE)
        choices(listOf("sentuh" to "👆 Sentuh langsung", "mouse" to "🖱 Mouse"), if (chrome.getBoolean("mouse", false)) "mouse" else "sentuh") {
            chrome.edit().putBoolean("mouse", it == "mouse").apply(); render()
        }
        if (Ruang.didukung && Ruang.TERSEDIA) {
            section("Ruang Virtual")
            choices(listOf("off" to "Tanpa Ruang Virtual", "on" to "📦 Tampilkan ikonnya"), if (Ruang.aktif(context)) "on" else "off") {
                Ruang.setAktif(context, it == "on"); render()
            }
            hint("Play Store dan akun Google terpisah. Aplikasi yang diunduh di sana tersimpan di ruang itu dan terbuka di dalam layar AutoHub. Aplikasi film yang gambarnya hitam di sana dibuka lewat ikonnya di layar utama AutoHub. Selama ikon ini tampil, AutoHub menjaga USB debugging HP tetap menyala supaya ruang tidak terputus saat Wi-Fi mati.")
            if (Ruang.aktif(context)) row("🗑  Hapus Ruang Virtual dan semua isinya") { onHapusRuang() }
        }
        section("Asisten suara")
        hint("Ketuk 🎤 di layar utama, lalu bicara biasa: \"panas nih, dinginkan AC\", \"putar Stranger Things season 2 episode 3\", \"nonton RCTI\".")
        val adaKunci = SetelanAsisten.adaKunci(context)
        row(if (adaKunci) "✅  Gemini aktif untuk kalimat rumit  ›" else "✨  Aktifkan Gemini untuk kalimat rumit (gratis)  ›") { aturGemini() }
        hint("Tanpa Gemini, kalimat umum tetap dipahami. Dengan Gemini, teks ucapan yang rumit dikirim ke Google dan boleh dipakai Google untuk mengembangkan produknya.")
        section("Panggilan tanpa tombol")
        choices(listOf("off" to "Mati", "on" to "👋 Panggil “${Panggilan.namaTampil(context)}”"), if (Panggilan.aktif(context)) "on" else "off") {
            Panggilan.setAktif(context, it == "on"); mintaMikrofon(); render()
        }
        hint("Mikrofon HP mendengarkan nama ini selama AutoHub tersambung ke mobil. Pencocokannya di HP, tanpa internet, tidak disimpan dan tidak dikirim. Baterai HP sedikit lebih boros. Saat musik keras atau HP jauh, nama ini bisa tidak terdengar; tombol 🎤 tetap bisa dipakai.")
        row("✏️  Ganti nama dengan mengetik  ›") { ketikNama() }
        row("🎙  Ganti nama dengan suara  ›") { ucapNama() }
        row("🎯  Latih dengan suara saya (ucapkan 3 kali)  ›") { latihNama() }
        section("Balasan asisten")
        choices(listOf("suara" to "🗣 Nada dan kalimat", "nada" to "🔔 Nada saja", "diam" to "🔇 Diam"), Balasan.cara(context)) {
            Balasan.setCara(context, it); render(); Balasan.nada(context, Balasan.Nada.BERHASIL); Balasan.ucap(context, "Baik")
        }
        section("Perintah ke mobil")
        choices(listOf("hp" to "📱 Suara dari HP", "mobil" to "🔊 Suara dari speaker mobil"), SetelanAsisten.lewat(context)) { SetelanAsisten.setLewat(context, it); render() }
        row("🚘  Coba: minta mobil menyalakan AC") {
            SuaraMobil.ucapkan(context, PerintahMobil.AC_NYALA.kalimat(null)) { g -> android.widget.Toast.makeText(context.applicationContext, g ?: "Sudah diucapkan. Apakah AC menyala?", android.widget.Toast.LENGTH_LONG).show() }
        }
        hint("Percobaan: AutoHub mengucapkan \"Hi Geely\" dan perintahnya dalam bahasa Inggris supaya didengar mobil. Bila mobil tidak merespons, coba pilihan suara yang lain.")
        section("Android Auto")
        choices(listOf("multi" to "🖐 Mirroring multi-sentuh", "standar" to "📱 Mirroring standar", "off" to "Tanpa ikon Mirroring"),
            MirrorIcons.mode(context)) {
            MirrorIcons.setMode(context, it); render()
        }
        hint("Standar (disarankan): Mirroring dibuka dari Dashboard AutoHub; untuk game pakai 🎮 Tahan. Multi-sentuh (percobaan): ikon terpisah \"AutoHub Mirroring\" untuk banyak jari. Ikon ini sementara tidak tampil di Android Auto, karena pendaftarannya pernah membuat semua ikon AutoHub hilang di Geely. Setelah diubah, cabut lalu sambungkan lagi Android Auto.")
        section("Bantuan")
        row("🔧  Langkah pemasangan (Wireless debugging, izin)  ›") { bukaLangkahPemasangan(context) }
        row("🧾  Buat laporan diagnosa (disimpan di folder Download HP)") { onReport() }
        section("Tentang")
        hint("AutoHub versi ${Updater.currentName(context)}. Periksa pembaruan lewat ⋮ di baris atas layar utama.")
    }

    private fun renderTema() {
        title("‹  Tema tampilan") { if (!back()) onKembali() }
        hint("Ketuk salah satu. Layar mobil dan HP ikut berubah bersama.")
        val pilihan = Tema.terpilih(context)
        val kolom = if (resources.displayMetrics.run { widthPixels > heightPixels }) 4 else 2
        Tema.PILIHAN.chunked(kolom).forEach { baris ->
            val r = LinearLayout(context)
            baris.forEach { (id, nama) ->
                val on = id == pilihan
                r.addView(LinearLayout(context).apply {
                    orientation = VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(6))
                    background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(if (on) 0xFF2D6BE0.toInt() else 0xFF1E2731.toInt()) }
                    setOnClickListener { Tema.pilih(context, id); render() }
                    addView(ContohTema(context, id), LayoutParams(-1, dp(if (kolom == 4) 130 else 100)))
                    addView(TextView(context).apply {
                        text = if (on) "✓ $nama" else nama; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                    }, LayoutParams(-1, dp(36)))
                }, LayoutParams(0, -2, 1f).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
            }
            for (i in baris.size until kolom) r.addView(android.view.View(context), LayoutParams(0, 1, 1f).apply { setMargins(dp(5), 0, dp(5), 0) })
            body.addView(r)
        }
        if (HomeTheme.style(context) == HomeTheme.STYLE_DINAMIS) {
            section("Cuaca dan kualitas udara")
            choices(listOf("on" to "⛅ Tampilkan", "off" to "Tanpa cuaca"), if (Cuaca.aktif(context)) "on" else "off") {
                Cuaca.setAktif(context, it == "on"); render()
            }
            hint("Data dari Open-Meteo.com. AutoHub mengirim perkiraan lokasi (dibulatkan ±11 km) ke layanan itu, tanpa akun.")
        }
        section("Siang dan malam")
        choices(listOf(HomeTheme.AUTO to "🌗 Otomatis siang/malam", HomeTheme.LIGHT to "☀️ Selalu terang", HomeTheme.DARK to "🌙 Selalu gelap"),
            HomeTheme.mode(context)) { HomeTheme.prefs(context).edit().putString("theme", it).apply(); render() }
        section("Wallpaper (Tablet saat siang; Dinamis bila Selalu terang)")
        choices(HomeTheme.WALLS.keys.map { it to it.replaceFirstChar { c -> c.uppercase() } } + ("galeri" to "🖼 Dari Galeri…"),
            HomeTheme.wallpaper(context)) {
            if (it == "galeri") onPickWallpaper() else { HomeTheme.prefs(context).edit().putString("wall", it).apply(); render() }
        }
        section("Bentuk ikon")
        choices(listOf("kotak" to "▢ Kotak", "bulat" to "◯ Bulat"), if (HomeTheme.roundIcons(context)) "bulat" else "kotak") {
            HomeTheme.prefs(context).edit().putBoolean("round", it == "bulat").apply(); render()
        }
    }

    /** Kunci hanya diisi di HP: terlalu panjang untuk diketik di layar mobil. */
    private fun aturGemini() {
        if (diMobil) { android.widget.Toast.makeText(context.applicationContext, "Buka AutoHub di HP, Setelan, Asisten suara", android.widget.Toast.LENGTH_LONG).show(); return }
        val isian = android.widget.EditText(context).apply {
            hint = "Tempel kunci di sini"; isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val kotak = android.widget.FrameLayout(context).apply { setPadding(dp(24), dp(8), dp(24), 0); addView(isian) }
        val b = android.app.AlertDialog.Builder(context).setTitle("Gemini gratis")
            .setMessage("1. Ketuk Ambil kunci, masuk dengan akun Google.\n2. Ketuk Create API key, lalu salin.\n3. Kembali ke sini, tempel, ketuk Simpan.")
            .setView(kotak)
            .setPositiveButton("Simpan") { _, _ ->
                val k = isian.text.toString().trim()
                if (k.isNotEmpty()) { if (!SetelanAsisten.simpanKunci(context, k)) android.widget.Toast.makeText(context, "Kunci tidak bisa disimpan di HP ini", android.widget.Toast.LENGTH_LONG).show(); render(); if (k.isNotEmpty()) ujiKunci() }
            }
            .setNeutralButton("Ambil kunci") { _, _ ->
                try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/apikey")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {}
            }
        if (SetelanAsisten.adaKunci(context)) b.setNegativeButton("Hapus kunci") { _, _ -> SetelanAsisten.simpanKunci(context, null); render() }
        else b.setNegativeButton("Batal", null)
        b.show()
    }

    private fun roti(s: String) = android.widget.Toast.makeText(context.applicationContext, s, android.widget.Toast.LENGTH_LONG).show()

    /** true = mikrofon sudah boleh dipakai. */
    private fun mintaMikrofon(): Boolean {
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) return true
        var c: Context? = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        (c as? android.app.Activity)?.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 77) ?: roti("Izinkan mikrofon untuk AutoHub di HP")
        return false
    }

    private fun namaBaru(s: String) {
        roti("Mempelajari nama “$s”…")
        Panggilan.ganti(context, s) { pesan, ok -> roti(pesan); Balasan.nada(context, if (ok) Balasan.Nada.BERHASIL else Balasan.Nada.GAGAL); render() }
    }

    private fun ketikNama() {
        if (diMobil) { roti("Di mobil, pakai Ganti nama dengan suara. Mengetik nama tersedia di HP"); return }
        val isian = android.widget.EditText(context).apply { setText(Panggilan.nama(context)); isSingleLine = true; setSelection(text.length) }
        val kotak = android.widget.FrameLayout(context).apply { setPadding(dp(24), dp(8), dp(24), 0); addView(isian) }
        android.app.AlertDialog.Builder(context).setTitle("Nama panggilan").setMessage("Dua atau tiga kata, minimal tiga suku kata. Contoh: hai auto, halo mobil.")
            .setView(kotak).setPositiveButton("Simpan") { _, _ -> namaBaru(isian.text.toString()) }.setNegativeButton("Batal", null).show()
    }

    private fun ucapNama() {
        if (!mintaMikrofon()) return
        roti("Ucapkan nama barunya setelah bunyi “ting”")
        Ucapkan.dengar(context, object : Ucapkan.Hasil {
            override fun selesai(teks: String) { namaBaru(teks) }
            override fun gagal(pesan: String) { roti(pesan) }
        })
    }

    private fun latihNama() {
        if (!mintaMikrofon()) return
        Panggilan.latih(context, { i -> roti("$i dari 3: ucapkan “${Panggilan.namaTampil(context)}” setelah bunyi “ting”") }) { pesan, ok ->
            roti(pesan); Balasan.nada(context, if (ok) Balasan.Nada.BERHASIL else Balasan.Nada.GAGAL)
        }
    }

    private fun ujiKunci() {
        val app = context.applicationContext
        Thread {
            val hasil = try { AsistenAi(SetelanAsisten.kunci(app) ?: "").tanya("nyalakan ac", emptyList()); "Gemini siap dipakai" } catch (e: Exception) { (e as? AsistenAi.Gagal)?.message ?: "Gemini gagal dihubungi" }
            post { android.widget.Toast.makeText(app, hasil, android.widget.Toast.LENGTH_LONG).show() }
        }.start()
    }

    private fun renderIcons() {
        title("‹  Atur layar utama") { back() }
        hint("Ketuk ▲ ▼ untuk memindah, ketuk nama untuk menampilkan atau menyembunyikan.")
        val all = allApps()
        val hidden = HomeLayout.hidden(context)
        HomeLayout.arrange(context, all).forEach { a ->
            val r = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
            val shown = a.id !in hidden
            r.addView(TextView(context).apply {
                text = "${if (shown) "✅" else "⬜"}  ${a.glyph}  ${a.label}"; textSize = 19f
                setTextColor(if (shown) Color.WHITE else Color.GRAY); setPadding(dp(16), dp(14), dp(16), dp(14))
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF1E2731.toInt()) }
                setOnClickListener { HomeLayout.toggle(context, a.id); render() }
            }, LayoutParams(0, -2, 1f))
            r.addView(small("▲") { HomeLayout.move(context, all, a.id, -1); render() })
            r.addView(small("▼") { HomeLayout.move(context, all, a.id, 1); render() })
            body.addView(r)
        }
    }

    private fun title(s: String, click: (() -> Unit)? = null) = body.addView(TextView(context).apply {
        text = s; textSize = 26f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); setPadding(0, dp(12), 0, dp(8))
        click?.let { c -> setOnClickListener { c() } }
    })

    private fun section(s: String) = body.addView(TextView(context).apply {
        text = s; textSize = 15f; setTextColor(0xFF8FB8FF.toInt()); setPadding(dp(4), dp(18), 0, dp(6))
    })

    private fun hint(s: String) = body.addView(TextView(context).apply { text = s; textSize = 15f; setTextColor(Color.LTGRAY); setPadding(0, 0, 0, dp(10)) })

    private fun row(s: String, click: () -> Unit) = body.addView(TextView(context).apply {
        text = s; textSize = 19f; setTextColor(Color.WHITE); setPadding(dp(18), dp(16), dp(18), dp(16))
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFF1E2731.toInt()) }
        setOnClickListener { click() }
    }, LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

    private fun choices(opts: List<Pair<String, String>>, current: String, pick: (String) -> Unit) {
        val wrap = android.widget.HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val r = LinearLayout(context)
        opts.forEach { (key, label) ->
            val on = key == current
            r.addView(TextView(context).apply {
                text = label; textSize = 18f; setTextColor(Color.WHITE)
                setPadding(dp(20), dp(14), dp(20), dp(14))
                background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(if (on) 0xFF2D6BE0.toInt() else 0xFF2B3440.toInt()) }
                setOnClickListener { pick(key) }
            }, LayoutParams(-2, -2).apply { rightMargin = dp(10) })
        }
        wrap.addView(r)
        body.addView(wrap)
    }

    private fun small(s: String, click: () -> Unit) = TextView(context).apply {
        text = s; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF2B3440.toInt()) }
        setOnClickListener { click() }
        layoutParams = LayoutParams(dp(60), dp(56)).apply { leftMargin = dp(8) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
