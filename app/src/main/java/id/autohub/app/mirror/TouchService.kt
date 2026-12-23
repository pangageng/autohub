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

    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home() = performGlobalAction(GLOBAL_ACTION_HOME)

    companion object {
        private const val TAG = "AutoHub"
        @Volatile var instance: TouchService? = null
        @Volatile var foreground: String? = null
        @Volatile var onForeground: ((String) -> Unit)? = null
    }
}
