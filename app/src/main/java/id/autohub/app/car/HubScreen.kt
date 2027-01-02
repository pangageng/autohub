package id.autohub.app.car

import android.annotation.SuppressLint
import android.content.Intent
import android.app.Presentation
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.location.LocationListener
import android.location.LocationManager
import android.util.Log
import android.view.ViewGroup
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.Speed
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import id.autohub.app.R
import id.autohub.app.asisten.PanggilanService
import id.autohub.app.hub.HubView
import id.autohub.app.hub.Laju
import id.autohub.app.mirror.MirrorController
import id.autohub.app.mirror.MirrorPermissionActivity
import id.autohub.app.mirror.TouchService
import id.autohub.app.mirror.DriveSafeApps
import id.autohub.app.mirror.TouchHelp

/**
 * Layar AutoHub di mobil. Android Auto memberi "surface" (kanvas) kepada aplikasi navigasi;
 * AutoHub menggambar tampilannya sendiri di sana lewat VirtualDisplay + Presentation.
 */
class HubScreen(carContext: CarContext, private val mirrorOnly: Boolean = false) : Screen(carContext), SurfaceCallback, MirrorController.CarCanvas {

    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var hub: HubView? = null
    private var lobby: MirrorLobbyView? = null
    private var autoStarted = false
    private var moving = false

    private fun say(msg: String) { hub?.notice(msg); lobby?.setStatus(msg) }
    private val touch = TouchInjector { hub }

    private var carSpeedListener: OnCarDataAvailableListener<Speed>? = null
    private var locationListener: LocationListener? = null
    private var lastCarSpeedAt = 0L
    private var canvasInfo: MirrorController.CanvasInfo? = null
    private var mirroring = false
    /** Mode game: ketukan menekan dan menahan tombol game, ketukan lagi melepasnya. */
    private var modeGame = false
    private var lastX = -1f
    private var lastY = -1f

    private val onDepan: (String) -> Unit = { pkg -> checkMirrorWhileDriving(pkg); periksaGameHp(pkg) }

