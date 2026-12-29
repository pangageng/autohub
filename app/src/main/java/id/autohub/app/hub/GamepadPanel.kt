package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import id.autohub.app.linux.LinuxSession
import id.autohub.app.ruang.RuangLink
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * HP jadi pengendali game yang tampil di layar mobil.
 * Game di Ruang Virtual: gambar gamenya tampil langsung di HP dan semua jari diteruskan ke titik yang sama (GameDiHp),
 * atau tombol gamepad. Sisanya tentang tombol:
 * HP jadi joystick untuk game web yang tampil di layar mobil (Chrome komputer). Semua jari di HP terbaca
 * (multi-sentuh penuh), tiap kontrol mengirim tombol keyboard ke halaman game. Tata letak bisa diatur seperti
 * di Mobile Legends/PUBG: tambah, hapus, pindah, ukuran, bentuk, transparansi, fungsi; disimpan per situs game.
 * Tidak lewat jaringan: HP dan Chrome komputer ada di HP yang sama, jadi tetap lancar saat Android Auto nirkabel.
 */
@SuppressLint("ViewConstructor")
class GamepadPanel(
    context: Context,
    /** true: game di Ruang Virtual (aplikasi Android); false: game web di Chrome komputer. */
    private val ruang: Boolean = false,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    /** type: "dpad" (4/8 arah), "btn" (satu tombol), "steer" (setir satu jari: geser kiri/kanan belok, tarik ke bawah rem). */
    class Pad(var type: String, var key: String, var x: Float, var y: Float, var size: Float, var alpha: Float, var round: Boolean) {
        fun json() = JSONObject().put("t", type).put("k", key).put("x", x).put("y", y).put("s", size).put("a", alpha).put("r", round)
        companion object {
            fun of(o: JSONObject) = Pad(o.getString("t"), o.optString("k", " "), o.getDouble("x").toFloat(), o.getDouble("y").toFloat(),
                o.getDouble("s").toFloat(), o.getDouble("a").toFloat(), o.optBoolean("r", true))
        }
    }

    private val site = if (ruang) "ruang:" + (RuangLink.paketTerakhir ?: "umum")
        else (if (WebKunci.aktif()) WebKunci.web?.url else LinuxSession.currentUrl)?.let { AppWeb.host(it) }?.takeIf { it.isNotEmpty() } ?: "umum"
    private val siteLabel = if (ruang) RuangLink.paketTerakhir?.let { PhoneApps.label(context, it) } ?: "Ruang Virtual" else site
    /** Game di Ruang Virtual: "sentuh" = tiap kontrol menyentuh layar game di titik yang sama (untuk game sentuh),
     *  "gamepad" = tombol gamepad asli (untuk game yang mendukung stik). */
    private var kirim = if (ruang) context.getSharedPreferences("gamepad", Context.MODE_PRIVATE).getString("kirim_$site", "sentuh")!! else "kunci"
    private val antre = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val prefs = context.getSharedPreferences("gamepad", Context.MODE_PRIVATE)
    private var pads: MutableList<Pad> = load()
    private var editing = false
    private var selected: Pad? = null
    private val surface = PadSurface()
    private val top = LinearLayout(context)
    private val editBar = LinearLayout(context)
    private val title = TextView(context)
    private val gulirAtas = scroll(top)
    private val gulirBawah = scroll(editBar)
    private val langsung get() = ruang && kirim == "sentuh"
    private val gameDiHp = if (ruang) GameDiHp(context, ::sentuhGame, ::releaseAll) else null

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF0B0F14.toInt())
        keepScreenOn = true
        top.gravity = Gravity.CENTER_VERTICAL; top.setPadding(dp(6), dp(4), dp(6), dp(4))
        editBar.gravity = Gravity.CENTER_VERTICAL; editBar.setPadding(dp(6), dp(4), dp(6), dp(4))
        susun()
    }

    /** Gambar game memenuhi layar, atau tombol-tombol dengan bilahnya. */
    private fun susun() {
        removeAllViews()
        if (langsung && gameDiHp != null) {
            addView(LinearLayout(context).apply {
                orientation = VERTICAL; setPadding(0, dp(6), 0, dp(6))
                addView(sudut("✕", "Tutup joystick") { releaseAll(); onClose() }, LayoutParams(-1, dp(44)))
                addView(View(context), LayoutParams(-1, 0, 1f))
                addView(sudut("🎮", "Pakai tombol gamepad") { gantiKirim() }, LayoutParams(-1, dp(44)))
            }, LayoutParams(dp(44), -1))
            orientation = HORIZONTAL
            addView(gameDiHp, LayoutParams(0, -1, 1f))
            isFocusableInTouchMode = true; post { requestFocus() }
            return
        }
        orientation = VERTICAL
        addView(gulirAtas, LayoutParams(-1, dp(52)))
        addView(surface, LayoutParams(-1, 0, 1f))
        addView(gulirBawah, LayoutParams(-1, dp(52)))
        buildBars()
    }

    private fun sudut(tanda: String, nama: String, aksi: () -> Unit) = TextView(context).apply {
        text = tanda; textSize = 20f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER; contentDescription = nama
        setOnClickListener { aksi() }
    }

    private fun gantiKirim() {
        releaseAll()
        kirim = if (kirim == "sentuh") "gamepad" else "sentuh"
        prefs.edit().putString("kirim_$site", kirim).apply()
        toast(if (kirim == "sentuh") "Mainkan langsung di gambar game"
            else "Tombol gamepad, untuk game yang mendukung stik. Bila gamenya diam, kembali ke gambar game")
        susun()
    }

    // ---------------- gamepad Bluetooth yang tersambung ke HP ----------------
    // Android mengirimnya ke layar HP, jadi diteruskan ke game di layar mobil selama joystick ini terbuka.

    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        if (!ruang || !e.isFromSource(android.view.InputDevice.SOURCE_GAMEPAD) && !android.view.KeyEvent.isGamepadButton(e.keyCode)) return super.dispatchKeyEvent(e)
        if (blockedByDriving()) return true
        send { val r = RuangLink.kunci(e); if (uji) android.util.Log.i("AutoHub", "JOYSTICK-RUANG bluetooth ${e.keyCode} hasil=$r") }
        return true
    }

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (!ruang || !e.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK)) return super.dispatchGenericMotionEvent(e)
        if (blockedByDriving()) return true
        val salinan = MotionEvent.obtain(e)
        send { RuangLink.sentuh(salinan, false); salinan.recycle() }
        return true
    }

    // Pegangan joystick paling nyaman mendatar (seperti stik game), dan tombol tidak saling menimpa.
    private var oldOrientation: Int? = null
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        (context as? android.app.Activity)?.let { a ->
            if (oldOrientation == null) oldOrientation = a.requestedOrientation
            a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            // Baris status dan navigasi HP disembunyikan, supaya tidak tertekan saat bermain
            a.window.insetsController?.run {
                systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(android.view.WindowInsets.Type.systemBars())
            }
        }
    }
    override fun onDetachedFromWindow() {
        releaseAll()
        oldOrientation?.let { o -> (context as? android.app.Activity)?.requestedOrientation = o }
        oldOrientation = null
        (context as? android.app.Activity)?.window?.insetsController?.show(android.view.WindowInsets.Type.systemBars())
        super.onDetachedFromWindow()
    }

    // ---------------- tata letak ----------------

    private fun presets(): List<Pair<String, List<Pad>>> = listOf(
        "Balap satu jari" to listOf(Pad("steer", "", 0.36f, 0.55f, 260f, 0.55f, true), Pad("btn", " ", 0.86f, 0.62f, 110f, 0.6f, true)),
        "Arah + 2 tombol" to listOf(Pad("dpad", "arrows", 0.2f, 0.6f, 220f, 0.55f, true), Pad("btn", "z", 0.74f, 0.7f, 100f, 0.6f, true), Pad("btn", "x", 0.88f, 0.48f, 100f, 0.6f, true)),
        "Arcade" to listOf(Pad("dpad", "arrows", 0.2f, 0.6f, 220f, 0.55f, true), Pad("btn", " ", 0.7f, 0.78f, 84f, 0.6f, true),
            Pad("btn", "Enter", 0.88f, 0.78f, 84f, 0.6f, true), Pad("btn", "Shift", 0.7f, 0.36f, 84f, 0.6f, true), Pad("btn", "Control", 0.88f, 0.36f, 84f, 0.6f, true)),
        "WASD + mouse kiri" to listOf(Pad("dpad", "wasd", 0.2f, 0.6f, 220f, 0.55f, true), Pad("btn", " ", 0.84f, 0.65f, 110f, 0.6f, true)),
    )

    private fun load(): MutableList<Pad> {
        val raw = prefs.getString(site, null) ?: prefs.getString("umum", null)
        if (raw != null) try { val a = JSONArray(raw); return MutableList(a.length()) { Pad.of(a.getJSONObject(it)) } } catch (_: Throwable) {}
        return presets()[1].second.toMutableList()
    }

    private fun save() {
        val a = JSONArray(); pads.forEach { a.put(it.json()) }
        prefs.edit().putString(site, a.toString()).apply()
    }

    // ---------------- bilah atas/bawah ----------------

    private fun buildBars() {
        top.removeAllViews(); editBar.removeAllViews()
        top.addView(btn("✕ Tutup") { releaseAll(); onClose() })
        title.apply { text = "🎮  $siteLabel"; setTextColor(0xCCFFFFFF.toInt()); textSize = 15f; setPadding(dp(10), 0, dp(10), 0) }
        top.addView(title)
        if (!editing) {
            top.addView(btn("✏ Atur tombol") { editing = true; selected = null; buildBars(); surface.invalidate() })
            top.addView(btn("⇄ Tata letak") {
                val list = presets()
                val i = (prefs.getInt("preset_$site", 1) + 1) % list.size
                prefs.edit().putInt("preset_$site", i).apply()
                pads = list[i].second.map { Pad(it.type, it.key, it.x, it.y, it.size, it.alpha, it.round) }.toMutableList()
                save(); toast(list[i].first); surface.invalidate()
            })
            if (ruang) top.addView(btn("🖐 Mainkan di gambar game") { gantiKirim() })
            editBar.addView(TextView(context).apply {
                text = "Game tampil di layar mobil. Sentuh kontrol di HP ini; semua jari terbaca bersamaan."
                setTextColor(0x99FFFFFF.toInt()); textSize = 13f
            })
            return
        }
        top.addView(btn("＋ Tombol") { add(Pad("btn", " ", 0.5f, 0.5f, 100f, 0.6f, true)) })
        top.addView(btn("＋ Arah") { add(Pad("dpad", "arrows", 0.3f, 0.5f, 200f, 0.55f, true)) })
        top.addView(btn("＋ Setir") { add(Pad("steer", "", 0.4f, 0.5f, 240f, 0.55f, true)) })
        top.addView(btn("✓ Selesai") { editing = false; selected = null; save(); buildBars(); surface.invalidate() })
        val p = selected
        if (p == null) {
            editBar.addView(TextView(context).apply {
                text = "Seret kontrol untuk memindahkan. Ketuk satu kontrol untuk mengubah ukuran, bentuk, transparansi, atau fungsinya."
                setTextColor(0x99FFFFFF.toInt()); textSize = 13f
            })
            return
        }
        editBar.addView(btn("Ukuran −") { p.size = (p.size - 15f).coerceAtLeast(50f); surface.invalidate() })
        editBar.addView(btn("Ukuran ＋") { p.size = (p.size + 15f).coerceAtMost(420f); surface.invalidate() })
        editBar.addView(btn("Lebih bening") { p.alpha = (p.alpha - 0.15f).coerceAtLeast(0.1f); surface.invalidate() })
        editBar.addView(btn("Lebih jelas") { p.alpha = (p.alpha + 0.15f).coerceAtMost(1f); surface.invalidate() })
        editBar.addView(btn(if (p.round) "Bentuk: bulat" else "Bentuk: kotak") { p.round = !p.round; buildBars(); surface.invalidate() })
        editBar.addView(btn("Fungsi: ${keyName(p)}") {
            when (p.type) {
                "btn" -> { val i = (KEYS.indexOf(p.key) + 1) % KEYS.size; p.key = KEYS[i] }
                "dpad" -> p.key = if (p.key == "arrows") "wasd" else "arrows"
                "steer" -> { p.type = "dpad"; p.key = "arrows" }
            }
            buildBars(); surface.invalidate()
        })
        editBar.addView(btn("🗑 Hapus") { pads.remove(p); selected = null; buildBars(); surface.invalidate() })
    }

    private fun add(p: Pad) { pads.add(p); selected = p; buildBars(); surface.invalidate() }

    private fun keyName(p: Pad): String = when (p.type) {
        "dpad" -> if (p.key == "wasd") "WASD" else "Panah"
        "steer" -> "Setir"
        else -> label(p.key)
    }

    private fun label(k: String) = when (k) {
        " " -> "Spasi"; "Enter" -> "Enter"; "Shift" -> "Shift"; "Control" -> "Ctrl"; "Escape" -> "Esc"
        "ArrowUp" -> "↑"; "ArrowDown" -> "↓"; "ArrowLeft" -> "←"; "ArrowRight" -> "→"
        else -> k.uppercase()
    }

    // ---------------- sentuhan & tombol ----------------

    /** Tombol yang sedang ditekan oleh tiap jari (id jari -> kumpulan tombol). */
    private val held = HashMap<Int, Set<String>>()
    private val fingerPad = HashMap<Int, Pad>()
    private val down = HashMap<String, Int>() // tombol -> jumlah jari yang menahannya

    private fun press(finger: Int, keys: Set<String>) {
        val before = held[finger] ?: emptySet()
        (before - keys).forEach { k -> val n = (down[k] ?: 1) - 1; if (n <= 0) { down.remove(k); sendKey(k, false) } else down[k] = n }
        (keys - before).forEach { k -> val n = (down[k] ?: 0) + 1; down[k] = n; if (n == 1) sendKey(k, true) }
        if (keys.isEmpty()) held.remove(finger) else held[finger] = keys
    }

    private fun sendKey(k: String, isDown: Boolean) {
        if (!ruang) { WebKunci.kirim(k, isDown); return }
        val code = padKey(k)
        val t = android.os.SystemClock.uptimeMillis()
        val src = if (code in 19..22) android.view.InputDevice.SOURCE_DPAD or android.view.InputDevice.SOURCE_GAMEPAD else android.view.InputDevice.SOURCE_GAMEPAD
        val e = android.view.KeyEvent(t, t, if (isDown) android.view.KeyEvent.ACTION_DOWN else android.view.KeyEvent.ACTION_UP, code, 0, 0,
            android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, src)
        send { val r = RuangLink.kunci(e); if (uji) android.util.Log.i("AutoHub", "JOYSTICK-RUANG tombol $code turun=$isDown hasil=$r") }
    }

    private fun releaseAll() {
        held.keys.toList().forEach { press(it, emptySet()) }
        // Dibatalkan, bukan diangkat: jangan sampai terbaca game sebagai ketukan
        if (touches.isNotEmpty()) { sendTouches(MotionEvent.ACTION_CANCEL, -1); touches.clear() }
        fingerPad.clear()
    }

    // ---------------- sentuhan ke game di Ruang Virtual ----------------

    /** Jari HP yang sedang menyentuh layar game (id jari -> titik di layar virtual). */
    private val touches = LinkedHashMap<Int, Pair<Float, Float>>()
    private var touchDownTime = 0L

    private fun toGame(x: Float, y: Float): Pair<Float, Float>? {
        val w = RuangLink.lebar; val h = RuangLink.tinggi
        val g = gameDiHp?.gambar ?: return null
        if (w <= 0 || h <= 0 || g.width <= 0 || g.height <= 0) return null
        return (x / g.width * w).coerceIn(0f, w - 1f) to (y / g.height * h).coerceIn(0f, h - 1f)
    }

    /** Jari di gambar game, diteruskan apa adanya ke titik yang sama. */
    private fun sentuhGame(e: MotionEvent) {
        if (blockedByDriving()) return
        val i = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { releaseAll(); touchDown(e.getPointerId(i), e.getX(i), e.getY(i)) }
            MotionEvent.ACTION_POINTER_DOWN -> touchDown(e.getPointerId(i), e.getX(i), e.getY(i))
            MotionEvent.ACTION_MOVE -> {
                var ada = false
                for (k in 0 until e.pointerCount) ada = touchMove(e.getPointerId(k), e.getX(k), e.getY(k)) || ada
                if (ada) sendTouches(MotionEvent.ACTION_MOVE, -1)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> { touchMove(e.getPointerId(i), e.getX(i), e.getY(i)); touchUp(e.getPointerId(i)) }
            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
    }

    private fun touchDown(id: Int, x: Float, y: Float) {
        val p = toGame(x, y) ?: return
        val first = touches.isEmpty()
        touches[id] = p
        if (first) touchDownTime = android.os.SystemClock.uptimeMillis()
        sendTouches(if (first) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN, id)
    }

    private fun touchMove(id: Int, x: Float, y: Float): Boolean {
        if (id !in touches) return false
        touches[id] = toGame(x, y) ?: return false
        return true
    }

    private fun touchUp(id: Int) {
        if (id !in touches) return
        sendTouches(if (touches.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP, id)
        touches.remove(id)
    }

    private fun sendTouches(action: Int, id: Int) {
        val ids = touches.keys.toList()
        val n = ids.size
        val props = Array(n) { MotionEvent.PointerProperties().apply { this.id = ids[it]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(n) { MotionEvent.PointerCoords().apply { x = touches[ids[it]]!!.first; y = touches[ids[it]]!!.second; pressure = 1f; size = 1f } }
        val idx = ids.indexOf(id).coerceAtLeast(0)
        val act = if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) action or (idx shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else action
        val e = MotionEvent.obtain(touchDownTime, android.os.SystemClock.uptimeMillis(), act, n, props, coords, 0, 0, 1f, 1f, 0, 0,
            android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
        send {
            if (uji) android.util.Log.i("AutoHub", "JOYSTICK-RUANG sentuh aksi=${action} jari=$n hasil=${RuangLink.sentuh(e, true)}")
            else RuangLink.sentuh(e, false)
            e.recycle()
        }
    }

    private fun send(k: () -> Unit) { try { antre.execute(k) } catch (_: Throwable) {} }

    private var driveWarned = false
    /** Saat mobil berjalan game ditutup, jadi joystick tidak mengirim apa pun. */
    private fun blockedByDriving(): Boolean {
        if (!DriveState.moving) { driveWarned = false; return false }
        releaseAll()
        if (!driveWarned) { driveWarned = true; toast("Joystick tersedia saat mobil berhenti") }
        return true
    }

    private fun keysFor(p: Pad, dx: Float, dy: Float): Set<String> {
        val r = p.size * resources.displayMetrics.density / 2f
        return when (p.type) {
            "btn" -> setOf(p.key)
            "dpad" -> {
                if (hypot(dx, dy) < r * 0.22f) return emptySet()
                val (u, d, l, rt) = if (p.key == "wasd") listOf("w", "s", "a", "d") else listOf("ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight")
                val ang = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).let { if (it < 0) it + 360 else it }
                // 8 arah: serong menekan dua tombol
                val out = HashSet<String>()
                if (ang < 67.5 || ang > 292.5) out += rt
                if (ang in 112.5..247.5) out += l
                if (ang in 22.5..157.5) out += d
                if (ang in 202.5..337.5) out += u
                out
            }
            "steer" -> {
                // Gas otomatis selama jari menempel; geser kiri/kanan = belok; tarik ke bawah = rem (gas dilepas)
                val out = HashSet<String>()
                if (dy > r * 0.35f) out += "ArrowDown" else out += "ArrowUp"
                if (dx < -r * 0.25f) out += "ArrowLeft" else if (dx > r * 0.25f) out += "ArrowRight"
                out
            }
            else -> emptySet()
        }
    }

    private inner class PadSurface : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat() }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
        private var dragPad: Pad? = null
        private var dragDX = 0f; private var dragDY = 0f
        private var moved = false

        private fun cx(p: Pad) = p.x * width
        private fun cy(p: Pad) = p.y * height
        private fun radius(p: Pad) = p.size * resources.displayMetrics.density / 2f

        private fun hit(x: Float, y: Float): Pad? = pads.lastOrNull { p ->
            val r = radius(p); if (p.round) hypot(x - cx(p), y - cy(p)) <= r * 1.1f else abs(x - cx(p)) <= r * 1.1f && abs(y - cy(p)) <= r * 1.1f
        }

        override fun onDraw(c: Canvas) {
            pads.forEach { p ->
                val r = radius(p); val x = cx(p); val y = cy(p)
                val active = fingerPad.values.any { it === p }
                fill.color = Color.argb((p.alpha * 255).toInt(), if (active) 80 else 255, if (active) 160 else 255, 255)
                fill.alpha = ((if (active) 0.8f else p.alpha) * 140).toInt()
                stroke.color = if (editing && p === selected) 0xFF34C77B.toInt() else Color.argb((p.alpha * 255).toInt(), 255, 255, 255)
                if (p.round) { c.drawCircle(x, y, r, fill); c.drawCircle(x, y, r, stroke) }
                else { val rect = RectF(x - r, y - r, x + r, y + r); c.drawRoundRect(rect, r * 0.2f, r * 0.2f, fill); c.drawRoundRect(rect, r * 0.2f, r * 0.2f, stroke) }
                text.alpha = (min(1f, p.alpha + 0.3f) * 255).toInt()
                when (p.type) {
                    "btn" -> { text.textSize = r * 0.5f; c.drawText(label(p.key), x, y + r * 0.18f, text) }
                    "dpad" -> {
                        text.textSize = r * 0.32f
                        val (u, d, l, rt) = if (p.key == "wasd") listOf("W", "S", "A", "D") else listOf("▲", "▼", "◀", "▶")
                        c.drawText(u, x, y - r * 0.55f, text); c.drawText(d, x, y + r * 0.7f, text)
                        c.drawText(l, x - r * 0.62f, y + r * 0.1f, text); c.drawText(rt, x + r * 0.62f, y + r * 0.1f, text)
                    }
                    "steer" -> {
                        text.textSize = r * 0.2f
                        c.drawText("◀ belok   belok ▶", x, y, text); c.drawText("tarik ▼ rem · tahan = gas", x, y + r * 0.35f, text)
                    }
                }
            }
            if (pads.isEmpty()) { text.textSize = dp(16).toFloat(); text.alpha = 160; c.drawText("Ketuk ✏ Atur tombol lalu tambah kontrol", width / 2f, height / 2f, text) }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (editing) return editTouch(e)
            if (blockedByDriving()) { invalidate(); return true }
            val i = e.actionIndex
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val id = e.getPointerId(i)
                    val p = hit(e.getX(i), e.getY(i)) ?: return true
                    fingerPad[id] = p
                    press(id, keysFor(p, e.getX(i) - cx(p), e.getY(i) - cy(p)))
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    for (k in 0 until e.pointerCount) {
                        val id = e.getPointerId(k); val p = fingerPad[id] ?: continue
                        if (p.type != "btn") press(id, keysFor(p, e.getX(k) - cx(p), e.getY(k) - cy(p)))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                    val id = e.getPointerId(i)
                    press(id, emptySet())
                    fingerPad.remove(id); invalidate()
                }
                MotionEvent.ACTION_CANCEL -> { releaseAll(); invalidate() }
            }
            return true
        }

        private fun editTouch(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragPad = hit(e.x, e.y); moved = false
                    dragPad?.let { dragDX = e.x - cx(it); dragDY = e.y - cy(it) }
                }
                MotionEvent.ACTION_MOVE -> dragPad?.let { p ->
                    moved = true
                    p.x = ((e.x - dragDX) / width).coerceIn(0.05f, 0.95f); p.y = ((e.y - dragDY) / height).coerceIn(0.05f, 0.95f)
                    invalidate()
                }
                MotionEvent.ACTION_UP -> { selected = dragPad; dragPad = null; buildBars(); invalidate() }
            }
            return true
        }
    }

    fun release() { releaseAll(); save(); antre.shutdown() }

    /** Uji: dua jari menahan gambar game bersamaan, lalu satu tombol sebagai gamepad. */
    fun ujiDuaJari() {
        val g = gameDiHp?.gambar ?: return
        val t = android.os.SystemClock.uptimeMillis()
        val w = g.width.toFloat(); val h = g.height.toFloat()
        val pr = Array(2) { k -> MotionEvent.PointerProperties().apply { id = k; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val co = arrayOf(MotionEvent.PointerCoords().apply { x = 0.25f * w; y = 0.6f * h }, MotionEvent.PointerCoords().apply { x = 0.75f * w; y = 0.6f * h })
        fun jari(aksi: Int, n: Int) { val e = MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), aksi, n, pr, co, 0, 0, 1f, 1f, 0, 0, 0, 0); g.dispatchTouchEvent(e); e.recycle() }
        val kedua = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        jari(MotionEvent.ACTION_DOWN, 1); jari(MotionEvent.ACTION_POINTER_DOWN or kedua, 2)
        postDelayed({
            jari(MotionEvent.ACTION_POINTER_UP or kedua, 2); jari(MotionEvent.ACTION_UP, 1)
            press(0, setOf(" "))
            postDelayed({ press(0, emptySet()) }, 300)
        }, 1500)
    }

    // ---------------- bantuan ----------------

    private fun scroll(v: View) = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(v, FrameLayout.LayoutParams(-2, -1)) }

    private fun btn(s: String, click: () -> Unit) = TextView(context).apply {
        text = s; setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
        setPadding(dp(14), 0, dp(14), 0)
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0x26FFFFFF) }
        setOnClickListener { click() }
        layoutParams = LayoutParams(-2, dp(40)).apply { rightMargin = dp(6) }
    }

    private fun toast(s: String) = android.widget.Toast.makeText(context, s, android.widget.Toast.LENGTH_SHORT).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        @Volatile var uji = false
        /** Nama tombol joystick -> tombol gamepad Android (untuk game di Ruang Virtual). */
        fun padKey(k: String): Int = when (k) {
            "ArrowUp", "w" -> android.view.KeyEvent.KEYCODE_DPAD_UP
            "ArrowDown", "s" -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
            "ArrowLeft", "a" -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
            "ArrowRight", "d" -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
            " ", "z" -> android.view.KeyEvent.KEYCODE_BUTTON_A
            "x" -> android.view.KeyEvent.KEYCODE_BUTTON_B
            "c", "Shift" -> android.view.KeyEvent.KEYCODE_BUTTON_X
            "f", "Control" -> android.view.KeyEvent.KEYCODE_BUTTON_Y
            "q" -> android.view.KeyEvent.KEYCODE_BUTTON_L1
            "e" -> android.view.KeyEvent.KEYCODE_BUTTON_R1
            "r" -> android.view.KeyEvent.KEYCODE_BUTTON_R2
            "Enter" -> android.view.KeyEvent.KEYCODE_BUTTON_START
            "Escape" -> android.view.KeyEvent.KEYCODE_BUTTON_SELECT
            "1" -> android.view.KeyEvent.KEYCODE_1; "2" -> android.view.KeyEvent.KEYCODE_2; "3" -> android.view.KeyEvent.KEYCODE_3
            else -> android.view.KeyEvent.KEYCODE_BUTTON_A
        }
        val KEYS = listOf(" ", "Enter", "z", "x", "c", "a", "s", "d", "w", "q", "e", "r", "f", "Shift", "Control", "ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight", "1", "2", "3", "Escape")
    }
}
