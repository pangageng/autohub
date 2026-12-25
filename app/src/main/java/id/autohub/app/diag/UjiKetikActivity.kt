package id.autohub.app.diag

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout

/** Uji: kolom ketik di atas dan bidang yang mencatat ketukan, untuk memeriksa sentuhan setelah mengetik. Hanya bisa dibuka dari ADB. */
class UjiKetikActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(EditText(context).apply {
                setOnFocusChangeListener { _, f -> Log.i("AutoHubDiag", "RUANG KETIK fokus=$f") }
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) { Log.i("AutoHubDiag", "RUANG KETIK panjang=${s?.length}") }
                })
            }, LinearLayout.LayoutParams(-1, 100))
            addView(View(context).apply {
                setBackgroundColor(0xFF204060.toInt())
                setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) Log.i("AutoHubDiag", "RUANG BIDANG ${e.rawX.toInt()} ${e.rawY.toInt()}"); true }
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }
}