    init {
        TouchService.onForeground = onDepan
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        MirrorController.canvas = this
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) = startSpeedWatch()
            override fun onDestroy(owner: LifecycleOwner) = release()
        })
    }

    private fun ikon(res: Int) = androidx.car.app.model.CarIcon.Builder(
        androidx.core.graphics.drawable.IconCompat.createWithResource(carContext, res)).build()

    // ---------------- tombol saat main game ----------------

    /** Game tampil di Ruang Virtual, atau di HP selama Mirroring. */
    private var permainan = false
    private var permainanHp = false
    private var bilahTerbuka = false
    private val utama = android.os.Handler(android.os.Looper.getMainLooper())
    private val tutupBilah = Runnable { if (bilahTerbuka) { bilahTerbuka = false; invalidate() } }

    private fun sedangMain() = if (mirroring) !suaraDiMirror && !MirrorController.paused && (permainanHp || modeGame) else permainan

    private fun periksaGameHp(pkg: String?) {
        val g = pkg != null && try {
            val i = carContext.packageManager.getApplicationInfo(pkg, 0)
            @Suppress("DEPRECATION")
            i.category == android.content.pm.ApplicationInfo.CATEGORY_GAME || i.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME != 0
        } catch (_: Throwable) { false }
        if (g == permainanHp) return
        permainanHp = g
        if (mirroring) ringkaskan()
    }

    private fun ringkaskan() {
        utama.removeCallbacks(tutupBilah); bilahTerbuka = false
        Log.i("AutoHub", "TOMBOL diringkas=${sedangMain()}")
        invalidate()
    }

    /** Android Auto mewajibkan minimal satu tombol. Selama game, tombol itu hanya membuka dan menutup tombol lainnya. */
    private fun tombolLain() = Action.Builder().setIcon(ikon(R.drawable.ic_aa_lain)).setOnClickListener {
        utama.removeCallbacks(tutupBilah)
        bilahTerbuka = !bilahTerbuka
        Log.i("AutoHub", "TOMBOL dibuka=$bilahTerbuka")
        if (bilahTerbuka) { utama.postDelayed(tutupBilah, 6000); if (!mirroring) hub?.nyalakanBaris() }
        invalidate()
    }.build()

    override fun onGetTemplate(): Template {
        val main = sedangMain()
        val strip = if (main && !bilahTerbuka) ActionStrip.Builder().addAction(tombolLain()).build() else ActionStrip.Builder()
            // Tombol ikon kecil (bukan teks), supaya tidak memakan sudut layar saat dipakai game
            .addAction(Action.Builder().apply {
                if (mirrorOnly && !mirroring) setTitle("Mulai") else setIcon(ikon(if (mirroring) R.drawable.ic_aa_stop else R.drawable.ic_aa_home))
            }.setOnClickListener {
                if (suaraDiMirror) { MirrorController.stop(); hub?.showHome() } else if (mirroring) MirrorController.stop() else if (mirrorOnly) requestMirror() else { MirrorController.batalkan(); hub?.showHome() }
            }.build())
            .addAction(Action.Builder().setIcon(ikon(R.drawable.ic_aa_back)).setOnClickListener {
                if (suaraDiMirror) selesaiSuara(false) else if (mirroring) TouchService.instance?.back() else hub?.goBack()
            }.build())
            .apply {
                if (mirroring) addAction(Action.Builder().apply {
                    if (modeGame) setTitle("Tahan: nyala") else setIcon(ikon(R.drawable.ic_aa_game))
                }.setOnClickListener {
                    modeGame = !modeGame
                    if (!modeGame) TouchService.instance?.lepasSemua()
                    say(if (modeGame) "Mode game: ketuk tombol game untuk menahannya (gas, rem, setir), ketuk lagi untuk melepas. Geser untuk menggerakkan jari yang ditahan."
                        else "Mode game mati, ketukan biasa lagi.")
                    Log.i("AutoHub", "TAHAN mode game=$modeGame")
                    invalidate()
                }.build())
                // Mikrofon selalu tersedia, juga di dalam Netflix, YouTube, Ruang Virtual, dan Mirroring
                // (paling banyak 4 tombol, jadi tidak saat game dimainkan lewat Mirroring)
                if (!mirrorOnly && !(main && mirroring)) addAction(Action.Builder().setIcon(ikon(R.drawable.ic_aa_mic)).setOnClickListener { bicara() }.build())
                // Tetap di tempat yang sama: jari yang terus mengetuk di sana tidak menekan tombol lain
                if (main) addAction(tombolLain())
            }
            .build()
        val mapStrip = ActionStrip.Builder().addAction(Action.PAN).build()
        return NavigationTemplate.Builder()
            .setActionStrip(strip)
            .setMapActionStrip(mapStrip)
            .build()
    }

    // ---------------- suara ----------------

    /** Kotak suara AutoHub sedang tampil di atas Mirroring yang dijeda sebentar. */
    private var suaraDiMirror = false
    /** Perintahnya membuka aplikasi HP, jadi Mirroring dilanjutkan, bukan dihentikan. */
    private var keHp = false

    /** Nama panggilan terdengar. Bila peta atau aplikasi Android Auto lain sedang di depan, AutoHub dimunculkan dulu. */
    private fun dipanggil() {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) try {
            carContext.startCarApp(Intent().setComponent(android.content.ComponentName(carContext, HubCarAppService::class.java)))
        } catch (t: Throwable) { Log.i("AutoHub", "PANGGILAN AutoHub tidak bisa dimunculkan: ${t.javaClass.simpleName}") }
        bicara(dipanggil = true)
    }

    private fun bicara(dipanggil: Boolean = false) {
        val h = hub ?: return
        if (mirroring && !suaraDiMirror) {
            suaraDiMirror = true; keHp = false
            if (modeGame) { modeGame = false; TouchService.instance?.lepasSemua() }
            MirrorController.setPaused(true)
        }
        h.bicara(dipanggil)
    }

    /** Ditutup begitu saja: kembali ke layar HP. Perintah dijalankan: layar AutoHub, kecuali yang dibuka aplikasi HP. */
    private fun selesaiSuara(dijalankan: Boolean) {
        if (!suaraDiMirror) return
        // Ditunda: perintahnya sendiri baru berjalan sesudah kotak cari ditutup
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (!suaraDiMirror) return@post
            suaraDiMirror = false
            Log.i("AutoHub", "SUARA selesai di Mirroring, dijalankan=$dijalankan keHp=$keHp")
            if (!dijalankan || keHp) {
                hub?.tutupSuara()
                MirrorController.setPaused(false)
                checkMirrorWhileDriving()
            } else MirrorController.stop()
        }
    }

    // ---------------- surface ----------------

    override fun onSurfaceAvailable(container: SurfaceContainer) {
        val surface = container.surface ?: return
        val w = container.width
        val h = container.height
        val dpi = container.dpi
        if (w <= 0 || h <= 0) return
        canvasInfo = MirrorController.CanvasInfo(surface, w, h, dpi)
        if (mirroring && !MirrorController.paused) {
            MirrorController.updateSurface(canvasInfo!!)
            try { virtualDisplay?.resize(w, h, dpi) } catch (_: Throwable) {}
            return
        }
        try {
            val vd = virtualDisplay
            if (vd != null) {
                // Pakai ulang tampilan yang sama: tidak berkedip, video tidak berhenti
                vd.resize(w, h, dpi)
                vd.surface = surface
                return
            }
            val dm = carContext.getSystemService(DisplayManager::class.java)
            val created = dm.createVirtualDisplay("AutoHub", w, h, dpi, surface, 0)
            virtualDisplay = created
            val p = Presentation(carContext, created.display, R.style.Theme_AutoHub)
            if (mirrorOnly) {
                // Ikon "AutoHub Mirroring": layar awal sederhana, mirroring dimulai sendiri sekali
                val l = MirrorLobbyView(p.context, onStart = { requestMirror() }, onOpenApp = { pkg -> openPhoneApp(pkg) }, dariDashboard = MirrorIcons.mode(carContext) == "multi")
                p.setContentView(l, ViewGroup.LayoutParams(-1, -1))
                p.setCancelable(false); p.show()
                presentation = p; lobby = l
                if (!autoStarted && !moving) { autoStarted = true; requestMirror() }
                return
            }
            id.autohub.app.hub.Ucapkan.konteksMobil = carContext
            PanggilanService.onDipanggil = saatDipanggil
            PanggilanService.mobil(carContext, true)
            val view = HubView(p.context, inCar = true)
            p.setContentView(view, ViewGroup.LayoutParams(-1, -1))
            p.setCancelable(false)
            p.show()
            presentation = p
            hub = view
            view.onMirrorRequest = { requestMirror() }
            // Remote di HP menekan lewat jalur yang sama dengan jari di layar mobil
            view.onRemoteKetuk = { x, y -> touch.click(x, y) }
            view.onRemoteGeser = { dx, dy -> touch.scroll(dx, dy) }
            view.onSuaraSelesai = { selesaiSuara(it) }
            view.onPermainan = { permainan = it; ringkaskan() }
            view.aturBatasAtas(batasAtas)
            view.onMirrorStop = { MirrorController.stop() }
            view.onPhoneAppRequest = { pkg -> openPhoneApp(pkg) }
            view.onNavigate = { place ->
                try {
                    carContext.startCarApp(Intent(androidx.car.app.CarContext.ACTION_NAVIGATE, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(place))))
                    keHp = true // peta tampil menggantikan AutoHub; Mirroring tetap ada saat kembali
                    android.util.Log.i("AutoHub", "NAVIGASI AA: $place"); true
                } catch (t: Throwable) { android.util.Log.w("AutoHub", "NAVIGASI AA ditolak: $t"); false }
            }
            view.onChromeRequest = { url ->
                keHp = true
                // Mirroring sudah berjalan: langsung buka Chrome HP, layar mobil otomatis menampilkannya
                if (MirrorController.isActive) id.autohub.app.mirror.ChromeLauncher.open(carContext, url)
                else { MirrorController.pendingUrl = url; requestMirror() }
            }
        } catch (t: Throwable) {
            Log.e("AutoHub", "Gagal menyiapkan layar mobil", t)
        }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        val v = hub ?: return
        val vd = virtualDisplay ?: return
        val w = vd.display.mode.physicalWidth
        val h = vd.display.mode.physicalHeight
        v.applyVisibleArea(visibleArea.left, visibleArea.top,
            (w - visibleArea.right).coerceAtLeast(0), (h - visibleArea.bottom).coerceAtLeast(0))
    }

    /** Daerah yang tidak pernah tertutup tombol Android Auto, juga saat tombolnya muncul lagi. */
    private var batasAtas = 0
    override fun onStableAreaChanged(stableArea: Rect) {
        Log.i("AutoHub", "TOMBOL daerah tetap $stableArea")
        batasAtas = stableArea.top.coerceAtLeast(0)
        hub?.aturBatasAtas(batasAtas)
    }

    override fun onSurfaceDestroyed(container: SurfaceContainer) {
        // Lepas kanvas saja; tampilan & video tetap hidup sampai kanvas baru datang
        try { virtualDisplay?.surface = null } catch (_: Throwable) {}
    }

    override fun onClick(x: Float, y: Float) {
        Log.i("AutoHub", "ketuk mobil $x,$y mirror=$mirroring touch=${TouchService.instance != null}")
        lastX = x; lastY = y
        if (!mirroring || MirrorController.paused) { touch.click(x, y); return }
        val ts = TouchService.instance
        if (ts == null) { touchMissing(); return }
        MirrorController.mintaSuaraLagi()
        val p = MirrorController.mapToPhone(carContext, x, y)
        Log.i("AutoHub", "ketuk mobil $x,$y -> HP ${p?.first},${p?.second} (layar HP ${MirrorController.phoneSize(carContext)})")
        if (modeGame) { p?.let { (px, py) -> ts.tahan(px, py) }; return }
        p?.let { (px, py) -> ts.tap(px, py) }
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        if (!mirroring || MirrorController.paused) { touch.scroll(distanceX, distanceY); return }
        val ts = TouchService.instance ?: run { touchMissing(); return }
        val info = canvasInfo ?: return
        // Layar mobil tidak memberi titik awal geseran; mulai dari tengah supaya daftar/halaman yang digeser
        // (bukan tombol yang terakhir diketuk)
        val cx = info.width / 2f
        val cy = info.height / 2f
        val start = MirrorController.mapToPhone(carContext, cx, cy) ?: return
        val end = MirrorController.mapToPhone(carContext, cx - distanceX, cy - distanceY) ?: return
        if (modeGame) { ts.geserTahan(end.first - start.first, end.second - start.second); return }
        ts.scroll(start.first, start.second, start.first - end.first, start.second - end.second)
    }

    // ---------------- mirroring ----------------

    /** Sentuhan mirroring belum jalan: coba nyalakan sendiri, kalau tidak bisa beri tahu di layar mobil dan HP. */
    private var lastMissing = 0L
    private fun touchMissing() {
        TouchHelp.ensure(carContext)
        val now = System.currentTimeMillis()
        if (now - lastMissing < 8000) return
        lastMissing = now
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (TouchService.instance == null) {
                TouchHelp.warn(carContext)
                try { androidx.car.app.CarToast.makeText(carContext, "Sentuhan belum aktif. Di HP: Setelan → Aksesibilitas → AutoHub sentuh mobil → Aktifkan", androidx.car.app.CarToast.LENGTH_LONG).show() } catch (_: Throwable) {}
            }
        }, 1500)
    }

    private fun openPhoneApp(pkg: String) {
        keHp = true
        val launch = carContext.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (launch == null) say("Aplikasi tidak ditemukan di HP")
        else if (MirrorController.isActive) try { carContext.startActivity(launch) } catch (_: Throwable) { say("Buka kunci HP lalu coba lagi") }
        else { MirrorController.pendingPackage = pkg; requestMirror() }
    }

    private fun requestMirror() {
        // Layar ini yang meminta Mirroring: gambar dan pengawas aplikasi depan harus ke layar ini,
        // walau ikon AutoHub Mirroring sempat dibuka di antaranya
        MirrorController.canvas = this
        MirrorController.diminta()
        TouchService.onForeground = onDepan
        if (TouchService.instance == null) touchMissing()
        try {
            carContext.startActivity(Intent(carContext, MirrorPermissionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            say("Memulai mirroring… buka kunci HP lalu ketuk \"Mulai sekarang\" bila diminta")
        } catch (t: Throwable) {
            say("Buka kunci HP lalu coba lagi")
        }
    }

    override fun takeSurface(): MirrorController.CanvasInfo? {
        val info = canvasInfo ?: return null
        try { virtualDisplay?.surface = null } catch (_: Throwable) {}
        return info
    }

    override fun giveSurfaceBack() {
        val info = canvasInfo ?: return
        // Lepas lalu pasang: pemasangan yang sempat ditolak tidak terulang diam-diam
        try { virtualDisplay?.surface = null; virtualDisplay?.surface = info.surface } catch (_: Throwable) {}
    }

    override fun onMirrorChanged(active: Boolean, message: String?) {
        mirroring = active
        if (!active) suaraDiMirror = false
        if (!active && modeGame) { modeGame = false; TouchService.instance?.lepasSemua() }
        bilahTerbuka = false
        if (active) { checkMirrorWhileDriving(); periksaGameHp(TouchService.foreground) } else { hub?.hideMirrorGuard(); lobby?.setPausedApp(null) }
        invalidate()
        if (message != null) say(message)
    }

    override fun onFling(velocityX: Float, velocityY: Float) { if (!mirroring || MirrorController.paused) touch.fling() }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {}

    // ---------------- kecepatan mobil ----------------

    @SuppressLint("MissingPermission")
    private fun startSpeedWatch() {
        val exec = ContextCompat.getMainExecutor(carContext)
        try {
            val info = carContext.getCarService(CarHardwareManager::class.java).carInfo
            val l = OnCarDataAvailableListener<Speed> { speed ->
                val raw = speed.rawSpeedMetersPerSecond
                if (raw.status == CarValue.STATUS_SUCCESS) {
                    lastCarSpeedAt = System.currentTimeMillis()
                    Laju.catat(carContext, (raw.value ?: 0f) * 3.6f, Laju.Sumber.MOBIL)
                    onSpeed(raw.value ?: 0f)
                }
            }
            info.addSpeedListener(exec, l)
            carSpeedListener = l
        } catch (t: Throwable) {
            Log.w("AutoHub", "Kecepatan mobil tidak tersedia, pakai GPS ponsel", t)
        }
        // Cadangan: GPS ponsel
        try {
            val lm = carContext.getSystemService(LocationManager::class.java)
            val l = LocationListener { loc ->
                id.autohub.app.hub.ArahBelok.catat(loc); id.autohub.app.hub.Kemiringan.catat(carContext, loc)
                val fresh = System.currentTimeMillis() - lastCarSpeedAt < 5000
                // GPS saat parkir bisa melompat-lompat: abaikan bacaan yang tidak akurat
                val accurate = !loc.hasSpeedAccuracy() || loc.speedAccuracyMetersPerSecond < 2f
                if (!fresh && loc.hasSpeed() && accurate) { Laju.catat(carContext, loc.speed * 3.6f, Laju.Sumber.GPS); onSpeed(loc.speed) }
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l)
            locationListener = l
        } catch (t: Throwable) {
            Log.w("AutoHub", "GPS tidak tersedia", t)
        }
    }

    private var fastCount = 0

    private fun onSpeed(metersPerSecond: Float) {
        // > 8 km/j dianggap berjalan; < 3 km/j dianggap berhenti
        // Baru dianggap berjalan setelah 3 bacaan berturut-turut di atas 8 km/j, agar lonjakan sesaat
        // saat parkir tidak mengunci layar.
        val kmh = metersPerSecond * 3.6f
        fastCount = if (kmh > 8f) fastCount + 1 else 0
        when {
            fastCount >= 3 -> {
                hub?.setDriving(true); lobby?.setDriving(true); moving = true
                checkMirrorWhileDriving()
            }
            kmh < 3f -> {
                hub?.setDriving(false); lobby?.setDriving(false); moving = false
                if (MirrorController.paused && !suaraDiMirror) MirrorController.setPaused(false)
            }
        }
    }

    /**
     * Mirroring saat mobil berjalan: navigasi, telepon, layar utama HP, dan musik tetap tampil dan bisa disentuh.
     * Aplikasi lain (video, browser, game, tak dikenal) dijeda dengan pilihan ke Maps, musik, atau Beranda.
     */
    private fun checkMirrorWhileDriving(pkg: String? = TouchService.foreground) {
        if (!moving || !mirroring || suaraDiMirror) return
        MirrorController.setPaused(!DriveSafeApps.isSafe(carContext, pkg))
    }

    override fun onMirrorPaused(paused: Boolean) {
        if (suaraDiMirror) return
        val app = DriveSafeApps.label(carContext, TouchService.foreground)
        if (paused) { hub?.showMirrorGuard(app); lobby?.setPausedApp(app) } else { hub?.hideMirrorGuard(); lobby?.setPausedApp(null) }
        invalidate()
    }

    private val saatDipanggil: () -> Unit = { dipanggil() }

    private fun release() {
        if (PanggilanService.onDipanggil === saatDipanggil) { PanggilanService.onDipanggil = null; PanggilanService.mobil(carContext, false) }
        utama.removeCallbacks(tutupBilah)
        Laju.simpan(carContext)
        if (TouchService.onForeground === onDepan) TouchService.onForeground = null
        if (MirrorController.canvas === this) {
            MirrorController.stop()
            MirrorController.canvas = null
        }
        try {
            carSpeedListener?.let {
                carContext.getCarService(CarHardwareManager::class.java).carInfo.removeSpeedListener(it)
            }
        } catch (_: Throwable) {}
        try {
            locationListener?.let { carContext.getSystemService(LocationManager::class.java).removeUpdates(it) }
        } catch (_: Throwable) {}
        hub?.destroy()
        hub = null
        try { presentation?.dismiss() } catch (_: Throwable) {}
        presentation = null
        virtualDisplay?.release()
        virtualDisplay = null
    }
}
