package id.autohub.app.car

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import com.google.android.apps.auto.sdk.CarActivity
import id.autohub.app.mirror.DriveSafeApps
import id.autohub.app.mirror.MirrorController
import id.autohub.app.mirror.MirrorPermissionActivity
import id.autohub.app.mirror.TouchHelp
import id.autohub.app.mirror.TouchService
import id.autohub.app.hub.DriveState
import id.autohub.app.ruang.Ruang
import id.autohub.app.ruang.RuangLink
import id.autohub.app.ruang.RuangPanel
import android.widget.TextView
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import java.util.concurrent.Executors

/**
 * Mirroring multi-sentuh (jalur Android Auto lama, seperti Fermata): layar mobil memberi sentuhan mentah
 * dengan banyak jari, diteruskan apa adanya ke HP (sampai 10 jari). Saat mobil berjalan berlaku aturan yang
 * sama dengan Mirroring standar: navigasi, telepon, dan musik tetap tampil; aplikasi lain dijeda.
 */
class MirrorTouchActivity : CarActivity(), SurfaceHolder.Callback, MirrorController.CarCanvas {
    private var info: MirrorController.CanvasInfo? = null
    private var mirroring = false
    private var resumed = false
    private var moving = false
    private var fastCount = 0
    private var gps: LocationListener? = null
    private lateinit var lobby: MirrorLobbyView
    private lateinit var exitRuang: TextView
    /** Layar mobil sedang menampilkan Ruang Virtual (bukan layar HP). */
    @Volatile private var ruangMode = false
    private var tutup = false
    private var putusPada = listOf<Long>()
    private val ruangQ = Executors.newSingleThreadExecutor()
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    /** CarActivity tidak punya runOnUiThread. */
    private fun runOnUiThread(r: () -> Unit) { ui.post(r) }
    private val prefs get() = app.getSharedPreferences("aa", Context.MODE_PRIVATE)
    private val app: Context get() = applicationContext

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { carUiController.statusBarController.hideAppHeader() } catch (_: Throwable) {}
        val surface = SurfaceView(this).apply { holder.addCallback(this@MirrorTouchActivity) }
        lobby = MirrorLobbyView(this, onStart = { prefs.edit().putString("mirrorSumber", "hp").apply(); stopRuang(); requestMirror() },
            onOpenApp = { openApp(it) }, onRuang = if (Ruang.aktif(app)) ({ startRuang() }) else null)
        // Tombol kecil di pojok untuk kembali ke pilihan (Layar HP / Ruang Virtual)
        exitRuang = TextView(this).apply {
            text = "⌂"; textSize = 22f; setTextColor(Color.WHITE); gravity = android.view.Gravity.CENTER; alpha = 0.55f
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99000000.toInt()) }
            visibility = View.GONE
            setOnClickListener { stopRuang(); lobby.setStatus(null); lobby.visibility = View.VISIBLE }
        }
        val root = object : FrameLayout(this) {
            override fun dispatchTouchEvent(e: MotionEvent): Boolean {
                if (ruangMode && lobby.visibility != View.VISIBLE) {
                    if (exitDown(e)) return super.dispatchTouchEvent(e)
                    forwardRuang(e); return true
                }
                if (mirroring && !MirrorController.paused) { forward(e); return true }
                return super.dispatchTouchEvent(e)
            }
        }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        root.addView(lobby, FrameLayout.LayoutParams(-1, -1))
        val d = resources.displayMetrics.density
        root.addView(exitRuang, FrameLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt()).apply { leftMargin = (6 * d).toInt(); topMargin = (6 * d).toInt() })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        MirrorController.canvas = this
        TouchService.onForeground = { pkg -> checkDriving(pkg) }
        startGps()
        if (info != null && !MirrorController.isActive && !ruangMode) {
            if (prefs.getString("mirrorSumber", "hp") == "ruang" && Ruang.aktif(app)) startRuang() else requestMirror()
        }
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onDestroy() {
        stopGps()
        stopRuang()
        tutup = true
        ruangQ.shutdown()
        if (MirrorController.canvas === this) { MirrorController.stop(); MirrorController.canvas = null }
        if (TouchService.onForeground != null) TouchService.onForeground = null
        super.onDestroy()
    }

    // ---------------- layar ----------------

    override fun surfaceCreated(h: SurfaceHolder) {}

    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
        val i = MirrorController.CanvasInfo(h.surface, w, hgt, resources.displayMetrics.densityDpi)
        info = i
        if (ruangMode) { attachRuang(i); return }
        if (mirroring) MirrorController.updateSurface(i)
        else if (resumed && !MirrorController.isActive) {
            if (prefs.getString("mirrorSumber", "hp") == "ruang" && Ruang.aktif(app)) startRuang() else requestMirror()
        }
    }

    override fun surfaceDestroyed(h: SurfaceHolder) {
        info = null
        if (ruangMode) { ruangQ.execute { if (RuangLink.idLayar >= 0) RuangLink.permukaan(null, 0, 0, 0) } }
        if (MirrorController.canvas === this && MirrorController.isActive) MirrorController.stop()
    }

    override fun takeSurface(): MirrorController.CanvasInfo? = info

    override fun giveSurfaceBack() { lobby.visibility = View.VISIBLE }

    override fun onMirrorChanged(active: Boolean, message: String?) {
        mirroring = active
        lobby.visibility = if (active) View.GONE else View.VISIBLE
        lobby.setStatus(message)
        if (active) checkDriving() else lobby.setPausedApp(null)
    }

    override fun onMirrorPaused(paused: Boolean) {
        if (paused) { lobby.setPausedApp(DriveSafeApps.label(app, TouchService.foreground)); lobby.visibility = View.VISIBLE }
        else { lobby.setPausedApp(null); lobby.visibility = if (mirroring) View.GONE else View.VISIBLE }
    }

    private fun requestMirror() {
        if (TouchService.instance == null && !TouchHelp.ensure(app)) TouchHelp.warn(app)
        try {
            MirrorController.diminta()
            app.startActivity(Intent(app, MirrorPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            lobby.setStatus("Memulai mirroring… buka kunci HP lalu ketuk \"Mulai sekarang\" bila diminta")
        } catch (t: Throwable) {
            lobby.setStatus("Buka kunci HP lalu coba lagi")
        }
    }

    private fun openApp(pkg: String) {
        app.packageManager.getLaunchIntentForPackage(pkg)?.let { app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ---------------- sentuhan banyak jari ----------------

    private fun forward(e: MotionEvent) {
        val ts = TouchService.instance
        if (ts == null) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) { TouchHelp.ensure(app); TouchHelp.warn(app) }
            return
        }
        val n = e.pointerCount
        val ids = IntArray(n); val xs = FloatArray(n); val ys = FloatArray(n)
        for (k in 0 until n) {
            ids[k] = e.getPointerId(k)
            val p = MirrorController.mapToPhone(app, e.getX(k), e.getY(k), clamp = true) ?: return
            xs[k] = p.first; ys[k] = p.second
        }
        ts.motion(e.actionMasked, e.actionIndex, ids, xs, ys, e.eventTime)
    }

    // ---------------- Ruang Virtual dengan multi-sentuh ----------------

    /** Layar mobil menampilkan Ruang Virtual; semua jari diteruskan ke aplikasi di sana (game, dll.). */
    private fun startRuang() {
        if (info == null) { lobby.setStatus("Layar mobil belum siap, coba lagi"); return }
        if (moving) { lobby.setStatus("Ruang Virtual tersedia saat mobil berhenti"); return }
        prefs.edit().putString("mirrorSumber", "ruang").apply()
        if (MirrorController.isActive) MirrorController.stop()
        lobby.setStatus("Menyambungkan Ruang Virtual…")
        ruangQ.execute {
            val ok = try { RuangLink.pastikanJalan(app, nyalakan = false); true } catch (t: Throwable) {
                runOnUiThread { lobby.setStatus("Ruang Virtual belum menyala. Buka AutoHub di HP sekali (dengan Wi-Fi) lalu coba lagi.") }; false
            }
            if (!ok) return@execute
            val u = try { Ruang.nomor(app) } catch (t: Throwable) {
                runOnUiThread { lobby.setStatus(t.message) }; return@execute
            }
            if (u == null) { runOnUiThread { lobby.setStatus("Ruang Virtual belum dibuat. Buka AutoHub di HP lalu ketuk ikon Ruang Virtual.") }; return@execute }
            if (!Ruang.nyalakan(u)) { runOnUiThread { lobby.setStatus("HP belum membuka Ruang Virtual. Buka kunci layar HP, lalu coba lagi.") }; return@execute }
            runOnUiThread {
                // Selama menyambung (bisa belasan detik) layar bisa ditutup, sumber diganti, atau mobil mulai jalan
                val kini = info
                if (tutup || kini == null || prefs.getString("mirrorSumber", "hp") != "ruang") return@runOnUiThread
                if (moving) { lobby.setStatus("Ruang Virtual tersedia saat mobil berhenti"); return@runOnUiThread }
                ruangMode = true
                RuangLink.diMirroring = true
                RuangPanel.serahkanKeMirroring()
                attachRuang(kini)
                MirrorController.mintaSuara(app)
                lobby.visibility = View.GONE; exitRuang.visibility = View.VISIBLE
                ui.removeCallbacks(jagaRuang); ui.postDelayed(jagaRuang, 2000)
                bukaTerakhir(u)
            }
        }
    }

    /** Proses shell berhenti (mis. ADB HP dimulai ulang) saat ruang tampil: sambungkan lagi sendiri. */
    private val jagaRuang = object : Runnable {
        override fun run() {
            if (!ruangMode || tutup) return
            if (RuangLink.server != null) { ui.postDelayed(this, 2000); return }
            Log.w("AutoHub", "RUANG-MIRROR sambungan putus, menyambung lagi")
            stopRuang()
            lobby.visibility = View.VISIBLE
            val kini = android.os.SystemClock.uptimeMillis()
            putusPada = (putusPada + kini).filter { kini - it < 120_000 }
            if (putusPada.size <= 3) startRuang()
            else lobby.setStatus("HP terus menghentikan izin shell Ruang Virtual. Buka Ruang Virtual di HP dulu, lalu coba lagi.")
        }
    }

    /** Layar kosong: buka lagi aplikasi terakhir di ruang. */
    private fun bukaTerakhir(u: Int) {
        ruangQ.execute {
            val pkg = RuangLink.paketTerakhir
            if (!ruangMode) return@execute
            if (RuangLink.idLayar >= 0 && pkg != null && RuangLink.tugas().orEmpty().none { it.terlihat })
                Log.i("AutoHub", "RUANG-MIRROR buka $pkg: " + RuangLink.perintah("am start --user $u --display ${RuangLink.idLayar} -f 0x10200000 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p '$pkg'"))
            else if (pkg == null) runOnUiThread { lobby.setStatus(null) }
        }
    }

    private fun attachRuang(i: MirrorController.CanvasInfo) {
        ruangQ.execute {
            var r = if (RuangLink.idLayar >= 0) RuangLink.permukaan(i.surface, i.width, i.height, i.dpi) else "GAGAL"
            if (!r.startsWith("OK")) {
                r = RuangLink.buat(i.surface, i.width, i.height, i.dpi)
                RuangLink.idLayar = if (r.startsWith("OK ")) r.removePrefix("OK ").toIntOrNull() ?: -1 else -1
            }
            Log.i("AutoHub", "RUANG-MIRROR layar ${i.width}x${i.height}: $r")
            if (!r.startsWith("OK")) runOnUiThread { stopRuang(); lobby.visibility = View.VISIBLE; lobby.setStatus("Layar Ruang Virtual ditolak: $r") }
        }
    }

    private fun stopRuang() {
        if (!ruangMode) return
        ruangMode = false
        MirrorController.lepasSuara(app)
        exitRuang.visibility = View.GONE
        ruangDown = false
        try { ruangQ.execute { if (RuangLink.idLayar >= 0) RuangLink.permukaan(null, 0, 0, 0); RuangLink.diMirroring = false } }
        catch (_: Throwable) { RuangLink.diMirroring = false }
    }

    private var ruangDown = false
    private var exitTouch = false
    /** Sentuhan yang dimulai di tombol ⌂ tetap milik tombol itu sampai jari diangkat. */
    private fun exitDown(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) exitTouch = exitRuang.visibility == View.VISIBLE && e.x < exitRuang.right && e.y < exitRuang.bottom
        val r = exitTouch
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) exitTouch = false
        return r
    }

    private fun forwardRuang(e: MotionEvent) {
        if (moving) return
        val w = RuangLink.lebar; val h = RuangLink.tinggi; val i = info ?: return
        val c = MotionEvent.obtain(e)
        if (w > 0 && h > 0 && (w != i.width || h != i.height)) c.transform(android.graphics.Matrix().apply { setScale(w.toFloat() / i.width, h.toFloat() / i.height) })
        if (e.actionMasked == MotionEvent.ACTION_DOWN) ruangDown = true
        if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN && e.pointerCount > 1) Log.i("AutoHub", "RUANG-MIRROR jari ke-${e.pointerCount}")
        try { ruangQ.execute { RuangLink.sentuh(c, false); c.recycle() } } catch (_: Throwable) {}
    }

    // ---------------- saat mobil berjalan ----------------

    private fun startGps() {
        if (gps != null) return
        try {
            val lm = app.getSystemService(LocationManager::class.java)
            val l = LocationListener { loc ->
                val accurate = !loc.hasSpeedAccuracy() || loc.speedAccuracyMetersPerSecond < 2f
                if (loc.hasSpeed() && accurate) onSpeed(loc.speed * 3.6f)
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l)
            gps = l
        } catch (t: Throwable) { Log.w("AutoHub", "GPS tidak tersedia untuk Mirroring", t) }
    }

    private fun stopGps() {
        gps?.let { try { app.getSystemService(LocationManager::class.java).removeUpdates(it) } catch (_: Throwable) {} }
        gps = null
    }

    /** Sama dengan layar Dashboard: berjalan setelah 3 bacaan > 8 km/j, berhenti di bawah 3 km/j. */
    private fun onSpeed(kmh: Float) {
        fastCount = if (kmh > 8f) fastCount + 1 else 0
        when {
            fastCount >= 3 -> { moving = true; DriveState.moving = true; checkDriving(); pauseRuangWhileMoving() }
            kmh < 3f -> { moving = false; DriveState.moving = false; if (MirrorController.paused) MirrorController.setPaused(false) }
        }
    }

    /** Ruang Virtual bisa berisi game dan video: saat mobil berjalan ditutup (kalau ragu, tutup). */
    private fun pauseRuangWhileMoving() {
        if (!ruangMode) return
        stopRuang()
        lobby.visibility = View.VISIBLE
        lobby.setStatus("Ruang Virtual dijeda selama mobil berjalan. Navigasi, telepon, dan musik tetap bisa lewat Mirroring layar HP.")
    }

    private fun checkDriving(pkg: String? = TouchService.foreground) {
        if (!moving || !mirroring) return
        MirrorController.setPaused(!DriveSafeApps.isSafe(app, pkg))
    }
}
