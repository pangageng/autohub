package id.autohub.app.linux

import id.autohub.app.hub.DriveMask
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
import id.autohub.app.hub.DriveCover
import id.autohub.app.hub.HubView
import id.autohub.app.hub.LaciSaluran
import id.autohub.app.hub.TvPanel
import id.autohub.app.hub.Ucapkan
import kotlin.math.abs

/**
 * Panel "Chrome komputer": Chrome Linux yang berjalan di dalam AutoHub.
 * Di mobil tampil penuh; ketukan & geseran di layar mobil diteruskan ke Chrome.
 */
@SuppressLint("ViewConstructor")
class ChromePanel(context: Context, private val startUrl: String, private val onExit: () -> Unit,
                  private val onKeyboard: () -> Unit,
                  private val onFullscreen: (Boolean) -> Unit = {},
                  private val inCar: Boolean = true,
                  private val onFieldFocus: (Boolean) -> Unit = {},
                  private val onOpenInPhoneChrome: (String) -> Unit = {},
                  private val ruangAda: Boolean = false,
                  private val onGamepad: () -> Unit = {},
                  /** Situs game web (WebGL): dibuka di browser AutoHub yang memakai grafis HP. */
                  private val onGameSite: (String) -> Unit = {},
                  /** Ucapan tanpa kolom aktif: true bila dikenali dan dijalankan sebagai perintah AutoHub. */
                  private val onPerintah: (String) -> Boolean = { false }) : LinearLayout(context) {
    // Di HP: keyboard HP asli. Di layar mobil: keyboard AutoHub (lewat onKeyboard/onFieldFocus).
    private val ime = ImeBridge(context, object : ImeBridge.Out {
        override fun text(s: String) { frame?.poke(); LinuxSession.type(s) }
        override fun backspace(n: Int) { frame?.poke(); repeat(n.coerceAtMost(50)) { LinuxSession.key("BackSpace") } }
        override fun enter() { frame?.poke(); LinuxSession.key("Return") }
    })
    private var imeHeight = 0
    private val rt = LinuxRuntime(context.applicationContext)
    private val main = Handler(Looper.getMainLooper())
    private val holder = FrameLayout(context)
    private val prefs = context.getSharedPreferences("chrome", Context.MODE_PRIVATE)
    private val barRow = LinearLayout(context)
    private var compactBar = false
    private var scaleBtn: TextView? = null
    private var modeBtn: TextView? = null
    private var mouseMode = prefs.getBoolean("mouse", false)
    private val status = TextView(context).apply {
        setTextColor(Color.WHITE); textSize = 20f; gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24))
    }
    private var frame: FrameView? = null
    private var installing = false
    private var bar: View? = null
    private val exitFull = TextView(context)
    var full = false; private set

    private var laci: LaciSaluran? = null
    /** Sedang menonton TV: daftar saluran bisa dibuka di sisi kiri. null = bukan TV lagi. */
    fun modeTv(url: String?, onPilih: (TvPanel.Channel) -> Unit = {}) {
        if (url == null) { laci?.let { holder.removeView(it) }; laci = null; return }
        val l = laci ?: LaciSaluran(context, onPilih).also { laci = it; holder.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        l.pada(url)
        exitFull.bringToFront()
    }

    /** Layar penuh: bar AutoHub & batas aman disembunyikan, Netflix memenuhi layar. */
    fun setFull(on: Boolean) {
        // Mobil jalan: tidak masuk layar penuh (video memenuhi layar = hampir semua hitam); dikembalikan saat berhenti
        if (on && covered) { fullBeforeDrive = true; return }
        full = on
        bar?.visibility = if (on) View.GONE else View.VISIBLE
        exitFull.visibility = if (on) View.VISIBLE else View.GONE
        exitFull.bringToFront()
        onFullscreen(on)
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.BLACK)
        barRow.orientation = HORIZONTAL
        buildBar(compact = false)
        // Mendatar: label lengkap, bisa digeser. HP tegak: ikon saja, rapat, semua tombol tampil sekaligus.
        val bar = android.widget.HorizontalScrollView(context).apply {
            setBackgroundColor(0xFF1B222B.toInt()); isHorizontalScrollBarEnabled = false; isFillViewport = true
            addView(barRow, android.widget.FrameLayout.LayoutParams(-2, -1))
        }
        addView(bar, LayoutParams(-1, dp(44)))
        addView(ime, LayoutParams(1, 1))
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

    // Saat mobil berjalan: halaman tetap tampil dan bisa disentuh; hanya video/gambar bergerak yang dihitamkan
    // di dalam halaman (mengikuti letak dan ukurannya), subtitle disembunyikan, suara tetap jalan.
    var covered = false; private set

    fun setCovered(on: Boolean) {
        if (on == covered) return
        covered = on
        // Layar penuh membuat videonya memenuhi layar (jadi hitam semua): keluar dulu supaya halaman
        // dan tombolnya tetap terlihat; dikembalikan saat berhenti.
        if (on) {
            fullBeforeDrive = full
            if (full) setFull(false)
            if (LinuxSession.running) LinuxSession.evaluate("(function(){try{if(document.fullscreenElement)document.exitFullscreen()}catch(e){}})()") { }
        } else if (fullBeforeDrive) { fullBeforeDrive = false; setFull(true) }
        applyMask()
    }
    private var fullBeforeDrive = false

    private fun applyMask() {
        if (!LinuxSession.running) return
        val m = DriveMask.js(true)
        // FRAME_JS selalu terpasang (iframe berisi video sudah melapor sebelum mobil jalan); penutup hanya saat jalan
        val f = "try{${DriveMask.FRAME_JS}}catch(e){};"
        LinuxSession.setNewDocumentScript(if (covered) "${f}try{$m}catch(e){};document.addEventListener('DOMContentLoaded',()=>{try{$m}catch(e){}})" else f)
        LinuxSession.evaluate(DriveMask.FRAME_JS) { }
        LinuxSession.evaluate(DriveMask.js(covered)) { r -> android.util.Log.i("AutoHub", "penutup video Chrome: $r") }
    }

    private fun buildBar(compact: Boolean) {
        compactBar = compact
        barRow.removeAllViews()
        fun add(full: String, short: String, click: () -> Unit) = btn(if (compact) short else full, compact, click).also { barRow.addView(it) }
        add("⌂ AutoHub", "⌂") { onExit() }
        add("⌨ Ketik", "⌨") { keyboardButton() }
        micBtn = add("🎤 Ucapkan", "🎤") { ucapkan() }
        add(if (inCar) "🎮 Setir" else "🎮 Joystick", "🎮") { onGamepad() }
        add("←", "←") { LinuxSession.pageBack() }
        add("→", "→") { LinuxSession.key("alt+Right") }
        add("⟳", "⟳") { LinuxSession.key("F5") }
        add("✕ Tab", "✕") { LinuxSession.key("ctrl+w") }
        add("⛶ Layar penuh", "⛶") { setFull(true) }
        scaleBtn = add(scaleLabel(), scaleLabel(true)) { scaleBtn?.let { cycleScale(it) } }
        modeBtn = add(modeLabel(), if (mouseMode) "🖱" else "👆") { modeBtn?.let { toggleMode(it) } }
    }

    private fun scaleLabel(short: Boolean = compactBar) = if (short) scaleNow().label else "Ukuran: ${scaleNow().label}"

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val compact = !inCar && h > w
        if (compact != compactBar) main.post { buildBar(compact) }
        if (frame == null && !installing) main.post { begin() }
        // HP diputar (tegak <-> mendatar): Chrome menyesuaikan ukuran layarnya, login tetap tersimpan
        else if (frame != null && !inCar && w > 0 && h > 0 && ow > 0 && (h > w) != launchedPortrait) main.postDelayed({ relaunch() }, 300)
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
        label.text = scaleLabel()
    }

    private var launchedPortrait = false

    private fun relaunch() {
        val f = frame ?: return
        if ((height > width) == launchedPortrait) return
        ime.hide()
        f.stop(); holder.removeView(f); frame = null
        status.visibility = View.VISIBLE; status.text = "Menyesuaikan layar…"
        launch()
    }

    private fun launch() {
        if (!attached) { attached = true; LinuxSession.attach(); main.postDelayed(focusPoll, 1000) }
        status.text = "Membuka Chrome…"
        // Resolusi Linux mengikuti bentuk layar, tinggi 720 agar ringan dan tulisan cukup besar
        // HP posisi tegak: lebar 720, tinggi mengikuti layar, supaya halaman memenuhi layar (bukan pita kecil)
        val fullH = maxOf(height, holder.height)
        val portrait = fullH > width
        launchedPortrait = portrait
        val hh = if (portrait) ((fullH.toFloat() / maxOf(width, 1)) * 720).toInt().coerceIn(960, 1600) / 2 * 2 else 720
        val ww = if (portrait) 720 else ((width.toFloat() / maxOf(fullH, 1)) * hh).toInt().coerceIn(960, 1600) / 2 * 2
        val f = FrameView(context, LinuxSession.frameFile(context))
        f.setOnTouchListener(touch)
        f.scale = scaleNow()
        f.showCursor = mouseMode
        holder.addView(f, 0, FrameLayout.LayoutParams(-1, -1))
        frame = f
        f.start()
        Thread {
            try { LinuxSession.open(context, startUrl, ww, hh) }
            catch (t: Throwable) { main.post { status.text = "Chrome gagal dibuka: ${t.message}" } }
        }.start()
        // Tulisan status (dengan hitungan detik) baru hilang saat halaman Chrome benar-benar ada, bukan hanya layar kosong
        val t0 = android.os.SystemClock.uptimeMillis()
        val warm = LinuxSession.running
        status.visibility = View.VISIBLE; status.setOnClickListener(null)
        main.postDelayed(object : Runnable {
            override fun run() {
                if (frame !== f) return
                val dtk = (android.os.SystemClock.uptimeMillis() - t0) / 1000
                if (f.frameWidth > 0 && LinuxSession.running && LinuxSession.halamanSiap) {
                    status.visibility = View.GONE
                    applyMask()
                    android.util.Log.i("AutoHub", "UKUR Chrome tampil dalam ${android.os.SystemClock.uptimeMillis() - t0} ms (${if (warm) "sudah menyala" else "menyala dari awal"})")
                    main.postDelayed(jagaChrome, 3000)
                } else if (dtk >= 90) {
                    android.util.Log.w("AutoHub", "CHROME belum tampil setelah 90 dtk")
                    tawarkanUlang("Chrome belum tampil setelah $dtk detik.\nKetuk di sini untuk mencoba lagi.")
                } else {
                    status.text = "Membuka Chrome… $dtk dtk"
                    main.postDelayed(this, 500)
                }
            }
        }, 200)
    }

    /** Proses Chrome mati saat dipakai: jangan membeku pada gambar terakhir, beri tahu dan tawarkan buka lagi. */
    private val jagaChrome = object : Runnable {
        override fun run() {
            if (frame == null || !attached) return
            if (!LinuxSession.running) {
                android.util.Log.w("AutoHub", "CHROME berhenti saat dipakai")
                tawarkanUlang("Chrome berhenti.\nKetuk di sini untuk membukanya lagi.")
                return
            }
            main.postDelayed(this, 3000)
        }
    }

    private fun tawarkanUlang(pesan: String) {
        status.text = pesan; status.visibility = View.VISIBLE; status.bringToFront()
        status.setOnClickListener {
            status.setOnClickListener(null)
            frame?.let { it.stop(); holder.removeView(it) }; frame = null
            launch()
        }
    }

    /** Mode sentuh (bawaan): yang diklik = titik di ujung jari, geser = gulir halus seperti HP.
     *  Mode mouse (ala Velvet): geser = gerakkan kursor, ketuk = klik di kursor. */

    private fun toggleMode(label: TextView) {
        mouseMode = !mouseMode
        prefs.edit().putBoolean("mouse", mouseMode).apply()
        label.text = if (compactBar) (if (mouseMode) "🖱" else "👆") else modeLabel()
        frame?.showCursor = mouseMode
    }
    private fun modeLabel() = if (mouseMode) "🖱 Mouse" else "👆 Sentuh"

    private val touch = object : OnTouchListener {
        var downX = 0f; var downY = 0f; var lastX = 0f; var lastY = 0f; var moved = false; var lastMoveAt = 0L
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val f = frame ?: return false
            f.poke()
            if (mouseMode) return mouse(f, e)
            val (x, y) = f.toFrame(e.x, e.y)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> LinuxSession.touch("touchStart", x, y)
                MotionEvent.ACTION_MOVE -> {
                    val now = System.currentTimeMillis()
                    if (now - lastMoveAt >= 16) { lastMoveAt = now; LinuxSession.touch("touchMove", x, y) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> LinuxSession.touch("touchEnd", x, y)
            }
            return true
        }

        fun mouse(f: FrameView, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.x - downX) > dp(10) || abs(e.y - downY) > dp(10)) moved = true
                    if (moved) {
                        f.moveCursorBy(e.x - lastX, e.y - lastY)
                        lastX = e.x; lastY = e.y
                        val (cx, cy) = f.cursorFrame()
                        LinuxSession.move(cx, cy)
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) { val (cx, cy) = f.cursorFrame(); LinuxSession.tap(cx, cy) }
            }
            return true
        }
    }

    /** Tombol kembali HP: mundur halaman dulu (seperti browser di HP), baru keluar dari Chrome. */
    fun pageBack(): Boolean {
        if (googleHint?.visibility == View.VISIBLE) { googleHint?.visibility = View.GONE; LinuxSession.pageBack(); return true }
        if (!LinuxSession.canGoBack) return false
        frame?.poke(); LinuxSession.pageBack(); return true
    }

    // Google menolak masuk dari Chrome yang dikendalikan aplikasi. Aturan keamanan Google, tidak diakali:
    // beri tahu dengan jelas dan arahkan ke cara masuk resmi lain.
    private var googleHint: View? = null
    private var hintShownFor: String? = null
    private var tick = 0

    private fun showGoogleHint(url: String) {
        if (hintShownFor == url) return
        hintShownFor = url
        val v = googleHint ?: LinearLayout(context).apply {
            orientation = VERTICAL; setPadding(dp(24), dp(20), dp(24), dp(20))
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xF01E2731.toInt()) }
            addView(TextView(context).apply { text = "Google tidak mengizinkan masuk dari sini"; textSize = 20f; setTextColor(Color.WHITE) })
            addView(TextView(context).apply {
                text = "Ini aturan keamanan Google untuk browser yang dijalankan di dalam aplikasi lain, jadi tombol \"Masuk dengan Google\" tidak bisa dipakai di AutoHub.\n\n" +
                    "Yang bisa dipakai:\n• Kembali, lalu pilih masuk dengan email atau nomor HP milik layanan itu (Spotify: \"Lanjutkan dengan email\", kode masuk dikirim ke email).\n" +
                    (if (ruangAda) "• Kalau situs itu hanya bisa dengan akun Google: buka di Chrome Ruang Virtual. Itu Chrome asli dari Google, jadi masuk dengan akun Google dilakukan di sana, tetap di dalam AutoHub."
                    else "• Kalau situs itu hanya bisa dengan akun Google: buka di Chrome HP. Di sana akun Google Anda sudah masuk" +
                    (if (inCar) ", dan layar HP tampil di sini lewat Mirroring." else ".") +
                    " Login di Chrome HP tidak ikut masuk ke AutoHub, jadi situs itu dipakai dari Chrome HP.")
                textSize = 16f; setTextColor(0xDDFFFFFF.toInt()); setPadding(0, dp(10), 0, dp(14))
            })
            val row = LinearLayout(context).apply { gravity = Gravity.END }
            row.addView(btn("Tutup") { googleHint?.visibility = View.GONE })
            row.addView(btn(if (ruangAda) "Buka di Ruang Virtual" else "Buka di Chrome HP") {
                googleHint?.visibility = View.GONE
                val site = LinuxSession.siteBeforeGoogle ?: hintShownFor ?: return@btn
                LinuxSession.pageBack()
                onOpenInPhoneChrome(site)
            })
            row.addView(btn("⟵ Kembali") { googleHint?.visibility = View.GONE; LinuxSession.pageBack() }.apply {
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0xFF2F80ED.toInt()) }
            })
            addView(row, LayoutParams(-1, dp(48)))
        }.also { googleHint = it; holder.addView(it, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(dp(24), 0, dp(24), 0) }) }
        v.visibility = View.VISIBLE; v.bringToFront()
    }

    /**
     * 🎤 Ucapkan: AutoHub mendengarkan (Chrome komputer tidak punya mikrofon), lalu teksnya diisikan ke kolom
     * yang aktif di halaman. Tanpa kolom aktif: dijalankan sebagai perintah AutoHub, atau dicari di YouTube (bila sedang di YouTube) atau Google.
     */
    private var micBtn: TextView? = null
    private fun micLabel(t: String?) { micBtn?.text = t ?: if (compactBar) "🎤" else "🎤 Ucapkan" }
    private fun ucapkan() {
        frame?.poke()
        micLabel(if (compactBar) "⏳" else "⏳ Menyiapkan…")
        Ucapkan.dengar(context, object : Ucapkan.Hasil {
            override fun siap() { micLabel(if (compactBar) "🔴" else "🔴 Bicara…") }
            override fun sebagian(teks: String) { if (!compactBar) micLabel("🔴 " + teks.takeLast(24)) }
            override fun selesai(teks: String) { micLabel(null); isiSuara(teks) }
            override fun gagal(pesan: String) {
                micLabel(if (compactBar) "⚠" else "⚠ " + pesan.take(30))
                main.postDelayed({ micLabel(null) }, 3500)
            }
        })
    }
    private fun isiSuara(teks: String) {
        val js = "(()=>{const e=document.activeElement;if(!e)return 'none';" +
            "if(e.isContentEditable)return 'area';const t=e.tagName;" +
            "if(t==='INPUT'&&!/^(button|submit|checkbox|radio|range|color|file|image|reset)${'$'}/i.test(e.type||''))return 'line';" +
            "if(t==='TEXTAREA')return (e.name==='q'||e.getAttribute('role')==='combobox'||e.closest('form[role=search],[role=search]'))?'line':'area';" +
            "return 'none'})()"
        LinuxSession.evaluate(js) { r ->
            main.post {
                android.util.Log.i("AutoHub", "UCAPKAN chrome kolom=$r")
                frame?.poke()
                when (r) {
                    "line" -> { LinuxSession.type(teks); LinuxSession.key("Return") }
                    "area" -> LinuxSession.type(teks)
                    else -> if (!onPerintah(teks)) {
                        val q = java.net.URLEncoder.encode(teks, "UTF-8")
                        val yt = LinuxSession.currentUrl?.contains("youtube.com") == true
                        LinuxSession.navigate(if (yt) "https://www.youtube.com/results?search_query=$q" else "https://www.google.com/search?q=$q")
                    }
                }
            }
        }
    }

    private fun keyboardButton() {
        if (inCar) onKeyboard() else if (imeHeight > 0) ime.hide() else ime.show()
    }

    // Kolom teks di halaman disentuh -> keyboard muncul sendiri; pindah dari kolom -> keyboard turun
    private var fieldFocused = false
    private var gameDialihkan: String? = null
    private val focusPoll = object : Runnable {
        override fun run() {
            if (!attached) return
            if (covered && LinuxSession.running) LinuxSession.evaluate(DriveMask.js(true)) {}
            if (LinuxSession.running) {
                LinuxSession.refreshHistory()
                LinuxSession.currentUrl?.let { u ->
                    if (u != gameDialihkan && GameWeb.cocok(u)) { gameDialihkan = u; android.util.Log.i("AutoHub", "GAME-WEB dialihkan $u"); main.post { onGameSite(u) } }
                }
                if (++tick % 4 == 0) LinuxSession.evaluate(GOOGLE_REJECT_JS) { u ->
                    if (u != null && u.startsWith("http")) main.post { showGoogleHint(u) }
                }
            }
            if (!covered && LinuxSession.running) LinuxSession.evaluate(FOCUS_JS) { r ->
                val f = r == "true"
                main.post {
                    if (f != fieldFocused) {
                        fieldFocused = f
                        // Hanya saat kolom baru dipilih; sesudahnya halaman bebas digeser naik turun
                        if (f && coveredPx > 0) panToField()
                        if (inCar) onFieldFocus(f) else if (f) ime.show() else ime.hide()
                    }
                }
            }
            main.postDelayed(this, 450)
        }
    }

    // Keyboard HP muncul: halaman Chrome menyusut ke bagian atas, kolom yang diisi digeser agar terlihat
    override fun onApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
        val h = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
        if (h != imeHeight && !inCar) {
            imeHeight = h
            val loc = IntArray(2); holder.getLocationOnScreen(loc)
            coverBottom(if (h == 0) 0 else loc[1] + holder.height - (rootView.height - h))
        }
        return super.onApplyWindowInsets(insets)
    }

    /** Bagian bawah halaman tertutup keyboard sebanyak px: halaman Chrome menyusut ke atas, kolom aktif digulir agar terlihat. */
    private var coveredPx = 0

    fun coverBottom(px: Int) {
        coveredPx = px.coerceIn(0, maxOf(holder.height, 0))
        panToField()
    }

    /**
     * Keyboard terbuka: halaman diberi ruang kosong setinggi keyboard di bagian bawah, lalu kolom yang diisi digulir
     * tepat di atas keyboard. Halaman tetap bisa digeser naik turun dengan jari sampai atas dan bawah tanpa menutup
     * keyboard. Hanya bila halaman memang tidak bisa digulir, gambar halaman digeser naik secukupnya (cadangan).
     */
    private fun panToField() {
        val f = frame ?: return
        if (coveredPx == 0 || f.frameHeight <= 0) {
            f.animate().translationY(0f).setDuration(120).start()
            if (LinuxSession.running) LinuxSession.evaluate(KB_SPACE_JS.replace("KPX", "0")) {}
            return
        }
        val scale = f.drawnHeight().toFloat() / maxOf(f.frameHeight, 1)
        val k = kotlin.math.ceil(coveredPx / scale.coerceAtLeast(0.01f)).toInt()
        LinuxSession.evaluate(KB_SPACE_JS.replace("KPX", k.toString())) { r ->
            val bottom = r?.toDoubleOrNull() ?: return@evaluate
            main.post {
                val ff = frame ?: return@post
                if (coveredPx == 0) return@post
                if (bottom < 0) { ff.animate().translationY(0f).setDuration(120).start(); return@post }
                val sc = ff.drawnHeight().toFloat() / maxOf(ff.frameHeight, 1)
                val fieldBottom = ff.drawnTop() + (bottom * sc).toFloat()
                val visibleBottom = holder.height - coveredPx
                val shift = (fieldBottom + dp(16) - visibleBottom).coerceIn(0f, coveredPx.toFloat())
                ff.animate().translationY(-shift).setDuration(120).start()
            }
        }
    }

    /** Untuk keyboard AutoHub di layar mobil: hitung berapa bagian halaman yang tertutup. */
    fun coverBottomBy(keyboard: View) {
        if (keyboard.visibility != View.VISIBLE || keyboard.height == 0) { coverBottom(0); return }
        val a = IntArray(2); val b = IntArray(2)
        holder.getLocationOnScreen(a); keyboard.getLocationOnScreen(b)
        coverBottom(a[1] + holder.height - b[1])
    }

    /** Gambar halaman, untuk menghitung letak tombol halaman di layar (remote HP). */
    val gambar: FrameView? get() = frame

    fun typeText(s: String) { frame?.poke(); LinuxSession.type(s) }
    fun backspace() { frame?.poke(); LinuxSession.key("BackSpace") }
    fun enter() { frame?.poke(); LinuxSession.key("Return") }

    fun release() {
        Ucapkan.berhenti()
        main.removeCallbacks(jagaChrome)
        // Penutup video jangan tertinggal di Chrome setelah panel ditutup (supaya tidak hitam saat parkir nanti)
        if (covered) { covered = false; applyMask() }
        if (!inCar) ime.hide()
        frame?.stop(); LinuxSession.onStatus = null
        if (attached) { attached = false; LinuxSession.detach() }
    }
    private var attached = false

    private fun btn(label: String, compact: Boolean = false, click: () -> Unit) = TextView(context).apply {
        text = label; setTextColor(Color.WHITE); textSize = if (compact) 18f else 17f; gravity = Gravity.CENTER
        setPadding(if (compact) 0 else dp(16), 0, if (compact) 0 else dp(16), 0)
        layoutParams = if (compact) LayoutParams(0, -1, 1f) else LayoutParams(-2, -1)
        minimumWidth = if (compact) dp(36) else 0
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), null,
            android.graphics.drawable.ColorDrawable(Color.WHITE))
        setOnClickListener { click() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val GOOGLE_REJECT_JS = """(()=>{if(location.host!=='accounts.google.com')return null;
const t=(document.body&&document.body.innerText)||'';
return (/rejected/.test(location.href)||/may not be secure|mungkin tidak aman|Couldn.t sign you in|Tidak dapat memproses login/i.test(t))?location.href:null})()"""
        /** Batas bawah kolom yang sedang diisi (piksel halaman), setelah digulir agar terlihat bila halaman bisa digulir. */
        /** Ruang kosong di bawah halaman setinggi keyboard (KPX piksel), lalu kolom aktif digulir ke atas keyboard. */
        const val KB_SPACE_JS = """(()=>{const k=KPX;let s=document.getElementById('autohub-kb');
if(k<=0){if(s)s.remove();return '-1'}
if(!s){s=document.createElement('style');s.id='autohub-kb';document.documentElement.appendChild(s)}
s.textContent='html{padding-bottom:'+k+'px!important}';
const e=document.activeElement;if(!e||e===document.body)return '-1';
let r=e.getBoundingClientRect();const lim=innerHeight-k-16;
if(r.bottom>lim){window.scrollBy(0,r.bottom-lim);r=e.getBoundingClientRect();}
if(r.bottom>lim){let p=e.parentElement;while(p&&p!==document.body){const cs=getComputedStyle(p);
if(/(auto|scroll)/.test(cs.overflowY)&&p.scrollHeight>p.clientHeight){p.scrollTop+=r.bottom-lim;r=e.getBoundingClientRect();if(r.bottom<=lim)break}p=p.parentElement}}
return String(Math.round(r.bottom))})()"""
        const val FIELD_RECT_JS = """(()=>{let e=document.activeElement;if(!e||e===document.body)return null;
e.scrollIntoView({block:'nearest'});const r=e.getBoundingClientRect();return r.bottom})()"""
        /** Apakah yang sedang aktif di halaman adalah kolom ketik (termasuk di dalam iframe yang bisa dibaca). */
        const val FOCUS_JS = """(()=>{let e=document.activeElement;try{while(e&&e.tagName==='IFRAME'&&e.contentDocument)e=e.contentDocument.activeElement}catch(x){}
if(!e)return false;if(e.isContentEditable)return true;if(e.tagName==='TEXTAREA')return !e.readOnly&&!e.disabled;
if(e.tagName!=='INPUT'||e.readOnly||e.disabled)return false;
return !/^(button|checkbox|radio|submit|reset|range|color|file|image|hidden)$/i.test(e.type||'')})()"""
    }
}
