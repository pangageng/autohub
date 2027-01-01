package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.widget.FrameLayout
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
    private val channels = daftar(context)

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
        val tepi = Tema.palet(context).tepi
        val kolom = if (resources.displayMetrics.run { widthPixels > heightPixels }) 4 else 2
        urut(channels).chunked(kolom).forEach { baris ->
            val r = LinearLayout(context).apply { setPadding(dp(10), 0, dp(10), 0) }
            baris.forEach { c -> r.addView(kartu(c, tepi), LayoutParams(0, dp(124), 1f).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) }) }
            for (i in baris.size until kolom) r.addView(android.view.View(context), LayoutParams(0, 1, 1f).apply { setMargins(dp(5), 0, dp(5), 0) })
            rows.addView(r)
        }
    }

    private fun kartu(c: Channel, tepi: IntArray) = FrameLayout(context).apply {
        val w = warna(c)
        background = KotakCahaya(intArrayOf(WarnaIkon.gelap(w, 0.5f), WarnaIkon.gelap(w, 0.22f)), tepi, dp(18).toFloat(), dp(1) * 1.5f)
        setOnClickListener { onOpen(c.url) }
        addView(LinearLayout(context).apply {
            orientation = VERTICAL; gravity = Gravity.CENTER; setPadding(dp(10), dp(20), dp(10), dp(6))
            addView(TextView(context).apply {
                text = c.name; textSize = 22f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(TextView(context).apply { text = access(c.url); textSize = 13f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER; maxLines = 1 })
        }, FrameLayout.LayoutParams(-1, -1))
        addView(TextView(context).apply {
            text = if (c.fav) "★" else "☆"; textSize = 22f; setTextColor(0xFFFFC83D.toInt()); gravity = Gravity.CENTER
            contentDescription = "Favorit ${c.name}"
            setOnClickListener { c.fav = !c.fav; save(); render() }
        }, FrameLayout.LayoutParams(dp(52), dp(48), Gravity.TOP or Gravity.END))
        if (c.custom) addView(TextView(context).apply {
            text = "✕"; textSize = 18f; setTextColor(0xFFFF9999.toInt()); gravity = Gravity.CENTER; contentDescription = "Hapus ${c.name}"
            setOnClickListener { channels.remove(c); save(); render() }
        }, FrameLayout.LayoutParams(dp(52), dp(48), Gravity.TOP or Gravity.START))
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
        // Alamat siaran resmi, dicek 1 Jan 2027 (detik.com/inet: cara nonton TV tanpa aplikasi; situs stasiunnya sendiri)
        val DEFAULTS = listOf(
            Channel("RCTI", "https://www.rctiplus.com/tv/rcti", false, false),
            Channel("MNCTV", "https://www.rctiplus.com/tv/mnctv", false, false),
            Channel("GTV", "https://www.rctiplus.com/tv/gtv", false, false),
            Channel("iNews", "https://www.rctiplus.com/tv/inews", false, false),
            Channel("SCTV", "https://www.vidio.com/live/204-sctv", false, false),
            Channel("Indosiar", "https://www.vidio.com/live/205-indosiar", false, false),
            Channel("Moji", "https://www.vidio.com/live/206-moji", false, false),
            Channel("Trans TV", "https://www.transtv.co.id/live", false, false),
            Channel("Trans7", "https://www.transtv.co.id/live/trans7", false, false),
            Channel("Metro TV", "https://www.youtube.com/@metrotvnews/streams", false, false),
            Channel("tvOne", "https://www.youtube.com/@tvOneNews/streams", false, false),
            Channel("Kompas TV", "https://www.youtube.com/@kompastv/streams", false, false),
            Channel("CNN Indonesia", "https://www.transtv.co.id/live/cnn", false, false),
            Channel("CNBC Indonesia", "https://www.transtv.co.id/live/cnbc", false, false),
            Channel("TVRI", "https://klik.tvri.go.id/detailchannel/TVRI_CH_00", false, false),
            Channel("Semua channel di Vidio", "https://www.vidio.com/live", false, false),
        )

        /** Saluran tersimpan; saluran bawaan yang baru ditambahkan di versi ini ikut muncul. */
        fun daftar(c: Context): MutableList<Channel> {
            val raw = c.getSharedPreferences("tv", Context.MODE_PRIVATE).getString("list", null)
            val simpan = try {
                raw?.let { JSONArray(it) }?.let { a -> List(a.length()) { i -> a.getJSONObject(i).let { Channel(it.getString("n"), it.getString("u"), it.optBoolean("f"), it.optBoolean("c")) } } }
            } catch (_: Throwable) { null } ?: emptyList()
            return (simpan + DEFAULTS.filter { d -> simpan.none { it.url == d.url } }.map { it.copy() }).toMutableList()
        }

        /** Favorit dulu; "Semua channel" selalu terakhir. */
        fun urut(l: List<Channel>) = l.sortedWith(compareBy({ !it.fav }, { it.url.endsWith("vidio.com/live") }))

        private val WARNA = intArrayOf(0xFF2E6BE6.toInt(), 0xFFE0453A.toInt(), 0xFF1FA67A.toInt(), 0xFFE08A1E.toInt(), 0xFF8A4BE0.toInt(), 0xFF1E9CC4.toInt(), 0xFFD0407F.toInt())
        fun warna(c: Channel) = WARNA[Math.floorMod(c.name.hashCode(), WARNA.size)]

        /** Langsung tonton atau perlu masuk akun dulu. */
        fun access(url: String) = when {
            "vidio.com" in url -> "Perlu akun Vidio"
            DEFAULTS.any { it.url == url } -> "Gratis"
            else -> ""
        }
    }
}

/** Daftar saluran di sisi kiri saat menonton TV: satu ketukan langsung pindah, gambar tetap terlihat di kanan. */
@SuppressLint("ViewConstructor")
class LaciSaluran(context: Context, private val onPilih: (TvPanel.Channel) -> Unit) : FrameLayout(context) {
    private val laci = ScrollView(context).apply { visibility = GONE; isFillViewport = true; isVerticalScrollBarEnabled = false }
    private val tombol = TextView(context)
    private var sekarang = ""
    private val tutup = Runnable { laci.visibility = GONE; tombol.visibility = VISIBLE }

    init {
        tombol.apply {
            text = "📺\nSaluran"; textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadii = floatArrayOf(0f, 0f, dp(14) * 1f, dp(14) * 1f, dp(14) * 1f, dp(14) * 1f, 0f, 0f); setColor(0x80101418.toInt()) }
            setOnClickListener { buka() }
        }
        addView(tombol, LayoutParams(dp(68), dp(76), Gravity.START or Gravity.CENTER_VERTICAL))
        addView(laci, LayoutParams(-1, -1))
    }

    fun pada(url: String) { sekarang = url; if (laci.visibility == VISIBLE) isi() }

    private fun buka() { isi(); laci.visibility = VISIBLE; tombol.visibility = GONE; laci.scrollTo(0, 0); jeda() }
    /** Menutup sendiri setelah 12 detik tidak dipakai. */
    private fun jeda() { removeCallbacks(tutup); postDelayed(tutup, 12_000) }

    override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean { if (laci.visibility == VISIBLE) jeda(); return false }
    override fun onDetachedFromWindow() { removeCallbacks(tutup); super.onDetachedFromWindow() }

    private fun isi() {
        laci.removeAllViews()
        val daftar = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xE6101418.toInt()); setPadding(dp(8), dp(8), dp(8), dp(8)); isClickable = true }
        daftar.addView(TextView(context).apply { text = "📺  Saluran"; textSize = 18f; setTextColor(Color.WHITE); setPadding(dp(8), dp(6), 0, dp(8)) })
        TvPanel.urut(TvPanel.daftar(context)).forEach { c ->
            val ini = c.url == sekarang
            daftar.addView(TextView(context).apply {
                text = (if (ini) "▶  " else "") + (if (c.fav) "★ " else "") + c.name
                textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(8), 0); maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(if (ini) Tema.palet(context).aksen[0] and 0xFFFFFF or 0x66000000 else 0xFF1E2731.toInt()) }
                setOnClickListener { if (!ini) { removeCallbacks(tutup); tutup.run(); onPilih(c) } }
            }, LinearLayout.LayoutParams(-1, dp(54)).apply { bottomMargin = dp(6) })
        }
        // Selebar layar supaya geseran dari tengah layar mobil tetap menggulir daftar; menyentuh bagian kosong menutupnya
        laci.addView(FrameLayout(context).apply { setOnClickListener { removeCallbacks(tutup); tutup.run() }; addView(daftar, LayoutParams(dp(250), -1)) })
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
