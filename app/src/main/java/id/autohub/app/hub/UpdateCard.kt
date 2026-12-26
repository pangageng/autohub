package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import id.autohub.app.update.Updater

/**
 * Kartu "Versi baru tersedia" seperti di HP: ringkasan perubahan, tombol Perbarui dan Nanti.
 * Tidak pernah memasang tanpa diketuk, dan Perbarui ditolak saat mobil berjalan.
 */
@SuppressLint("ViewConstructor")
class UpdateCard(
    context: Context,
    private val info: Updater.Info,
    private val isDriving: () -> Boolean,
    private val onDismiss: () -> Unit,
) : LinearLayout(context) {
    private val titleView = TextView(context)
    private val bodyView = TextView(context)
    private val buttons = LinearLayout(context)
    private var busy = false
    val installing get() = busy
    val code get() = info.code

    init {
        orientation = VERTICAL
        setPadding(dp(20), dp(14), dp(20), dp(14))
        background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xE61E3A5F.toInt()) }
        titleView.apply { text = "⬆️  AutoHub ${info.name} tersedia"; textSize = 19f; setTextColor(Color.WHITE) }
        bodyView.apply {
            text = info.notes.ifBlank { "Perbaikan dan peningkatan." } + "\nLogin dan setelan tetap tersimpan."
            textSize = 15f; setTextColor(0xDDFFFFFF.toInt()); maxLines = 5
        }
        addView(titleView)
        addView(bodyView, LayoutParams(-1, -2).apply { topMargin = dp(4) })
        buttons.gravity = Gravity.END
        buttons.addView(button("Nanti", 0x33FFFFFF) { if (!busy) { Updater.skip(context, info); onDismiss() } })
        buttons.addView(button("Perbarui", 0xFF2F80ED.toInt()) { start() })
        addView(buttons, LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun button(s: String, color: Int, click: () -> Unit) = TextView(context).apply {
        text = s; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(dp(22), 0, dp(22), 0); minHeight = dp(48)
        background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(color) }
        setOnClickListener { click() }
        layoutParams = LayoutParams(-2, dp(48)).apply { marginStart = dp(10) }
    }

    private fun say(t: String) = post { bodyView.text = t }

    private fun start() {
        if (busy) return
        if (isDriving()) { say("Pembaruan bisa dipasang saat mobil berhenti."); return }
        busy = true
        buttons.alpha = 0.4f
        Thread {
            try {
                // Cek Wi-Fi dan Debug nirkabel dulu (beberapa detik), baru mengunduh: tidak menghabiskan kuota bila pasti gagal
                langkah("Memeriksa Wi-Fi dan Debug nirkabel…")
                Updater.siapPasang(context)
                langkah(null)
                say("Mengunduh… 0%")
                val apk = Updater.download(context, info) { say("Mengunduh… $it%") }
                langkah("Memasang… AutoHub akan tertutup sebentar lalu terbuka lagi di HP. Setelah itu buka AutoHub lagi di layar mobil.")
                Updater.install(context, apk)
                // Skrip pemasangan sudah berjalan. APK besar bisa butuh lebih dari semenit (HP mengoptimalkan aplikasi);
                // log pm install dibaca supaya alasan gagal yang sebenarnya terlihat. Bila berhasil, AutoHub tertutup sendiri.
                var log = ""
                for (i in 1..40) {
                    Thread.sleep(3_000)
                    log = Updater.bacaLog(context) ?: log
                    Updater.alasanGagal(log)?.let { alasan ->
                        android.util.Log.w("AutoHub", "pembaruan gagal: ${log.takeLast(300)}")
                        langkah(null); fail(alasan); return@Thread
                    }
                    if (log.contains("selesai") && !log.contains("Success")) break
                }
                android.util.Log.w("AutoHub", "pembaruan belum selesai: ${log.takeLast(300)}")
                langkah(null)
                fail(if (log.isBlank()) "Pemasangan tidak berjalan. Pastikan HP tersambung Wi-Fi dengan Debug nirkabel menyala, lalu ketuk Perbarui lagi."
                    else "Pemasangan belum selesai: ${log.lines().lastOrNull { it.isNotBlank() && it != "selesai" }?.take(120) ?: "tanpa keterangan"}. Ketuk Perbarui lagi, atau pakai tautan APK langsung.")
            } catch (e: SecurityException) {
                fail("Dibatalkan demi keamanan: ${e.message}")
            } catch (e: Throwable) {
                val m = e.message ?: e.javaClass.simpleName
                fail(when {
                    m == Updater.NO_WIFI || m == Updater.NO_ADB -> m
                    "Wireless debugging" in m || "host address" in m -> Updater.NO_ADB
                    else -> "Gagal: $m. Coba lagi nanti."
                })
            }
        }.start()
    }

    private fun fail(t: String) = post { langkahTeks = null; busy = false; buttons.alpha = 1f; bodyView.text = t }

    /** Teks langkah dengan hitungan detik, supaya tidak pernah terlihat diam tanpa kabar. */
    @Volatile private var langkahTeks: String? = null
    private var langkahMulai = 0L
    private val detak = object : Runnable {
        override fun run() {
            val t = langkahTeks ?: return
            bodyView.text = "$t (${(android.os.SystemClock.uptimeMillis() - langkahMulai) / 1000} dtk)"
            postDelayed(this, 1000)
        }
    }
    private fun langkah(t: String?) = post {
        removeCallbacks(detak)
        langkahTeks = t
        if (t != null) { langkahMulai = android.os.SystemClock.uptimeMillis(); detak.run() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
