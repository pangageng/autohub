package id.autohub.app.linux

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Panel "Chrome komputer": Chrome Linux yang berjalan di dalam AutoHub.
 * Di mobil tampil penuh; ketukan & geseran di layar mobil diteruskan ke Chrome.
 */
@SuppressLint("ViewConstructor")
class ChromePanel(context: Context, private val startUrl: String, private val onExit: () -> Unit,
                  private val onKeyboard: () -> Unit,
                  private val onFullscreen: (Boolean) -> Unit = {}) : LinearLayout(context) {
    private val rt = LinuxRuntime(context.applicationContext)
    private val main = Handler(Looper.getMainLooper())
    private val holder = FrameLayout(context)
    private val prefs = context.getSharedPreferences("chrome", Context.MODE_PRIVATE)
    private var scaleBtn: TextView? = null
    private val status = TextView(context).apply {
        setTextColor(Color.WHITE); textSize = 20f; gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24))
    }
    private var frame: FrameView? = null
    private var installing = false
    private var bar: View? = null
    private val exitFull = TextView(context)
    var full = false; private set

    /** Layar penuh: bar AutoHub & batas aman disembunyikan, Netflix memenuhi layar. */
    fun setFull(on: Boolean) {
        full = on
        bar?.visibility = if (on) View.GONE else View.VISIBLE
        exitFull.visibility = if (on) View.VISIBLE else View.GONE
        exitFull.bringToFront()
        onFullscreen(on)
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.BLACK)
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setBackgroundColor(0xFF1B222B.toInt())
            addView(btn("⌂ AutoHub") { onExit() })
            addView(btn("←") { LinuxSession.key("alt+Left") })
            addView(btn("→") { LinuxSession.key("alt+Right") })
            addView(btn("⟳") { LinuxSession.key("F5") })
            addView(btn("✕ Tab") { LinuxSession.key("ctrl+w") })
            addView(btn("⛶ Layar penuh") { setFull(true) })
            addView(btn("Ukuran: ${scaleNow().label}") { scaleBtn?.let { cycleScale(it) } }.also { scaleBtn = it })
            addView(btn("⌨ Ketik") { onKeyboard() })
        }
        addView(bar, LayoutParams(-1, dp(44)))
        addView(holder, LayoutParams(-1, 0, 1f))
        holder.addView(status, FrameLayout.LayoutParams(-1, -1))
        this.bar = bar
        // Tombol kecil untuk keluar dari layar penuh (pojok kiri atas, samar)
        exitFull.apply {
            text = "⤢"; setTextColor(0xCCFFFFFF.toInt()); textSize = 20f; gravity = Gravity.CENTER
            setBackgroundColor(0x66000000); visibility = View.GONE
            setOnClickListener { setFull(false) }
        }
        holder.addView(exitFull, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.START))
        LinuxSession.onStatus = { msg -> main.post { status.text = msg } }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (frame == null && !installing) main.post { begin() }
    }

    private fun begin() {
        if (frame != null || installing) return
        if (holder.height <= 0) { main.postDelayed({ begin() }, 100); return }
        if (!rt.hasProot) { status.text = "Versi AutoHub ini belum berisi mesin Chrome. Perbarui AutoHub."; return }
        if (rt.isInstalled) { launch(); return }
        installing = true
        status.text = "Menyiapkan Chrome komputer (sekali saja, ±300 MB, beberapa menit).\nPastikan internet lancar."
        Thread {
            try {
                rt.install { msg -> main.post { status.text = msg } }
                main.post { installing = false; launch() }
            } catch (t: Throwable) {
                rt.log("pasang gagal: $t")
                main.post { installing = false; status.text = "Gagal memasang: ${t.message}\nKetuk untuk mencoba lagi." ; status.setOnClickListener { status.setOnClickListener(null); begin() } }
            }
        }.start()
    }

    private fun scaleNow() = FrameView.Scale.values().getOrElse(prefs.getInt("scale", 0)) { FrameView.Scale.FIT }
    private fun cycleScale(label: TextView) {
        val next = FrameView.Scale.values()[(scaleNow().ordinal + 1) % 3]
        prefs.edit().putInt("scale", next.ordinal).apply()
        frame?.scale = next
        label.text = "Ukuran: ${next.label}"
    }

    private fun launch() {
        status.text = "Membuka Chrome…"
        // Resolusi Linux mengikuti bentuk layar, tinggi 720 agar ringan dan tulisan cukup besar
        val hh = 720
        val fullH = maxOf(height, holder.height)
        val ww = ((width.toFloat() / maxOf(fullH, 1)) * hh).toInt().coerceIn(960, 1600) / 2 * 2
        val f = FrameView(context, LinuxSession.frameFile(context))
        f.setOnTouchListener(touch)
        f.scale = scaleNow()
        holder.addView(f, 0, FrameLayout.LayoutParams(-1, -1))
        frame = f
        f.start()
        Thread {
            try { LinuxSession.open(context, startUrl, ww, hh) }
            catch (t: Throwable) { main.post { status.text = "Chrome gagal dibuka: ${t.message}" } }
        }.start()
        // Sembunyikan tulisan status begitu gambar pertama muncul
        main.postDelayed(object : Runnable {
            override fun run() {
                if (f.frameWidth > 0) status.visibility = View.GONE else main.postDelayed(this, 500)
            }
        }, 500)
    }

    // Ketuk = klik; geser = gulir (roda tetikus)
    private val touch = object : OnTouchListener {
        var downX = 0f; var downY = 0f; var lastY = 0f; var moved = false; var acc = 0f
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val f = frame ?: return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; lastY = e.y; moved = false; acc = 0f }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.y - downY) > dp(12) || abs(e.x - downX) > dp(12)) moved = true
                    if (moved) {
                        acc += lastY - e.y; lastY = e.y
                        val step = dp(40).toFloat()
                        val n = (acc / step).toInt()
                        if (n != 0) { LinuxSession.wheel(n); acc -= n * step }
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) { val (x, y) = f.toFrame(e.x, e.y); LinuxSession.tap(x, y) }
            }
            return true
        }
    }

    fun typeText(s: String) = LinuxSession.type(s)
    fun backspace() = LinuxSession.key("BackSpace")
    fun enter() = LinuxSession.key("Return")

    fun release() { frame?.stop(); LinuxSession.onStatus = null }

    private fun btn(label: String, click: () -> Unit) = TextView(context).apply {
        text = label; setTextColor(Color.WHITE); textSize = 17f; gravity = Gravity.CENTER
        setPadding(dp(16), 0, dp(16), 0)
        layoutParams = LayoutParams(-2, -1)
        setOnClickListener { click() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
