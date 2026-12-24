package id.autohub.app.car

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/** Mengubah sentuhan dari layar mobil menjadi sentuhan di tampilan AutoHub. */
class TouchInjector(private val target: () -> View?) {
    /** Geseran khusus (mis. maju/mundur video). first = awal geseran; true = geseran diambil alih. */
    interface DragHook { fun carDrag(dx: Float, dy: Float, first: Boolean): Boolean; fun carDragEnd() }
    private var hooked = false
    private val handler = Handler(Looper.getMainLooper())
    private var downTime = 0L
    private var x = 0f
    private var y = 0f
    private var dragging = false
    private val endDrag = Runnable { finishDrag() }

    fun click(cx: Float, cy: Float) {
        finishDrag()
        val v = target() ?: return
        val t = SystemClock.uptimeMillis()
        send(v, t, t, MotionEvent.ACTION_DOWN, cx, cy)
        send(v, t, t + 40, MotionEvent.ACTION_UP, cx, cy)
        x = cx; y = cy
    }

    /** distanceX/Y mengikuti GestureDetector: positif = jari bergerak ke kiri/atas. */
    fun scroll(distanceX: Float, distanceY: Float) {
        val v = target() ?: return
        val now = SystemClock.uptimeMillis()
        val hook = v as? DragHook
        if (!dragging) hooked = hook?.carDrag(-distanceX, -distanceY, true) == true
        if (hooked) {
            if (dragging) hook?.carDrag(-distanceX, -distanceY, false)
            dragging = true
            handler.removeCallbacks(endDrag)
            handler.postDelayed(endDrag, 250)
            return
        }
        if (!dragging) {
            dragging = true
            downTime = now
            if (x <= 0f && y <= 0f) { x = v.width / 2f; y = v.height / 2f }
            send(v, downTime, now, MotionEvent.ACTION_DOWN, x, y)
        }
        x = (x - distanceX).coerceIn(1f, v.width - 1f)
        y = (y - distanceY).coerceIn(1f, v.height - 1f)
        send(v, downTime, now, MotionEvent.ACTION_MOVE, x, y)
        handler.removeCallbacks(endDrag)
        handler.postDelayed(endDrag, 80)
    }

    private fun finishDrag() {
        handler.removeCallbacks(endDrag)
        if (!dragging) return
        dragging = false
        val v = target() ?: return
        if (hooked) { hooked = false; (v as? DragHook)?.carDragEnd(); return }
        send(v, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y)
        x = v.width / 2f; y = v.height / 2f
    }

    private fun send(v: View, down: Long, time: Long, action: Int, px: Float, py: Float) {
        val e = MotionEvent.obtain(down, time, action, px, py, 0)
        e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        try { v.dispatchTouchEvent(e) } catch (_: Throwable) {} finally { e.recycle() }
    }
}
