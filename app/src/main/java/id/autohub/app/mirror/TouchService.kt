package id.autohub.app.mirror

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * Meneruskan ketukan dan geseran dari layar mobil ke layar ponsel saat mirroring.
 * Geseran dikirim langsung sepanjang jari bergerak (gerakan bersambung), jadi daftar dan halaman
 * ikut bergerak seketika seperti menyentuh HP sendiri, bukan satu usapan setelah jari diangkat.
 */
class TouchService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var stroke: GestureDescription.StrokeDescription? = null
    private var lastX = 0f; private var lastY = 0f
    private var targetX = 0f; private var targetY = 0f
    private var inFlight = false
    private var ending = false
    private val endDrag = Runnable { finishDrag() }

    override fun onServiceConnected() { instance = this; Log.i(TAG, "layanan sentuh aktif") }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Aplikasi yang sedang tampil di HP (untuk Mirroring saat mobil berjalan)
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (DriveSafeApps.isTransient(this, pkg) || pkg == foreground) return
        foreground = pkg
        Log.i(TAG, "aplikasi di HP: $pkg")
        handler.post { LandscapeLock.aplikasiDepan(applicationContext, pkg) }
        onForeground?.let { cb -> handler.post { cb(pkg) } }
    }
    override fun onInterrupt() {}

    /**
     * Sistem kadang memutus layanan ini tanpa mematikannya: ia masih tampak aktif, tetapi semua sentuhan ditolak
     * (uji mobil tiruan 1 Jan 2027: satu putaran penuh). Anggap mati lalu sambungkan ulang.
     */
    private fun terputus() {
        if (instance !== this) return
        instance = null; reset()
        Log.w(TAG, "layanan sentuh terputus dari sistem, disambungkan ulang")
        TouchHelp.ensure(applicationContext)
    }

    fun tap(x: Float, y: Float, ulangi: Boolean = true) {
        if (stroke != null) { handler.removeCallbacks(endDrag); finishDrag() }
        val p = Path().apply { moveTo(x, y) }
        val ok = dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 40)).build(), null, null)
        Log.i(TAG, "ketuk $x,$y terkirim=$ok")
        if (!ok) {
            terputus()
            // Ketukan yang hilang dikirim sekali lagi begitu layanan tersambung
            if (ulangi) handler.postDelayed({ instance?.tap(x, y, false) ?: TouchHelp.warn(applicationContext) }, 1200)
        }
    }

    /** Potongan geser dari mobil (dx, dy = jarak jari bergerak ke arah sebaliknya, seperti onScroll). */
    fun scroll(x: Float, y: Float, dx: Float, dy: Float) {
        if (stroke == null && !inFlight) { lastX = x; lastY = y; targetX = x; targetY = y; ending = false }
        targetX = (targetX - dx).coerceAtLeast(1f); targetY = (targetY - dy).coerceAtLeast(1f)
        if (!inFlight) sendNext()
        handler.removeCallbacks(endDrag)
        handler.postDelayed(endDrag, 140)
    }

    private fun sendNext(last: Boolean = false) {
        // Gerakan bersambung harus dimulai tepat di titik akhir potongan sebelumnya
        var tx = targetX; var ty = targetY
        if (tx == lastX && ty == lastY) { if (!last) return; ty += 1f }
        val p = Path().apply { moveTo(lastX, lastY); lineTo(tx, ty) }
        val prev = stroke
        val s = try {
            if (prev == null) GestureDescription.StrokeDescription(p, 0, 24, !last)
            else prev.continueStroke(p, 0, 24, !last)
        } catch (t: Throwable) { Log.w(TAG, "geser gagal: $t"); reset(); return }
        stroke = if (last) null else s
        inFlight = true
        val sent = dispatchGesture(GestureDescription.Builder().addStroke(s).build(), object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) {
                inFlight = false; lastX = tx; lastY = ty
                if (last) return
                if (ending) finishDrag() else if (targetX != lastX || targetY != lastY) sendNext()
            }
            override fun onCancelled(g: GestureDescription?) { reset() }
        }, handler)
        if (!sent) terputus()
    }

    private fun finishDrag() {
        if (stroke == null) return
        if (inFlight) { ending = true; return }
        sendNext(last = true)
    }

    private fun reset() { stroke = null; inFlight = false; ending = false }

    // ---------------- banyak jari (Mirroring multi-sentuh) ----------------
    // Sistem menolak gerakan lanjutan yang dikirim sebelum gerakan sebelumnya benar-benar dijalankan, jadi
    // kiriman diantre: selalu satu kiriman berjalan, kiriman berikutnya membawa keadaan jari terbaru (posisi,
    // jari baru, jari yang terangkat). Ketukan sangat singkat yang selesai sebelum sempat dikirim tetap dikirim.
    private class Finger(var x: Float, var y: Float, var stroke: GestureDescription.StrokeDescription)
    private val want = LinkedHashMap<Int, Pair<Float, Float>>()   // jari yang sedang menempel di layar mobil
    private val sent = HashMap<Int, Finger>()                     // jari yang sudah dikirim ke HP
    private val quickTaps = ArrayList<Pair<Float, Float>>()
    private var multiBusy = false
    private var lastMulti = 0L

    fun motion(action: Int, index: Int, ids: IntArray, xs: FloatArray, ys: FloatArray, time: Long) {
        if (stroke != null) { handler.removeCallbacks(endDrag); reset() }
        for (k in ids.indices) {
            val up = action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL ||
                (action == android.view.MotionEvent.ACTION_POINTER_UP && k == index)
            if (up) {
                if (want.remove(ids[k]) != null && !sent.containsKey(ids[k])) quickTaps += xs[k] to ys[k]
            } else want[ids[k]] = xs[k] to ys[k]
        }
        if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) want.clear()
        if (action == android.view.MotionEvent.ACTION_POINTER_DOWN) Log.i(TAG, "SENTUH jari ke-${want.size}")
        pump()
    }

    // ---------------- tombol ditahan dari Android Auto templat (Mirroring dari Dashboard) ----------------
    // Mobil hanya mengirim ketukan dan geseran. Dalam mode game, ketukan menekan dan menahan jari di titik itu;
    // ketukan berikutnya di dekatnya mengangkatnya. Geseran menggerakkan jari terakhir yang ditahan.
    private var tahanTerakhir = -1

    /** true = jari ditekan dan ditahan, false = jari di titik itu diangkat. */
    fun tahan(x: Float, y: Float): Boolean {
        if (stroke != null) { handler.removeCallbacks(endDrag); reset() }
        val dekat = want.entries.firstOrNull { it.key >= TAHAN && kotlin.math.hypot(it.value.first - x, it.value.second - y) < 120f }
        if (dekat != null) {
            want.remove(dekat.key); if (tahanTerakhir == dekat.key) tahanTerakhir = want.keys.lastOrNull { it >= TAHAN } ?: -1
            Log.i(TAG, "TAHAN lepas jari ${dekat.key} di $x,$y (tertahan ${want.size})"); pump(); return false
        }
        val id = (TAHAN until TAHAN + 10).firstOrNull { it !in want && it !in sent } ?: return false
        want[id] = x to y; tahanTerakhir = id
        Log.i(TAG, "TAHAN tekan jari $id di $x,$y (tertahan ${want.size})"); pump(); return true
    }

    /** Geser jari terakhir yang ditahan (setir/joystick di game); false bila tidak ada jari ditahan. */
    fun geserTahan(dx: Float, dy: Float): Boolean {
        val w = want[tahanTerakhir] ?: return false
        want[tahanTerakhir] = (w.first + dx).coerceAtLeast(1f) to (w.second + dy).coerceAtLeast(1f); pump(); return true
    }

    fun lepasSemua() {
        val ada = want.keys.filter { it >= TAHAN }
        if (ada.isEmpty()) return
        ada.forEach { want.remove(it) }; tahanTerakhir = -1
        Log.i(TAG, "TAHAN semua jari dilepas"); pump()
    }

    fun jumlahTahan() = want.keys.count { it >= TAHAN }

    private fun pump() {
        if (multiBusy) return
        val now = android.os.SystemClock.uptimeMillis()
        val dur = (now - lastMulti).coerceIn(1L, 40L)
        val b = GestureDescription.Builder()
        var n = 0
        val max = GestureDescription.getMaxStrokeCount()
        // Ada perubahan? (jari baru, jari terangkat, jari bergeser, atau ketukan singkat)
        val changed = quickTaps.isNotEmpty() || want.keys.any { it !in sent } ||
            sent.any { (id, f) -> val w = want[id]; w == null || w.first != f.x || w.second != f.y }
        if (!changed) return
        // Setiap kiriman baru menggantikan kiriman sebelumnya, jadi jari yang diam juga ikut dikirim supaya tetap menempel.
        val next = HashMap<Int, Finger>()
        for ((id, f) in sent) {
            val w = want[id]
            val tx = w?.first ?: f.x; val ty = w?.second ?: f.y
            val p = Path().apply { moveTo(f.x, f.y); if (tx != f.x || ty != f.y) lineTo(tx, ty) }
            val s = try { f.stroke.continueStroke(p, 0, dur, w != null) } catch (t: Throwable) { null } ?: continue
            if (n < max) { b.addStroke(s); n++ }
            if (w != null) next[id] = Finger(tx, ty, s)
        }
        for ((id, w) in want) if (!sent.containsKey(id) && n < max) {
            val s = GestureDescription.StrokeDescription(Path().apply { moveTo(w.first, w.second) }, 0, 1, true)
            b.addStroke(s); n++
            next[id] = Finger(w.first, w.second, s)
        }
        for (t in quickTaps) if (n < max) {
            b.addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(t.first, t.second) }, 0, 40)); n++
        }
        quickTaps.clear()
        if (n == 0) return
        sent.clear(); sent.putAll(next)
        multiBusy = true; lastMulti = now
        val ok = dispatchGesture(b.build(), object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { multiBusy = false; pump() }
            override fun onCancelled(g: GestureDescription?) { multiBusy = false; sent.clear(); Log.w(TAG, "sentuhan banyak jari dibatalkan sistem"); pump() }
        }, handler)
        if (!ok) { multiBusy = false; sent.clear(); terputus() }
    }

    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home() = performGlobalAction(GLOBAL_ACTION_HOME)

    companion object {
        private const val TAHAN = 100
        private const val TAG = "AutoHub"
        @Volatile var instance: TouchService? = null
        @Volatile var foreground: String? = null
        @Volatile var onForeground: ((String) -> Unit)? = null
    }
}
