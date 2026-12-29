package id.autohub.app.diag

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View

/**
 * Uji: berlaku seperti game yang menetapkan ukuran gambarnya sekali saja (selama prosesnya hidup) dan tidak ikut berubah.
 * Kotak warna di keempat sudut memperlihatkan apakah gambarnya utuh. Hanya bisa dibuka dari ADB.
 */
open class UjiKunciActivity : Activity() {
    protected open fun ukuran(v: View): Pair<Int, Int> = tetap ?: (v.width to v.height).also { tetap = it }

    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        Log.i("AutoHubDiag", "RUANG TOMBOL ${e.keyCode} ${if (e.action == 0) "turun" else "naik"}")
        return super.dispatchKeyEvent(e)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(object : View(this) {
            private val cat = Paint()
            private var dicatat = false
            private var turun = 0L
            private var awalX = 0f
            private var awalY = 0f
            override fun onDraw(c: Canvas) {
                if (width < height) return // belum selesai berputar ke mendatar
                val (w, h) = ukuran(this)
                if (!dicatat) { dicatat = true; Log.i("AutoHubDiag", "RUANG KUNCI ${w}x$h") }
                c.drawColor(0xFFFFC23C.toInt())
                val s = h / 5f
                for ((i, warna) in intArrayOf(0xFFE02020.toInt(), 0xFF20A020.toInt(), 0xFF2050E0.toInt(), 0xFF000000.toInt()).withIndex()) {
                    val x = if (i % 2 == 0) 0f else w - s; val y = if (i < 2) 0f else h - s
                    cat.color = warna; c.drawRect(x, y, x + s, y + s, cat)
                }
            }
            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) Log.i("AutoHubDiag", "RUANG JARI ${e.pointerCount}")
                if (e.actionMasked == MotionEvent.ACTION_DOWN) Log.i("AutoHubDiag", "RUANG JEDA ${android.os.SystemClock.uptimeMillis() - e.eventTime} ms")
                if (e.actionMasked == MotionEvent.ACTION_DOWN) Log.i("AutoHubDiag", "RUANG TITIK ${e.rawX.toInt()} ${e.rawY.toInt()}")
                if (e.actionMasked == MotionEvent.ACTION_DOWN) { turun = android.os.SystemClock.uptimeMillis(); awalX = e.rawX; awalY = e.rawY }
                if (e.actionMasked == MotionEvent.ACTION_UP) Log.i("AutoHubDiag", "RUANG LEPAS ${android.os.SystemClock.uptimeMillis() - turun} ms ${(e.rawX - awalX).toInt()} ${(e.rawY - awalY).toInt()}")
                return true
            }
        })
    }

    private companion object { var tetap: Pair<Int, Int>? = null }
}

/** Uji: seperti game yang memakai ukuran layar HP walaupun ditampilkan di layar lain. */
class UjiLayarHpActivity : UjiKunciActivity() {
    override fun ukuran(v: View): Pair<Int, Int> {
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0).getRealMetrics(m)
        return maxOf(m.widthPixels, m.heightPixels) to minOf(m.widthPixels, m.heightPixels)
    }
}
