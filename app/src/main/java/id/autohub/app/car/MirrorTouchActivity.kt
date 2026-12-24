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
    private val app: Context get() = applicationContext

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { carUiController.statusBarController.hideAppHeader() } catch (_: Throwable) {}
        val surface = SurfaceView(this).apply { holder.addCallback(this@MirrorTouchActivity) }
        lobby = MirrorLobbyView(this, onStart = { requestMirror() }, onOpenApp = { openApp(it) })
        val root = object : FrameLayout(this) {
            override fun dispatchTouchEvent(e: MotionEvent): Boolean {
                if (mirroring && !MirrorController.paused) { forward(e); return true }
                return super.dispatchTouchEvent(e)
            }
        }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        root.addView(lobby, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        MirrorController.canvas = this
        TouchService.onForeground = { pkg -> checkDriving(pkg) }
        startGps()
        if (info != null && !MirrorController.isActive) requestMirror()
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onDestroy() {
        stopGps()
        if (MirrorController.canvas === this) { MirrorController.stop(); MirrorController.canvas = null }
        if (TouchService.onForeground != null) TouchService.onForeground = null
        super.onDestroy()
    }

    // ---------------- layar ----------------

    override fun surfaceCreated(h: SurfaceHolder) {}

    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
        val i = MirrorController.CanvasInfo(h.surface, w, hgt, resources.displayMetrics.densityDpi)
        info = i
        if (mirroring) MirrorController.updateSurface(i)
        else if (resumed && !MirrorController.isActive) requestMirror()
    }

    override fun surfaceDestroyed(h: SurfaceHolder) {
        info = null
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
            fastCount >= 3 -> { moving = true; checkDriving() }
            kmh < 3f -> { moving = false; if (MirrorController.paused) MirrorController.setPaused(false) }
        }
    }

    private fun checkDriving(pkg: String? = TouchService.foreground) {
        if (!moving || !mirroring) return
        MirrorController.setPaused(!DriveSafeApps.isSafe(app, pkg))
    }
}
