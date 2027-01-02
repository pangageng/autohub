package id.autohub.app.diag

import android.app.Activity
import android.app.Presentation
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import id.autohub.app.R
import id.autohub.app.hub.HubView
import java.io.File

/**
 * Uji otomatis: membuka halaman di AutoHub, baik langsung di layar ponsel ("phone")
 * maupun lewat layar virtual seperti di mobil ("vd"), lalu mengukur gambar yang tampil.
 */
class DiagnosticActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var presentation: Presentation? = null
    private var hub: HubView? = null
    private var gecko: id.autohub.app.gecko.GeckoBrowser? = null
    private val preview by lazy { ImageView(this) }

    /**
     * Uji Ruang Virtual. Izin shell dinyalakan dari luar (perintahnya dicatat di log) sebagai ganti Wireless debugging.
     * mobil=true: di layar seperti mobil, dikendalikan lewat onNewIntent; selain itu di layar HP.
     */
    private fun ujiRuang() {
        id.autohub.app.ruang.Ruang.setAktif(this, true)
        Log.i(TAG, "RUANG MULAI ${id.autohub.app.ruang.RuangLink.perintahMulai(this)}")
        Thread {
            for (i in 1..240) { if (id.autohub.app.ruang.RuangLink.server != null) break; Thread.sleep(250) }
            Log.i(TAG, "RUANG tersambung=${id.autohub.app.ruang.RuangLink.server != null}")
            main.post {
                if (!intent.getBooleanExtra("mobil", false)) {
                    startActivity(android.content.Intent(this, id.autohub.app.hub.PhoneHubActivity::class.java).putExtra("panel", "ruang"))
                    finish(); return@post
                }
                setContentView(preview)
                val r = ImageReader.newInstance(1280, 720, PixelFormat.RGBA_8888, 3)
                reader = r
                val d = getSystemService(DisplayManager::class.java).createVirtualDisplay("AutoHubDiag", 1280, 720, 160, r.surface, 0)
                vd = d
                val p = Presentation(this, d.display, R.style.Theme_AutoHub)
                val v = HubView(p.context, inCar = true)
                p.setContentView(v, ViewGroup.LayoutParams(-1, -1)); p.show()
                presentation = p; hub = v
                v.openNamed("ruang")
                // Gambar terus diambil supaya "foto" selalu yang terbaru, bukan sisa antrean lama
                main.post(object : Runnable { override fun run() { segarkan(); main.postDelayed(this, 500) } })
            }
        }.start()
    }

    /** Nama panggilan: "wav" = rekaman dicocokkan, "nama" = ganti nama, "nyala" = aktifkan, "panggil" = seolah terdengar. */
    private fun ujiPanggilan() {
        val c = applicationContext
        intent.getStringExtra("nyala")?.let { id.autohub.app.asisten.Panggilan.setAktif(c, it == "ya") }
        if (intent.hasExtra("panggil")) id.autohub.app.asisten.PanggilanService.terpanggil()
        intent.getStringExtra("nama")?.let { n -> id.autohub.app.asisten.Panggilan.ganti(c, n) { p, ok -> Log.i(TAG, "PANGGILAN ganti=$ok $p | ${id.autohub.app.asisten.Panggilan.alias(c)}") } }
        intent.getStringExtra("wav")?.let { jalur -> Thread {
            val t = android.os.SystemClock.elapsedRealtime()
            try {
                val x = id.autohub.app.asisten.Panggilan.wav(File(jalur).readBytes())!!
                val p = id.autohub.app.asisten.MesinPanggilan.Pendengar(c, id.autohub.app.asisten.Panggilan.alias(c))
                val siap = android.os.SystemClock.elapsedRealtime()
                var n = 0
                for (i in 0 until x.size / 1600) if (p.dengar(x.copyOfRange(i * 1600, (i + 1) * 1600))) n++
                p.lepas()
                Log.i(TAG, "PANGGILAN ${File(jalur).name} terdengar=$n siap=${siap - t} ms, ${x.size / 16} ms suara dihitung ${android.os.SystemClock.elapsedRealtime() - siap} ms")
            } catch (e: Throwable) { Log.e(TAG, "PANGGILAN ${File(jalur).name} gagal: $e", e) }
        }.start() }
        finish()
    }

    private fun segarkan() {
        val img = try { reader?.acquireLatestImage() } catch (_: Throwable) { null } ?: return
        try {
            val plane = img.planes[0]
            val bmp = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, img.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(plane.buffer)
            lastFrame = bmp
        } finally { img.close() }
    }

    /** Dua jari ditahan 4 detik, lalu satu tombol gamepad. */
    private fun duaJari(v: View) {
        val t = android.os.SystemClock.uptimeMillis()
        val p = Array(2) { k -> android.view.MotionEvent.PointerProperties().apply { id = k; toolType = android.view.MotionEvent.TOOL_TYPE_FINGER } }
        val c = Array(2) { k -> android.view.MotionEvent.PointerCoords().apply { x = 400f + k * 300; y = 400f; pressure = 1f; size = 1f } }
        fun kirim(aksi: Int, n: Int) {
            val e = android.view.MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), aksi, n, p, c, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
            v.dispatchTouchEvent(e); e.recycle()
        }
        val kedua = 1 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT
        kirim(android.view.MotionEvent.ACTION_DOWN, 1)
        kirim(android.view.MotionEvent.ACTION_POINTER_DOWN or kedua, 2)
        main.postDelayed({
            kirim(android.view.MotionEvent.ACTION_POINTER_UP or kedua, 2); kirim(android.view.MotionEvent.ACTION_UP, 1)
            for (a in 0..1) id.autohub.app.ruang.RuangLink.kunci(android.view.KeyEvent(t, android.os.SystemClock.uptimeMillis(), a,
                android.view.KeyEvent.KEYCODE_BUTTON_A, 0, 0, 0, 0, 0, android.view.InputDevice.SOURCE_GAMEPAD))
        }, 4000)
    }

    override fun onNewIntent(i: android.content.Intent) {
        super.onNewIntent(i)
        val v = hub ?: return
        val inj = id.autohub.app.car.TouchInjector { v }
        val a = i.getStringExtra("nilai") ?: ""
        val xy = a.split(",").mapNotNull { it.toFloatOrNull() }
        Log.i(TAG, "RUANG uji ${i.getStringExtra("aksi")} $a")
        when (i.getStringExtra("aksi")) {
            "ketuk" -> inj.click(xy[0], xy[1])
            "gulir" -> for (k in 1..10) main.postDelayed({ inj.scroll(xy[0] / 10, xy[1] / 10) }, k * 30L)
            // Seperti di mobil: tombol di pojok baru saja diketuk, lalu geseran datang tersendat (jeda 150 ms)
            "gesermobil" -> {
                inj.click(xy[2], xy[3])
                for (k in 1..5) main.postDelayed({ inj.scroll(xy[0] / 5, xy[1] / 5) }, 600 + k * 150L)
            }
            "buka" -> v.testRuang(a)
            "tambah" -> v.testTambah(a)
            "pintasan" -> v.testPintasan(a)
            "minta" -> v.testMinta(a)
            "tekan" -> v.testTekan(a)
            // Kiri diketuk berulang (tetap ditahan) sambil kanan diketuk sekali
            "kemudi" -> {
                v.testPanjang(true)
                for (k in 0..3) main.postDelayed({ inj.click(120f, 400f) }, 300 + k * 400L)
                main.postDelayed({ inj.click(1160f, 400f) }, 900)
                main.postDelayed({ v.testPanjang(false) }, 3500)
            }
            // Mengetik cepat: banyak ketukan di area keyboard, sebagian dengan jari sedikit bergeser
            "ketikcepat" -> {
                // Perintah ujinya sendiri memindahkan fokus ke layar HP; ditunggu selesai supaya tidak berebut dengan ketukan
                main.postDelayed({ inj.click(640f, 50f) }, 1500)
                for (k in 0 until 60) main.postDelayed({
                    inj.click(150f + (k * 173) % 940, 484f + (k * 61) % 115 /* hanya baris huruf; bilah alat Gboard membuka jendelanya sendiri */)
                    if (k % 5 == 0) inj.scroll(4f, 2f)
                }, 6500 + k * 160L)
                main.postDelayed({ Log.i(TAG, "RUANG uji selesai mengetik"); inj.click(640f, 160f) }, 17_000)
                main.postDelayed({ v.goBack() }, 18_000)
                main.postDelayed({ inj.click(640f, 300f) }, 19_500)
                main.postDelayed({ inj.click(640f, 600f) }, 20_500)
            }
            "ucapan" -> v.testUcapan(a)
            "tomboljoystick" -> v.testJoystick()
            "hp" -> startActivity(android.content.Intent(this, id.autohub.app.hub.PhoneHubActivity::class.java).putExtra("panel", "ruang"))
            "video" -> { v.testVideo(); main.postDelayed({ v.testVideoMain() }, 5000) }
            // Seolah Spotify mulai main: apakah AutoHub merebut suaranya kembali?
            "musiklain" -> {
                val am = getSystemService(android.media.AudioManager::class.java)
                val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
                    .setOnAudioFocusChangeListener { f -> Log.i(TAG, "RUANG musik lain kehilangan suara $f") }.build()
                Log.i(TAG, "RUANG musik lain mulai ${am.requestAudioFocus(req)}")
                main.postDelayed({ am.abandonAudioFocusRequest(req); Log.i(TAG, "RUANG musik lain selesai") }, 8000)
            }
            "keadaanvideo" -> v.testVideoKeadaan()
            "jalan" -> v.setDriving(a == "ya")
            "kembali" -> v.goBack()
            "panel" -> v.openNamed(a)
            "beranda" -> v.showHome()
            // Pembaruan sungguhan lewat proses shell Ruang, dengan APK yang sama
            "perbarui" -> Thread {
                try {
                    val apk = java.io.File(getExternalFilesDir(null), "update.apk")
                    java.io.File(applicationInfo.sourceDir).copyTo(apk, overwrite = true)
                    id.autohub.app.update.Updater.siapPasang(this)
                    id.autohub.app.update.Updater.install(this, apk)
                } catch (t: Throwable) { Log.w(TAG, "RUANG perbarui gagal: $t") }
            }.start()
            "duajari" -> duaJari(v)
            "joystick" -> {
                // HP jadi joystick untuk game di Ruang Virtual yang tampil di layar mobil
                val g = id.autohub.app.hub.GamepadPanel(this, ruang = true) {}
                id.autohub.app.hub.GamepadPanel.uji = true
                addContentView(g, android.view.ViewGroup.LayoutParams(-1, -1))
                main.postDelayed({ g.ujiDuaJari() }, 2500)
                main.postDelayed({ (g.parent as? android.view.ViewGroup)?.removeView(g); g.release() }, 7000)
            }
            "laporan" -> Thread {
                java.io.File(getExternalFilesDir(null), "ruang-laporan.txt").writeText(id.autohub.app.ruang.Ruang.keadaanUntukLaporan(applicationContext))
                Log.i(TAG, "RUANG laporan selesai")
            }.start()
            "foto" -> grab("diag_ruang_$a.png")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url") ?: "https://appassets.androidplatform.net/assets/drmtest.html"
        val mode = intent.getStringExtra("mode") ?: "phone"
        Log.i(TAG, "mulai mode=$mode url=$url")
        // Uji layar mobil hanya boleh berjalan sekali; pembukaan kedua (mis. dari sistem) diabaikan agar jadwal uji tidak dobel
        if (mode == "vd" && vdRunning) { Log.i(TAG, "uji vd sudah berjalan, pembukaan kedua diabaikan"); finish(); return }
        if (mode == "vd") vdRunning = true
        if (mode == "ruang") { ujiRuang(); return }
        if (mode == "panggilan") { ujiPanggilan(); return }
        if (mode == "linux") { startLinux(); return }
        if (mode == "touch") { touchTest(); return }
        if (mode == "loginkeep") { loginKeepTest(); return }
        if (mode == "mirroricon") {
            // Uji ikon Mirroring: pilih mode dari dalam aplikasi, sama seperti tombol di Setelan
            val m = intent.getStringExtra("ikon") ?: "multi"
            id.autohub.app.car.MirrorIcons.setMode(this, m)
            android.util.Log.i("AutoHubDiag", "IKON-MIRROR mode=${id.autohub.app.car.MirrorIcons.mode(this)}")
            finish(); return
        }
        if (mode == "panel") {
            startActivity(android.content.Intent(this, id.autohub.app.hub.PhoneHubActivity::class.java).putExtras(intent))
            finish(); return
        }
        if (mode == "chrome") {
            setContentView(preview)
            val w = 1280; val h = 720
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            reader = r
            val dm = getSystemService(DisplayManager::class.java)
            for ((name, flags) in listOf("public" to (DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY),
                    "private" to 0)) {
                try {
                    val d = dm.createVirtualDisplay("AutoHubChrome", w, h, 160, r.surface, flags)
                    vd = d
                    Log.i(TAG, "VD $name dibuat id=${d.display.displayId}")
                    break
                } catch (t: Throwable) { Log.i(TAG, "VD $name gagal: $t") }
            }
            val id = vd?.display?.displayId ?: return
            if (intent.getBooleanExtra("noLaunch", false)) {
                Log.i(TAG, "VDID=$id")
                main.postDelayed(::sample, 5000)
                return
            }
            val opts = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(id)
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .setPackage(intent.getStringExtra("pkg") ?: "com.android.chrome")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            try { startActivity(i, opts.toBundle()); Log.i(TAG, "Chrome diluncurkan ke layar $id") }
            catch (t: Throwable) { Log.i(TAG, "Chrome gagal diluncurkan: $t") }
            main.postDelayed(::sample, 5000)
            return
        }
        if (mode == "gecko" || mode == "geckovd") {
            val desktop = intent.getBooleanExtra("desktop", true)
            val geckoUrl = intent.getStringExtra("url") ?: "resource://android/assets/drmtest.html"
            if (mode == "gecko") {
                val b = id.autohub.app.gecko.GeckoBrowser(this, desktop)
                setContentView(b); gecko = b; b.load(geckoUrl)
                return
            }
            setContentView(preview)
            val w = 1280; val h = 720
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            reader = r
            val d = getSystemService(DisplayManager::class.java).createVirtualDisplay("AutoHubGecko", w, h, 160, r.surface, 0)
            vd = d
            val p = Presentation(this, d.display, R.style.Theme_AutoHub)
            val b = id.autohub.app.gecko.GeckoBrowser(p.context, desktop)
            p.setContentView(b, ViewGroup.LayoutParams(-1, -1))
            p.show(); presentation = p; gecko = b
            b.load(geckoUrl)
            main.postDelayed(::sample, 5000)
            return
        }
        if (mode == "vd") {
            setContentView(preview)
            val w = 1280; val h = 720
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            reader = r
            val d = getSystemService(DisplayManager::class.java)
                .createVirtualDisplay("AutoHubDiag", w, h, 160, r.surface, 0)
            vd = d
            val p = Presentation(this, d.display, R.style.Theme_AutoHub)
            val v = HubView(p.context, inCar = true)
            p.setContentView(v, ViewGroup.LayoutParams(-1, -1))
            p.show()
            presentation = p
            hub = v
            // Uji tampilan: layar utama dan Setelan di layar mobil
            main.postDelayed({ grab("diag_home.png") }, 8_000L)
            main.postDelayed({ v.openNamed("settings") }, 10_000L)
            main.postDelayed({ grab("diag_settings.png"); v.goBack() }, 14_000L)
            if (intent.getBooleanExtra("chrome", false)) {
                // Uji tahap 3: Chrome komputer di layar mobil (VD), lalu ketukan & geseran dari "mobil"
                val rt = id.autohub.app.linux.LinuxRuntime(this)
                Thread {
                    try {
                        if (!rt.isInstalled) rt.install { m -> rt.log("LINUX $m") }
                        val www = File(rt.rootfs, "root/www").apply { mkdirs() }
                        assets.open("drmtest.html").use { i -> File(www, "drmtest.html").outputStream().use { i.copyTo(it) } }
                        linuxProcs.add(rt.start("cd /root/www && exec python3 -m http.server 8080 --bind 127.0.0.1"))
                        Thread.sleep(2000)
                    } catch (t: Throwable) { rt.log("LINUX GAGAL $t") }
                    main.post {
                        // Aktivitas sempat dibuat ulang: jadwal uji milik yang lama tidak boleh ikut jalan (dulu membuat ketikan dobel)
                        if (isDestroyed || isFinishing) { Log.i(TAG, "uji lama diabaikan"); return@post }
                        Log.i(TAG, "LINUX CAR mulai")
                        v.showChrome(url)
                        val inj = id.autohub.app.car.TouchInjector { v }
                        main.postDelayed({ id.autohub.app.linux.LinuxSession.debugAudio(this, "drm") }, 75_000L)
                        for (k in 1..4) main.postDelayed({ Log.i(TAG, "uji ketuk #$k"); inj.click(640f, 300f) }, 60_000L + k * 10_000L)
                        main.postDelayed({ Log.i(TAG, "uji gulir"); for (j in 1..10) main.postDelayed({ inj.scroll(0f, 30f) }, j * 30L) }, 120_000L)
                        main.postDelayed({ Log.i(TAG, "LINUX CAR selesai") }, 150_000L)
                        // Uji TV: siaran langsung harus tampil penuh layar
                        val tvs = intent.getStringExtra("tv")?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
                        tvs.forEachIndexed { k, tv ->
                            main.postDelayed({ Log.i(TAG, "TV uji #$k $tv"); v.playTv(tv) }, 160_000L + k * 70_000L)
                            main.postDelayed({ grab("diag_tv_$k.png") }, 160_000L + k * 70_000L + 60_000L)
                            main.postDelayed({ id.autohub.app.linux.LinuxSession.debugAudio(this, "tv$k") }, 160_000L + k * 70_000L + 55_000L)
                        }
                        // Uji peralihan jalan -> parkir: layar berkendara tampil, tombol jeda bekerja, lalu tampilan kembali
                        val t0 = 160_000L + tvs.size * 70_000L
                        main.postDelayed({ v.setDriving(true) }, t0)
                        main.postDelayed({ grab("diag_drive_0.png"); v.drivingPressForTest("play") }, t0 + 6_000L)
                        main.postDelayed({ grab("diag_drive_1.png"); v.setDriving(false) }, t0 + 12_000L)
                        main.postDelayed({ grab("diag_park.png") }, t0 + 18_000L)
                        // Uji hemat daya: jeda video, tutup panel Chrome, Chrome komputer harus berhenti sendiri
                        main.postDelayed({
                            id.autohub.app.linux.LinuxSession.evaluate(HubView.DRIVE_PAUSE_JS) { }
                            v.showHome()
                        }, t0 + 20_000L)
                        main.postDelayed({
                            Log.i(TAG, "HEMAT sesi Chrome masih jalan=${id.autohub.app.linux.LinuxSession.running}")
                            // Ukur: buka lagi Chrome setelah ditinggal 3 menit (harus cepat, tidak menyala dari awal)
                            v.showChrome("http://localhost:8080/drmtest.html")
                            Log.i(TAG, "TV selesai")
                        }, t0 + 20_000L + 180_000L)
                        // Uji keyboard di layar mobil: halaman login Netflix, kolom email aktif -> keyboard muncul, halaman menyusut di atasnya
                        val tk = t0 + 20_000L + 180_000L + 30_000L
                        main.postDelayed({ Log.i(TAG, "KETIK mobil buka login"); id.autohub.app.linux.LinuxSession.navigate("https://www.netflix.com/login") }, tk)
                        main.postDelayed({ id.autohub.app.linux.LinuxSession.evaluate(FOCUS_FIRST_JS) { r -> Log.i(TAG, "KETIK mobil fokus=$r") } }, tk + 25_000L)
                        main.postDelayed({ grab("diag_car_ketik.png") }, tk + 31_000L)
                        main.postDelayed({ id.autohub.app.linux.LinuxSession.type("contoh@email.com") }, tk + 32_000L)
                        main.postDelayed({ grab("diag_car_isi.png") }, tk + 38_000L)
                        // Uji login tersimpan: tanda masuk (cookie tahunan + localStorage) ditulis, lalu AutoHub dihentikan paksa dari luar
                        main.postDelayed({ id.autohub.app.linux.LinuxSession.evaluate(LOGIN_SET_JS) { r -> Log.i(TAG, "LOGIN-UJI simpan=$r") } }, tk + 40_000L)
                        // Joystick: tombol tekan/lepas sampai ke halaman game
                        main.postDelayed({ id.autohub.app.linux.LinuxSession.evaluate("(()=>{window.__k=[];addEventListener('keydown',e=>__k.push('v'+e.key));addEventListener('keyup',e=>__k.push('^'+e.key));return 'siap'})()") { } }, tk + 50_000L)
                        main.postDelayed({
                            for (k in listOf("ArrowLeft", "z", " ")) { id.autohub.app.linux.LinuxSession.keyEvent(k, true); id.autohub.app.linux.LinuxSession.keyEvent(k, false) }
                        }, tk + 52_000L)
                        main.postDelayed({ id.autohub.app.linux.LinuxSession.evaluate("__k.join(',')") { r -> Log.i(TAG, "JOYSTICK-TOMBOL $r (harapan vArrowLeft,^ArrowLeft,vz,^z,v ,^ )") } }, tk + 55_000L)
                        main.postDelayed({ Log.i(TAG, "UKUR selesai") }, tk + 80_000L)
                    }
                }.start()
            } else {
                val desk = intent.getBooleanExtra("desktop", false).takeIf { intent.hasExtra("desktop") }
                if (intent.getBooleanExtra("drive", false)) {
                    // Browser ringan saat mobil berjalan: halaman tetap tampil, hanya kotak video yang hitam.
                    // Dibuka setelah uji layar utama/Setelan selesai supaya tidak tertimpa.
                    main.postDelayed({ v.open(url, desktop = desk) }, 17_000L)
                    main.postDelayed({ grab("diag_web_parkir.png"); v.setDriving(true) }, 30_000L)
                    main.postDelayed({ grab("diag_web_jalan.png"); Log.i(TAG, "JALAN-WEB layar diambil") }, 36_000L)
                    main.postDelayed({ v.setDriving(false) }, 38_000L)
                    main.postDelayed({ grab("diag_web_berhenti.png"); Log.i(TAG, "JALAN-WEB selesai") }, 42_000L)
                    // Tampilan saat Mirroring dijeda karena mobil berjalan (aplikasi video di HP)
                    main.postDelayed({ v.showMirrorGuard("YouTube") }, 43_000L)
                    main.postDelayed({ grab("diag_mirror_jeda.png"); v.hideMirrorGuard(); Log.i(TAG, "JEDA-MIRROR layar diambil") }, 46_000L)
                } else if (intent.getBooleanExtra("seek", false)) {
                    // Maju/mundur video dari layar mobil: geser mendatar di halaman tontonan YouTube
                    main.postDelayed({ v.open(url, desktop = desk) }, 17_000L)
                    val inj = id.autohub.app.car.TouchInjector { v }
                    main.postDelayed({ grab("diag_seek_awal.png"); for (j in 1..16) main.postDelayed({ inj.scroll(-20f, 0f) }, j * 40L) }, 45_000L)
                    main.postDelayed({ grab("diag_seek_geser.png") }, 45_700L)
                    main.postDelayed({ for (j in 1..8) main.postDelayed({ inj.scroll(0f, 25f) }, j * 40L) }, 50_000L)
                    main.postDelayed({ grab("diag_seek_gulir.png"); Log.i(TAG, "SEEK selesai") }, 53_000L)
                    // Aplikasi lain (di sini tiruan Spotify) mengambil suara: AutoHub tidak boleh merebutnya kembali
                    main.postDelayed({
                        val am = getSystemService(android.media.AudioManager::class.java)
                        var direbut = 0
                        val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
                            .setOnAudioFocusChangeListener { ch -> if (ch < 0) direbut++; Log.i(TAG, "SUARA-REBUT perubahan $ch") }.build()
                        // Mirroring juga memegang fokus suara (untuk suara game); aplikasi musik harus tetap bisa mengambilnya
                        id.autohub.app.mirror.MirrorController.mintaSuara(applicationContext)
                        Log.i(TAG, "SUARA-REBUT tiruan musik minta fokus hasil=${am.requestAudioFocus(req)}")
                        main.postDelayed({
                            Log.i(TAG, "SUARA-REBUT direbut=$direbut dalam 12 dtk (harapan 0)")
                            am.abandonAudioFocusRequest(req)
                            id.autohub.app.mirror.MirrorController.lepasSuara(applicationContext)
                        }, 12_000L)
                    }, 55_000L)
                } else v.open(url, desktop = desk)
            }
            main.postDelayed(::sample, 5000)
        } else {
            val v = HubView(this, inCar = false)
            setContentView(v)
            hub = v
            v.open(url, desktop = intent.getBooleanExtra("desktop", false).takeIf { intent.hasExtra("desktop") })
        }
    }

    /** Setelah AutoHub dihentikan paksa / diperbarui: buka lagi Netflix, tanda masuk harus masih ada. */
    private fun loginKeepTest() {
        val v = HubView(this, inCar = false)
        setContentView(v); hub = v
        val tag = intent.getStringExtra("tahap") ?: "?"
        v.showChrome("https://www.netflix.com/login")
        var tries = 0
        fun check() {
            if (isDestroyed) return
            if (!id.autohub.app.linux.LinuxSession.running || ++tries < 4) { if (tries < 40) main.postDelayed(::check, 10_000L); return }
            id.autohub.app.linux.LinuxSession.evaluate(LOGIN_GET_JS) { r -> Log.i(TAG, "LOGIN-UJI $tag bertahan=$r") }
        }
        main.postDelayed(::check, 10_000L)
    }

    private fun grab(name: String) {
        val r = reader ?: return
        val img = try { r.acquireLatestImage() } catch (_: Throwable) { null } ?: run {
            // Gambar tidak berubah sejak sampel terakhir: simpan sampel terakhir itu
            lastFrame?.let { b -> File(getExternalFilesDir(null), name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; Log.i(TAG, "grab $name (sampel terakhir)") }
                ?: Log.i(TAG, "grab $name kosong")
            return
        }
        try {
            val plane = img.planes[0]
            val bmp = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, img.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(plane.buffer)
            val crop = Bitmap.createBitmap(bmp, 0, 0, img.width, img.height)
            File(getExternalFilesDir(null), name).outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
            lastFrame = crop
            Log.i(TAG, "grab $name")
        } catch (t: Throwable) { Log.w(TAG, "grab $name: $t") } finally { img.close() }
    }

    private var lastFrame: Bitmap? = null
    private var samples = 0
    private fun sample() {
        val r = reader ?: return
        val img = try { r.acquireLatestImage() } catch (t: Throwable) { null }
        if (img != null) {
            val plane = img.planes[0]
            val w = img.width; val h = img.height
            val bmp = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(plane.buffer)
            img.close()
            val crop = Bitmap.createBitmap(bmp, 0, 0, w, h)
            // Ukur area video (bagian atas tengah halaman)
            var sum = 0L; var n = 0; var distinct = HashSet<Int>()
            for (y in (h * 0.15).toInt() until (h * 0.6).toInt() step 8) for (x in (w * 0.1).toInt() until (w * 0.9).toInt() step 8) {
                val c = crop.getPixel(x, y)
                sum += ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) / 3
                n++; if (distinct.size < 500) distinct.add(c and 0xF0F0F0)
            }
            Log.i(TAG, "FRAME #$samples lum=${sum / maxOf(n, 1)} warna=${distinct.size}")
            preview.setImageBitmap(crop)
            lastFrame = crop
            if (samples % 10 == 0) try {
                File(getExternalFilesDir(null), "diag_vd_$samples.png").outputStream().use {
                    crop.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            } catch (_: Throwable) {}
        } else Log.i(TAG, "FRAME #$samples kosong")
        samples++
        if (samples < 120) main.postDelayed(::sample, 5000)
    }

    // ---------------- Chrome Linux (cara Velvet) ----------------

    private var linuxProcs = ArrayList<Process>()
    private var frame: id.autohub.app.linux.FrameView? = null

    private fun startLinux() {
        if (linuxStarted) { Log.i(TAG, "LINUX sudah berjalan, abaikan"); return }
        linuxStarted = true
        val rt = id.autohub.app.linux.LinuxRuntime(this)
        val status = android.widget.TextView(this).apply { setTextColor(-1); textSize = 18f; setPadding(24, 24, 24, 24) }
        setContentView(status)
        val url = intent.getStringExtra("url") ?: "http://localhost:8080/drmtest.html"
        Thread {
            try {
                val t0 = System.currentTimeMillis()
                rt.log("LINUX mulai abi=${android.os.Build.SUPPORTED_ABIS.first()} proot=${rt.hasProot}")
                if (!rt.isInstalled) rt.install { msg -> rt.log("LINUX $msg"); main.post { status.text = msg } }
                rt.log("LINUX terpasang dalam ${(System.currentTimeMillis() - t0) / 1000} dtk")
                // Halaman uji DRM disajikan dari localhost (dianggap aman oleh Chrome)
                val www = File(rt.rootfs, "root/www").apply { mkdirs() }
                assets.open("drmtest.html").use { i -> File(www, "drmtest.html").outputStream().use { i.copyTo(it) } }
                val server = rt.start("cd /root/www && exec python3 -m http.server 8080 --bind 127.0.0.1")
                linuxProcs.add(server)
                pump(server, "http")
                Thread.sleep(2000)
                val chrome = rt.startChrome(url, 1280, 720)
                linuxProcs.add(chrome)
                pump(chrome, "chrome")
                main.post {
                    val f = id.autohub.app.linux.FrameView(this, File(rt.tmp, "fb/Xvfb_screen0"))
                    setContentView(f); f.start(); frame = f
                    main.postDelayed(::sampleLinux, 15000)
                }
            } catch (t: Throwable) {
                rt.log("LINUX GAGAL $t")
                main.post { status.text = "Gagal: $t" }
            }
        }.start()
    }

    private fun pump(p: Process, tag: String) = Thread {
        try { p.inputStream.bufferedReader().forEachLine { Log.i("AutoHubLinux", "[$tag] $it") } } catch (_: Throwable) {}
        Log.i("AutoHubLinux", "[$tag] selesai kode=${try { p.waitFor() } catch (_: Throwable) { -1 }}")
    }.start()

    private var linuxSamples = 0
    private fun sampleLinux() {
        val f = frame ?: return
        val b = f.snapshot()
        if (b == null) Log.i(TAG, "LINUX FRAME #$linuxSamples kosong")
        else {
            var sum = 0L; var n = 0
            for (y in 0 until b.height step 16) for (x in 0 until b.width step 16) {
                val c = b.getPixel(x, y); sum += ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) / 3; n++
            }
            Log.i(TAG, "LINUX FRAME #$linuxSamples ${b.width}x${b.height} lum=${sum / maxOf(n, 1)}")
            try { File(getExternalFilesDir(null), "diag_linux_$linuxSamples.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } catch (_: Throwable) {}
        }
        linuxSamples++
        if (linuxSamples < 20) main.postDelayed(::sampleLinux, 15000)
    }

    /** Uji sentuhan mirroring: ketuk dan geser bersambung lewat layanan sentuh harus sampai ke layar HP. */
    private fun touchTest() {
        var taps = 0; var downY = 0f; var maxDrag = 0f; var moves = 0
        var maxFingers = 0; var pinchStart = 0f; var pinchMax = 0f
        var tahanMulai = 0L; var tahanLama = 0L; var batal = 0
        val v = object : View(this) {
            override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
                maxFingers = maxOf(maxFingers, e.pointerCount)
                // Tahan dua jari diam (gas + rem / setir di game balap)
                if (e.actionMasked == android.view.MotionEvent.ACTION_CANCEL) batal++
                if (e.actionMasked == android.view.MotionEvent.ACTION_POINTER_DOWN && e.pointerCount == 2) tahanMulai = e.eventTime
                if (tahanMulai > 0 && (e.actionMasked == android.view.MotionEvent.ACTION_POINTER_UP || e.actionMasked == android.view.MotionEvent.ACTION_CANCEL)) {
                    tahanLama = maxOf(tahanLama, e.eventTime - tahanMulai); tahanMulai = 0
                }
                if (e.pointerCount == 2) {
                    val d = kotlin.math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                    if (e.actionMasked == android.view.MotionEvent.ACTION_POINTER_DOWN) pinchStart = d
                    pinchMax = maxOf(pinchMax, d - pinchStart)
                }
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> downY = e.y
                    android.view.MotionEvent.ACTION_MOVE -> { moves++; maxDrag = maxOf(maxDrag, kotlin.math.abs(e.y - downY)) }
                    android.view.MotionEvent.ACTION_UP -> if (kotlin.math.abs(e.y - downY) < 10) taps++
                }
                return true
            }
        }.apply { setBackgroundColor(0xFF203040.toInt()) }
        setContentView(v)
        id.autohub.app.mirror.TouchHelp.ensure(this)
        main.postDelayed({
            val ts = id.autohub.app.mirror.TouchService.instance
            Log.i(TAG, "SENTUH-HP layanan aktif=${ts != null}")
            // Pemetaan ketukan: HP tegak di layar mobil lebar (1920x720): tengah, tombol bawah (shutter), dan pita hitam
            run {
                val (pw, ph) = id.autohub.app.mirror.MirrorController.phoneSize(this)
                val tw = maxOf(pw, ph).let { minOf(pw, ph) }; val th = maxOf(pw, ph)   // ukuran saat HP tegak
                val sc = 720f / th; val left = (1920f - tw * sc) / 2f
                val m = id.autohub.app.mirror.MirrorController
                val tengah = m.map(1920f, 720f, tw, th, 960f, 360f)
                val bawah = m.map(1920f, 720f, tw, th, 960f, 690f)
                val kiri = m.map(1920f, 720f, tw, th, left + 10f, 360f)
                val pita = m.map(1920f, 720f, tw, th, 100f, 360f)
                Log.i(TAG, "PETA-SENTUH HP ${tw.toInt()}x${th.toInt()} tengah=$tengah bawah=$bawah kiri=$kiri pita=$pita (harapan tengah≈HP/2, bawah dekat dasar, pita=null)")
            }
            if (ts == null) return@postDelayed
            val cx = v.width / 2f; val cy = v.height / 2f
            ts.tap(cx, cy)
            main.postDelayed({ for (k in 1..12) main.postDelayed({ ts.scroll(cx, cy, 0f, -25f) }, k * 30L) }, 1500)
            main.postDelayed({ Log.i(TAG, "SENTUH-HP ketuk=$taps gerak=$moves jarak geser=${maxDrag.toInt()}px (harapan ±300)") }, 4500)
            // Banyak jari (Mirroring multi-sentuh): cubit dua jari melebar, lalu sepuluh jari menempel bersamaan
            val M = android.view.MotionEvent::class.java
            fun send(a: Int, i: Int, pts: List<Pair<Float, Float>>, t: Long) =
                ts.motion(a, i, IntArray(pts.size) { it }, FloatArray(pts.size) { pts[it].first }, FloatArray(pts.size) { pts[it].second }, t)
            main.postDelayed({
                val t0 = android.os.SystemClock.uptimeMillis()
                send(android.view.MotionEvent.ACTION_DOWN, 0, listOf(cx - 50 to cy), t0)
                send(android.view.MotionEvent.ACTION_POINTER_DOWN, 1, listOf(cx - 50 to cy, cx + 50 to cy), t0 + 16)
                for (k in 1..10) main.postDelayed({
                    send(android.view.MotionEvent.ACTION_MOVE, 0, listOf(cx - 50 - k * 15f to cy, cx + 50 + k * 15f to cy), t0 + 16 + k * 16L)
                }, k * 16L)
                main.postDelayed({
                    send(android.view.MotionEvent.ACTION_POINTER_UP, 1, listOf(cx - 200 to cy, cx + 200 to cy), t0 + 200)
                    send(android.view.MotionEvent.ACTION_UP, 0, listOf(cx - 200 to cy), t0 + 216)
                }, 200)
            }, 5000)
            main.postDelayed({
                val t0 = android.os.SystemClock.uptimeMillis()
                val pts = ArrayList<Pair<Float, Float>>()
                for (k in 0 until 10) {
                    pts.add(cx - 270 + k * 60f to cy + (k % 2) * 80f)
                    send(if (k == 0) android.view.MotionEvent.ACTION_DOWN else android.view.MotionEvent.ACTION_POINTER_DOWN, k, ArrayList(pts), t0 + k * 10L)
                }
                main.postDelayed({
                    for (k in 9 downTo 0) send(if (k == 0) android.view.MotionEvent.ACTION_UP else android.view.MotionEvent.ACTION_POINTER_UP, k, pts.subList(0, k + 1).toList(), t0 + 300 + (9 - k) * 10L)
                }, 300)
            }, 7000)
            main.postDelayed({ Log.i(TAG, "SENTUH-JARI terbanyak=$maxFingers cubit melebar=${pinchMax.toInt()}px (harapan 10 jari, ±300px)") }, 9000)
            // Ketukan cepat satu jari lewat jalur multi-sentuh (jari diangkat sebelum kiriman pertama selesai), 3 kali
            var awal = 0
            main.postDelayed({
                awal = taps
                for (k in 0 until 3) main.postDelayed({
                    val t0 = android.os.SystemClock.uptimeMillis()
                    send(android.view.MotionEvent.ACTION_DOWN, 0, listOf(cx to cy + 60), t0)
                    main.postDelayed({ send(android.view.MotionEvent.ACTION_UP, 0, listOf(cx to cy + 60), t0 + 60) }, 60)
                }, k * 700L)
            }, 9500)
            main.postDelayed({ Log.i(TAG, "SENTUH-KETUK-MULTI ketuk=${taps - awal} (harapan 3)") }, 12500)
            // Layar utama HP di depan saat Mirroring: kunci mendatar dilepas, aplikasi lain: dipasang lagi
            val app = applicationContext
            val L = id.autohub.app.mirror.LandscapeLock
            fun putaran() = (getSystemService(android.hardware.display.DisplayManager::class.java)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY).rotation)
            val rumah = id.autohub.app.mirror.DriveSafeApps.homePackage(app) ?: "?"
            main.postDelayed({ L.on(app) }, 13500)
            // Tahan dua jari diam 3 detik (seperti pedal gas dan rem), tanpa gerakan
            main.postDelayed({
                tahanLama = 0; batal = 0
                val w = v.width.toFloat(); val h = v.height.toFloat()
                val kiri = w * 0.1f to h * 0.85f; val kanan = w * 0.9f to h * 0.85f
                val t0 = android.os.SystemClock.uptimeMillis()
                send(android.view.MotionEvent.ACTION_DOWN, 0, listOf(kiri), t0)
                send(android.view.MotionEvent.ACTION_POINTER_DOWN, 1, listOf(kiri, kanan), t0 + 30)
                main.postDelayed({
                    send(android.view.MotionEvent.ACTION_POINTER_UP, 1, listOf(kiri, kanan), t0 + 3030)
                    send(android.view.MotionEvent.ACTION_UP, 0, listOf(kiri), t0 + 3050)
                }, 3030)
                main.postDelayed({ Log.i(TAG, "SENTUH-TAHAN dua jari tertahan=${tahanLama}ms batal=$batal (harapan ≥2900, batal 0)") }, 4000)
            }, 22500)
            // Mode game dari Dashboard: ketuk = tekan dan tahan, ketuk lagi = lepas; dua tombol tertahan 3 detik
            main.postDelayed({
                tahanLama = 0; batal = 0
                val w = v.width.toFloat(); val h = v.height.toFloat()
                ts.tahan(w * 0.1f, h * 0.85f)
                main.postDelayed({ ts.tahan(w * 0.9f, h * 0.85f) }, 300)
                main.postDelayed({ ts.geserTahan(-30f, 0f) }, 1500)
                main.postDelayed({ ts.tahan(w * 0.9f - 30f, h * 0.85f) }, 3300)
                main.postDelayed({ ts.tahan(w * 0.1f, h * 0.85f) }, 3600)
                main.postDelayed({ Log.i(TAG, "SENTUH-TAHAN-DASHBOARD dua tombol tertahan=${tahanLama}ms batal=$batal sisa=${ts.jumlahTahan()} (harapan ≥2900, batal 0, sisa 0)") }, 4500)
            }, 27500)
            main.postDelayed({ val a = putaran(); L.aplikasiDepan(app, rumah)
                main.postDelayed({ val b = putaran(); L.aplikasiDepan(app, "com.android.chrome")
                    main.postDelayed({ val c = putaran(); L.off(app)
                        Log.i(TAG, "PUTAR-LAYAR mirroring=$a layar-utama=$b aplikasi=$c (harapan 1/3, 0, 1/3)")
                    }, 2500)
                }, 2500)
            }, 16000)
        }, 4000)
    }

    override fun onDestroy() {
        if (hub != null && presentation != null) vdRunning = false
        frame?.stop()
        linuxProcs.forEach { it.destroy() }
        main.removeCallbacksAndMessages(null)
        hub?.destroy()
        gecko?.close()
        try { presentation?.dismiss() } catch (_: Throwable) {}
        vd?.release(); reader?.close()
        super.onDestroy()
    }

    companion object {
        @Volatile private var vdRunning = false
        const val LOGIN_SET_JS = """(()=>{document.cookie='autohub_uji=tetap; max-age=31536000; path=/';localStorage.setItem('autohub_uji','tetap');return location.host+' '+document.cookie.includes('autohub_uji=tetap')})()"""
        const val LOGIN_GET_JS = """(()=>location.host+' cookie='+document.cookie.includes('autohub_uji=tetap')+' simpanan='+(localStorage.getItem('autohub_uji')==='tetap'))()"""
        const val FOCUS_FIRST_JS = "(()=>{const e=document.querySelector('input[type=email],input[type=text],input[name=userLoginId],input:not([type=hidden])');if(!e)return 'tidak ada';e.value='';e.scrollIntoView({block:'center'});e.focus();return e.name||e.type})()"
        const val TAG = "AutoHubDiag"
        @Volatile private var linuxStarted = false
        @Volatile private var carStarted = false
    }
}
