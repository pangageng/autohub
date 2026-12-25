package id.autohub.app.car

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/** Mengubah sentuhan dari layar mobil menjadi sentuhan di tampilan AutoHub. */
class TouchInjector(private val target: () -> View?) {
    /** Geseran khusus (mis. maju/mundur video). first = awal geseran; true = geseran diambil alih. */
    interface DragHook { fun carDrag(dx: Float, dy: Float, first: Boolean): Boolean; fun carDragEnd()
        /** true = yang tampil adalah aplikasi di Ruang Virtual; geserannya diteruskan utuh dari tengah layar. */
        fun carDragRuang(): Boolean = false
        /** true = aplikasi itu game: geseran tepat setelah ketukan dimulai dari titik yang diketuk (penggeser, benda). */
        fun carGame(): Boolean = false
        /** Ketukan panjang (kemudi game): true = ketukan atau geserannya sudah ditangani. */
        fun carKetukPanjang(x: Float, y: Float): Boolean = false
        fun carGeserPanjang(dx: Float, dy: Float): Boolean = false }
    private var hooked = false
    private val handler = Handler(Looper.getMainLooper())
    private var downTime = 0L
    private var x = 0f
    private var y = 0f
    private var dragging = false
    private val endDrag = Runnable { finishDrag() }
    private var ruang = false
    private var sisaX = 0f
    private var sisaY = 0f
    private var ketukX = 0f
    private var ketukY = 0f
    private var ketukPada = 0L
    private var dariKetukan = false
    private var turunPada = 0L
    private var tertahan = false      // ketukan yang jarinya belum diangkat
    private val angkat = Runnable { angkatKetukan() }

    fun click(cx: Float, cy: Float) {
        finishDrag()
        val v = target() ?: return
        if ((v as? DragHook)?.carKetukPanjang(cx, cy) == true) return
        val t = SystemClock.uptimeMillis()
        send(v, t, t, MotionEvent.ACTION_DOWN, cx, cy)
        x = cx; y = cy
        if ((v as? DragHook)?.carDragRuang() == true) {
            // Game membaca sentuhan sekali per bingkai: jari yang turun dan naik bersamaan bisa tidak terbaca
            ketukX = cx; ketukY = cy; ketukPada = t; turunPada = t; tertahan = true
            handler.postDelayed(angkat, 90)
        } else send(v, t, t + 40, MotionEvent.ACTION_UP, cx, cy)
    }

    private fun angkatKetukan() {
        handler.removeCallbacks(angkat)
        if (!tertahan) return
        tertahan = false
        target()?.let { send(it, turunPada, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, ketukX, ketukY) }
    }

    /** distanceX/Y mengikuti GestureDetector: positif = jari bergerak ke kiri/atas. */
    fun scroll(distanceX: Float, distanceY: Float) {
        val v = target() ?: return
        val now = SystemClock.uptimeMillis()
        val hook = v as? DragHook
        if (!dragging && hook?.carGeserPanjang(-distanceX, -distanceY) == true) return
        if (if (dragging) ruang else hook?.carDragRuang() == true) { geserRuang(v, -distanceX, -distanceY, now); return }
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

    /** Jari diangkat sambil mengayun: di Ruang Virtual geseran langsung dilepas supaya daftar dan peta ikut meluncur. */
    fun fling() { if (dragging && ruang) finishDrag() }

    /**
     * Layar mobil hanya memberi jarak geser, tanpa titik awal, dan kirimannya bisa tersendat. Karena itu geseran di Ruang
     * Virtual mulai dari tengah, kecuali di game tepat setelah ketukan (bukan dari tombol yang terakhir diketuk), tidak diputus saat kiriman terlambat,
     * dan jari yang hanya sedikit goyang tidak berubah menjadi ketukan di tempat lain.
     */
    private fun geserRuang(v: View, dx: Float, dy: Float, now: Long) {
        handler.removeCallbacks(endDrag)
        handler.postDelayed(endDrag, 300)
        sisaX += dx; sisaY += dy
        if (!dragging) {
            if (kotlin.math.hypot(sisaX, sisaY) < ViewConfiguration.get(v.context).scaledTouchSlop) return
            angkatKetukan()
            dragging = true; ruang = true
            dariKetukan = now - ketukPada < 3000 && (v as? DragHook)?.carGame() == true
            if (dariKetukan) { x = ketukX; y = ketukY; downTime = now; send(v, now, now, MotionEvent.ACTION_DOWN, x, y) }
            else mulaiTengah(v, now)
        } else if (dariKetukan) {
            // Yang dipegang tidak dilepas di tepi
        } else if (x + sisaX !in v.width * 0.04f..v.width * 0.96f || y + sisaY !in v.height * 0.08f..v.height * 0.88f) {
            send(v, downTime, now, MotionEvent.ACTION_UP, x, y) // sampai di tepi: angkat, lalu lanjut lagi dari tengah
            mulaiTengah(v, now)
        }
        x = (x + sisaX).coerceIn(1f, v.width - 1f); y = (y + sisaY).coerceIn(1f, v.height - 1f)
        sisaX = 0f; sisaY = 0f
        send(v, downTime, now, MotionEvent.ACTION_MOVE, x, y)
    }

    private fun mulaiTengah(v: View, now: Long) {
        x = v.width / 2f; y = v.height / 2f; downTime = now
        send(v, now, now, MotionEvent.ACTION_DOWN, x, y)
    }

    private fun finishDrag() {
        angkatKetukan()
        handler.removeCallbacks(endDrag)
        sisaX = 0f; sisaY = 0f; ruang = false
        if (!dragging) return
        dragging = false
        val v = target() ?: return
        if (hooked) { hooked = false; (v as? DragHook)?.carDragEnd(); return }
        send(v, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y)
        // Goresan berikutnya di game (menggambar) boleh melanjutkan dari ujung goresan ini
        if (dariKetukan) { ketukX = x; ketukY = y; ketukPada = SystemClock.uptimeMillis(); dariKetukan = false }
        x = v.width / 2f; y = v.height / 2f
    }

    private fun send(v: View, down: Long, time: Long, action: Int, px: Float, py: Float) {
        val e = MotionEvent.obtain(down, time, action, px, py, 0)
        e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        try { v.dispatchTouchEvent(e) } catch (_: Throwable) {} finally { e.recycle() }
    }
}
