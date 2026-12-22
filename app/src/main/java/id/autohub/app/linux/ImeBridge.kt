package id.autohub.app.linux

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager

/**
 * Keyboard HP asli untuk Chrome komputer: huruf yang diketik di keyboard HP diteruskan ke Chrome.
 * Muncul sendiri saat kolom teks di halaman disentuh, seperti di HP.
 */
@SuppressLint("ViewConstructor")
class ImeBridge(context: Context, private val out: Out) : View(context) {
    interface Out { fun text(s: String); fun backspace(n: Int); fun enter() }

    init { isFocusable = true; isFocusableInTouchMode = true }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(info: EditorInfo): InputConnection {
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        info.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        return object : BaseInputConnection(this, false) {
            private var composing = ""

            /** Teks sementara (saran kata) dikirim sebagai selisih: hapus yang berubah, ketik yang baru. */
            private fun applyComposing(next: String) {
                val common = composing.commonPrefixWith(next).length
                if (composing.length > common) out.backspace(composing.length - common)
                if (next.length > common) out.text(next.substring(common))
                composing = next
            }
            override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean { applyComposing(text.toString()); return true }
            override fun finishComposingText(): Boolean { composing = ""; return true }
            override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
                applyComposing(text.toString()); composing = ""; return true
            }
            override fun deleteSurroundingText(before: Int, after: Int): Boolean {
                if (composing.isNotEmpty()) { applyComposing(composing.dropLast(before)); return true }
                if (before > 0) out.backspace(before)
                return true
            }
            override fun sendKeyEvent(e: KeyEvent): Boolean {
                if (e.action == KeyEvent.ACTION_DOWN) when (e.keyCode) {
                    KeyEvent.KEYCODE_DEL -> { if (composing.isNotEmpty()) applyComposing(composing.dropLast(1)) else out.backspace(1) }
                    KeyEvent.KEYCODE_ENTER -> { composing = ""; out.enter() }
                    else -> e.unicodeChar.takeIf { it > 0 }?.let { out.text(it.toChar().toString()) }
                }
                return true
            }
            override fun performEditorAction(action: Int): Boolean { composing = ""; out.enter(); return true }
        }
    }

    /** Keyboard fisik (Bluetooth/USB) juga diteruskan ke halaman. */
    override fun onKeyDown(keyCode: Int, e: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DEL -> out.backspace(1)
            KeyEvent.KEYCODE_ENTER -> out.enter()
            KeyEvent.KEYCODE_BACK -> return super.onKeyDown(keyCode, e)
            else -> { val c = e.unicodeChar; if (c > 0) out.text(c.toChar().toString()) else return super.onKeyDown(keyCode, e) }
        }
        return true
    }

    private val imm get() = context.getSystemService(InputMethodManager::class.java)

    fun show() {
        requestFocus()
        post { imm.restartInput(this); imm.showSoftInput(this, 0) }
    }

    fun hide() {
        imm.hideSoftInputFromWindow(windowToken, 0)
        clearFocus()
    }
}
