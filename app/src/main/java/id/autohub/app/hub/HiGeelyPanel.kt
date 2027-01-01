package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray

/**
 * Contekan perintah suara bawaan mobil (AC, lampu, sunroof, pintu belakang) dan pintasan ke aplikasi Geely.
 * Android Auto tidak memberi aplikasi HP jalan untuk mengendalikan mobil, jadi yang menjalankan perintah adalah
 * mobilnya sendiri; AutoHub hanya menampilkan kalimatnya.
 */
@SuppressLint("ViewConstructor")
class HiGeelyPanel(
    context: Context,
    /** Paket aplikasi Geely di HP, null bila tidak terpasang. */
    geely: String?,
    private val onGeely: (String) -> Unit,
    private val onAdd: () -> Unit,
) : LinearLayout(context) {
    private class Grup(val lambang: String, val nama: String, val ucapan: List<String>, val awas: String? = null)

    private val isi = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(12), 0, dp(12), dp(16)) }
    private val sendiri = HiGeelyUcapan.daftar(context).toMutableList()
    private var kolom = 0

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF101418.toInt())
        val kepala = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(4)) }
        kepala.addView(teks("🚘  Hi Geely", 20f), LayoutParams(0, -2, 1f))
        if (geely != null) kepala.addView(tombol("📱 Aplikasi Geely", 0xFF3A4656.toInt()) { onGeely(geely) }, LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        kepala.addView(tombol("+ Tambah", 0xFF2D6BE0.toInt()) { onAdd() })
        addView(kepala)
        addView(teks("Ucapkan \"Hi Geely\" atau tekan tombol suara di setir, lalu sebutkan:", 18f).apply { setPadding(dp(16), 0, dp(16), dp(6)) })
        addView(ScrollView(context).apply { addView(isi) }, LayoutParams(-1, 0, 1f))
    }

    // Layar mobil bisa berputar sesudah panel dibuat: jumlah kolom mengikuti lebar sebenarnya
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val k = if (w >= dp(700)) 2 else 1
        if (k != kolom) { kolom = k; post { susun() } }
    }

    fun tambah(s: String) {
        if (s.isBlank() || s in sendiri) return
        sendiri += s; simpan()
    }

    private fun simpan() { HiGeelyUcapan.simpan(context, sendiri); susun() }

    private fun susun() {
        isi.removeAllViews()
        GRUP.chunked(kolom.coerceAtLeast(1)).forEach { b ->
            isi.addView(LinearLayout(context).apply {
                b.forEach { g -> addView(kartu(g), LayoutParams(0, -1, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
            })
        }
        if (sendiri.isNotEmpty()) isi.addView(teks("Tambahan Anda", 16f, 0xFF8FB8FF.toInt()).apply { setPadding(dp(8), dp(12), 0, dp(4)) })
        sendiri.toList().forEach { s ->
            isi.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(4), 0)
                addView(teks("“$s”", 20f), LayoutParams(0, -2, 1f))
                addView(teks("🗑", 20f).apply { gravity = Gravity.CENTER; setOnClickListener { sendiri.remove(s); simpan() } }, LayoutParams(dp(64), dp(56)))
            })
        }
        isi.addView(teks("Ini contoh ucapan, kata-katanya boleh berbeda. Yang menjalankan perintah adalah mobil, bukan AutoHub.\nDaftar lengkap di layar mobil: Vehicle Settings › Voice Assistant › More voice skills.", 15f, 0xB3FFFFFF.toInt())
            .apply { setPadding(dp(8), dp(10), dp(8), 0) })
    }

    private fun kartu(g: Grup): View = LinearLayout(context).apply {
        orientation = VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFF1E2731.toInt()) }
        addView(teks("${g.lambang}  ${g.nama}", 17f, 0xFF8FB8FF.toInt()).apply { typeface = Typeface.DEFAULT_BOLD })
        g.ucapan.forEach { addView(teks("“$it”", 21f).apply { setPadding(0, dp(6), 0, 0) }) }
        g.awas?.let { addView(teks("⚠ $it", 15f, 0xFFFFC83D.toInt()).apply { setPadding(0, dp(8), 0, 0) }) }
    }

    private fun teks(s: String, ukuran: Float, warna: Int = Color.WHITE) = TextView(context).apply { text = s; textSize = ukuran; setTextColor(warna) }

    private fun tombol(s: String, warna: Int, ketuk: () -> Unit) = teks(s, 16f).apply {
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(warna) }
        setOnClickListener { ketuk() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        // AC, lampu, sunroof, pintu belakang: dicoba pengguna di Geely (1 Jan 2027, bahasa Inggris) dan berfungsi.
        // Jendela: contoh dari akun resmi Geely. Mode istirahat dan letak daftar lengkap: manual Geely Starray EM-i hlm. 171-185.
        private val GRUP = listOf(
            Grup("❄️", "AC", listOf("Set the temperature to 24 degrees", "Turn off the air conditioning")),
            Grup("💡", "Lampu", listOf("Turn on the headlights", "Turn off the headlights"), "Malam hari, jangan matikan lampu saat mobil berjalan"),
            Grup("🌤", "Sunroof", listOf("Open the sunroof", "Close the sunroof"), "Pastikan tangan dan kepala tidak di celah atap"),
            Grup("🚪", "Pintu belakang", listOf("Open the tailgate", "Close the tailgate"), "Hanya saat parkir, dan area belakang kosong"),
            Grup("🪟", "Jendela", listOf("Open all windows", "Close all windows"), "Pastikan tidak ada tangan di jendela"),
            Grup("🌬", "Arah AC dan embun kaca", listOf("Blow the air to my feet", "Turn on the front defogger", "Turn on the rear defogger"), "Belum dicoba di mobil"),
            Grup("💺", "Jok depan", listOf("Turn on the driver seat ventilation", "Turn on the driver seat massage"), "Belum dicoba di mobil"),
            Grup("😴", "Istirahat", listOf("Open Rest Mode"), "Hanya saat parkir, bila mobil punya fitur ini"),
        )
    }
}

/** Ucapan tambahan pengguna dan pencarian aplikasi Geely di HP. */
object HiGeelyUcapan {
    private fun prefs(c: Context) = c.getSharedPreferences("higeely", Context.MODE_PRIVATE)

    fun daftar(c: Context): List<String> = try {
        JSONArray(prefs(c).getString("ucapan", "[]")).let { a -> List(a.length()) { a.getString(it) } }
    } catch (_: Throwable) { emptyList() }

    fun simpan(c: Context, l: List<String>) = prefs(c).edit().putString("ucapan", JSONArray(l).toString()).apply()

    /** Dicari dari namanya: nama paketnya bisa berbeda di tiap negara. */
    fun aplikasiGeely(c: Context): String? = try {
        c.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .firstOrNull { it.loadLabel(c.packageManager).contains("geely", ignoreCase = true) }?.activityInfo?.packageName
    } catch (_: Throwable) { null }
}
