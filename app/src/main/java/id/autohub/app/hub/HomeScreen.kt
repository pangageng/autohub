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
class HomeApp(val id: String, val label: String, val glyph: String, val c1: Int, val c2: Int, val glyphColor: Int = Color.WHITE, val action: () -> Unit)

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
 * Layar utama seperti layar HP: jam, satu kolom cari (ketik/suara), ikon besar bernama, pemutar di bawah.
 * Urutan dan ikon yang tampil diatur dari ⚙️ Setelan (layar mobil tidak meneruskan tekan lama).
 */
@SuppressLint("ViewConstructor")
class HomeScreen(
    context: Context,
    apps: List<HomeApp>,
    onSearch: () -> Unit,
    onMic: () -> Unit,
    onSettings: () -> Unit,
    nowPlaying: View?,
    micReady: Boolean = false,
) : FrameLayout(context) {
    private val col = LinearLayout(context)
    private var banner: View? = null

    /** Kartu pemberitahuan (misal pembaruan) di bawah jam, di atas kolom cari. */
    fun setBanner(v: View?) {
        banner?.let { col.removeView(it) }
        banner = v
        v?.let { col.addView(it, 1, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }) }
    }

    init {
        val dark = HomeTheme.isDark(context)
        background = HomeTheme.background(context)
        if (!dark && HomeTheme.wallpaper(context) == "galeri") // gelapkan foto sedikit supaya tulisan terbaca
            addView(View(context).apply { setBackgroundColor(0x55000000) }, LayoutParams(-1, -1))
        col.apply { orientation = LinearLayout.VERTICAL; setPadding(dp(32), dp(14), dp(32), dp(12)) }

        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val clockBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        clockBox.addView(TextClock(context).apply {
            format24Hour = "HH:mm"; format12Hour = "HH:mm"; textSize = 44f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        })
        clockBox.addView(TextClock(context).apply {
            format24Hour = "EEEE, d MMMM"; format12Hour = "EEEE, d MMMM"; textSize = 16f; setTextColor(0xDDFFFFFF.toInt())
        })
        top.addView(clockBox, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(context).apply {
            text = "⚙️"; textSize = 26f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
            setOnClickListener { onSettings() }
        }, LinearLayout.LayoutParams(dp(56), dp(56)))
        col.addView(top)

        val search = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(8), 0)
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(if (dark) 0xFF1E2731.toInt() else 0x2EFFFFFF) }
            setOnClickListener { onSearch() }
        }
        search.addView(TextView(context).apply {
            text = "🔍   Cari aplikasi, lagu, video, situs…"; textSize = 18f; setTextColor(0xCCFFFFFF.toInt())
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (micReady) search.addView(TextView(context).apply {
            text = "🎤"; textSize = 20f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x40FFFFFF) }
            setOnClickListener { onMic() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        col.addView(search, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(14) })

        val round = HomeTheme.roundIcons(context)
        val grid = GridLayout(context).apply { columnCount = 6; setPadding(0, dp(18), 0, dp(90)) }
        apps.forEach { a ->
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { a.action() }
            }
            cell.addView(TextView(context).apply {
                text = a.glyph; textSize = 34f; gravity = Gravity.CENTER; setTextColor(a.glyphColor); typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(a.c1, a.c2)).apply {
                    if (round) shape = GradientDrawable.OVAL else cornerRadius = dp(22).toFloat()
                }
                elevation = dp(4).toFloat()
            }, LinearLayout.LayoutParams(dp(80), dp(80)))
            cell.addView(TextView(context).apply {
                text = a.label; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
                setPadding(dp(4), dp(6), dp(4), 0)
            }, LinearLayout.LayoutParams(-1, -2))
            grid.addView(cell, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
        }
        col.addView(grid)
        addView(ScrollView(context).apply { addView(col); isVerticalScrollBarEnabled = false }, LayoutParams(-1, -1))
        nowPlaying?.let { addView(it, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(14) }) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
