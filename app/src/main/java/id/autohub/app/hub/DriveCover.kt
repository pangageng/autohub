package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Penutup kotak video saat mobil berjalan. Hanya menutup gambar; suara tetap jalan,
 * dan tombol kecil di dalamnya tetap bisa dipakai (mundur, putar/jeda, maju, kembali ke menu).
 * Tampilan AutoHub lain di luar kotak ini tidak berubah.
 */
@SuppressLint("ViewConstructor")
class DriveCover(context: Context, private val onAction: (String) -> Unit) : FrameLayout(context) {
    private val title = TextView(context)
    private val play = TextView(context)

    init {
        setBackgroundColor(0xFF0B0E12.toInt())
        isClickable = true // sentuhan tidak tembus ke video/halaman di bawahnya
        visibility = GONE
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        col.addView(TextView(context).apply {
            text = "🔊  Gambar ditutup selama mobil berjalan · suara tetap jalan"
            textSize = 16f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
        })
        title.apply { textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; maxLines = 2; setPadding(dp(16), dp(10), dp(16), dp(14)) }
        col.addView(title)
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
        row.addView(btn("⏪ 10") { onAction("prev") })
        row.addView(btn("⏯") { onAction("play") }.also { it.textSize = 28f; play.text = "" })
        row.addView(btn("10 ⏩") { onAction("next") })
        row.addView(btn("⌂ Menu") { onAction("menu") })
        col.addView(row)
        addView(col, LayoutParams(-1, -1))
    }

    fun setTitle(t: CharSequence?) { title.text = t ?: "" }

    private fun btn(s: String, click: () -> Unit) = TextView(context).apply {
        text = s; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(dp(18), dp(12), dp(18), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xFF24313D.toInt()) }
        layoutParams = LinearLayout.LayoutParams(-2, dp(64)).apply { setMargins(dp(8), 0, dp(8), 0) }
        setOnClickListener { click() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
