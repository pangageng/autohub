package id.autohub.app.hub

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.webkit.WebView
import id.autohub.app.linux.LinuxSession

/**
 * Tombol game (joystick HP, 🎮 Setir) untuk game web. Bila browser AutoHub (WebView, memakai grafis HP) sedang
 * tampil di layar mobil, tombol dikirim ke sana; selain itu ke Chrome komputer.
 */
object WebKunci {
    @Volatile var web: WebView? = null
    private val main = Handler(Looper.getMainLooper())

    fun aktif(): Boolean = web?.let { it.isAttachedToWindow && it.isShown } == true

    /** Tujuan tiap tombol yang sedang ditekan: lepasnya dikirim ke tempat yang sama walau tampilan berganti. */
    private val tujuan = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private val CHROME = Any()

    fun kirim(key: String, down: Boolean) {
        val pilih: Any = if (down) (web?.takeIf { aktif() } ?: CHROME).also { tujuan[key] = it } else (tujuan.remove(key) ?: web?.takeIf { aktif() } ?: CHROME)
        if (pilih === CHROME) { LinuxSession.keyEvent(key, down); return }
        val w = pilih as WebView
        val code = kode(key) ?: return
        main.post {
            val t = SystemClock.uptimeMillis()
            val ok = w.dispatchKeyEvent(KeyEvent(t, t, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0))
            Log.i("AutoHub", "WEBKUNCI $key turun=$down diterima=$ok")
        }
    }

    private fun kode(key: String): Int? = when (key) {
        "ArrowUp" -> KeyEvent.KEYCODE_DPAD_UP; "ArrowDown" -> KeyEvent.KEYCODE_DPAD_DOWN
        "ArrowLeft" -> KeyEvent.KEYCODE_DPAD_LEFT; "ArrowRight" -> KeyEvent.KEYCODE_DPAD_RIGHT
        " " -> KeyEvent.KEYCODE_SPACE; "Enter" -> KeyEvent.KEYCODE_ENTER; "Escape" -> KeyEvent.KEYCODE_ESCAPE
        "Shift" -> KeyEvent.KEYCODE_SHIFT_LEFT; "Control" -> KeyEvent.KEYCODE_CTRL_LEFT; "Alt" -> KeyEvent.KEYCODE_ALT_LEFT
        else -> key.singleOrNull()?.let { c ->
            when {
                c.isLetter() && c.lowercaseChar() in 'a'..'z' -> KeyEvent.KEYCODE_A + (c.lowercaseChar() - 'a')
                c in '0'..'9' -> KeyEvent.KEYCODE_0 + (c - '0')
                else -> null
            }
        }
    }
}
