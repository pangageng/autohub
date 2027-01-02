package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import java.io.File

/** Satu ikon di layar utama. */
class HomeApp(val id: String, val label: String, val glyph: String, val c1: Int, val c2: Int, val glyphColor: Int = Color.WHITE,
              /** Ikon asli (aplikasi HP atau ikon resmi situs); bila tidak ada, dipakai huruf/emoji di atas warna. */
              val image: android.graphics.drawable.Drawable? = null, val action: () -> Unit)

/** Tema layar utama: disimpan di prefs "home", bisa diubah dari layar mobil lewat ⚙️ Setelan. */
object HomeTheme {
    const val AUTO = "auto"; const val LIGHT = "terang"; const val DARK = "gelap"
    fun prefs(c: Context) = c.getSharedPreferences("home", Context.MODE_PRIVATE)
    fun mode(c: Context) = prefs(c).getString("theme", AUTO)!!
    fun isDark(c: Context): Boolean = when (mode(c)) {
        DARK -> true; LIGHT -> false
        else -> java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY).let { it < 6 || it >= 18 }
    }
    fun roundIcons(c: Context) = prefs(c).getBoolean("round", false)
    const val STYLE_DINAMIS = "dinamis"; const val STYLE_TABLET = "tablet"; const val STYLE_AIBOX = "aibox"
    /** Kunci "gaya" (dulu "style"): semua orang mendapat gaya Dinamis lebih dulu, lalu bisa memilih gaya lama di Setelan. */
    fun style(c: Context) = prefs(c).getString("gaya", STYLE_DINAMIS)!!

    /** Aplikasi yang terakhir dibuka dari layar utama (untuk dok/pintasan "lanjutkan"). */
    fun recentIds(c: Context): List<String> = prefs(c).getString("recent", "")!!.split('\n').filter { it.isNotBlank() }
    fun markOpened(c: Context, id: String) {
        if (id == "add") return
        val l = (listOf(id) + recentIds(c).filter { it != id }).take(6)
        prefs(c).edit().putString("recent", l.joinToString("\n")).apply()
    }
    fun wallpaper(c: Context) = prefs(c).getString("wall", "senja")!!
    fun customWallFile(c: Context) = File(c.filesDir, "wallpaper.jpg")

    val WALLS = linkedMapOf(
        "senja" to intArrayOf(0xFF1D2B44.toInt(), 0xFF3B2A4F.toInt(), 0xFFC0605A.toInt()),
        "laut" to intArrayOf(0xFF0F2027.toInt(), 0xFF203A43.toInt(), 0xFF2C7A8C.toInt()),
        "hutan" to intArrayOf(0xFF13251B.toInt(), 0xFF1E3D2B.toInt(), 0xFF4F7D45.toInt()),
        "ungu" to intArrayOf(0xFF1A1033.toInt(), 0xFF3A1C5C.toInt(), 0xFF7A3E9D.toInt()),
        "grafit" to intArrayOf(0xFF1B1F24.toInt(), 0xFF2A3038.toInt(), 0xFF444C57.toInt()),
    )

    fun background(c: Context): Drawable {
        if (isDark(c)) return GradientDrawable().apply { setColor(0xFF101418.toInt()) }
        val w = wallpaper(c)
        if (w == "galeri") {
            val f = customWallFile(c)
            if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { bmp ->
                return BitmapDrawable(c.resources, bmp).apply { alpha = 255 }
            }
        }
        val cols = WALLS[w] ?: WALLS.values.first()
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, cols)
    }
}

/**
 * Layar utama, tiga gaya yang bisa dipilih di ⚙️ Setelan:
 * - Dinamis (bawaan): spedometer dan perjalanan, cuaca dan kualitas udara, kotak aplikasi berwarna sesuai ikonnya.
 * - Tablet: wallpaper penuh, jam dan kartu musik di kiri, ikon di kanan, dok aplikasi terakhir dibuka di bawah.
 * - AI Box: latar gelap, menu samping pintasan cepat (lanjutkan, musik, cari, setelan), kartu jam/musik, panel ikon besar.
 * Tidak ada ikon yang tampil dua kali: dok/menu samping berisi aplikasi terakhir dan pintasan, bukan salinan kisi ikon.
 * Di HP posisi tegak semuanya disusun ke bawah.
 */
