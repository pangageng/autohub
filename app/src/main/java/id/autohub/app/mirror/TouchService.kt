package id.autohub.app.mirror

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

/**
 * Meneruskan ketukan dan geseran dari layar mobil ke layar ponsel saat mirroring.
 * Diaktifkan otomatis oleh pemasang AutoHub.
 */
class TouchService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var sx = 0f; private var sy = 0f; private var ex = 0f; private var ey = 0f
    private var collecting = false
    private val flush = Runnable { sendSwipe() }

    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun tap(x: Float, y: Float) {
        val p = Path().apply { moveTo(x, y) }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 50)).build(), null, null)
    }

    /** Kumpulkan potongan geser dari mobil lalu kirim sebagai satu usapan. */
    fun scroll(x: Float, y: Float, dx: Float, dy: Float) {
        if (!collecting) { collecting = true; sx = x; sy = y; ex = x; ey = y }
        ex -= dx; ey -= dy
        handler.removeCallbacks(flush)
        handler.postDelayed(flush, 90)
    }

    private fun sendSwipe() {
        collecting = false
        val p = Path().apply { moveTo(sx, sy); lineTo(ex.coerceAtLeast(0f), ey.coerceAtLeast(0f)) }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 220)).build(), null, null)
    }

    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home() = performGlobalAction(GLOBAL_ACTION_HOME)

    companion object {
        @Volatile var instance: TouchService? = null
    }
}
