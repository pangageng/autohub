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
class MirrorLobbyView(context: Context, private val onStart: () -> Unit,
                      private val onOpenApp: (String) -> Unit = {},
                      /** Tampilkan Ruang Virtual (game dan aplikasinya) dengan multi-sentuh; null bila Ruang tidak aktif. */
                      private val onRuang: (() -> Unit)? = null,
                      /** Dibuka dari Dashboard (jalur templat): mobil hanya mengirim ketuk dan geser, tanpa tahan/banyak jari. */
                      private val dariDashboard: Boolean = false) : LinearLayout(context) {
    private val status = TextView(context)
    private val button = TextView(context)

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER
        setBackgroundColor(0xFF0D1117.toInt())
        addView(TextView(context).apply { text = "📱"; textSize = 64f; gravity = Gravity.CENTER })
        addView(TextView(context).apply { text = "Mirroring HP"; textSize = 30f; setTextColor(Color.WHITE); gravity = Gravity.CENTER })
        addView(TextView(context).apply {
            text = if (dariDashboard) "Layar HP tampil di sini dan bisa diketuk, digeser, dan dipakai mengetik.\n" +
                    "🎮 Game: ketuk ikon stik game 🎮 di pojok atas, lalu ketuk tombol game untuk menahannya (ketuk lagi untuk melepas). Paling lancar lewat ikon \"AutoHub Mirroring\" di daftar aplikasi Android Auto."
            else "Layar HP tampil di sini dan bisa disentuh, digeser, dan dipakai mengetik."
            textSize = 17f; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(dp(40), dp(8), dp(40), dp(24))
        })
        button.apply {
            text = "Mulai mirroring"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(40), 0, dp(40), 0)
            background = GradientDrawable().apply { cornerRadius = dp(32).toFloat(); setColor(0xFF34C77B.toInt()) }
            setOnClickListener { onStart() }
        }
        addView(button, LayoutParams(-2, dp(64)))
        if (onRuang != null) addView(TextView(context).apply {
            text = "📦  Ruang Virtual (game, multi-sentuh)"; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(32), 0, dp(32), 0)
            background = GradientDrawable().apply { cornerRadius = dp(32).toFloat(); setColor(0xFF5B6CFF.toInt()) }
            setOnClickListener { onRuang.invoke() }
        }, LayoutParams(-2, dp(60)).apply { topMargin = dp(14) })
        status.apply { textSize = 16f; setTextColor(0xFFFFD27A.toInt()); gravity = Gravity.CENTER; setPadding(dp(40), dp(20), dp(40), 0) }
        addView(status)
    }

    fun setStatus(s: String?) { status.text = s ?: "" }

    /** Saat mobil berjalan mirroring tetap bisa dipakai untuk navigasi, telepon, dan musik. */
    fun setDriving(moving: Boolean) {}

    /** Mirroring dijeda karena aplikasi di HP bisa menampilkan video: tawarkan Maps untuk melanjutkan. */
    fun setPausedApp(app: String?) {
        if (app == null) {
            button.text = "Mulai mirroring"; button.setOnClickListener { onStart() }; setStatus(null); return
        }
        setStatus("$app dijeda selama mobil berjalan karena bisa menampilkan video. Navigasi, telepon, dan musik tetap bisa.")
        button.text = "🗺  Buka Maps"
        button.setOnClickListener { onOpenApp("com.google.android.apps.maps") }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
