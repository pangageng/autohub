package id.autohub.app.hub

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Keyboard sendiri: di layar mobil keyboard ponsel tidak bisa tampil,
 * jadi AutoHub membawa keyboard di dalam tampilannya.
 */
class HubKeyboard(context: Context, private val onKey: (Key) -> Unit) : LinearLayout(context) {

    sealed class Key {
        data class Text(val s: String) : Key()
        object Backspace : Key()
        object Enter : Key()
        object Close : Key()
    }

    private var shift = false
    private var symbols = false

    init {
        orientation = VERTICAL
        setBackgroundColor(0xF0151A20.toInt())
        setPadding(dp(4), dp(4), dp(4), dp(4))
        build()
    }

    private fun build() {
        removeAllViews()
        val rows = if (symbols) listOf(
            "1234567890", "@#&_-+()/", "*\"':;!?=%", ".,~<>[]{}"
        ) else listOf(
            "1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm"
        )
        rows.forEachIndexed { i, r ->
            val row = row()
            if (i == 3) row.addView(key(if (symbols) "abc" else if (shift) "⬆" else "⇧", 1.5f) {
                if (symbols) symbols = false else shift = !shift
                build()
            })
            r.forEach { c ->
                val label = if (shift) c.uppercaseChar().toString() else c.toString()
                row.addView(key(label, 1f) {
                    onKey(Key.Text(label))
                    if (shift) { shift = false; build() }
                })
            }
            if (i == 3) row.addView(key("⌫", 1.5f) { onKey(Key.Backspace) })
            addView(row)
        }
        val last = row()
        last.addView(key(if (symbols) "abc" else "?123", 1.3f) { symbols = !symbols; build() })
        last.addView(key(".com", 1.2f) { onKey(Key.Text(".com")) })
        last.addView(key("spasi", 4f) { onKey(Key.Text(" ")) })
        last.addView(key(".", 0.8f) { onKey(Key.Text(".")) })
        last.addView(key("/", 0.8f) { onKey(Key.Text("/")) })
        last.addView(key("Enter ↵", 1.6f) { onKey(Key.Enter) })
        last.addView(key("✕", 1f) { onKey(Key.Close) })
        addView(last)
    }

    private fun row() = LinearLayout(context).apply { orientation = HORIZONTAL }

    private fun key(label: String, weight: Float, click: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 18f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(0xFF2B3440.toInt()) }
        setOnClickListener { click() }
        layoutParams = LayoutParams(0, dp(40), weight).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
