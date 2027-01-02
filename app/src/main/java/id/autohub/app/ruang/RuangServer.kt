package id.autohub.app.ruang

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Application
import android.app.Instrumentation
import android.content.AttributionSource
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import java.io.File
import java.util.zip.ZipFile
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Berjalan sebagai proses shell (lewat app_process), bukan di dalam aplikasi: membuat layar virtual tepercaya
 * tempat aplikasi lain boleh dibuka, dan meneruskan sentuhan ke layar itu.
 * Cara menyiapkan konteks dan tanda layar mengikuti scrcpy (Genymobile, lisensi Apache 2.0).
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi", "NewApi")
object RuangServer {
    const val DESCRIPTOR = "id.autohub.ruang"
    const val TANPA_LAYAR = "layar belum dibuat"
    const val BUAT = 1
    const val PERMUKAAN = 2
    const val SENTUH = 3
    const val PERINTAH = 4
    const val TOMBOL = 5
    const val TUTUP = 6
    const val TUGAS = 7
    const val KEYBOARD = 8
    const val KUNCI = 9
    const val TUTUP_TUGAS = 10
    const val LANJUTKAN = 11
    const val DENYUT = 12
    const val UKURAN = 13
    const val PULIHKAN = 14
    const val FOKUS = 15
    const val CERMIN = 16
    const val MAJUKAN = 17
    const val TERLALU_LAMA = "perintah terlalu lama"

