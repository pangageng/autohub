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
    const val STYLE_TABLET = "tablet"; const val STYLE_AIBOX = "aibox"
    fun style(c: Context) = prefs(c).getString("style", STYLE_TABLET)!!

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
 * Layar utama, dua gaya yang bisa dipilih di ⚙️ Setelan:
 * - Tablet (bawaan): wallpaper penuh, jam dan kartu musik di kiri, ikon di kanan, dok aplikasi terakhir dibuka di bawah.
 * - AI Box: latar gelap, menu samping pintasan cepat (lanjutkan, musik, cari, setelan), kartu jam/musik, panel ikon besar.
 * Tidak ada ikon yang tampil dua kali: dok/menu samping berisi aplikasi terakhir dan pintasan, bukan salinan kisi ikon.
 * Di HP posisi tegak semuanya disusun ke bawah.
 */
@SuppressLint("ViewConstructor")
class HomeScreen(
    context: Context,
    private val apps: List<HomeApp>,
    private val onSearch: () -> Unit,
    private val onMic: () -> Unit,
    private val onSettings: () -> Unit,
    private val nowPlaying: View?,
    private val micReady: Boolean = false,
    private val recent: List<HomeApp> = emptyList(),
    private val onMusic: () -> Unit = {},
) : FrameLayout(context) {
    private val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var banner: View? = null
    private val aiBox = HomeTheme.style(context) == HomeTheme.STYLE_AIBOX
    private val dark = aiBox || HomeTheme.isDark(context)
    private val round = HomeTheme.roundIcons(context)
    private val portrait = resources.displayMetrics.heightPixels > resources.displayMetrics.widthPixels &&
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT

    /** Kartu pemberitahuan (misal pembaruan) di atas isi layar utama. */
    fun setBanner(v: View?) {
        banner?.let { col.removeView(it) }
        banner = v
        v?.let { col.addView(it, 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }) }
    }

    init {
        background = if (aiBox) GradientDrawable().apply { setColor(0xFF0D1117.toInt()) } else HomeTheme.background(context)
        if (!dark && HomeTheme.wallpaper(context) == "galeri") // gelapkan foto sedikit supaya tulisan terbaca
            addView(View(context).apply { setBackgroundColor(0x55000000) }, LayoutParams(-1, -1))
        if (aiBox) buildAiBox() else buildTablet()
    }

    // ---------------- gaya Tablet ----------------

    private fun buildTablet() {
        col.setPadding(dp(28), dp(16), dp(28), dp(12))
        val gearRow = FrameLayout(context)
        gearRow.addView(gear(), LayoutParams(dp(48), dp(48), Gravity.END))
        if (portrait) {
            col.addView(gearRow)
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
            right.addView(gearRow)
            right.addView(grid(4, 76))
            row.addView(right, LinearLayout.LayoutParams(0, -2, 0.60f))
            col.addView(row)
        }
        col.addView(View(context), LinearLayout.LayoutParams(-1, dp(if (recent.isEmpty()) 20 else 110)))
        addView(ScrollView(context).apply { addView(col); isVerticalScrollBarEnabled = false }, LayoutParams(-1, -1))
        if (recent.isNotEmpty()) addView(dock(), LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(14) })
    }

    /** Dok seperti tablet Android: aplikasi yang terakhir dibuka. */
    private fun dock() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(10))
        background = GradientDrawable().apply { cornerRadius = dp(30).toFloat(); setColor(0x40FFFFFF) }
        recent.take(5).forEach { a -> addView(icon(a, 56), LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginStart = dp(8); marginEnd = dp(8) }) }
    }

    // ---------------- gaya AI Box ----------------

    private fun buildAiBox() {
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
        railBtn("⚙️", "Setelan") { onSettings() }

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
            addView(root, LayoutParams(-1, -1))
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
            addView(root, LayoutParams(-1, -1))
        }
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

    private fun gear() = TextView(context).apply {
        text = "⚙️"; textSize = 22f; gravity = Gravity.CENTER
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
        setOnClickListener { onSettings() }
    }

    private fun searchPill() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(8), 0)
        background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(if (dark) 0xFF1E2731.toInt() else 0x2EFFFFFF) }
        setOnClickListener { onSearch() }
        addView(TextView(context).apply {
            text = "🔍   Cari aplikasi, lagu, video, situs…"; textSize = 17f; setTextColor(0xCCFFFFFF.toInt())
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
}
