package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import id.autohub.app.music.MusicLibrary

/**
 * Cari dari layar utama: satu kolom untuk semua kebutuhan. Yang sudah ada langsung dibuka (ikon AutoHub,
 * aplikasi HP, lagu di HP); yang belum ada langsung dicarikan (YouTube, web, Play Store untuk diunduh).
 * Input dari keyboard (HP: keyboard HP; mobil: keyboard AutoHub) atau suara.
 */
@SuppressLint("ViewConstructor")
class SearchPanel(
    context: Context,
    private val inCar: Boolean,
    private val homeApps: () -> List<HomeApp>,
    private val actions: Actions,
) : LinearLayout(context) {

    interface Actions {
        fun openPhoneApp(pkg: String, label: String)
        fun playSong(mediaId: String)
        fun searchYouTube(q: String)
        fun searchWeb(q: String)
        fun searchPlayStore(q: String)
        fun close()
        fun notice(msg: String)
        fun driving(): Boolean
    }

    private class Result(val icon: Drawable?, val glyph: String, val title: String, val sub: String, val go: () -> Unit)

    val input = EditText(context)
    private val list = LinearLayout(context)
    private val mic = TextView(context)
    private var recognizer: SpeechRecognizer? = null
    private var results: List<Result> = emptyList()
    private val launcherApps by lazy { loadLauncherApps() }

    init {
        orientation = VERTICAL
        setBackgroundColor(0xF20D1117.toInt())
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(6))
        }
        bar.addView(TextView(context).apply {
            text = "←"; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setOnClickListener { actions.close() }
        }, LayoutParams(dp(48), dp(48)))
        input.apply {
            hint = "Cari aplikasi, lagu, video, situs…"
            setHintTextColor(0x99FFFFFF.toInt()); setTextColor(Color.WHITE); textSize = 18f; isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(18), 0, dp(18), 0)
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0x2EFFFFFF) }
            // Di mobil keyboard HP tidak boleh muncul: huruf datang dari keyboard AutoHub
            if (inCar) { showSoftInputOnFocus = false; isFocusable = false }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { refresh() }
            })
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { enter(); true } else false
            }
        }
        bar.addView(input, LayoutParams(0, dp(48), 1f))
        mic.apply {
            text = "🎤"; textSize = 22f; gravity = Gravity.CENTER; tag = "mic"
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x40FFFFFF) }
            setOnClickListener { listen() }
        }
        bar.addView(mic, LayoutParams(dp(48), dp(48)).apply { leftMargin = dp(10) })
        addView(bar, LayoutParams(-1, -2))
        list.orientation = VERTICAL
        addView(ScrollView(context).apply { addView(list, LayoutParams(-1, -2)) }, LayoutParams(-1, 0, 1f))
        refresh()
        if (!inCar) post {
            input.requestFocus()
            context.getSystemService(InputMethodManager::class.java)?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    val query: String get() = input.text.toString()

    /** Huruf dari keyboard AutoHub (layar mobil). */
    fun type(s: String) { input.append(s) }
    fun backspace() { val t = input.text; if (t.isNotEmpty()) t.delete(t.length - 1, t.length) }

    fun enter() {
        val q = query.trim()
        if (q.isEmpty()) return
        results.firstOrNull()?.go?.invoke()
    }

    private fun refresh() {
        val q = query.trim()
        val out = ArrayList<Result>()
        if (q.isNotEmpty()) {
            val lq = q.lowercase()
            val tiles = homeApps().filter { it.id != "add" && it.label.lowercase().contains(lq) }
            tiles.take(6).forEach { a -> out += Result(a.image, a.glyph, a.label, "Buka di AutoHub", a.action) }
            val tileLabels = tiles.map { it.label.lowercase() }.toSet()
            launcherApps.filter { it.second.lowercase().contains(lq) && it.second.lowercase() !in tileLabels }.take(6).forEach { (pkg, label) ->
                val web = AppWeb.url(pkg)
                out += Result(PhoneApps.icon(context, pkg), "📱", label,
                    if (web != null) "Buka di AutoHub" else if (inCar) "Buka lewat Mirroring" else "Buka aplikasi HP") { actions.openPhoneApp(pkg, label) }
            }
            try {
                MusicLibrary.songs(context).filter { it.title.lowercase().contains(lq) || it.artist.lowercase().contains(lq) }.take(5).forEach { s ->
                    out += Result(null, "🎵", s.title, "Putar lagu · ${s.artist}") { actions.playSong("${MusicLibrary.ALL}|${s.id}") }
                }
            } catch (_: Throwable) {}
            out += Result(null, "▶", "Cari \"$q\" di YouTube", "Video", { actions.searchYouTube(q) })
            out += Result(null, "🌐", "Cari \"$q\" di web", "Google", { actions.searchWeb(q) })
            out += Result(null, "⬇", "Cari aplikasi \"$q\" untuk diunduh", "Play Store", { actions.searchPlayStore(q) })
        }
        results = out
        list.removeAllViews()
        if (out.isEmpty()) list.addView(TextView(context).apply {
            text = if (inCar && actions.driving()) "Mengetik tersedia saat mobil berhenti. Ketuk 🎤 untuk mencari dengan suara."
                else "Ketik atau ketuk 🎤 lalu ucapkan yang dicari: nama aplikasi, lagu, video, atau alamat situs."
            textSize = 16f; setTextColor(0xB3FFFFFF.toInt()); setPadding(dp(24), dp(24), dp(24), dp(24))
        })
        out.forEach { r -> list.addView(row(r)) }
    }

    private fun row(r: Result): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10))
        isClickable = true; setOnClickListener { r.go() }
        if (r.icon != null) addView(ImageView(context).apply { setImageDrawable(r.icon) }, LayoutParams(dp(40), dp(40)))
        else addView(TextView(context).apply {
            text = r.glyph; textSize = 22f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0x26FFFFFF) }
        }, LayoutParams(dp(40), dp(40)))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL; setPadding(dp(14), 0, 0, 0)
            addView(TextView(context).apply { text = r.title; textSize = 17f; setTextColor(Color.WHITE); maxLines = 1 })
            addView(TextView(context).apply { text = r.sub; textSize = 13f; setTextColor(0x99FFFFFF.toInt()); maxLines = 1 })
        }, LayoutParams(0, -2, 1f))
    }

    private fun loadLauncherApps(): List<Pair<String, String>> = try {
        val pm = context.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
    } catch (_: Throwable) { emptyList() }

    // ---------------- suara ----------------

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) { actions.notice("Pengenal suara tidak tersedia di HP ini"); return }
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            actions.notice("Izinkan mikrofon untuk AutoHub di HP (Setelan → Aplikasi → AutoHub → Izin)"); return
        }
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        mic.text = "⏺"
        input.hint = "Silakan bicara…"
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                done()
                if (!t.isNullOrBlank()) { input.setText(t); input.setSelection(t.length) }
            }
            override fun onPartialResults(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { input.hint = it }
            }
            override fun onError(e: Int) { done(); actions.notice(if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) "Suara tidak terdengar, coba lagi" else "Pengenal suara gagal ($e)") }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }

    private fun done() { mic.text = "🎤"; input.hint = "Cari aplikasi, lagu, video, situs…" }

    fun release() {
        recognizer?.destroy(); recognizer = null
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
