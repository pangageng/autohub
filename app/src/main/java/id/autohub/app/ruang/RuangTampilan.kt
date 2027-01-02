package id.autohub.app.ruang

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Tombol baris bawah, bentuknya sama dengan tombol navigasi HP. */
@SuppressLint("ViewConstructor")
class TombolNav(context: Context, private val jenis: Jenis, aksi: () -> Unit) : View(context) {
    enum class Jenis { KOTAK, BERANDA, KEMBALI, MENU, JOYSTICK }
    private val cat = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD5DAE0.toInt() }
    private val bentuk = Path()

    init {
        contentDescription = when (jenis) {
            Jenis.KOTAK -> "Pindah aplikasi"; Jenis.BERANDA -> "Beranda Ruang Virtual"; Jenis.KEMBALI -> "Kembali"; Jenis.MENU -> "Menu"; Jenis.JOYSTICK -> "Joystick"
        }
        setOnClickListener { aksi() }
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val x = width / 2f; val y = height / 2f; val r = 8 * d
        cat.style = Paint.Style.FILL
        when (jenis) {
            Jenis.KOTAK -> c.drawRoundRect(x - r, y - r, x + r, y + r, 3 * d, 3 * d, cat)
            Jenis.BERANDA -> {
                c.drawCircle(x, y, r * 0.72f, cat)
                cat.style = Paint.Style.STROKE; cat.strokeWidth = 2 * d
                c.drawCircle(x, y, r * 1.15f, cat)
            }
            Jenis.KEMBALI -> {
                bentuk.reset(); bentuk.moveTo(x + r * 0.8f, y - r); bentuk.lineTo(x - r, y); bentuk.lineTo(x + r * 0.8f, y + r); bentuk.close()
                c.drawPath(bentuk, cat)
            }
            Jenis.JOYSTICK -> {
                cat.style = Paint.Style.STROKE; cat.strokeWidth = 2 * d
                c.drawRoundRect(x - r * 1.5f, y - r * 0.9f, x + r * 1.5f, y + r * 0.9f, r * 0.8f, r * 0.8f, cat)
                c.drawLine(x - r * 1.1f, y, x - r * 0.3f, y, cat); c.drawLine(x - r * 0.7f, y - r * 0.4f, x - r * 0.7f, y + r * 0.4f, cat)
                cat.style = Paint.Style.FILL
                c.drawCircle(x + r * 0.5f, y + r * 0.25f, 1.6f * d, cat); c.drawCircle(x + r * 0.95f, y - r * 0.25f, 1.6f * d, cat)
            }
            Jenis.MENU -> for (k in -1..1) c.drawCircle(x, y + k * 6 * d, 1.8f * d, cat)
        }
    }
}

/**
 * Baris bawah. Selama game tampil di mobil, sentuhan pertama hanya menyalakannya, jadi jari yang meleset dari
 * tombol game tidak langsung keluar dari game; sentuhan berikutnya dalam [MENYALA] bekerja seperti biasa.
 */
@SuppressLint("ViewConstructor")
class BarisNav(context: Context, private val terkunci: () -> Boolean) : LinearLayout(context) {
    private var nyalaPada = -MENYALA
    private var telan = false
    private val redup = Runnable { segarkan() }

    private fun menyala() = SystemClock.uptimeMillis() - nyalaPada < MENYALA
    fun segarkan() { alpha = if (terkunci() && !menyala()) 0.35f else 1f }
    fun nyalakan() {
        nyalaPada = SystemClock.uptimeMillis(); segarkan()
        removeCallbacks(redup); postDelayed(redup, MENYALA)
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            telan = terkunci() && !menyala()
            if (telan) { Log.i("AutoHub", "RUANG baris bawah dinyalakan"); nyalakan() }
        }
        return if (telan) true else super.dispatchTouchEvent(e)
    }

    companion object { const val MENYALA = 6000L }
}

/** Kotak-kotak aplikasi yang masih terbuka: ketuk untuk pindah, ✕ untuk menutup. */
@SuppressLint("ViewConstructor")
class PilihanAplikasi(context: Context, private val onBuka: (Kartu) -> Unit, private val onTutup: (Kartu) -> Unit, private val onLuar: () -> Unit) : LinearLayout(context) {
    class Kartu(val paket: String, val tugas: Int, val nama: CharSequence, val ikon: Drawable?, val gambar: Bitmap?)

    init { orientation = VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(0xFF12141F.toInt()); setOnClickListener { onLuar() } }

    /** w, h = ukuran tempatnya; panel ini sendiri belum berukuran saat pertama ditampilkan. */
    fun isi(kartu: List<Kartu>, w: Int, h: Int) {
        removeAllViews()
        if (kartu.isEmpty()) {
            addView(TextView(context).apply { text = "Belum ada aplikasi yang terbuka"; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER })
            return
        }
        val tinggi = (h * 0.62f).toInt().coerceIn(dp(150), dp(420))
        val lebar = (if (w > h) tinggi * 1.35f else tinggi * 0.62f).toInt()
        val baris = LinearLayout(context).apply { setPadding(dp(16), 0, dp(16), 0) }
        kartu.forEach { k ->
            val kotak = LinearLayout(context).apply {
                orientation = VERTICAL
                background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xFF262A3D.toInt()) }
                clipToOutline = true
                setOnClickListener { onBuka(k) }
            }
            kotak.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, 0, 0)
                addView(ImageView(context).apply { setImageDrawable(k.ikon) }, LayoutParams(dp(26), dp(26)))
                addView(TextView(context).apply { text = k.nama; textSize = 15f; setTextColor(Color.WHITE); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(10), 0, 0, 0) }, LayoutParams(0, -2, 1f))
                addView(TextView(context).apply { text = "✕"; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; contentDescription = "Tutup ${k.nama}"; setOnClickListener { onTutup(k) } }, LayoutParams(dp(48), -1))
            }, LayoutParams(-1, dp(46)))
            kotak.addView(ImageView(context).apply {
                if (k.gambar != null) { setImageBitmap(k.gambar); scaleType = ImageView.ScaleType.CENTER_CROP }
                else { setImageDrawable(k.ikon); scaleType = ImageView.ScaleType.CENTER_INSIDE }
            }, LayoutParams(-1, 0, 1f))
            baris.addView(kotak, LayoutParams(lebar, tinggi).apply { setMargins(dp(8), 0, dp(8), 0) })
        }
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(baris) }, LayoutParams(-2, -2))
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
