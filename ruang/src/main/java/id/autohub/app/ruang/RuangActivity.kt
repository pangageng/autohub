package id.autohub.app.ruang

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Color
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/** Layar ruang virtual: daftar aplikasi di ruang itu, dan aplikasinya terbuka di dalam layar ini. */
class RuangActivity : Activity(), SurfaceHolder.Callback {
    private val kerja = Executors.newSingleThreadExecutor()
    private lateinit var layar: SurfaceView
    private lateinit var beranda: GridView
    private var ruang = -1
    @Volatile private var idLayar = -1
    private var sentuhGagal = false
    private var aplikasi: List<LauncherActivityInfo> = emptyList()

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ruang = intent.getIntExtra("ruang", -1)
        layar = SurfaceView(this).apply {
            holder.addCallback(this@RuangActivity)
            setOnTouchListener { _, e -> sentuh(e); true }
        }
        beranda = GridView(this).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(92)
            verticalSpacing = dp(16)
            setPadding(dp(16), dp(24), dp(16), dp(16))
            setBackgroundColor(Color.rgb(24, 26, 44))
            setOnItemClickListener { _, _, i, _ -> buka(aplikasi[i]) }
        }
        val isi = FrameLayout(this).apply { addView(layar); addView(beranda) }
        val bilah = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(tombol("◀ Kembali") { kerja.execute { RuangLink.tombol(KeyEvent.KEYCODE_BACK) } })
            addView(tombol("⌂ Beranda") { tampilBeranda() })
            addView(tombol("✕ Keluar") { finish() })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(isi, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bilah, LinearLayout.LayoutParams(-1, -2))
        })
        tampilBeranda()
    }

    private fun tampilBeranda() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        val la = getSystemService(LauncherApps::class.java)
        val pemilik = la.profiles.firstOrNull { it.hashCode() == ruang }
        aplikasi = pemilik?.let { la.getActivityList(null, it) }?.sortedWith(
            compareBy({ it.componentName.packageName != "com.android.vending" }, { it.label.toString().lowercase() })) ?: emptyList()
        Log.i("AutoHub", "RUANG beranda ${aplikasi.size} aplikasi")
        beranda.adapter = object : BaseAdapter() {
            override fun getCount() = aplikasi.size
            override fun getItem(i: Int) = aplikasi[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, lama: View?, induk: ViewGroup?): View = LinearLayout(this@RuangActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(ImageView(context).apply { setImageDrawable(aplikasi[i].getIcon(0)) }, LinearLayout.LayoutParams(dp(56), dp(56)))
                addView(TextView(context).apply {
                    text = aplikasi[i].label; gravity = Gravity.CENTER; maxLines = 1; setTextColor(Color.WHITE)
                })
            }
        }
        beranda.visibility = View.VISIBLE
    }

    private fun buka(a: LauncherActivityInfo) {
        beranda.visibility = View.GONE
        // Jendela ini tidak boleh merebut fokus saat disentuh: keyboard milik aplikasi di layar virtual akan menutup
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        kerja.execute {
            val r = if (idLayar < 0) "GAGAL layar virtual belum ada" else Ruang.buka(ruang, idLayar, a.componentName.flattenToString())
            Log.i("AutoHub", "RUANG buka ${a.componentName.packageName}: $r")
            if (r.startsWith("GAGAL") || r.contains("Error") || r.contains("Exception")) pesan(r)
        }
    }

    private fun sentuh(e: android.view.MotionEvent) {
        val salin = android.view.MotionEvent.obtain(e)
        kerja.execute {
            val turun = salin.actionMasked == android.view.MotionEvent.ACTION_DOWN
            val r = RuangLink.sentuh(salin, turun)
            salin.recycle()
            if (turun && !r.startsWith("OK true") && !sentuhGagal) {
                sentuhGagal = true
                pesan("Sentuhan ditolak HP. Nyalakan \"USB debugging (Security settings)\" di Opsi Pengembang.\n$r")
            }
        }
    }

    override fun surfaceCreated(h: SurfaceHolder) {}
    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, t: Int) {
        val dpi = resources.displayMetrics.densityDpi
        kerja.execute {
            if (!h.surface.isValid) return@execute
            if (idLayar >= 0) { RuangLink.permukaan(h.surface, w, t, dpi); return@execute }
            val r = RuangLink.buat(h.surface, w, t, dpi)
            Log.i("AutoHub", "RUANG layar ${w}x$t: $r")
            if (r.startsWith("OK ")) {
                idLayar = r.removePrefix("OK ").toInt()
                if (intent.getBooleanExtra("uji", false)) runOnUiThread { aplikasi.firstOrNull()?.let { buka(it) } }
            } else pesan(r)
        }
    }
    override fun surfaceDestroyed(h: SurfaceHolder) {
        // Ditunggu, karena permukaan tidak boleh dipakai lagi setelah ini
        try { kerja.submit { if (idLayar >= 0) RuangLink.permukaan(null, 0, 0, 0) }.get() } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        kerja.execute { RuangLink.tutup() }
        kerja.shutdown()
        super.onDestroy()
    }

    private fun pesan(s: String) = runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }
    private fun tombol(t: String, aksi: () -> Unit) = Button(this).apply { text = t; isAllCaps = false; setOnClickListener { aksi() } }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
