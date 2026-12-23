package id.autohub.app.car

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** Layar awal ikon "AutoHub Mirroring": satu tombol besar, keterangan singkat, pesan keadaan. */
@SuppressLint("ViewConstructor")
class MirrorLobbyView(context: Context, private val onStart: () -> Unit) : LinearLayout(context) {
    private val status = TextView(context)
    private val button = TextView(context)

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER
        setBackgroundColor(0xFF0D1117.toInt())
        addView(TextView(context).apply { text = "📱"; textSize = 64f; gravity = Gravity.CENTER })
        addView(TextView(context).apply { text = "Mirroring HP"; textSize = 30f; setTextColor(Color.WHITE); gravity = Gravity.CENTER })
        addView(TextView(context).apply {
            text = "Layar HP tampil di sini dan bisa disentuh, digeser, dan dipakai mengetik."
            textSize = 17f; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(dp(40), dp(8), dp(40), dp(24))
        })
        button.apply {
            text = "Mulai mirroring"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(40), 0, dp(40), 0)
            background = GradientDrawable().apply { cornerRadius = dp(32).toFloat(); setColor(0xFF34C77B.toInt()) }
            setOnClickListener { onStart() }
        }
        addView(button, LayoutParams(-2, dp(64)))
        status.apply { textSize = 16f; setTextColor(0xFFFFD27A.toInt()); gravity = Gravity.CENTER; setPadding(dp(40), dp(20), dp(40), 0) }
        addView(status)
    }

    fun setStatus(s: String?) { status.text = s ?: "" }

    /** Saat mobil berjalan mirroring tidak tersedia. */
    fun setDriving(moving: Boolean) {
        button.isEnabled = !moving
        button.alpha = if (moving) 0.4f else 1f
        if (moving) setStatus("Mirroring tersedia saat mobil berhenti") else if (status.text.startsWith("Mirroring tersedia")) setStatus(null)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
