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
        onForeground?.let { cb -> handler.post { cb(pkg) } }
    }
    override fun onInterrupt() {}

    fun tap(x: Float, y: Float) {
        if (stroke != null) { handler.removeCallbacks(endDrag); finishDrag() }
        val p = Path().apply { moveTo(x, y) }
        val ok = dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 40)).build(), null, null)
        Log.i(TAG, "ketuk $x,$y terkirim=$ok")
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
        if (!sent) reset()
    }

    private fun finishDrag() {
        if (stroke == null) return
        if (inFlight) { ending = true; return }
        sendNext(last = true)
    }

    private fun reset() { stroke = null; inFlight = false; ending = false }

    // ---------------- banyak jari (Mirroring multi-sentuh) ----------------
    private class Finger(var x: Float, var y: Float, var t: Long, var stroke: GestureDescription.StrokeDescription)
    private val fingers = HashMap<Int, Finger>()

    /**
     * Satu kejadian sentuh dari layar mobil (sudah dalam koordinat HP). Setiap jari jadi satu goresan bersambung;
     * setiap kiriman memuat semua jari yang sedang menempel, supaya jari yang diam tidak dianggap terangkat.
     */
    fun motion(action: Int, index: Int, ids: IntArray, xs: FloatArray, ys: FloatArray, time: Long) {
        if (stroke != null) { handler.removeCallbacks(endDrag); reset() }
        val b = GestureDescription.Builder()
        var n = 0
        val seen = HashSet<Int>()
        for (k in ids.indices) {
            val id = ids[k]; val x = xs[k]; val y = ys[k]
            seen.add(id)
            val down = action == android.view.MotionEvent.ACTION_DOWN || (action == android.view.MotionEvent.ACTION_POINTER_DOWN && k == index)
            val up = action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL ||
                (action == android.view.MotionEvent.ACTION_POINTER_UP && k == index)
            val f = fingers[id]
            val s = try {
                if (down || f == null) {
                    GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 1, !up)
                } else {
                    val p = Path().apply { moveTo(f.x, f.y); if (x != f.x || y != f.y) lineTo(x, y) }
                    f.stroke.continueStroke(p, 0, (time - f.t).coerceIn(1L, 100L), !up)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "jari $id: $t")
                GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 1, !up)
            }
            if (up) fingers.remove(id) else fingers[id] = Finger(x, y, time, s)
            if (n < GestureDescription.getMaxStrokeCount()) { b.addStroke(s); n++ }
        }
        fingers.keys.retainAll(seen)
        if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) fingers.clear()
        if (n > 0 && !dispatchGesture(b.build(), null, handler)) fingers.clear()
        if (action == android.view.MotionEvent.ACTION_POINTER_DOWN) Log.i(TAG, "SENTUH jari ke-${ids.size}")
    }

    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home() = performGlobalAction(GLOBAL_ACTION_HOME)

    companion object {
        private const val TAG = "AutoHub"
        @Volatile var instance: TouchService? = null
        @Volatile var foreground: String? = null
        @Volatile var onForeground: ((String) -> Unit)? = null
    }
}
