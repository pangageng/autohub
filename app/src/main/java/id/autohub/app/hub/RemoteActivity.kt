package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.min

/**
 * HP jadi remote AutoHub di layar mobil: arah + OK, touchpad, kembali, beranda, kendali video, dan mengetik dengan
 * keyboard HP. Layar mobil dan HP satu aplikasi, jadi tidak butuh jaringan atau pemasangan apa pun di mobil.
 */
@SuppressLint("ClickableViewAccessibility", "UseSwitchCompatOrMaterialCode")
class RemoteActivity : AppCompatActivity() {
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("remote", Context.MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var pesan: TextView
    private lateinit var teks: EditText
    private lateinit var wadah: FrameLayout
    private lateinit var tabArah: TextView
    private lateinit var tabPad: TextView
    private var kolomMobil = false
    private var dibukaSendiri = false
    private val mobil get() = HubView.diMobil

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        window.statusBarColor = LATAR; window.navigationBarColor = LATAR
        val akar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(LATAR); setPadding(dp(16), dp(8), dp(16), dp(12)) }

        status = TextView(this).apply { textSize = 16f; setTextColor(Color.WHITE); maxLines = 2 }
        akar.addView(baris(status to 1f, tombol("✕", "Tutup remote", 20f, null) { finish() } to 0f), LinearLayout.LayoutParams(-1, dp(52)))

        tabArah = tombol("Tombol arah", null, 15f) { pilihTab(false) }
        tabPad = tombol("Touchpad", null, 15f) { pilihTab(true) }
        akar.addView(baris(tabArah to 1f, tabPad to 1f), LinearLayout.LayoutParams(-1, dp(44)))

