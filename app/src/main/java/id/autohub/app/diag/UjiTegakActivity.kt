package id.autohub.app.diag

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View

/** Uji: layar yang selalu tegak dan mencatat titik sentuhnya, untuk memeriksa ketukan di Ruang Virtual. Hanya bisa dibuka dari ADB. */
class UjiTegakActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(View(this).apply {
            setBackgroundColor(0xFF2F80ED.toInt())
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN)
                    Log.i("AutoHubDiag", "RUANG TITIK ${e.getX(e.actionIndex).toInt() + leftOnScreen(this)} ${e.getY(e.actionIndex).toInt() + topOnScreen(this)}")
                if (e.actionMasked == MotionEvent.ACTION_DOWN) { awalX = e.x; awalY = e.y }
                if (e.actionMasked == MotionEvent.ACTION_UP) Log.i("AutoHubDiag", "RUANG GESER ${(e.x - awalX).toInt()} ${(e.y - awalY).toInt()}")
                true
            }
            post { Log.i("AutoHubDiag", "RUANG TEGAK ${rootView.width}x${rootView.height}") }
        })
    }
    private var awalX = 0f
    private var awalY = 0f
    private fun leftOnScreen(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }[0]
    private fun topOnScreen(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }[1]
}
