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

/** Pintasan situs web yang tampil sebagai tombol di menu utama ("Tambah Aplikasi"). */
data class WebApp(val name: String, val url: String, var chrome: Boolean)

object WebApps {
    private const val PREFS = "apps"

    fun load(ctx: Context): MutableList<WebApp> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("list", null) ?: return mutableListOf()
        return try {
            val a = JSONArray(raw)
            MutableList(a.length()) { i -> a.getJSONObject(i).let { WebApp(it.getString("n"), it.getString("u"), it.optBoolean("c", true)) } }
        } catch (_: Throwable) { mutableListOf() }
    }

    fun save(ctx: Context, list: List<WebApp>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("n", it.name).put("u", it.url).put("c", it.chrome)) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("list", a.toString()).apply()
    }

    fun fromInput(s: String): WebApp? {
        var u = s.trim()
        if (u.isEmpty()) return null
        if (!u.contains('.')) u = "$u.com"
        if (!u.startsWith("http")) u = "https://$u"
        val host = Uri.parse(u).host?.removePrefix("www.") ?: return null
        val name = host.substringBefore('.').replaceFirstChar { it.uppercase() }
        return WebApp(name, u, chrome = true)
    }

    // Saran sekali ketuk. Semua dibuka di Chrome komputer (DRM dan sentuhan sudah terbukti di sana).
    val SUGGESTIONS = listOf(
        WebApp("Poki (game)", "https://poki.com/id", true),
        WebApp("Spotify", "https://open.spotify.com", true),
        WebApp("YouTube Music", "https://music.youtube.com", true),
        WebApp("Vidio", "https://www.vidio.com", true),
        WebApp("Prime Video", "https://www.primevideo.com", true),
        WebApp("Disney+ Hotstar", "https://www.hotstar.com/id", true),
        WebApp("Viu", "https://www.viu.com", true),
        WebApp("WeTV", "https://wetv.vip", true),
        WebApp("Google Maps", "https://www.google.com/maps", true),
    )
}

@SuppressLint("ViewConstructor")
class AppsPanel(
    context: Context,
    private val onAddTyped: () -> Unit,
    private val onChanged: () -> Unit,
) : LinearLayout(context) {
    private val apps = WebApps.load(context)
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF101418.toInt())
        val head = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        head.addView(TextView(context).apply { text = "➕  Tambah Aplikasi"; textSize = 20f; setTextColor(Color.WHITE) }, LayoutParams(0, -2, 1f))
        head.addView(chip("⌨ Ketik alamat situs", 0xFF2D6BE0.toInt()) { onAddTyped() })
        addView(head)
        addView(ScrollView(context).apply { addView(rows) }, LayoutParams(-1, 0, 1f))
        render()
    }

    fun add(input: String) {
        val a = WebApps.fromInput(input) ?: return
        addApp(a)
    }

    private fun addApp(a: WebApp) {
        if (apps.any { it.url == a.url }) return
        apps.add(a.copy()); WebApps.save(context, apps); onChanged(); render()
    }

    private fun render() {
        rows.removeAllViews()
        rows.addView(label(if (apps.isEmpty()) "Belum ada. Pilih dari saran di bawah, atau ketik alamat situs." else "Di menu utama (ketuk ✕ untuk hapus, ketuk mesin untuk ganti):"))
        apps.forEach { a ->
            val row = row()
            row.addView(TextView(context).apply {
                text = "${a.name}\n${Uri.parse(a.url).host?.removePrefix("www.")}"
                textSize = 17f; setTextColor(Color.WHITE); setPadding(dp(16), 0, dp(16), 0); gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0xFF1E2731.toInt()) }
            }, LayoutParams(0, dp(64), 1f))
            row.addView(chip(if (a.chrome) "🖥 Chrome komputer" else "🌐 Browser ringan", 0xFF3A4656.toInt()) {
                a.chrome = !a.chrome; WebApps.save(context, apps); render()
            }, LayoutParams(-2, -2).apply { leftMargin = dp(8) })
            row.addView(TextView(context).apply {
                text = "✕"; textSize = 22f; setTextColor(0xFFFF7777.toInt()); gravity = Gravity.CENTER
                setOnClickListener { apps.remove(a); WebApps.save(context, apps); onChanged(); render() }
            }, LayoutParams(dp(56), dp(56)))
            rows.addView(row)
        }
        val rest = WebApps.SUGGESTIONS.filter { s -> apps.none { it.url == s.url } }
        if (rest.isNotEmpty()) {
            rows.addView(label("Saran (ketuk untuk menambahkan):"))
            val grid = android.widget.GridLayout(context).apply { columnCount = 3; setPadding(dp(8), 0, dp(8), dp(8)) }
            rest.forEach { s ->
                grid.addView(TextView(context).apply {
                    text = "+ ${s.name}"; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                    background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF24313D.toInt()) }
                    setOnClickListener { addApp(s) }
                }, android.widget.GridLayout.LayoutParams(
                    android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f),
                    android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)
                ).apply { width = 0; height = dp(60); setMargins(dp(6), dp(6), dp(6), dp(6)) })
            }
            rows.addView(grid)
        }
    }

    private fun row() = LinearLayout(context).apply {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(4))
    }

    private fun label(s: String) = TextView(context).apply {
        text = s; textSize = 15f; setTextColor(Color.LTGRAY); setPadding(dp(16), dp(10), dp(16), dp(4))
    }

    private fun chip(label: String, color: Int, click: () -> Unit) = TextView(context).apply {
        text = label; textSize = 16f; setTextColor(Color.WHITE); setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(color) }
        setOnClickListener { click() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