        wadah = FrameLayout(this)
        akar.addView(wadah, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10); bottomMargin = dp(10) })

        akar.addView(baris(
            tombol("←  Kembali", null, 16f) { perintah { it.remoteKembali() } } to 1f,
            tombol("⌂  Beranda", null, 16f) { perintah { it.remoteBeranda() } } to 1f), LinearLayout.LayoutParams(-1, dp(56)))
        akar.addView(baris(
            tombol("−10 dtk", "Mundur 10 detik", 16f) { perintah { it.remoteMedia("prev") } } to 1f,
            tombol("Putar / Jeda", null, 16f, BIRU) { perintah { it.remoteMedia("play") } } to 1.4f,
            tombol("+10 dtk", "Maju 10 detik", 16f) { perintah { it.remoteMedia("next") } } to 1f), LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(8) })

        pesan = TextView(this).apply { textSize = 14f; setTextColor(0xFFFFC46B.toInt()); gravity = Gravity.CENTER_VERTICAL; maxLines = 2; visibility = View.GONE }
        akar.addView(pesan, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        teks = EditText(this).apply {
            hint = "Ketik untuk layar mobil"; setHintTextColor(0x80FFFFFF.toInt()); setTextColor(Color.WHITE); textSize = 16f
            isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = bentuk(0xFF1E2731.toInt(), 14); setPadding(dp(14), 0, dp(14), 0)
            setOnEditorActionListener { _, id, e -> if (id == EditorInfo.IME_ACTION_SEND || e?.action == android.view.KeyEvent.ACTION_DOWN) { kirim(); true } else true }
        }
        akar.addView(baris(teks to 1f,
            tombol("⌫", "Hapus satu huruf di layar mobil", 20f) { perintah { it.remoteTulis(null, hapus = true, enter = false) { p -> tampilPesan(p) } } } to 0f,
            tombol("Kirim", null, 16f, BIRU) { kirim() } to 0f), LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })
        akar.addView(Switch(this).apply {
            text = "Tekan Enter sesudah dikirim"; textSize = 14f; setTextColor(0xCCFFFFFF.toInt())
            isChecked = prefs.getBoolean("enter", true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("enter", on).apply() }
        }, LinearLayout.LayoutParams(-1, dp(44)))
        setContentView(akar)
        pilihTab(prefs.getBoolean("pad", false))
    }

    override fun onResume() { super.onResume(); main.post(detak) }
    override fun onPause() { main.removeCallbacks(detak); super.onPause() }

    /** Keadaan layar mobil. Kolom teks disentuh di mobil: keyboard HP ikut terbuka, siap mengetik. */
    private val detak = object : Runnable {
        override fun run() {
            val m = mobil
            val s = if (m == null) "Layar mobil belum tersambung\nBuka AutoHub di layar mobil" else "Layar mobil\n${m.remoteKeadaan()}"
            if (status.text.toString() != s) status.text = s // teks sama tidak digambar ulang
            status.setTextColor(if (m == null) 0xFFFFC46B.toInt() else Color.WHITE)
            val k = m?.remoteMenungguTeks() == true
            val ime = getSystemService(InputMethodManager::class.java)
            val terbuka = window.decorView.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true
            if (k && !kolomMobil && !terbuka) { dibukaSendiri = true; teks.requestFocus(); ime.showSoftInput(teks, InputMethodManager.SHOW_IMPLICIT) }
            else if (!k && kolomMobil && dibukaSendiri && teks.text.isEmpty()) { tutupKeyboard() }
            kolomMobil = k
            main.removeCallbacks(this); main.postDelayed(this, 500)
        }
    }

    private fun tutupKeyboard() {
        dibukaSendiri = false
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(teks.windowToken, 0); teks.clearFocus()
    }

    private fun perintah(f: (HubView) -> Unit) {
        val m = mobil ?: run { tampilPesan("Belum tersambung ke layar mobil"); return }
        f(m)
    }

    private val hilang = Runnable { pesan.visibility = View.GONE }
    private fun tampilPesan(p: String?) {
        if (isDestroyed) return
        main.removeCallbacks(hilang)
        if (p == null) { hilang.run(); return }
        pesan.text = p; pesan.visibility = View.VISIBLE; main.postDelayed(hilang, 5000)
    }

    /** Tulisan hanya dikosongkan bila benar-benar diterima layar mobil. */
    private fun kirim() {
        val t = teks.text.toString(); val enter = prefs.getBoolean("enter", true)
        if (t.isEmpty() && !enter) return
        perintah { it.remoteTulis(t, hapus = false, enter = enter) { p ->
            tampilPesan(p)
            if (p == null) {
                if (teks.text.toString() == t) teks.text.clear()
                if (enter) tutupKeyboard() // selesai mengetik: tombol arah kembali untuk memilih hasilnya
            }
        } }
    }

    private fun pilihTab(pad: Boolean) {
        prefs.edit().putBoolean("pad", pad).apply()
        tabArah.background = latarTombol(if (pad) ABU else BIRU); tabPad.background = latarTombol(if (pad) BIRU else ABU)
        wadah.removeAllViews()
        wadah.addView(if (pad) Touchpad() else TombolArah(), FrameLayout.LayoutParams(-1, -1))
    }

    /** Silang arah dengan OK di tengah; ukurannya mengikuti sisa layar, juga saat keyboard terbuka. Ditahan = berulang. */
    private inner class TombolArah : FrameLayout(this@RemoteActivity) {
        private val semua = listOf(
            arah("▲", "Atas", Arah.ATAS), arah("▼", "Bawah", Arah.BAWAH), arah("◀", "Kiri", Arah.KIRI), arah("▶", "Kanan", Arah.KANAN),
            tombol("OK", "OK", 22f, BIRU) { perintah { it.remoteOk() } })
        init { semua.forEach { addView(it) } }
        private fun arah(t: String, nama: String, a: Arah) = tombol(t + "\uFE0E", nama, 26f) { perintah { it.remoteArah(a) } }.also { ulang(it) }

        override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val s = min(min((r - l) / 3, (b - t) / 3), dp(116)); val g = dp(4)
            val x0 = (r - l - 3 * s) / 2; val y0 = (b - t - 3 * s) / 2
            listOf(1 to 0, 1 to 2, 0 to 1, 2 to 1, 1 to 1).forEachIndexed { i, (kx, ky) ->
                val v = semua[i]
                v.measure(MeasureSpec.makeMeasureSpec(s - 2 * g, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s - 2 * g, MeasureSpec.EXACTLY))
                v.layout(x0 + kx * s + g, y0 + ky * s + g, x0 + (kx + 1) * s - g, y0 + (ky + 1) * s - g)
            }
        }
    }

    private fun ulang(v: View) {
        val lagi = object : Runnable { override fun run() { if (v.isPressed && v.isAttachedToWindow) { v.performClick(); main.postDelayed(this, 220) } } }
        v.setOnLongClickListener { main.post(lagi); true }
    }

    /** Satu jari menggerakkan penunjuk, ketuk menekan, dua jari menggulir. */
    private inner class Touchpad : TextView(this@RemoteActivity) {
        private var x0 = 0f; private var y0 = 0f; private var gerak = false; private var banyak = false; private var turun = 0L
        private val batas = ViewConfiguration.get(context).scaledTouchSlop
        init {
            text = "Geser: gerakkan penunjuk\nKetuk: tekan\nDua jari: gulir"; textSize = 15f; gravity = Gravity.CENTER; setTextColor(0x80FFFFFF.toInt())
            background = bentuk(0xFF1A2129.toInt(), 20); contentDescription = "Touchpad"
        }
        private fun tengahX(e: MotionEvent) = (0 until e.pointerCount).map { e.getX(it) }.average().toFloat()
        private fun tengahY(e: MotionEvent) = (0 until e.pointerCount).map { e.getY(it) }.average().toFloat()
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; gerak = false; banyak = false; turun = e.eventTime; parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_POINTER_DOWN -> { banyak = true; x0 = tengahX(e); y0 = tengahY(e) }
                MotionEvent.ACTION_MOVE -> {
                    val x = tengahX(e); val y = tengahY(e); val dx = x - x0; val dy = y - y0
                    if (!gerak && abs(dx) < batas && abs(dy) < batas) return true
                    if (banyak && e.pointerCount < 2) return true
                    gerak = true; x0 = x; y0 = y
                    perintah { if (banyak) it.remoteGulir(dx / width, dy / width) else it.remoteGerak(dx / width, dy / width) }
                }
                MotionEvent.ACTION_UP -> if (!gerak && !banyak && e.eventTime - turun < 400) { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); perintah { it.remoteTekan() } }
            }
            return true
        }
    }

    // ---------------- bentuk ----------------

    private fun baris(vararg isi: Pair<View, Float>) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        isi.forEachIndexed { i, (v, w) -> addView(v, LinearLayout.LayoutParams(if (w > 0) 0 else -2, -1, w).apply { if (i > 0) leftMargin = dp(8) }) }
    }
    private fun tombol(t: String, nama: String?, ukuran: Float, warna: Int? = ABU, aksi: () -> Unit) = TextView(this).apply {
        text = t; textSize = ukuran; setTextColor(Color.WHITE); gravity = Gravity.CENTER; contentDescription = nama; maxLines = 1
        minWidth = dp(56); setPadding(dp(10), 0, dp(10), 0)
        if (warna != null) background = latarTombol(warna)
        setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); aksi() }
    }
    private fun bentuk(warna: Int, r: Int) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(warna) }
    private fun latarTombol(warna: Int) = RippleDrawable(android.content.res.ColorStateList.valueOf(0x55FFFFFF), bentuk(warna, 16), null)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object { private const val LATAR = 0xFF0D1117.toInt(); private const val ABU = 0xFF24313D.toInt(); private const val BIRU = 0xFF2F6FDB.toInt() }
}