@SuppressLint("ViewConstructor")
class HomeScreen(
    context: Context,
    private val apps: List<HomeApp>,
    /** Arah dari ukuran tampilan sebenarnya (layar mobil bisa berputar sebelum displayMetrics ikut berubah). */
    private val tegak: Boolean? = null,
    private val onSearch: () -> Unit,
    private val onMic: () -> Unit,
    private val onSettings: () -> Unit,
    private val nowPlaying: View?,
    private val micReady: Boolean = false,
    private val recent: List<HomeApp> = emptyList(),
    private val onMusic: () -> Unit = {},
    private val onAddApp: () -> Unit = {},
    private val onCheckUpdate: () -> Unit = {},
    private val diMobil: Boolean = false,
    private val onMobil: () -> Unit = {},
    private val onTema: () -> Unit = {},
) : FrameLayout(context) {
    private val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    /** Pemberitahuan: tampil sebagai chip kecil di baris atas; diketuk baru terbuka kartu lengkapnya di atas layar. */
    private val notices = LinkedHashMap<String, Pair<String, View>>()
    private val chips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val overlay = FrameLayout(context).apply { visibility = View.GONE }
    private val statusText = TextView(context)
    // Dipakai saat layar disusun di init, jadi harus dibuat sebelum itu
    private val cuacaBaris by lazy {
        TextView(context).apply {
            textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; maxLines = 1; setPadding(dp(14), 0, dp(14), 0)
            background = GradientDrawable().apply { cornerRadius = dp(15).toFloat(); setColor(0x33000000); setStroke(dp(1), 0x40FFFFFF) }
        }
    }
    private val udaraNilai = TextView(context)
    private val udaraKet = TextView(context)
    private val hujanNilai = TextView(context)
    private val hujanKet = TextView(context)
    private val cuacaBaru: () -> Unit = { tampilkanCuaca() }
    private val aiBox = HomeTheme.style(context) == HomeTheme.STYLE_AIBOX
    private val dinamis = HomeTheme.style(context) == HomeTheme.STYLE_DINAMIS
    private val dark = aiBox || HomeTheme.isDark(context)
    private val round = HomeTheme.roundIcons(context)
    private val portrait = tegak ?: (resources.displayMetrics.heightPixels > resources.displayMetrics.widthPixels &&
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT)

    /**
     * Pemberitahuan (pembaruan, aplikasi baru). Isi layar utama tidak bergeser: hanya muncul chip kecil di baris atas.
     * v = null menghapusnya. open = langsung tampilkan kartunya (misal saat sedang memasang).
     */
    fun setNotice(key: String, label: String, v: View?, open: Boolean = false) {
        val old = notices.remove(key)
        if (old != null && overlayKey == key) closeOverlay()
        if (v != null) notices[key] = label to v
        renderChips()
        if (v != null && open) openNotice(key)
    }

    fun closeNotice(key: String) = setNotice(key, "", null)

    private var overlayKey: String? = null
    private fun openNotice(key: String) {
        val (_, v) = notices[key] ?: return
        showOverlay(v); overlayKey = key
    }

    private fun showOverlay(v: View) {
        overlay.removeAllViews()
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        overlay.addView(View(context).apply { setBackgroundColor(0x66000000); setOnClickListener { closeOverlay() } }, LayoutParams(-1, -1))
        val w = minOf(resources.displayMetrics.widthPixels - dp(24), dp(560))
        overlay.addView(v, LayoutParams(w, -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(BAR_DP + 6); rightMargin = dp(12) })
        overlay.visibility = View.VISIBLE; overlay.bringToFront()
    }

    private fun closeOverlay() { overlay.visibility = View.GONE; overlay.removeAllViews(); overlayKey = null }

    private fun renderChips() {
        chips.removeAllViews()
        notices.forEach { (key, n) ->
            chips.addView(TextView(context).apply {
                text = n.first; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0); maxLines = 1
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFF2F80ED.toInt()) }
                setOnClickListener { if (overlayKey == key) closeOverlay() else openNotice(key) }
            }, LinearLayout.LayoutParams(-2, dp(28)).apply { marginEnd = dp(6) })
        }
    }

    /** Baris tipis di atas: keadaan HP (jaringan, baterai), pemberitahuan, dan ⋮ untuk menu lainnya termasuk Setelan. */
    private fun topBar(): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), 0, dp(4), 0)
        if (aiBox) setBackgroundColor(0xFF151B23.toInt())
        statusText.apply { textSize = 13f; setTextColor(0xDDFFFFFF.toInt()); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        if (dinamis) {
            addView(jamBaris(), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(16) })
            if (!portrait && Cuaca.aktif(context)) addView(cuacaBaris, LinearLayout.LayoutParams(-2, dp(30)).apply { marginEnd = dp(16) })
        }
        addView(statusText, LinearLayout.LayoutParams(0, -2, 1f))
        addView(chips, LinearLayout.LayoutParams(-2, -1))
        addView(TextView(context).apply {
            text = "⋮"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setOnClickListener { showMenu() }
        }, LinearLayout.LayoutParams(dp(48), -1))
    }

    private fun showMenu() {
        val m = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(6))
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xF2222B36.toInt()) }
            elevation = dp(8).toFloat()
        }
        fun item(t: String, act: () -> Unit) = m.addView(TextView(context).apply {
            text = t; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(24), 0)
            setOnClickListener { closeOverlay(); act() }
        }, LinearLayout.LayoutParams(-1, dp(52)))
        item("🎨   Tema tampilan") { onTema() }
        item("⚙️   Setelan") { onSettings() }
        item("⬆️   Periksa pembaruan") { onCheckUpdate() }
        overlay.removeAllViews()
        overlay.addView(View(context).apply { setOnClickListener { closeOverlay() } }, LayoutParams(-1, -1))
        overlay.addView(m, LayoutParams(dp(280), -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(BAR_DP); rightMargin = dp(8) })
        overlay.visibility = View.VISIBLE; overlay.bringToFront(); overlayKey = null
    }

    private val statusTick = object : Runnable {
        override fun run() { statusText.text = phoneStatus(); if (dinamis && isShown) Cuaca.perbarui(context); postDelayed(this, 30_000) }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(statusTick); statusTick.run()
        if (dinamis) { Cuaca.pendengar.add(cuacaBaru); tampilkanCuaca(); post { Cuaca.perbarui(context) } } }
    override fun onDetachedFromWindow() { removeCallbacks(statusTick); Cuaca.pendengar.remove(cuacaBaru); super.onDetachedFromWindow() }

    private fun phoneStatus(): String {
        val net = try {
            val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            when {
                caps == null -> "Tanpa internet"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "Data seluler"
                else -> "Internet"
            }
        } catch (_: Throwable) { "" }
        val bat = try {
            val i = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            val lvl = i?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val sc = i?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            val ch = (i?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            if (lvl >= 0) "HP ${lvl * 100 / sc}%" + (if (ch) " ⚡" else "") +
                (if (dinamis) (i?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0).let { t -> if (t > 0) "  ·  ${t / 10}°C" else "" } else "") else ""
        } catch (_: Throwable) { "" }
        return listOf(net, bat).filter { it.isNotBlank() }.joinToString("  ·  ")
    }

    init {
        background = if (dinamis && HomeTheme.mode(context) != HomeTheme.LIGHT) LatarDinamis(malam = HomeTheme.isDark(context), Tema.palet(context))
            else if (aiBox) GradientDrawable().apply { setColor(0xFF0D1117.toInt()) } else HomeTheme.background(context)
        if (!dark && HomeTheme.wallpaper(context) == "galeri") // gelapkan foto sedikit supaya tulisan terbaca
            addView(View(context).apply { setBackgroundColor(0x55000000) }, LayoutParams(-1, -1))
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        root.addView(topBar(), LinearLayout.LayoutParams(-1, dp(BAR_DP)))
        val body = FrameLayout(context)
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(root, LayoutParams(-1, -1))
        if (dinamis) buildDinamis(body) else if (aiBox) buildAiBox(body) else buildTablet(body)
        addView(overlay, LayoutParams(-1, -1))
    }

    // ---------------- gaya Tablet ----------------

    private fun buildTablet(body: FrameLayout) {
        col.setPadding(dp(28), dp(4), dp(28), dp(12))
        if (portrait) {
            col.addView(clock(56f, 16f))
            col.addView(musicCard(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            col.addView(searchPill(), LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(14) })
            col.addView(grid(4, 64))
        } else {
            val row = LinearLayout(context)
            val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(18), dp(28), 0) }
            left.addView(clock(70f, 18f))
            left.addView(musicCard(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(22) })
            left.addView(searchPill(), LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(16) })
            row.addView(left, LinearLayout.LayoutParams(0, -2, 0.40f))
            val right = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            right.addView(grid(4, 76))
            row.addView(right, LinearLayout.LayoutParams(0, -2, 0.60f))
            col.addView(row)
        }
        // Dok di bawah, tidak menimpa ikon: ikon yang tidak muat digulir di atas dok
        val stack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(ScrollView(context).apply { addView(col); isVerticalScrollBarEnabled = false }, LinearLayout.LayoutParams(-1, 0, 1f))
        if (recent.isNotEmpty()) stack.addView(dock(), LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(6); bottomMargin = dp(12)
        })
        body.addView(stack, LayoutParams(-1, -1))
    }

    /** Dok seperti tablet Android: aplikasi yang terakhir dibuka. */
    private fun dock() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(10))
        background = GradientDrawable().apply { cornerRadius = dp(30).toFloat(); setColor(0x40FFFFFF) }
        recent.take(5).forEach { a -> addView(icon(a, 56), LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginStart = dp(8); marginEnd = dp(8) }) }
    }

    // ---------------- gaya AI Box ----------------

    private fun buildAiBox(body: FrameLayout) {
        val card = { GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0x14FFFFFF) } }
        val rail = LinearLayout(context).apply {
            orientation = if (portrait) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER; setBackgroundColor(0xFF151B23.toInt())
        }
        // Pintasan cepat, bukan salinan ikon aplikasi: lanjutkan yang terakhir, musik, cari, setelan
        val last = recent.firstOrNull()
        fun railBtn(t: String, label: String, act: () -> Unit) = rail.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setOnClickListener { act() }
            addView(TextView(context).apply { text = t; textSize = 26f; gravity = Gravity.CENTER; setTextColor(Color.WHITE) })
            addView(TextView(context).apply { text = label; textSize = 12f; gravity = Gravity.CENTER; setTextColor(0xB3FFFFFF.toInt()); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        }, if (portrait) LinearLayout.LayoutParams(0, -1, 1f) else LinearLayout.LayoutParams(-1, 0, 1f))
        if (last != null) railBtn("⟲", last.label) { last.action() }
        railBtn("🎵", "Musik") { onMusic() }
        railBtn("🔍", "Cari") { onSearch() }

        val clockCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; background = card(); setPadding(dp(24), dp(20), dp(24), dp(20))
            addView(clock(if (portrait) 52f else 64f, 17f))
        }
        val apps = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; background = card(); setPadding(dp(14), dp(10), dp(14), dp(14))
            addView(grid(4, if (portrait) 64 else 82))
        }
        col.setPadding(dp(14), dp(14), dp(14), dp(14))
        if (portrait) {
            col.addView(clockCard)
            col.addView(musicCard(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            col.addView(apps, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            root.addView(ScrollView(context).apply { addView(col); isVerticalScrollBarEnabled = false }, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(rail, LinearLayout.LayoutParams(-1, dp(68)))
            body.addView(root, LayoutParams(-1, -1))
        } else {
            val row = LinearLayout(context)
            val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, dp(14), 0) }
            left.addView(clockCard, LinearLayout.LayoutParams(-1, -2))
            left.addView(musicCard(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            row.addView(left, LinearLayout.LayoutParams(0, -2, 0.36f))
            row.addView(apps, LinearLayout.LayoutParams(0, -2, 0.64f))
            col.addView(row)
            val root = LinearLayout(context)
            root.addView(rail, LinearLayout.LayoutParams(dp(86), -1))
            root.addView(ScrollView(context).apply { addView(col); isVerticalScrollBarEnabled = false }, LinearLayout.LayoutParams(0, -1, 1f))
            body.addView(root, LayoutParams(-1, -1))
        }
    }

    // ---------------- gaya Dinamis ----------------

    private fun tampilkanCuaca() {
        val d = Cuaca.data(context)
        cuacaBaris.visibility = if (d == null) GONE else VISIBLE
        if (d == null) {
            udaraNilai.text = "–"; hujanNilai.text = "–"
            udaraKet.text = ""; hujanKet.text = Cuaca.alasan.ifEmpty { "Memuat cuaca…" }
            udaraKet.setTextColor(0xB3FFFFFF.toInt())
            return
        }
        val (lambang, nama) = Cuaca.sebutan(d.kode)
        cuacaBaris.text = "$lambang ${d.suhu}°  $nama  ·  angin ${d.angin} km/j"
        udaraNilai.text = d.pm25?.toString() ?: "–"
        val (kategori, warna) = d.pm25?.let { Cuaca.udara(it) } ?: ("Belum ada data" to 0xB3FFFFFF.toInt())
        udaraKet.text = if (d.pm25 == null) kategori else "µg/m³ · $kategori"; udaraKet.setTextColor(warna)
        hujanNilai.text = d.hujan?.let { "$it%" } ?: "–"
        // Di HP tegak baris atas tidak muat untuk cuaca, jadi suhunya ikut di sini
        hujanKet.text = if (portrait) "$lambang ${d.suhu}° $nama" else "peluang hujan"
    }

    private fun jamBaris() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(TextClock(context).apply {
            format24Hour = "HH:mm"; format12Hour = "HH:mm"; textSize = 24f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        })
        addView(TextClock(context).apply {
            val f = if (portrait) "EEE, d MMM" else "EEEE, d MMMM"
            format24Hour = f; format12Hour = f; textSize = 14f; setTextColor(0xDDFFFFFF.toInt()); maxLines = 1
            textLocale = java.util.Locale("id", "ID"); setPadding(dp(10), dp(3), 0, 0)
        })
    }

    private fun kotak(isi: IntArray = intArrayOf(0xB3182030.toInt(), 0xB30C111A.toInt()), tepi: IntArray = Tema.palet(context).tepi) =
        KotakCahaya(isi, tepi, dp(18).toFloat(), dp(1) * 1.5f)

    private fun kartuLaju() = FrameLayout(context).apply {
        background = kotak()
        addView(Spedometer(context, diMobil), LayoutParams(-1, -1).apply { setMargins(dp(8), dp(8), dp(8), dp(4)) })
        addView(TextView(context).apply {
            text = "↺"; textSize = 20f; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER
            contentDescription = "Mulai catatan perjalanan dari nol"
            setOnClickListener {
                // Ketukan kedua yang menghapus, supaya catatan tidak hilang karena tersentuh
                if (text == "↺") { text = "Nol?"; textSize = 15f; postDelayed({ text = "↺"; textSize = 20f }, 4000) }
                else { Laju.nolkan(context); text = "↺"; textSize = 20f }
            }
        }, LayoutParams(dp(52), dp(48), Gravity.TOP or Gravity.END))
    }

    private val adaMobil3D get() = PilihanMobil.tampil(context) // bukan nilai tetap: dipakai saat init, sebelum nilai di sini terisi
    private fun kartuMobil() = KartuMobil(context) { onMobil() }.apply { background = kotak() }

    private fun kartuUdara() = LinearLayout(context).apply {
        background = kotak(); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8))
        fun kolom(judul: String, nilai: TextView, ket: TextView) = addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(TextView(context).apply { text = judul; textSize = 14f; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER })
            addView(nilai.apply { textSize = 30f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER })
            addView(ket.apply { textSize = 13f; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER; maxLines = 2 })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        kolom("Udara PM2.5", udaraNilai, udaraKet)
        addView(View(context).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(dp(1), -1).apply { setMargins(0, dp(14), 0, dp(14)) })
        kolom("Hujan", hujanNilai, hujanKet)
    }

    private fun warnaCerah(c: Int) = FloatArray(3).also { Color.colorToHSV(c, it) }.let { it[1] > 0.25f && it[2] > 0.15f }

    /** Satu aplikasi sebagai kotak berwarna sesuai ikonnya. mendatar = ikon di kiri tulisan. */
    private fun kotakAplikasi(a: HomeApp, ikonDp: Int, mendatar: Boolean, kecil: Boolean = false) = LinearLayout(context).apply {
        val dasar = a.image?.let { WarnaIkon.khas(it) } ?: listOf(a.c1, a.glyphColor).firstOrNull { Color.alpha(it) == 255 && warnaCerah(it) } ?: 0xFF4A5568.toInt()
        background = if (kecil) GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(WarnaIkon.gelap(dasar, 0.34f)) }
            else kotak(intArrayOf(WarnaIkon.gelap(dasar, 0.52f), WarnaIkon.gelap(dasar, 0.24f)), intArrayOf(WarnaIkon.gelap(dasar, 1f), 0xB3FFFFFF.toInt(), WarnaIkon.gelap(dasar, 1f)))
        orientation = if (mendatar) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        gravity = Gravity.CENTER; if (kecil) setPadding(dp(4), dp(4), dp(4), dp(4)) else setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener { a.action() }
        addView(icon(a, ikonDp), LinearLayout.LayoutParams(dp(ikonDp), dp(ikonDp)))
        addView(TextView(context).apply {
            text = a.label; textSize = if (kecil) 14f else 17f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
            if (mendatar) setPadding(dp(10), 0, 0, 0) else setPadding(0, dp(if (kecil) 4 else 8), 0, 0)
        }, LinearLayout.LayoutParams(-2, -2))
    }

    private fun buildDinamis(body: FrameLayout) {
        val jarak = dp(10)
        fun baris(tinggi: Int, bobot: Float, isi: List<View>, kolom: Int, lebar: (Int) -> Float = { 1f }) {
            val b = LinearLayout(context).apply { minimumHeight = dp(tinggi) }
            isi.forEachIndexed { i, v -> b.addView(v, LinearLayout.LayoutParams(0, -1, lebar(i)).apply { if (i > 0) marginStart = jarak }) }
            for (i in isi.size until kolom) b.addView(View(context), LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = jarak })
            col.addView(b, if (bobot > 0) LinearLayout.LayoutParams(-1, 0, bobot).apply { bottomMargin = jarak }
                else LinearLayout.LayoutParams(-1, dp(tinggi)).apply { bottomMargin = jarak })
        }
        val cuaca = Cuaca.aktif(context)
        val gulir = ScrollView(context).apply { addView(col, LayoutParams(-1, -2)); isVerticalScrollBarEnabled = false; isFillViewport = true }

        if (portrait) {
            col.setPadding(dp(14), dp(6), dp(14), dp(4))
            baris(210, 0f, listOfNotNull(kartuLaju(), if (cuaca) kartuUdara() else null), 1) { if (it == 0) 1.1f else 1f }
            if (adaMobil3D) baris(190, 0f, listOf(kartuMobil()), 1)
            col.addView(musicCard(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = jarak })
            col.addView(searchPill(), LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = jarak })
            apps.chunked(3).forEach { k -> baris(112, 0f, k.map { kotakAplikasi(it, 52, mendatar = false) }, 3) }
            body.addView(gulir, LayoutParams(-1, -1))
            return
        }

        // Tiga aplikasi pertama besar, empat berikutnya berkelompok, sisanya kotak lebar. Urutannya mengikuti Setelan.
        // Layar pendek (HP mendatar, head unit kecil): ikon diperkecil supaya namanya tidak terpotong
        val pendek = resources.displayMetrics.run { heightPixels / density } < 520
        val besar = apps.take(3); val kelompok = apps.drop(3).take(4); val sisa = apps.drop(7)
        val atas = ArrayList<View>()
        besar.forEach { atas += kotakAplikasi(it, if (pendek) 60 else 72, mendatar = false) }
        if (kelompok.isNotEmpty()) atas += LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; background = kotak(); setPadding(dp(6), dp(6), dp(6), dp(6))
            kelompok.chunked(2).forEach { dua ->
                addView(LinearLayout(context).apply {
                    dua.forEach { a -> addView(kotakAplikasi(a, if (pendek) 30 else 44, mendatar = false, kecil = true), LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
                }, LinearLayout.LayoutParams(-1, 0, 1f))
            }
        }
        baris(200, 2f, atas, atas.size) { if (it == 3) 1.9f else 1f }
        // Satu baris saja: dibagi rata, tanpa ruang kosong di kanan
        sisa.chunked(4).forEach { k -> baris(if (pendek) 64 else 84, 1f, k.map { kotakAplikasi(it, if (pendek) 32 else 48, mendatar = true) }, if (sisa.size <= 4) k.size else 4) }

        val kiri = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // Di layar pendek kartu mobil tidak muat; spedometer yang diketuk membukanya
            val mobil = adaMobil3D && !pendek
            addView(kartuLaju().apply { if (adaMobil3D) setOnClickListener { onMobil() } }, LinearLayout.LayoutParams(-1, 0, 1.7f).apply { bottomMargin = if (cuaca || mobil) jarak else 0 })
            if (mobil) addView(kartuMobil(), LinearLayout.LayoutParams(-1, 0, 1.25f).apply { bottomMargin = if (cuaca) jarak else 0 })
            if (cuaca) addView(kartuUdara(), LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val bawah = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(musicCard(), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = jarak })
            addView(searchPill(), LinearLayout.LayoutParams(0, dp(56), 1f))
        }
        val kanan = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(gulir, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bawah, LinearLayout.LayoutParams(-1, -2))
        }
        body.addView(LinearLayout(context).apply {
            setPadding(dp(14), dp(6), dp(14), dp(12))
            addView(kiri, LinearLayout.LayoutParams(0, -1, 0.26f).apply { marginEnd = jarak })
            addView(kanan, LinearLayout.LayoutParams(0, -1, 0.74f))
        }, LayoutParams(-1, -1))
    }

    // ---------------- bagian bersama ----------------

    private fun clock(big: Float, small: Float) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextClock(context).apply {
            format24Hour = "HH:mm"; format12Hour = "HH:mm"; textSize = big; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        })
        addView(TextClock(context).apply {
            format24Hour = "EEEE, d MMMM"; format12Hour = "EEEE, d MMMM"; textSize = small; setTextColor(0xDDFFFFFF.toInt())
            textLocale = java.util.Locale("id", "ID")
        })
    }

    private fun searchPill() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(8), 0)
        background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(if (dark) 0xFF1E2731.toInt() else 0x2EFFFFFF) }
        setOnClickListener { onSearch() }
        addView(TextView(context).apply {
            text = if (id.autohub.app.asisten.Panggilan.aktif(context)) "🔍   Cari, atau panggil “${id.autohub.app.asisten.Panggilan.namaTampil(context)}”" else "🔍   Cari aplikasi, lagu, video, situs…"; textSize = 17f; setTextColor(0xCCFFFFFF.toInt())
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (micReady) addView(TextView(context).apply {
            text = "🎤"; textSize = 20f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x40FFFFFF) }
            setOnClickListener { onMic() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    /** Kartu musik: pemutar yang sedang/terakhir diputar, atau ajakan membuka Musik. */
    private fun musicCard(): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                if (aiBox) intArrayOf(0xFF3A2A6E.toInt(), 0xFF1D3B6E.toInt()) else intArrayOf(0x40FFFFFF, 0x26FFFFFF)).apply { cornerRadius = dp(22).toFloat() }
        }
        val np = nowPlaying
        if (np != null) { (np.parent as? android.view.ViewGroup)?.removeView(np); np.background = null; np.setPadding(0, 0, 0, 0); box.addView(np) }
        else box.addView(TextView(context).apply {
            text = "🎵  Putar musik dari HP"; textSize = 17f; setTextColor(Color.WHITE); setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { onMusic() }
        })
        return box
    }

    private fun grid(cols: Int, iconDp: Int) = GridLayout(context).apply {
        columnCount = cols; setPadding(0, dp(8), 0, 0)
        apps.forEach { a ->
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { a.action() }
            }
            cell.addView(icon(a, iconDp), LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)))
            cell.addView(TextView(context).apply {
                text = a.label; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
                setPadding(dp(4), dp(6), dp(4), 0)
            }, LinearLayout.LayoutParams(-1, -2))
            addView(cell, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
        }
    }

    private fun icon(a: HomeApp, sizeDp: Int): View = a.image?.let { img ->
        android.widget.ImageView(context).apply {
            setImageDrawable(img)
            // Ikon aplikasi Android sudah berbentuk sendiri; ikon situs diberi alas putih membulat seperti di HP
            val isApp = a.id.startsWith("app:")
            if (!isApp) {
                background = GradientDrawable().apply {
                    setColor(Color.WHITE); if (round) shape = GradientDrawable.OVAL else cornerRadius = dp(sizeDp * 22 / 80).toFloat()
                }
                val pad = dp(sizeDp / 7); setPadding(pad, pad, pad, pad)
                clipToOutline = true; elevation = dp(4).toFloat()
            }
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setOnClickListener { a.action() }
        }
    } ?: TextView(context).apply {
        text = a.glyph; textSize = sizeDp * 0.42f; gravity = Gravity.CENTER; setTextColor(a.glyphColor); typeface = Typeface.DEFAULT_BOLD
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(a.c1, a.c2)).apply {
            if (round) shape = GradientDrawable.OVAL else cornerRadius = dp(sizeDp * 22 / 80).toFloat()
        }
        elevation = dp(4).toFloat()
        setOnClickListener { a.action() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object { private const val BAR_DP = 40 }
}
