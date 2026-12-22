package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** Daftar channel TV (diputar lewat Chrome komputer). Favorit di atas; channel bisa ditambah/dihapus sendiri. */
@SuppressLint("ViewConstructor")
class TvPanel(context: Context, private val onOpen: (String) -> Unit, private val onAdd: () -> Unit) : LinearLayout(context) {
    data class Channel(val name: String, val url: String, var fav: Boolean, val custom: Boolean)

    private val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }
    private val channels = load()

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF101418.toInt())
        val head = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        head.addView(TextView(context).apply { text = "📺  TV  ·  ★ = favorit"; textSize = 20f; setTextColor(Color.WHITE) }, LayoutParams(0, -2, 1f))
        head.addView(chip("+ Tambah channel", 0xFF2D6BE0.toInt()) { onAdd() })
        addView(head)
        addView(ScrollView(context).apply { addView(rows) }, LayoutParams(-1, 0, 1f))
        render()
    }

    fun add(urlOrName: String) {
        var u = urlOrName.trim()
        if (u.isEmpty()) return
        if (!u.startsWith("http")) u = "https://$u"
        val name = Uri.parse(u).host?.removePrefix("www.") ?: u
        channels.add(0, Channel(name, u, fav = true, custom = true))
        save(); render()
    }

    private fun render() {
        rows.removeAllViews()
        channels.sortedByDescending { it.fav }.forEach { c ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(4), dp(12), dp(4))
            }
            row.addView(TextView(context).apply {
                text = if (c.fav) "★" else "☆"; textSize = 26f; setTextColor(0xFFFFC83D.toInt()); gravity = Gravity.CENTER
                setOnClickListener { c.fav = !c.fav; save(); render() }
            }, LayoutParams(dp(56), dp(56)))
            row.addView(TextView(context).apply {
                text = c.name + access(c.url); textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(16), 0)
                background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0xFF1E2731.toInt()) }
                setOnClickListener { onOpen(c.url) }
            }, LayoutParams(0, dp(56), 1f))
            if (c.custom) row.addView(TextView(context).apply {
                text = "✕"; textSize = 22f; setTextColor(0xFFFF7777.toInt()); gravity = Gravity.CENTER
                setOnClickListener { channels.remove(c); save(); render() }
            }, LayoutParams(dp(56), dp(56)))
            rows.addView(row)
        }
    }

    private fun load(): MutableList<Channel> {
        val raw = prefs.getString("list", null) ?: return DEFAULTS.map { it.copy() }.toMutableList()
        return try {
            val a = JSONArray(raw)
            MutableList(a.length()) { i -> a.getJSONObject(i).let { Channel(it.getString("n"), it.getString("u"), it.optBoolean("f"), it.optBoolean("c")) } }
        } catch (_: Throwable) { DEFAULTS.map { it.copy() }.toMutableList() }
    }

    private fun save() {
        val a = JSONArray()
        channels.forEach { a.put(JSONObject().put("n", it.name).put("u", it.url).put("f", it.fav).put("c", it.custom)) }
        prefs.edit().putString("list", a.toString()).apply()
    }

    private fun chip(label: String, color: Int, click: () -> Unit) = TextView(context).apply {
        text = label; textSize = 16f; setTextColor(Color.WHITE); setPadding(dp(14), dp(8), dp(14), dp(8))
        background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(color) }
        setOnClickListener { click() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        // Alamat siaran resmi, dicek aktif 22 Des 2026
        val DEFAULTS = listOf(
            Channel("RCTI", "https://www.rctiplus.com/tv/rcti", false, false),
            Channel("MNCTV", "https://www.rctiplus.com/tv/mnctv", false, false),
            Channel("GTV", "https://www.rctiplus.com/tv/gtv", false, false),
            Channel("iNews", "https://www.rctiplus.com/tv/inews", false, false),
            Channel("SCTV", "https://www.vidio.com/live/204-sctv", false, false),
            Channel("Indosiar", "https://www.vidio.com/live/205-indosiar", false, false),
            Channel("Moji", "https://www.vidio.com/live/206-moji", false, false),
            Channel("Semua channel di Vidio", "https://www.vidio.com/live", false, false),
        )
    }

    /** Tanda di samping nama: langsung tonton atau perlu masuk akun dulu. */
    private fun access(url: String) = when {
        "rctiplus.com" in url -> "   · Gratis"
        "vidio.com" in url -> "   · Perlu masuk akun Vidio (sebagian berbayar)"
        else -> ""
    }
}