    private lateinit var context: Context
    private lateinit var authority: String
    private lateinit var paket: String
    private val sumberApk = System.getenv("CLASSPATH") ?: ""
    @Volatile private var display: VirtualDisplay? = null
    @Volatile private var terpasang = false
    @Volatile private var lebarGambar = 0
    @Volatile private var tinggiGambar = 0
    @Volatile private var dpiGambar = 0
    private var appUid = -1

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            appUid = args[0].toInt()
            authority = args[1]
            paket = args[2]
            Looper.prepareMainLooper()
            context = shellContext()
            sambung()
            Thread(::jagaMenyala, "jaga-menyala").apply { isDaemon = true }.start()
            Looper.loop()
        } catch (t: Throwable) {
            t.printStackTrace(System.out)
            exitProcess(1)
        }
    }

    /** Harus disimpan: bila dibuang pembersih memori, kabar AutoHub ditutup tidak pernah datang dan sambungan tidak pulih. */
    @Volatile private var aplikasi: IBinder? = null

    private fun sambung() {
        val app = connect() ?: run { println("ditolak AutoHub (versi lama atau sudah ada yang jalan)"); exitProcess(0) }
        aplikasi = app
        app.linkToDeath({ Thread(::tungguAplikasi).start() }, 0)
        println("tersambung")
    }

    /**
     * AutoHub tertutup: layar virtual dilepas, tapi proses ini tetap menunggu supaya izin shell tidak perlu dinyalakan
     * lagi (di mobil sering tidak ada Wi-Fi). Selesai sendiri bila AutoHub diperbarui atau dihapus.
     */
    private fun tungguAplikasi() {
        println("aplikasi ditutup, menunggu dibuka lagi")
        lepas()
        while (true) {
            Thread.sleep(1000)
            if (!File(sumberApk).exists()) { println("AutoHub diganti atau dihapus"); exitProcess(0) }
            if (!aplikasiHidup()) continue
            try { sambung(); return } catch (t: Throwable) { println("sambung ulang: $t") }
        }
    }

    private fun aplikasiHidup(): Boolean {
        val am = context.getSystemService(ActivityManager::class.java)
        val nilai = ActivityManager::class.java.getMethod("getPackageImportance", String::class.java).invoke(am, paket) as Int
        return nilai < ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE
    }

    /** Layar virtual punya jam mati sendiri, terpisah dari layar HP: dijaga tetap menyala selama dipakai. */
    private fun jagaMenyala() {
        while (true) {
            Thread.sleep(4000)
            val d = display ?: continue
            if (!terpasang) continue
            try {
                val pm = Class.forName("android.os.IPowerManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, service("power"))!!
                pm.javaClass.getMethod("userActivity", Int::class.java, Long::class.java, Int::class.java, Int::class.java)
                    .invoke(pm, d.display.displayId, SystemClock.uptimeMillis(), 0, 0)
            } catch (t: Throwable) { println("jaga menyala: ${generateSequence(t) { it.cause }.last()}") }
        }
    }

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code < FIRST_CALL_TRANSACTION || code > LAST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            if (getCallingUid() != appUid) throw SecurityException("bukan AutoHub")
            data.enforceInterface(DESCRIPTOR)
            val identity = clearCallingIdentity()
            val hasil = try { "OK " + jalankan(code, data) } catch (t: Throwable) {
                val akar = generateSequence(t) { it.cause }.last()
                "GAGAL ${akar.javaClass.simpleName}: ${akar.message}"
            } finally { restoreCallingIdentity(identity) }
            reply?.writeNoException()
            reply?.writeString(hasil)
            return true
        }
    }

    private fun jalankan(code: Int, data: Parcel): String = when (code) {
        BUAT -> {
            val surface = Surface.CREATOR.createFromParcel(data)
            buat(surface, data.readInt(), data.readInt(), data.readInt()).toString()
        }
        PERMUKAAN -> {
            val surface = if (data.readInt() == 1) Surface.CREATOR.createFromParcel(data) else null
            val d = display ?: throw IllegalStateException(TANPA_LAYAR)
            if (surface != null) {
                val w = data.readInt(); val h = data.readInt(); val dpi = data.readInt()
                if (w != lebarGambar || h != tinggiGambar) try { ingatUkuran() } catch (t: Throwable) { println("ukuran: $t") }
                lebarGambar = w; tinggiGambar = h; dpiGambar = dpi
                d.resize(w, h, dpi)
            }
            d.surface = surface
            terpasang = surface != null
            ""
        }
        SENTUH -> {
            val e = MotionEvent.CREATOR.createFromParcel(data)
            sentuhPada = SystemClock.uptimeMillis()
            kirim(sesuaikan(e)).toString()
        }
        KUNCI -> kirim(KeyEvent.CREATOR.createFromParcel(data)).toString()
        TOMBOL -> tombol(data.readInt()).toString()
        PERINTAH -> perintah(data.readString()!!)
        TUTUP -> { lepas(); "" }
        CERMIN -> cermin(if (data.readInt() == 1) Surface.CREATOR.createFromParcel(data) else null, data.readInt(), data.readInt()).toString()
        TUGAS -> { val u = data.readInt(); try { kembalikan(u) } catch (t: Throwable) { println("kembalikan: $t") }; tugas() }
        MAJUKAN -> majukan(data.readString().orEmpty()).toString()
        TUTUP_TUGAS -> atm().let { it.javaClass.getMethod("removeTask", Int::class.java).invoke(it, data.readInt()) }.toString()
        DENYUT -> synchronized(denyut) { denyut.joinToString("\n") }
        LANJUTKAN -> lanjutkan(data.readInt())
        PULIHKAN -> { pulihRingan("ketukan berulang"); "" }
        FOKUS -> layarLainTeratas()
        UKURAN -> ukuran(data.readInt(), data.readInt(), data.readInt(), data.readString().orEmpty(),
            data.readInt(), intArrayOf(data.readInt(), data.readInt(), data.readInt()), data.readInt())
        KEYBOARD -> { keyboard(display!!.display.displayId, data.readInt() == 1); "" }
        else -> throw IllegalArgumentException("kode $code")
    }

    /** Profil bisa "dijeda" oleh HP (aplikasi kerja dimatikan); selama itu ruang tidak akan menyala. */
    private fun lanjutkan(u: Int): String {
        val um = context.getSystemService(UserManager::class.java)
        val profil = UserHandle::class.java.getMethod("of", Int::class.java).invoke(null, u) as UserHandle
        if (!um.isQuietModeEnabled(profil)) return "tidak dijeda"
        return "dijeda, dilanjutkan=" + um.requestQuietModeEnabled(false, profil)
    }

    @Volatile private var cermin: VirtualDisplay? = null

    /** Salinan langsung layar ruang ke [s] (joystick di HP), sementara gambarnya sendiri tetap di mobil. null = dilepas. */
    private fun cermin(s: Surface?, w: Int, h: Int): Boolean {
        cermin?.release(); cermin = null
        if (s == null) return true
        val asal = display?.display?.displayId ?: throw IllegalStateException(TANPA_LAYAR)
        cermin = DisplayManager::class.java.getMethod("createVirtualDisplay", String::class.java, Int::class.java, Int::class.java, Int::class.java, Surface::class.java)
            .invoke(null, "AutoHubCermin", w, h, asal, s) as VirtualDisplay?
        return cermin != null
    }

    private fun lepas() { terpasang = false; cermin?.release(); cermin = null; ukuranGame.clear(); display?.release(); display = null }

    private fun atm(): Any = Class.forName("android.app.IActivityTaskManager\$Stub").getMethod("asInterface", IBinder::class.java)
        .invoke(null, service("activity_task"))!!

    private fun tugasDiLayar(id: Int): List<Any> =
        atm().let { it.javaClass.getMethod("getAllRootTaskInfosOnDisplay", Int::class.java).invoke(it, id) as List<*> }.filterNotNull()

    /**
     * Aplikasi ruang yang terlanjur terbuka di layar HP (mis. dibuka layanan Google atau pemberitahuan) dipindah ke layar ruang.
     * Hanya milik pengguna [u]; halaman izin memang sengaja dibuka di HP.
     */
    private fun kembalikan(u: Int) {
        val id = display?.display?.displayId ?: return
        if (u <= 0 || !terpasang) return
        for (t in tugasDiLayar(0)) {
            if (t.javaClass.getField("userId").getInt(t) != u || !t.javaClass.getField("visible").getBoolean(t)) continue
            val paket = (t.javaClass.getField("topActivity").get(t) as ComponentName?)?.packageName ?: continue
            if (paket in TETAP_DI_HP || paket == this.paket) continue
            val nomor = t.javaClass.getField("taskId").getInt(t)
            atm().let { it.javaClass.getMethod("moveRootTaskToDisplay", Int::class.java, Int::class.java).invoke(it, nomor, id) }
            android.util.Log.i("AutoHub", "RUANG $paket dikembalikan dari layar HP")
        }
    }

    private val TETAP_DI_HP = setOf("com.android.settings", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.lbe.security.miui", "com.miui.securitycenter")

    /** Paket pemilik tugas: halaman masuk Google di dalam tugas Play Store tetap terhitung Play Store. */
    private fun dasar(t: Any) = (t.javaClass.getField("baseActivity").get(t) as ComponentName?)?.packageName

    /**
     * Membuka aplikasi dari ikonnya menutup halaman masuk akun Google yang sedang diisi di dalam aplikasi itu. Bila halaman itu
     * masih ada, tugasnya dimajukan apa adanya. Hasil true = sudah dimajukan, tidak perlu dibuka lagi.
     */
    private fun majukan(paket: String): Boolean {
        val id = display?.display?.displayId ?: return false
        val t = tugasDiLayar(id).firstOrNull { dasar(it) == paket &&
            (it.javaClass.getField("topActivity").get(it) as ComponentName?)?.packageName in AKUN } ?: return false
        val nomor = t.javaClass.getField("taskId").getInt(t)
        val a = atm()
        a.javaClass.methods.first { it.name == "moveTaskToFront" && it.parameterTypes.size == 5 }.invoke(a, null, "com.android.shell", nomor, 0, null)
        return true
    }

    private val AKUN = setOf("com.google.android.gms", "com.google.android.gsf", "com.google.android.gsf.login")

    /** Aplikasi yang terbuka di layar virtual, terbaru dulu, satu per baris: terlihat(1/0)|paket teratas|nomor tugas|paket pemilik tugas. */
    private fun tugas(): String {
        val id = display?.display?.displayId ?: return ""
        val hasil = tugasDiLayar(id).joinToString("\n") { t ->
            val terlihat = try { t.javaClass.getField("visible").getBoolean(t) } catch (_: Throwable) { true }
            val paket = (t.javaClass.getField("topActivity").get(t) as ComponentName?)?.packageName ?: "?"
            "${if (terlihat) 1 else 0}|$paket|${t.javaClass.getField("taskId").getInt(t)}|${dasar(t) ?: paket}"
        }
        try {
            val atas = tugasDiLayar(id).firstOrNull { it.javaClass.getField("visible").getBoolean(it) }
            catatDenyut((atas?.javaClass?.getField("topActivity")?.get(atas) as ComponentName?)?.packageName, atas?.let { it.javaClass.getField("userId").getInt(it) } ?: 0)
        } catch (_: Throwable) {}
        return hasil
    }

    // ---------------- game yang mengunci ukuran gambarnya ----------------

    /** Ukuran layar (lebar, tinggi, dpi) yang dipertahankan per paket, selama game itu belum ditutup. */
    private val ukuranGame = HashMap<String, IntArray>()
    private val mesinGame = HashMap<String, Boolean>()
    private var baruDibuka = ""
    private var baruDibukaPada = 0L

    /**
     * Game umumnya menetapkan ukuran gambarnya sekali saja, dari layar tempat ia pertama jalan atau dari layar HP. Di layar
     * virtual yang ukurannya berbeda gambarnya terpotong. Jadi game selalu diberi layar yang sedikitnya seukuran layar HP di mana pun
     * ditampilkan, dan panel yang mengecilkan gambarnya. Aplikasi biasa tetap mengikuti ukuran panel [w]x[h].
     * [atas0] = tinggi tombol Android Auto di tepi atas panel, 0 = tidak ada.
     * [tujuan] = komponen yang akan dibuka di pengguna [u], kosong = yang sedang tampil. Jawaban: lebar tinggi dpi, lalu 1 bila ukurannya dikunci (game).
     */
    private fun ukuran(w: Int, h: Int, dpi: Int, tujuan: String, u: Int, hp: IntArray, atas0: Int): String {
        val atas = if (display == null) null else try { ingatUkuran() } catch (t: Throwable) { println("ukuran: $t"); null }
        val komponen = ComponentName.unflattenFromString(tujuan)
        val paket = komponen?.packageName ?: atas
        if (komponen != null && komponen.packageName !in ukuranGame) try {
            arahGame(komponen, u, w > h)?.let { mendatar ->
                val pendek = minOf(hp[0], hp[1]); val panjang = maxOf(hp[0], hp[1])
                var lebar = if (mendatar) panjang else pendek; var tinggi = if (mendatar) pendek else panjang
                // Panel searah: dilebarkan sampai sebanding dengan panel, supaya game mengisi layar tanpa pita hitam
                if (w > h == mendatar) {
                    // Game mendatar tidak ditinggikan sampai ke bawah tombol Android Auto di tepi atas
                    val t = if (mendatar) h - atas0 else h
                    if (lebar.toLong() * t < tinggi.toLong() * w) lebar = (tinggi.toLong() * w / t).toInt()
                    else tinggi = (lebar.toLong() * t / w).toInt()
                }
                ukuranGame[komponen.packageName] = intArrayOf(lebar, tinggi, hp[2])
                baruDibuka = komponen.packageName; baruDibukaPada = SystemClock.uptimeMillis()
                println("ukuran $baruDibuka ${lebar}x$tinggi untuk panel ${w}x$h, mendatar=$mendatar")
            }
        } catch (t: Throwable) { println("ukuran $tujuan: $t") }
        return ukuranGame[paket]?.let { it.joinToString(" ") + " 1" } ?: "$w $h $dpi 0"
    }

    /** null = aplikasi biasa; selain itu true bila gamenya mendatar. */
    private fun arahGame(k: ComponentName, u: Int, panelMendatar: Boolean): Boolean? {
        val pm = context.packageManager
        val isi = PackageManager::class.java.getMethod("getPackageInfoAsUser", String::class.java, Int::class.java, Int::class.java)
            .invoke(pm, k.packageName, PackageManager.GET_ACTIVITIES, u) as PackageInfo
        val a = isi.activities?.firstOrNull { it.name == k.className } ?: return null
        if (!mengunciUkuran(a)) return null
        return when (a.screenOrientation) { in MENDATAR -> true; in TEGAK -> false; else -> panelMendatar }
    }

    /** Memeriksa game yang sedang tampil dan melupakan yang sudah ditutup. Hasilnya paket yang tampil. */
    private fun ingatUkuran(): String? {
        val d = display ?: return null
        val daftar = tugasDiLayar(d.display.displayId)
        // Paket dasar tugasnya, supaya kotak izin atau iklan di atas game tidak dianggap aplikasi lain
        fun paket(t: Any) = ((t.javaClass.getField("baseActivity").get(t) ?: t.javaClass.getField("topActivity").get(t)) as ComponentName?)?.packageName
        val terbuka = daftar.mapNotNull { paket(it) }.toSet()
        ukuranGame.keys.retainAll { it in terbuka || (it == baruDibuka && SystemClock.uptimeMillis() - baruDibukaPada < 15_000) }
        val t = daftar.firstOrNull { it.javaClass.getField("visible").getBoolean(it) } ?: return null
        val p = paket(t) ?: return null
        val nyata = Point().also { d.display.getRealSize(it) }
        if (nyata.x <= 0 || nyata.y <= 0) return p
        val tetap = ukuranGame[p]
        if (tetap != null) {
            // Gamenya meminta arah lain dari dugaan: ukurannya sama, arahnya diikuti
            if (tetap[0] == lebarGambar && tetap[1] == tinggiGambar && nyata.x == tetap[1] && nyata.y == tetap[0] && nyata.x != nyata.y)
                ukuranGame[p] = intArrayOf(nyata.x, nyata.y, tetap[2])
            return p
        }
        // Dibuka oleh aplikasi lain atau baru ketahuan sekarang: ukuran yang sudah ia pakai dipertahankan
        val a = t.javaClass.getField("topActivityInfo").get(t) as ActivityInfo? ?: return p
        if (a.packageName == p && mengunciUkuran(a)) {
            ukuranGame[p] = intArrayOf(nyata.x, nyata.y, dpiGambar)
            println("ukuran $p dipertahankan ${nyata.x}x${nyata.y}")
        }
        return p
    }

    private fun mengunciUkuran(a: ActivityInfo): Boolean {
        if (a.screenOrientation in MENDATAR || a.screenOrientation in TEGAK) return true
        val app = a.applicationInfo ?: return false
        @Suppress("DEPRECATION")
        if (app.category == ApplicationInfo.CATEGORY_GAME || app.flags and ApplicationInfo.FLAG_IS_GAME != 0) return true
        return mesinGame.getOrPut(a.packageName) {
            (listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()).filterNotNull().any { apk ->
                try { ZipFile(apk).use { z -> z.entries().asSequence().any { e -> e.name.startsWith("lib/") && MESIN.any { it in e.name } } } }
                catch (_: Throwable) { false }
            }
        }
    }

    private val MESIN = listOf("libunity.so", "libcocos", "libgodot", "libUE4", "libUnreal", "libgdx.so")
    private val MENDATAR = setOf(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
        ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE)
    private val TEGAK = setOf(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
        ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT, ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT)

    private val denyut = ArrayDeque<String>()
    @Volatile private var sentuhPada = 0L
    private var denyutPaket = ""
    private var denyutProses = listOf<File>()
    private var denyutCari = 0L
    private var denyutKerja = 0L

    /** Untuk laporan diagnosa: waktu kerja prosesor aplikasi yang terlihat, dan apakah HP sedang membekukannya. */
    private fun catatDenyut(paket: String?, u: Int) = synchronized(denyut) {
        if (paket == null || paket == "?") return@synchronized
        val kini = SystemClock.uptimeMillis()
        if (paket != denyutPaket || kini - denyutCari > 10_000) {
            denyutProses = File("/proc").listFiles { f -> f.name[0].isDigit() }.orEmpty()
                .filter { try { File(it, "cmdline").readText().startsWith(paket) && android.system.Os.stat(it.path).st_uid / 100_000 == u } catch (_: Throwable) { false } }
            if (paket != denyutPaket) denyutKerja = 0
            denyutPaket = paket; denyutCari = kini
        }
        var beku = 0
        val kerja = denyutProses.sumOf { p ->
            try {
                val stat = File(p, "stat").readText().substringAfterLast(") ").split(' ')
                val cg = "/sys/fs/cgroup" + File(p, "cgroup").readLines().first { it.startsWith("0::") }.substring(3)
                if (listOf(cg, cg.substringBeforeLast('/')).any { d -> try { File(d, "cgroup.events").readText().contains("frozen 1") } catch (_: Throwable) { false } }) beku++
                stat[11].toLong() + stat[12].toLong()
            } catch (_: Throwable) { 0L }
        }
        val nyata = Point().also { display?.display?.getRealSize(it) }
        denyut += "${java.time.LocalTime.now().withNano(0)} $paket proses=${denyutProses.size} beku=$beku cpu=${if (denyutKerja == 0L) "?" else (kerja - denyutKerja)} sentuhan=${(kini - sentuhPada) / 1000} dtk lalu layar=${nyata.x}x${nyata.y} gambar=${lebarGambar}x$tinggiGambar"
        if (beku > 0) cairkan(paket, kini)
        denyutKerja = kerja
        while (denyut.size > 90) denyut.removeFirst()
    }

    private var cairPada = 0L

    /** Aplikasi yang sedang tampil tidak boleh dibekukan HP; kalau terjadi, sentuhan tidak dijawab. Dicairkan lagi. */
    private fun cairkan(paket: String, kini: Long) {
        if (kini - cairPada < 5000) return
        cairPada = kini
        println("pulih: $paket dibekukan HP, dicairkan")
        val nomor = denyutProses.joinToString(" ") { it.name }
        Thread { try { println("pulih: " + perintah("for p in $nomor; do am unfreeze \$p; done").take(200)) } catch (t: Throwable) { println("pulih: $t") } }.start()
    }

    /** "1" bila yang terakhir dipakai adalah layar lain (mis. layar HP), jadi keyboard belum mengikuti layar ruang. */
    private fun layarLainTeratas(): String {
        val id = display?.display?.displayId ?: return "0"
        val a = atm()
        val teratas = a.javaClass.getMethod("getFocusedRootTaskInfo").invoke(a) ?: return "0"
        return if (teratas.javaClass.getField("displayId").getInt(teratas) == id) "0" else "1"
    }

    /** Tidak berpengaruh pada aplikasi yang sehat: jari yang mungkin masih dianggap menempel dilepas, fokus dikembalikan. */
    private fun pulihRingan(sebab: String) {
        val id = display?.display?.displayId ?: return
        val hasil = StringBuilder(sebab)
        try {
            val t = SystemClock.uptimeMillis()
            val e = MotionEvent.obtain(t, t, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            hasil.append(" lepas=").append(kirim(e))
        } catch (t: Throwable) { hasil.append(" lepas: ").append(generateSequence(t) { it.cause }.last()) }
        try {
            val t = tugasDiLayar(id).first { it.javaClass.getField("visible").getBoolean(it) }
            hasil.append(" fokus-awal=").append(t.javaClass.getField("isFocused").getBoolean(t))
            atm().let { it.javaClass.getMethod("setFocusedRootTask", Int::class.java).invoke(it, t.javaClass.getField("taskId").getInt(t)) }
        } catch (t: Throwable) { hasil.append(" fokus: ").append(generateSequence(t) { it.cause }.last()) }
        println("pulih ringan: $hasil")
        synchronized(denyut) { denyut += "${java.time.LocalTime.now().withNano(0)} pulih ringan: $hasil" }
    }

    /** Keyboard muncul di layar virtual (bukan di layar HP), atau tidak sama sekali. */
    private fun keyboard(id: Int, boleh: Boolean) {
        val wm = Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, service("window"))!!
        wm.javaClass.getMethod("setDisplayImePolicy", Int::class.java, Int::class.java).invoke(wm, id, if (boleh) 0 else 2)
    }

    private fun buat(surface: Surface, w: Int, h: Int, dpi: Int): Int {
        lepas()
        var flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
            (1 shl 6) /* SUPPORTS_TOUCH */ or (1 shl 8) /* DESTROY_CONTENT_ON_REMOVAL */
        if (Build.VERSION.SDK_INT >= 33) flags = flags or (1 shl 10) /* TRUSTED */ or (1 shl 11) /* OWN_DISPLAY_GROUP */ or
            (1 shl 12) /* ALWAYS_UNLOCKED */ or (1 shl 13) /* TOUCH_FEEDBACK_DISABLED */
        if (Build.VERSION.SDK_INT >= 34) flags = flags or (1 shl 14) /* OWN_FOCUS */
        val dm = DisplayManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(context)
        val d = dm.createVirtualDisplay("AutoHubRuang", w, h, dpi, surface, flags) ?: throw IllegalStateException("layar ditolak sistem")
        display = d
        lebarGambar = w; tinggiGambar = h; dpiGambar = dpi
        terpasang = true
        val id = d.display.displayId
        try { keyboard(id, true) } catch (t: Throwable) { println("keyboard: $t") }
        return id
    }

    /** Dari titik di gambar yang terlihat ke titik di layar virtual; null bila keduanya sama. */
    private var kePutaran: Matrix? = null

    /**
     * Aplikasi tegak di layar mendatar (atau sebaliknya) membuat Android memutar layar virtual, lalu gambarnya dikecilkan
     * dan ditaruh di tengah. Sentuhan harus dihitung balik dengan cara yang sama. Dihitung sekali per sentuhan.
     */
    private fun sesuaikan(e: MotionEvent): MotionEvent {
        if (!e.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return e
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            val ukuran = Point()
            display?.display?.getRealSize(ukuran)
            val lebar = lebarGambar.toFloat(); val tinggi = tinggiGambar.toFloat()
            kePutaran = if (ukuran.x <= 0 || ukuran.y <= 0 || (ukuran.x == lebarGambar && ukuran.y == tinggiGambar)) null
            else {
                val skala = minOf(lebar / ukuran.x, tinggi / ukuran.y)
                Matrix().apply {
                    setTranslate(-(lebar - ukuran.x * skala) / 2, -(tinggi - ukuran.y * skala) / 2)
                    postScale(1 / skala, 1 / skala)
                }
            }
        }
        kePutaran?.let { e.transform(it) }
        return e
    }

    private fun kirim(e: InputEvent): Boolean {
        val id = display?.display?.displayId ?: throw IllegalStateException(TANPA_LAYAR)
        InputEvent::class.java.getMethod("setDisplayId", Int::class.java).invoke(e, id)
        val im = context.getSystemService(InputManager::class.java)
        return InputManager::class.java.getMethod("injectInputEvent", InputEvent::class.java, Int::class.java).invoke(im, e, 0) as Boolean
    }

    private fun tombol(kode: Int): Boolean {
        val t = SystemClock.uptimeMillis()
        val turun = KeyEvent(t, t, KeyEvent.ACTION_DOWN, kode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
        return kirim(turun) && kirim(KeyEvent.changeAction(turun, KeyEvent.ACTION_UP))
    }

    private fun perintah(cmd: String): String {
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
        p.outputStream.close()
        // Dibaca di benang lain supaya batas waktu tetap berlaku bila perintah macet
        var out = ""
        val baca = Thread { out = p.inputStream.bufferedReader().readText() }.apply { start() }
        if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); throw IllegalStateException(TERLALU_LAMA) }
        baca.join(2000)
        return out.trim()
    }

    private fun service(nama: String): IBinder =
        Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, nama) as IBinder

    /** Serahkan binder ke aplikasi lewat providernya, terima binder aplikasi sebagai tanda masih hidup. */
    private fun connect(): IBinder? {
        val am = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null)!!
        val pegangan = Binder()
        val holder = am.javaClass.getMethod("getContentProviderExternal", String::class.java, Int::class.java, IBinder::class.java, String::class.java)
            .invoke(am, authority, 0, pegangan, null) ?: return null
        val provider = holder.javaClass.getField("provider").get(holder) ?: return null
        val sumber = AttributionSource.Builder(Process.SHELL_UID).setPackageName("com.android.shell").build()
        val kirim = Bundle().apply { putBinder("binder", binder); putString("apk", sumberApk) }
        val jawab = try { Class.forName("android.content.IContentProvider")
            .getMethod("call", AttributionSource::class.java, String::class.java, String::class.java, String::class.java, Bundle::class.java)
            .invoke(provider, sumber, authority, "sambung", null, kirim) as Bundle?
        } finally {
            // Dilepas lagi, supaya AutoHub tidak dipaksa terus hidup di latar
            am.javaClass.getMethod("removeContentProviderExternalAsUser", String::class.java, IBinder::class.java, Int::class.java)
                .invoke(am, authority, pegangan, 0)
        }
        return jawab?.getBinder("aplikasi")
    }

    private fun shellContext(): Context {
        val atc = Class.forName("android.app.ActivityThread")
        val at = atc.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        fun set(nama: String, obyek: Any?, nilai: Any?) = atc.getDeclaredField(nama).apply { isAccessible = true }.set(obyek, nilai)
        set("sCurrentActivityThread", null, at)
        set("mSystemThread", at, true)
        fun coba(b: () -> Unit) = try { b() } catch (t: Throwable) { println("konteks: $t") }
        coba {
            val cc = Class.forName("android.app.ConfigurationController").getDeclaredConstructor(Class.forName("android.app.ActivityThreadInternal"))
            cc.isAccessible = true
            set("mConfigurationController", at, cc.newInstance(at))
        }
        coba {
            val abd = Class.forName("android.app.ActivityThread\$AppBindData")
            val data = abd.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            abd.getDeclaredField("appInfo").apply { isAccessible = true }.set(data, ApplicationInfo().apply { packageName = "com.android.shell" })
            set("mBoundApplication", at, data)
        }
        val sistem = atc.getDeclaredMethod("getSystemContext").invoke(at) as Context
        val c = ShellContext(sistem)
        coba { set("mInitialApplication", at, Instrumentation.newApplication(Application::class.java, c)) }
        return c
    }

    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName() = "com.android.shell"
        override fun getOpPackageName() = "com.android.shell"
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(Process.SHELL_UID).setPackageName("com.android.shell").build()
        override fun getApplicationContext(): Context = this
        override fun createPackageContext(packageName: String?, flags: Int): Context = this
    }
}
