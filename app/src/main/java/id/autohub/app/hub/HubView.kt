package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import kotlin.math.abs
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.webkit.WebSettingsCompat
import id.autohub.app.asisten.Aksi
import id.autohub.app.asisten.Layanan
import id.autohub.app.asisten.PutarJs
import id.autohub.app.asisten.SetelanAsisten
import id.autohub.app.gecko.GeckoBrowser
import id.autohub.app.mirror.ChromeLauncher
import id.autohub.app.mirror.MirrorController
import id.autohub.app.mirror.TouchService
import id.autohub.app.linux.ChromePanel
import id.autohub.app.linux.GameWeb
import id.autohub.app.music.MusicControl
import id.autohub.app.music.MusicLibrary
import id.autohub.app.music.MusicPanel
import id.autohub.app.music.Resume
import id.autohub.app.diag.Report
import id.autohub.app.update.Updater
import id.autohub.app.ruang.Ruang
import id.autohub.app.ruang.RuangLink
import id.autohub.app.ruang.RuangPanel
import id.autohub.app.linux.LinuxSession
import androidx.webkit.WebViewFeature

/**
 * Tampilan utama AutoHub. Dipakai sama persis di layar mobil (lewat Presentation)
 * dan di ponsel (PhoneHubActivity), jadi apa yang dicoba di ponsel = yang tampil di mobil.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class HubView(context: Context, private val inCar: Boolean) : FrameLayout(context), id.autohub.app.car.TouchInjector.DragHook {

    private val prefs = context.getSharedPreferences("hub", Context.MODE_PRIVATE)
    private val topBar = LinearLayout(context)
    private val content = FrameLayout(context)
    private val addressText = TextView(context)
    private val keyboard = HubKeyboard(context) { onKeyboard(it) }
    private val fullscreenBox = FrameLayout(context)
    private var home: View? = null
    private var web: WebView? = null
    private var gecko: GeckoBrowser? = null
    private val geckoVisible get() = gecko?.visibility == VISIBLE
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    private val panels = ArrayList<View>()
    private var editingAddress = false
    private var addressDraft = StringBuilder()
    private var desktopMode = prefs.getBoolean("desktop", false)
    private var driving = false

    /** Diisi oleh layar mobil untuk memulai mirroring. */
    var onMirrorRequest: (() -> Unit)? = null
    var onMirrorStop: (() -> Unit)? = null



    // ---------------- joystick game web ----------------
    /** HP jadi joystick: kontrol di layar HP, game tampil di layar mobil (Chrome komputer yang sama). */
    private fun openGamepad() {
        // Game di Ruang Virtual yang sedang tampil di layar mobil didahulukan; selain itu game web di Chrome
        val keRuang = RuangPanel.tampilDiMobil()
        if (!keRuang && panels.lastOrNull() is RuangPanel) { notice("Game tampil di HP ini, jadi mainkan langsung di layarnya. Joystick dipakai saat game tampil di layar mobil"); return }
        if (!keRuang && !LinuxSession.running && !WebKunci.aktif()) {
            notice("Buka game di layar mobil dulu (Ruang Virtual atau Chrome), lalu buka Joystick di HP")
            return
        }
        showPanel(GamepadPanel(context, ruang = keRuang) { goBack() })
    }

    /**
     * Setir satu jari di layar mobil (layar mobil tidak meneruskan tekan-tahan atau dua jari): selama jari
     * digeser, gas ditahan; ke kiri/kanan = belok, ke bawah = rem; jari diangkat = semua dilepas.
     */
    private var carSteer = false
    private var steerX = 0f; private var steerY = 0f
    private var steerKeys = emptySet<String>()

    private fun toggleCarSteer() {
        if (driving) { notice("Game hanya saat mobil berhenti"); return }
        carSteer = !carSteer
        notice(if (carSteer) "🎮 Setir aktif: geser kiri/kanan untuk belok, ke bawah untuk rem. Ketuk 🎮 lagi untuk mematikan." else "Setir dimatikan")
    }

    private fun steerTo(keys: Set<String>) {
        (steerKeys - keys).forEach { WebKunci.kirim(it, false) }
        (keys - steerKeys).forEach { WebKunci.kirim(it, true) }
        steerKeys = keys
    }

    private fun steerDrag(dx: Float, dy: Float, first: Boolean) {
        if (first) { steerX = 0f; steerY = 0f }
        steerX += dx; steerY += dy
        val t = dp(40).toFloat()
        val k = HashSet<String>()
        if (steerY > t) k += "ArrowDown" else k += "ArrowUp"
        if (steerX < -t) k += "ArrowLeft" else if (steerX > t) k += "ArrowRight"
        steerTo(k)
    }

    // ---------------- maju/mundur video dari layar mobil ----------------
    // Layar mobil hanya memberi jarak geseran, tanpa titik awal jari, jadi garis waktu video tidak bisa
    // "dipegang". Gantinya, seperti pemutar video di HP: geser mendatar di halaman tontonan = maju/mundur.
    private var seekDx = 0f
    private val seekLabel by lazy {
        TextView(context).apply {
            setTextColor(Color.WHITE); textSize = 26f; gravity = Gravity.CENTER
            setPadding(dp(28), dp(14), dp(28), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0xCC000000.toInt()); cornerRadius = dp(18).toFloat() }
        }
    }

    private fun watchUrl(): String? {
        val top = panels.lastOrNull()
        val u = when {
            top is ChromePanel -> LinuxSession.currentUrl
            top == null && (web?.visibility == VISIBLE || fullscreenBox.visibility == VISIBLE) -> web?.url
            else -> null
        } ?: return null
        // seektest.html: halaman uji lokal (emulator CI diblokir YouTube dengan captcha)
        return u.takeIf { Regex("(youtube\\.com|youtu\\.be|netflix\\.com)/(watch|live/|embed/)|appassets\\.androidplatform\\.net/assets/seektest\\.html").containsMatchIn(it) }
    }

    private fun seekSeconds(): Int = (seekDx / width.coerceAtLeast(1) * 120f / 10f).toInt() * 10

    override fun carDragRuang() = panels.lastOrNull() is RuangPanel
    override fun carKetukPanjang(x: Float, y: Float) = (panels.lastOrNull() as? RuangPanel)?.ketukPanjang(this, x, y) == true
    override fun carGeserPanjang(dx: Float, dy: Float) = (panels.lastOrNull() as? RuangPanel)?.geserPanjang(dx, dy) == true
    override fun carGame() = (panels.lastOrNull() as? RuangPanel)?.game == true

    override fun carDrag(dx: Float, dy: Float, first: Boolean): Boolean {
        (panels.lastOrNull() as? MobilPanel)?.let { it.putar(dx, dy); seekDx = Float.NaN; return true }
        if (carSteer && !driving && (panels.lastOrNull() is ChromePanel || (panels.isEmpty() && WebKunci.aktif()))) { steerDrag(dx, dy, first); seekDx = Float.NaN; return true }
        if (first) {
            if (!inCar || abs(dx) <= abs(dy) || watchUrl() == null) return false
            seekDx = 0f
            if (seekLabel.parent == null) addView(seekLabel, LayoutParams(-2, -2, Gravity.CENTER))
            seekLabel.bringToFront()
        }
        seekDx += dx
        val s = seekSeconds()
        seekLabel.text = when { s > 0 -> "⏩  +$s detik"; s < 0 -> "⏪  −${-s} detik"; else -> "⏪  geser  ⏩" }
        seekLabel.visibility = VISIBLE
        return true
    }

    override fun carDragEnd() {
        if (seekDx.isNaN()) { steerTo(emptySet()); seekDx = 0f; return }
        val s = seekSeconds()
        postDelayed({ seekLabel.visibility = GONE }, 700)
        if (s == 0) return
        val js = SEEK_JS.replace("SEC", s.toString())
        if (panels.lastOrNull() is ChromePanel) LinuxSession.evaluate(js) { r -> Log.i("AutoHub", "maju/mundur $s dtk: $r") }
        else web?.evaluateJavascript(js) { r -> Log.i("AutoHub", "maju/mundur $s dtk: $r") }
    }

    // Mirroring dijeda saat mobil berjalan (aplikasi di HP bisa menampilkan video): bukan layar hitam kosong,
    // tapi pilihan yang tetap aman dipakai sambil jalan.
    private var mirrorGuard: View? = null
    fun showMirrorGuard(app: String) {
        hideMirrorGuard()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(0xFF0D1117.toInt())
            isClickable = true; setPadding(dp(32), dp(24), dp(32), dp(24))
        }
        box.addView(TextView(context).apply {
            text = "📱  Mirroring dijeda selama mobil berjalan"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        })
        box.addView(TextView(context).apply {
            text = "$app bisa menampilkan video. Navigasi, telepon, dan musik di HP tetap tampil di sini dan bisa disentuh."
            textSize = 16f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(20))
        })
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
        fun b(label: String, act: () -> Unit) = row.addView(TextView(context).apply {
            text = label; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(dp(22), 0, dp(22), 0)
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xFF24313D.toInt()) }
            setOnClickListener { act() }
        }, LinearLayout.LayoutParams(-2, dp(60)).apply { setMargins(dp(8), 0, dp(8), 0) })
        if (PhoneApps.launch(context, "com.google.android.apps.maps") != null) b("🗺  Maps") { onPhoneAppRequest?.invoke("com.google.android.apps.maps") }
        if (PhoneApps.launch(context, "com.waze") != null) b("🚗  Waze") { onPhoneAppRequest?.invoke("com.waze") }
        if (PhoneApps.launch(context, "com.spotify.music") != null) b("🎵  Spotify") { onPhoneAppRequest?.invoke("com.spotify.music") }
        b("⌂  Beranda AutoHub") { hideMirrorGuard(); onMirrorStop?.invoke(); showHome() }
        box.addView(row)
        mirrorGuard = box
        addView(box, LayoutParams(-1, -1))
        box.bringToFront()
    }

    fun hideMirrorGuard() { mirrorGuard?.let { removeView(it) }; mirrorGuard = null }

    /** Di mobil: buka aplikasi HP lewat Mirroring. */
    var onPhoneAppRequest: ((String) -> Unit)? = null
    /** Di mobil: buka navigasi Android Auto ke tempat itu; false bila mobil menolak. */
    var onNavigate: ((String) -> Boolean)? = null

    /** Diisi oleh layar mobil: buka alamat di Chrome asli lalu tampilkan lewat mirroring. */
    var onChromeRequest: ((String) -> Unit)? = null

    /** Netflix lewat Chrome komputer (Linux) di dalam AutoHub, cara yang sama dengan Velvet. */
    private fun openNetflix() = showChrome("https://www.netflix.com/browse")

    // ---------------- Chrome komputer (Linux) ----------------

    private val chromePanel get() = panels.lastOrNull() as? ChromePanel

    /** Game web dibuka di browser AutoHub (grafis HP), bukan Chrome komputer (grafis perangkat lunak, game crash). */
    private fun bukaGameWeb(url: String) {
        if (panels.lastOrNull() is ChromePanel) LinuxSession.pageBack()
        open(url, desktop = null)
        notice("🎮 Game dibuka di browser AutoHub supaya lancar. Ketuk 🎮 di bilah atas untuk kendali.")
    }

    fun showChrome(url: String, paksa: Boolean = false) {
        if (GameWeb.cocok(url)) { bukaGameWeb(url); return }
        val existing = panels.firstOrNull { it is ChromePanel }
        // Chrome komputer sudah menyala dengan situs lain (mis. Spotify, Beranda, lalu Netflix): langsung pindah ke situs
        // yang dipilih. Situs yang sama, dan ikon Chrome (google.com), dibiarkan di halaman terakhirnya.
        if (LinuxSession.running) {
            val kini = LinuxSession.currentUrl?.let { AppWeb.host(it) }
            val ikonChrome = !paksa && url == CHROME_HOME
            if (!ikonChrome && (paksa || kini == null || kini != AppWeb.host(url))) { Log.i("AutoHub", "CHROME pindah $kini -> ${AppWeb.host(url)}"); LinuxSession.navigate(url) }
        }
        if (existing != null && LinuxSession.running) {
            // Bawa panel yang sudah ada ke depan
            panels.remove(existing); content.removeView(existing)
        } else if (existing != null) {
            panels.remove(existing); content.removeView(existing)
            (existing as ChromePanel).release()
        }
        val panel = (existing as? ChromePanel)?.takeIf { LinuxSession.running }
            ?: ChromePanel(context, url, onExit = { goBack() }, onKeyboard = { toggleKeyboard() },
                onFullscreen = { setImmersive(it) }, inCar = inCar, onFieldFocus = { onChromeField(it) },
                onOpenInPhoneChrome = { site ->
                    // Ada Ruang Virtual: Chrome asli di dalam ruang (login Google resmi, tetap di AutoHub)
                    if (pakaiRuang()) openRuang("lihat:$site")
                    else if (inCar) onChromeRequest?.invoke(site) else ChromeLauncher.open(context, site)
                },
                ruangAda = pakaiRuang(),
                onGamepad = { if (inCar) toggleCarSteer() else openGamepad() },
                onGameSite = { u -> bukaGameWeb(u) },
                onPerintah = { perintahDariHalaman(it) })
        panel.modeTv(null)
        showPanel(panel)
        setChromeMode(true)
    }

    // ---------------- TV ----------------

    private var tvPanel: TvPanel? = null
    private var addingTv = false

    private fun openTv() {
        val p = TvPanel(context, onOpen = { url -> playTv(url) }, onAdd = {
            addingTv = true; startAddressEdit(); notice("Ketik alamat siaran (mis. vidio.com/live/...), lalu Enter")
        })
        tvPanel = p
        showPanel(p)
    }

    // ---------------- Hi Geely: perintah suara bawaan mobil ----------------

    private var hiGeelyPanel: HiGeelyPanel? = null
    private var addingHiGeely = false

    private fun openHiGeely() {
        val p = HiGeelyPanel(context, HiGeelyUcapan.aplikasiGeely(context), onGeely = { pkg ->
            // Selalu aplikasi di HP, bukan di Ruang Virtual: di sana harus login lagi dengan akun Geely yang sama
            if (inCar) onPhoneAppRequest?.invoke(pkg) ?: notice("Mirroring hanya tersedia di layar mobil")
            else try { PhoneApps.launch(context, pkg)?.let { context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                catch (_: Throwable) { notice("Aplikasi tidak bisa dibuka") }
        }, onAdd = {
            startAddressEdit()
            if (editingAddress) { addingHiGeely = true; notice("Ketik kalimat yang dimengerti mobil, lalu Enter") }
        })
        hiGeelyPanel = p
        showPanel(p)
    }

    // ---------------- Tambah Aplikasi ----------------

    private var appsPanel: AppsPanel? = null
    private var addingApp = false

    private fun openApps() {
        val p = AppsPanel(context, onAddTyped = {
            addingApp = true; startAddressEdit(); notice("Ketik alamat situs (mis. vidio.com), lalu Enter")
        }, onChanged = {})
        p.onRemoved = { a, undo -> undoNotice("${a.name} dihapus", undo) }
        if (Ruang.aktif(context)) p.onDariHp = { openRuang(RuangPanel.DAFTAR_HP) }
        appsPanel = p
        showPanel(p)
    }

    private fun openWebApp(a: WebApp) {
        // Dengan Ruang Virtual: toko di dalam ruang, supaya yang diunduh tersimpan dan terbuka di sana
        if (AppWeb.host(a.url) == "play.google.com" && !a.url.contains("search?") && pakaiRuang()) { openRuang("buka:com.android.vending"); return }
        // Di HP: Play Store dibuka dengan aplikasi Play Store asli
        if (!inCar && a.url.contains("play.google.com")) try {
            val i = context.packageManager.getLaunchIntentForPackage("com.android.vending")
            if (i != null) { context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return }
        } catch (_: Throwable) {}
        if (a.chrome) openChannel(a.url) else open(a.url, desktop = null)
    }

    /** TV: buka siaran lalu langsung tampilkan videonya penuh layar (tanpa halaman web di sekitarnya). */
    fun playTv(url: String) {
        openChannel(url)
        chromePanel?.modeTv(url) { c -> playTv(c.url) }
        val token = Any()
        tvToken = token
        var tries = 0
        val step = object : Runnable {
            override fun run() {
                if (tvToken !== token || chromePanel == null) return
                tries++
                // Saat jalan: video tidak dibuat layar penuh (yang ditutup cukup kotak videonya)
                val js = TV_JS.replace("BINGKAI", (tries >= 3).toString())
                LinuxSession.evaluate(if (driving) js.replace("box.requestFullscreen().catch(() => {});", "") else js) { r ->
                    post {
                        Log.i("AutoHub", "TV coba #$tries: $r")
                        if (r == "penuh") {
                            chromePanel?.setFull(true)
                            // Iklan pembuka sering dimulai tanpa suara: nyalakan suara berkala selama 2 menit
                            for (k in 1..24) postDelayed({ if (tvToken === token) LinuxSession.evaluate(TV_UNMUTE_JS) { u -> if (k % 6 == 0) Log.i("AutoHub", "TV suara: $u") } }, k * 5000L)
                            postDelayed({ if (tvToken === token) tvToken = null }, 125_000L)
                        }
                        else if (tries < 25) postDelayed(this, 3000)
                        else notice("Siaran belum bisa diputar otomatis. Ketuk videonya, atau masuk akun di situs itu dulu.")
                    }
                }
            }
        }
        postDelayed(step, 4000)
    }
    private var tvToken: Any? = null

    // ---------------- putar judul tertentu (perintah suara) ----------------

    /** Membuka pencarian layanan itu, lalu memilih judul yang cocok. Bila ragu, hasil pencariannya dibiarkan untuk dipilih sendiri. */
    private fun putarJudul(a: Aksi.Putar) {
        tvToken = null
        val url = a.layanan.alamat(Uri.encode(a.judul))
        val diWeb = a.layanan == Layanan.YOUTUBE
        if (diWeb) open(url, desktop = false) else openChannel(url)
        val js = if (a.langsung) PutarJs.untuk(a) else null
        if (js == null) { if (a.langsung) notice("Pilih judulnya di hasil pencarian ${a.layanan.nama}", 5000); return }
        notice("Mencari “${a.judul}” di ${a.layanan.nama}…", 5000)
        val token = Any(); tvToken = token
        val batas = android.os.SystemClock.uptimeMillis() + 90_000
        var terakhir = ""; var sama = 0; var sudahCari = false
        val langkah = object : Runnable {
            override fun run() {
                if (tvToken !== token || (if (diWeb) web?.visibility != VISIBLE else chromePanel == null)) return
                val terima = { r0: String? -> post {
                    if (tvToken !== token) return@post
                    val r = r0?.trim('"') ?: ""
                    if (r != terakhir) Log.i("AutoHub", "PUTAR ${a.layanan}: $r")
                    sama = if (r == terakhir) sama + 1 else 0
                    val baru = r != terakhir; terakhir = r
                    if (r == "cari" || r == "pilih") sudahCari = true
                    when {
                        r == "main" -> { tvToken = null; if (a.layanan == Layanan.NETFLIX) chromePanel?.setFull(true) }
                        r == "masuk" && sama >= 2 -> { tvToken = null; notice("Masuk akun ${a.layanan.nama} dulu, lalu ulangi perintahnya", 6000) }
                        r == "takcocok" && sama >= 5 -> { tvToken = null; notice("Judul yang persis sama tidak ditemukan. Pilih dari hasil pencarian", 6000) }
                        r == "takepisode" && sama >= 8 -> { tvToken = null; notice("Season atau episode itu tidak ditemukan. Pilih dari daftar", 6000) }
                        android.os.SystemClock.uptimeMillis() > batas -> { tvToken = null; notice("Belum bisa diputar otomatis. Pilih judulnya di layar", 6000) }
                        else -> { if (r == "profil" && baru) notice("Pilih profil Netflix dulu", 6000); postDelayed(this, 1500) }
                    }
                }; Unit }
                val s = js.replace("SUDAH_CARI", sudahCari.toString())
                if (diWeb) web?.evaluateJavascript(s, terima) else LinuxSession.evaluate(s, terima)
            }
        }
        postDelayed(langkah, 2500)
    }

    private fun openChannel(url: String) {
        showChrome(url, paksa = true)
    }

    private fun setChromeMode(on: Boolean) {
        topBar.visibility = if (on) GONE else VISIBLE
        (content.layoutParams as LayoutParams).topMargin = if (on) 0 else dp(52)
        content.requestLayout()
    }

    init {
        setBackgroundColor(0xFF101418.toInt())
        buildTopBar()
        addView(topBar, LayoutParams(-1, dp(52)))
        addView(content, LayoutParams(-1, -1).apply { topMargin = dp(52) })
        keyboard.visibility = GONE
        addView(keyboard, LayoutParams(-1, -2, Gravity.BOTTOM))
        fullscreenBox.setBackgroundColor(Color.BLACK)
        fullscreenBox.visibility = GONE
        addView(fullscreenBox, LayoutParams(-1, -1))
        showHome()
    }

    // ---------------- bilah atas ----------------

    private fun buildTopBar() {
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setBackgroundColor(0xFF1A2129.toInt())
        topBar.setPadding(dp(4), 0, dp(4), 0)
        topBar.addView(barButton("⌂") { showHome() })
        topBar.addView(barButton("←") { goBack() })
        topBar.addView(barButton("⟳") { if (geckoVisible) gecko?.reload() else web?.reload() })
        addressText.apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            setSingleLine(true)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xFF2B3440.toInt()) }
            text = "Cari atau ketik alamat"
            setOnClickListener { startAddressEdit() }
        }
        topBar.addView(addressText, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(6), 0, dp(6), 0) })
        topBar.addView(barButton("▲") { scrollPage(-1) })
        topBar.addView(barButton("▼") { scrollPage(1) })
        topBar.addView(barButton("−") { web?.zoomOut() })
        topBar.addView(barButton("+") { web?.zoomIn() })
        topBar.addView(barButton("⌨") { toggleKeyboard() })
        // Game web di browser ini: di mobil 🎮 = setir satu jari, di HP = joystick
        topBar.addView(barButton("🎮") { if (inCar) toggleCarSteer() else openGamepad() })
        topBar.addView(barButton("🖥") { toggleDesktop() })
    }

    private fun barButton(label: String, click: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 20f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
    }

    // ---------------- beranda ----------------

    private data class Tile(val label: String, val color: Int, val action: () -> Unit)

    fun showHome() {
        hideGecko()
        clearPanels()
        exitFullscreen()
        hideKeyboard()
        web?.onPause()
        web?.visibility = GONE
        addressText.text = "Cari atau ketik alamat"
        home?.let { content.removeView(it) }
        val all = homeApps().map { a -> HomeApp(a.id, a.label, a.glyph, a.c1, a.c2, a.glyphColor, a.image) { HomeTheme.markOpened(context, a.id); a.action() } }
        val byId = all.associateBy { it.id }
        home = HomeScreen(context, HomeLayout.visible(context, all),
            tegak = if (width > 0 && height > 0) height > width else null,
            onSearch = { openSearch() },
            onMic = { openSearch(voice = true) },
            micReady = true,
            onSettings = { openSettings() },
            nowPlaying = nowPlayingDock() ?: musicWidget(),
            recent = HomeTheme.recentIds(context).mapNotNull { byId[it] },
            onMusic = { openMusic() },
            onAddApp = { openApps() },
            onCheckUpdate = { checkUpdateNow() },
            diMobil = inCar,
            onMobil = { showPanel(MobilPanel(context, inCar)) },
            onTema = { openSettings("tema") })
        content.addView(home, LayoutParams(-1, -1))
        setChromeMode(true)
        offerUpdate()
        offerNewApp()
    }

    // ---------------- Aplikasi HP baru dari Play Store ----------------

    private var pendingNewApp: String? = null
    private val installReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) {
            if (i.getBooleanExtra(android.content.Intent.EXTRA_REPLACING, false)) return
            val pkg = i.data?.schemeSpecificPart ?: return
            postDelayed({
                if (!PhoneApps.isFreshInstall(context, pkg)) return@postDelayed
                pendingNewApp = pkg
                if (home?.isShown == true) offerNewApp()
                else notice("${PhoneApps.label(context, pkg)} sudah terpasang di HP. Buka layar utama untuk menambahkannya ke AutoHub")
            }, 800)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        try {
            val f = android.content.IntentFilter(android.content.Intent.ACTION_PACKAGE_ADDED).apply { addDataScheme("package") }
            context.applicationContext.registerReceiver(installReceiver, f)
        } catch (t: Throwable) { android.util.Log.w("AutoHub", "pemantau pemasangan gagal: $t") }
    }

    override fun onDetachedFromWindow() {
        try { context.applicationContext.unregisterReceiver(installReceiver) } catch (_: Throwable) {}
        super.onDetachedFromWindow()
    }

    /**
     * Aplikasi yang baru terpasang di HP ditawarkan sekali, dengan ikon aslinya: masuk ke Ruang Virtual bila dipakai,
     * selain itu (atau bila ada versi webnya di AutoHub) ke layar utama.
     */
    private fun offerNewApp() {
        val shown = home as? HomeScreen ?: return
        val pkg = pendingNewApp?.takeIf { PhoneApps.isFreshInstall(context, it) }
            ?: PhoneApps.newlyInstalled(context).firstOrNull() ?: return
        pendingNewApp = null
        val name = PhoneApps.label(context, pkg)
        val keRuang = pakaiRuang() && AppWeb.url(pkg) == null
        android.util.Log.i("AutoHub", "TAWARAN aplikasi baru $pkg ($name) ruang=$keRuang")
        // Dua baris agar muat di HP tegak maupun layar mobil: ikon + tulisan, lalu tombol di kanan bawah
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(12), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xE61E2731.toInt()) }
            val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(android.widget.ImageView(context).apply { setImageDrawable(PhoneApps.icon(context, pkg)) }, LinearLayout.LayoutParams(dp(48), dp(48)))
            top.addView(TextView(context).apply {
                text = "$name sudah terpasang di HP\n" + if (keRuang) "Tambahkan ke Ruang Virtual?" else "Tambahkan ke layar AutoHub?"; textSize = 16f; setTextColor(Color.WHITE)
                setPadding(dp(14), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(top, LinearLayout.LayoutParams(-1, -2))
            val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, dp(8), 0, 0) }
            fun b(label: String, color: Int, act: () -> Unit) = buttons.addView(TextView(context).apply {
                text = label; textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0)
                background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(color) }
                setOnClickListener { act() }
            }, LinearLayout.LayoutParams(-2, dp(44)).apply { leftMargin = dp(8) })
            b("Nanti", 0x33FFFFFF) { PhoneApps.markOffered(context, pkg); shown.closeNotice("app") }
            b("Tambahkan", 0xFF2F80ED.toInt()) {
                PhoneApps.markOffered(context, pkg)
                if (keRuang) { shown.closeNotice("app"); openRuang("tambah:$pkg"); return@b }
                PhoneApps.add(context, pkg)
                android.util.Log.i("AutoHub", "TAWARAN $pkg ditambahkan")
                showHome(); notice("$name ditambahkan ke layar utama")
            }
            addView(buttons, LinearLayout.LayoutParams(-1, -2))
        }
        shown.setNotice("app", "📲 Aplikasi baru", card)
    }

    /** Ruang Virtual sudah dibuat, dan di mobil izin shell-nya masih menyala (menyalakannya lagi butuh Wi-Fi). */
    private fun pakaiRuang() = Ruang.aktif(context) && Ruang.tersimpan(context) > 0 && (!inCar || RuangLink.server != null)

    /**
     * Aplikasi HP dibuka di Ruang Virtual. Dari ikon di layar utama ([tambah]) yang belum ada di ruang ditambahkan dulu;
     * dari pencarian hanya yang sudah ada. Tanpa ruang: langsung di HP, atau di mobil lewat Mirroring.
     */
    private fun openPhoneApp(pkg: String, tambah: Boolean = false) {
        if (pkg !in Ruang.DI_LUAR && pakaiRuang() && (Ruang.ada(context, pkg) || tambah && !(inCar && driving))) { openRuang("buka:$pkg"); return }
        // Tidak langsung berpindah ke layar HP: pengguna yang memutuskan
        if (inCar && pkg !in Ruang.DI_LUAR && Ruang.aktif(context) && !pakaiRuang()) {
            confirmNotice("Ruang Virtual belum menyala. Buka aplikasi ini di HP lewat Mirroring?") {
                onPhoneAppRequest?.invoke(pkg) ?: notice("Mirroring hanya tersedia di layar mobil")
            }
            return
        }
        if (inCar) { onPhoneAppRequest?.invoke(pkg) ?: notice("Mirroring hanya tersedia di layar mobil"); return }
        val i = PhoneApps.launch(context, pkg) ?: run { notice("Aplikasi tidak ditemukan di HP"); return }
        try { context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) { notice("Aplikasi tidak bisa dibuka") }
    }

    /** Ikon situs selesai diambil: layar utama digambar ulang sekali (bila sedang tampil). */
    private val refreshIcons = Runnable { if (home?.isShown == true && home?.parent != null) showHome() }
    private fun iconReady() { removeCallbacks(refreshIcons); postDelayed(refreshIcons, 600) }
    private fun site(url: String) = SiteIcons.get(context, url) { iconReady() }

    /** Tawarkan versi baru di layar utama (diperiksa paling sering tiap 6 jam, tanpa memasang sendiri). */
    private fun offerUpdate(force: Boolean = false) {
        val shown = home as? HomeScreen ?: return
        Updater.pending(context)?.let { val c = updateCard(it, shown); shown.setNotice("update", "⬆️ Versi baru", c, open = force || c.installing); return }
        if (!force && !Updater.due(context)) return
        Thread {
            val r = try { Result.success(Updater.check(context)) } catch (e: Throwable) { Result.failure(e) }
            post {
                val i = r.getOrNull()
                if (i != null && home === shown) shown.setNotice("update", "⬆️ Versi baru", updateCard(i, shown), open = force)
                if (force) notice(when {
                    r.isFailure -> "Tidak bisa memeriksa pembaruan. Periksa koneksi internet."
                    i == null -> "AutoHub sudah versi terbaru (${Updater.currentName(context)})"
                    else -> "Versi ${i.name} tersedia"
                })
            }
        }.start()
    }

    // Kartu yang sedang mengunduh/memasang dipakai lagi saat layar utama digambar ulang (putar layar, ikon baru)
    private var lastUpdateCard: UpdateCard? = null
    private fun updateCard(i: Updater.Info, shown: HomeScreen): UpdateCard {
        lastUpdateCard?.takeIf { it.installing && it.code == i.code }?.let { return it }
        return UpdateCard(context, i, isDriving = { driving }, onDismiss = { (home as? HomeScreen)?.closeNotice("update") })
            .also { lastUpdateCard = it }
    }

    /** Dari Setelan: periksa sekarang, termasuk versi yang tadi dipilih "Nanti". */
    private fun checkUpdateNow() {
        context.getSharedPreferences("update", Context.MODE_PRIVATE).edit().remove("skip").apply()
        showHome()
        offerUpdate(force = true)
    }

    /** Semua ikon yang bisa tampil di layar utama (bawaan + situs dari Tambah Aplikasi). */
    private fun homeApps(): List<HomeApp> = listOf(
        HomeApp("youtube", "YouTube", "▶", 0xFFFF0033.toInt(), 0xFFE0002A.toInt(), image = site("https://www.youtube.com")) { open("https://m.youtube.com", desktop = false) },
        HomeApp("netflix", "Netflix", "N", 0xFF141414.toInt(), 0xFF000000.toInt(), 0xFFE50914.toInt(), image = site("https://www.netflix.com")) { openNetflix() },
        HomeApp("tv", "TV", "📺", 0xFFFF8A3D.toInt(), 0xFFE0453A.toInt()) { openTv() },
        HomeApp("music", "Musik", "🎵", 0xFF7B5CFF.toInt(), 0xFFC04DD8.toInt()) { openMusic() },
        HomeApp("karaoke", "Karaoke", "🎤", 0xFFFF5FA2.toInt(), 0xFFFF8D5C.toInt()) { open("https://m.youtube.com/results?search_query=karaoke+lirik", desktop = false) },
        HomeApp("gallery", "Galeri", "🖼", 0xFF3DD6C6.toInt(), 0xFF2E8BEA.toInt()) { openGallery() },
        HomeApp("chrome", "Chrome", "🌐", 0xFFFFFFFF.toInt(), 0xFFE8EEF8.toInt(), image = PhoneApps.icon(context, "com.android.chrome")) { showChrome(CHROME_HOME) },
        HomeApp("mirror", "Mirroring", "📱", 0xFF34C77B.toInt(), 0xFF1F9D63.toInt()) { onMirrorRequest?.invoke() ?: notice("Mirroring hanya tersedia di layar mobil") },
        HomeApp("files", "File", "📁", 0xFFFFC845.toInt(), 0xFFF29A2E.toInt()) { openFiles() },
    ) + (if (inCar) emptyList() else listOf(HomeApp("remote", "Remote mobil", "🕹", 0xFF4D7CFF.toInt(), 0xFF2B4FBF.toInt()) {
        context.startActivity(android.content.Intent(context, RemoteActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    })) + (if (Ruang.aktif(context)) listOf(HomeApp("ruang", "Ruang Virtual", "📦", 0xFF5B6CFF.toInt(), 0xFF2FA8C9.toInt()) { openRuang() }) else emptyList()) +
        HomeApp("higeely", "Hi Geely", "🚘", 0xFF2F80ED.toInt(), 0xFF1B4F9C.toInt()) { openHiGeely() } +
        webAndPhoneApps() + HomeApp("add", "Tambah", "＋", 0x40FFFFFF, 0x26FFFFFF) { openApps() }

    /**
     * Pintasan situs dan aplikasi HP. Aplikasi yang punya versi web dibuka di dalam AutoHub (tidak melompat ke
     * layar HP) dengan ikon asli aplikasinya; bila situsnya sudah ada sebagai pintasan, keduanya jadi satu ikon.
     */
    private fun webAndPhoneApps(): List<HomeApp> {
        val webs = WebApps.load(context)
        val hosts = webs.map { AppWeb.host(it.url) }.toSet()
        val out = ArrayList<HomeApp>()
        webs.forEach { a ->
            val pkg = AppWeb.installedFor(context, a.url)
            val img = pkg?.let { PhoneApps.icon(context, it) } ?: site(a.url)
            out += HomeApp("web:${a.url}", a.name, a.name.take(1).uppercase(), 0xFF35506B.toInt(), 0xFF24384D.toInt(), image = img) { openWebApp(a) }
        }
        PhoneApps.list(context).forEach { pkg ->
            val u = AppWeb.url(pkg)
            if (u != null && AppWeb.host(u) in hosts) return@forEach
            val label = PhoneApps.label(context, pkg)
            out += HomeApp("app:$pkg", label, "📱", 0xFF35506B.toInt(), 0xFF24384D.toInt(), image = PhoneApps.icon(context, pkg)) {
                if (u != null) openWebApp(WebApp(label, u, chrome = !u.contains("m.youtube"))) else openPhoneApp(pkg, tambah = true)
            }
        }
        return out
    }


    // ---------------- widget musik di layar utama ----------------
    // Jalan pintas ke pemutar pilihan (Musik HP, Spotify, YouTube Music). Bila ada suara dari Chrome komputer
    // (mis. Spotify web atau video yang berjalan di latar), widget menampilkannya dan membawanya kembali ke depan.
    // Dipakai saat layar utama pertama digambar (masih di dalam init), jadi harus konstanta, bukan properti biasa
    private val players get() = PLAYERS

    private fun player(): Triple<String, String, String> {
        val k = HomeTheme.prefs(context).getString("player", "hp")
        return players.firstOrNull { it.first == k } ?: players[0]
    }

    private fun openPlayer() {
        val p = player()
        if (p.first == "hp") openMusic() else openChannel(p.third)
    }

    private fun musicWidget(): View {
        val chromePlaying = LinuxSession.running && System.currentTimeMillis() - LinuxSession.lastSoundAt < 15_000
        val p = player()
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            val icon = when (p.first) { "spotify" -> PhoneApps.icon(context, "com.spotify.music"); "ytmusic" -> PhoneApps.icon(context, "com.google.android.apps.youtube.music"); else -> null }
            if (icon != null && !chromePlaying) addView(android.widget.ImageView(context).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(10) })
            addView(TextView(context).apply {
                text = if (chromePlaying) "🔊  Sedang diputar di Chrome\n${LinuxSession.currentUrl?.let { AppWeb.host(it) } ?: ""}"
                    else (if (icon == null) "🎵  " else "") + "Putar musik dari ${p.second}"
                textSize = 17f; setTextColor(Color.WHITE); maxLines = 2; setPadding(0, dp(6), 0, dp(6))
                setOnClickListener { if (chromePlaying) showChrome(LinuxSession.currentUrl ?: "https://www.google.com") else openPlayer() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            // Ganti pemutar: satu ketukan berpindah ke pilihan berikutnya
            if (!chromePlaying) addView(TextView(context).apply {
                text = "⇄"; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
                contentDescription = "Ganti pemutar musik"
                setOnClickListener {
                    val i = (players.indexOf(p) + 1) % players.size
                    HomeTheme.prefs(context).edit().putString("player", players[i].first).apply()
                    notice("Widget musik: ${players[i].second}")
                    showHome()
                }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
    }

    private fun nowPlayingDock(): View? {
        val c = MusicControl.current()
        val title = c?.currentMediaItem?.mediaMetadata?.title ?: Resume.title(context) ?: return null
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0x66000000) }
            addView(TextView(context).apply {
                text = "${if (c?.isPlaying == true) "Sedang diputar" else "Lanjutkan"}\n$title"; textSize = 15f; setTextColor(Color.WHITE)
                maxLines = 2; setPadding(0, 0, dp(12), 0)
                setOnClickListener { openMusic() }
            }, LinearLayout.LayoutParams(dp(260), -2))
            fun b(s: String, act: (androidx.media3.session.MediaController) -> Unit) = addView(TextView(context).apply {
                text = s; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setOnClickListener { MusicControl.with(context) { m -> act(m) } }
            }, LinearLayout.LayoutParams(dp(52), dp(52)))
            b("⏮") { it.seekToPrevious() }
            b("⏯") { m -> if (m.isPlaying) m.pause() else if (m.mediaItemCount == 0) MusicControl.playId(context, MusicLibrary.RESUME) else m.play() }
            b("⏭") { it.seekToNext() }
        }
    }

    private fun openSettings(awal: String = "utama") {
        showPanel(SettingsPanel(context, diMobil = inCar, awal = awal, onKembali = { goBack() }, allApps = { homeApps() }, onCheckUpdate = { checkUpdateNow() }, onPickWallpaper = { pickWallpaper() }, onHapusRuang = { hapusRuang() }, onReport = {
            notice("Membuat laporan…")
            Thread {
                val r = try { "Laporan tersimpan: Download/" + Report.save(context) } catch (t: Throwable) { "Gagal: ${t.message}" }
                post { notice(r) }
            }.start()
        }))
    }

    private fun pickWallpaper() {
        if (!hasMediaPermission()) return
        val panel = ListPanel(context, "🖼  Pilih wallpaper", grid = true) { e ->
            notice("Memasang wallpaper…")
            Thread {
                val ok = try {
                    val target = 1600
                    val bmp = if (e.file != null) decodeSampled(e.file.absolutePath, target)
                        else context.contentResolver.loadThumbnail(e.uri, android.util.Size(target, target), null)
                    bmp != null && HomeTheme.customWallFile(context).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                } catch (_: Throwable) { false }
                post {
                    if (ok) { HomeTheme.prefs(context).edit().putString("wall", "galeri").putString("theme", if (HomeTheme.mode(context) == HomeTheme.DARK) HomeTheme.AUTO else HomeTheme.mode(context)).apply(); popPanel(); (panels.lastOrNull() as? SettingsPanel)?.refresh(); notice("Wallpaper terpasang") }
                    else notice("Foto ini tidak bisa dipakai")
                }
            }.start()
        }
        showPanel(panel)
        MediaQueries.load(context, setOf(Entry.Kind.IMAGE)) { panel.show(it, "Belum ada foto") }
    }

    // ---------------- Ruang Virtual ----------------
    /** Play Store dan aplikasi yang tersimpan di ruang terpisah, terbuka di dalam layar AutoHub. */
    private fun openRuang(permintaan: String? = null) {
        diamkanVideoAutoHub()
        showPanel(RuangPanel(context, inCar, mengemudi = { driving }, onExit = { showHome() },
            onNetflix = { openNetflix() }, onSetelan = { openSettings() }, pesan = { notice(it) }, onJoystick = { if (inCar) joystickDiHp() else openGamepad() },
            batasAtas = { batasAtas }, onPermainan = { laporPermainan() }).also { it.permintaan = permintaan })
    }

    /** Dari layar mobil: joystick dibuka di layar HP. */
    private fun joystickDiHp() {
        if (driving) { notice("Joystick tersedia saat mobil berhenti"); return }
        if (!RuangPanel.tampilDiMobil()) { notice("Buka gamenya dulu, lalu ketuk Joystick"); return }
        notice("Joystick dibuka di layar HP. Buka kunci HP bila terkunci")
        Thread {
            val r = RuangLink.perintah("input keyevent 224; am start --user 0 --display 0 -f 0x10000000 -n ${context.packageName}/.setup.MainActivity --ez joystick true")
            Log.i("AutoHub", "RUANG joystick di HP: $r")
        }.start()
    }

    /**
     * Video AutoHub yang masih terbuka di belakang dijeda dan tidak boleh melanjutkan diri. Kalau tidak, ia merebut suara
     * dari aplikasi di Ruang Virtual, dan video di sana ikut berhenti.
     */
    private fun diamkanVideoAutoHub() {
        semuaHub.toList().forEach { h ->
            h.web?.evaluateJavascript(DIAM_JS) { r -> Log.i("AutoHub", "RUANG video AutoHub dijeda: $r") }
            h.focus?.let { h.audio.abandonAudioFocusRequest(it) }
            h.focus = null
        }
        if (LinuxSession.running) LinuxSession.evaluate("(() => { document.querySelectorAll('video,audio').forEach(v => v.pause()); return 'jeda'; })()") { }
        lepasChromeBilaMemoriTipis()
    }

    /**
     * Ruang Virtual menjalankan aplikasi kedua; Chrome komputer yang tetap hidup di belakangnya bisa membuat Android
     * menutup aplikasi HP lain. Bila sisa memori tipis, Chrome komputer dihentikan (login tersimpan, dibuka lagi ±4 dtk).
     */
    private fun lepasChromeBilaMemoriTipis() {
        if (!LinuxSession.running) return
        val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val sisaMb = mi.availMem / 1048576
        Log.i("AutoHub", "MEMORI sisa $sisaMb MB dari ${mi.totalMem / 1048576} MB, rendah=${mi.lowMemory}")
        if (mi.lowMemory || mi.availMem < mi.totalMem / 4) {
            Log.i("AutoHub", "MEMORI tipis: Chrome komputer dihentikan saat Ruang dibuka")
            Thread { try { LinuxSession.stop() } catch (t: Throwable) { Log.w("AutoHub", "Chrome komputer gagal dihentikan: $t") } }.start()
        }
    }

    /** Uji: putar video bersuara di WebView AutoHub, seperti YouTube. */
    fun testVideo() = open("https://appassets.androidplatform.net/assets/seektest.html", desktop = false)
    fun testVideoMain() = web?.evaluateJavascript("(() => { const v = document.querySelector('video'); v.loop = true; v.muted = false; v.volume = 1; v.play(); return 'putar'; })()", null)
    fun testVideoKeadaan() = web?.evaluateJavascript("(() => { const v = document.querySelector('video'); return v ? (v.paused ? 'jeda' : 'main') : 'tanpa-video'; })()") { r -> Log.i("AutoHub", "RUANG uji video AutoHub: $r") }

    /** Uji: buka aplikasi di Ruang Virtual seolah ikonnya diketuk. */
    fun testUcapan(t: String) { (panels.lastOrNull() as? RuangPanel)?.tulisUcapan(t) }
    fun testJoystick() = joystickDiHp()
    fun testPanjang(nyala: Boolean) { (panels.lastOrNull() as? RuangPanel)?.panjangUji(nyala) }
    /** Uji: seolah ikon aplikasi HP di layar utama diketuk. */
    fun testPintasan(pkg: String) { showHome(); openPhoneApp(pkg, tambah = true) }
    fun testMinta(p: String) { showHome(); openRuang(p) }
    /** Uji: menekan tulisan yang persis sama di layar AutoHub. */
    fun testTekan(teks: String) {
        fun cari(v: View): View? = if (v is TextView && v.isShown && v.text.toString() == teks) v
            else (v as? android.view.ViewGroup)?.let { g -> (g.childCount - 1 downTo 0).firstNotNullOfOrNull { cari(g.getChildAt(it)) } }
        var v = cari(this)
        while (v != null && !v.hasOnClickListeners()) v = v.parent as? View
        Log.i("AutoHub", "RUANG tekan \"$teks\" hasil=${v?.performClick()}")
    }
    fun testTambah(pkg: String) { (panels.lastOrNull() as? RuangPanel)?.tambahUji(pkg) }
    fun testRuang(pkg: String) {
        val p = panels.lastOrNull() as? RuangPanel ?: return
        android.content.ComponentName.unflattenFromString(pkg)?.let { p.bukaUji(it) } ?: p.bukaPaket(pkg)
    }

    private fun hapusRuang() = confirmNotice("Semua aplikasi, login, dan data di Ruang Virtual akan terhapus") {
        notice("Menghapus Ruang Virtual…")
        Thread {
            val r = try { RuangLink.pastikanJalan(context.applicationContext, nyalakan = true); Ruang.hapus(context) } catch (t: Throwable) { "GAGAL ${t.message}" }
            val ok = r.startsWith("OK") && !r.contains("Error")
            post {
                if (ok) Ruang.setAktif(context, false)
                (panels.lastOrNull() as? SettingsPanel)?.refresh()
                notice(if (ok) "Ruang Virtual sudah dihapus" else "Belum terhapus: ${r.removePrefix("GAGAL ")}")
            }
        }.start()
    }

    // ---------------- File, Galeri, Media ----------------

    /** Halaman browser yang ditutupi sementara oleh kotak cari atau suara: dipulihkan, bukan kembali ke Beranda. */
    private var asalCari: View? = null

    private fun pulihkanAsal(): Boolean {
        val v = asalCari ?: return false
        asalCari = null
        if (v !== web && v !== gecko) return false // mesin browsernya sudah diganti
        hideKeyboard()
        setChromeMode(false)
        v.visibility = VISIBLE
        if (v === web) { web?.onResume(); addressText.text = web?.url ?: "" } else gecko?.setActive(true)
        return true
    }

    private fun showPanel(v: View) {
        if (v !is SearchPanel) {
            asalCari = null
            // Halaman dibuka dari kotak cari ("buka netflix"): kotaknya tidak tertinggal di bawah
            (panels.lastOrNull() as? SearchPanel)?.let { p -> panels.remove(p); content.removeView(p); p.release(); if (searchPanel === p) searchPanel = null }
            onSuaraSelesai?.invoke(true)
        }
        else if (panels.isEmpty() && home == null) asalCari = if (geckoVisible) gecko else web?.takeIf { it.visibility == VISIBLE }
        hideGecko()
        exitFullscreen()
        hideKeyboard()
        home?.let { content.removeView(it) }
        home = null
        web?.onPause()
        web?.visibility = GONE
        panels.lastOrNull()?.visibility = GONE
        panels += v
        content.addView(v, LayoutParams(-1, -1))
        if (v is RuangPanel || v is GamepadPanel) setChromeMode(true) else if (v !is ChromePanel && v !is SearchPanel) setChromeMode(false)
        periksaRuangPenuh(); terapkanArea()
    }

    // ---------------- cari dari layar utama ----------------
    private var searchPanel: SearchPanel? = null

    private fun openSearch(voice: Boolean = false, dipanggil: Boolean = false) {
        // Fitur tanpa ikon di layar utama tetap bisa dicari atau dipanggil dengan suara ("buka joystick")
        val extra = if (inCar) emptyList() else listOf(HomeApp("gamepad", "Joystick", "🎮", 0xFF6B5BFF.toInt(), 0xFF2FA8C9.toInt()) { tutupCari(); openGamepad() })
        val p = SearchPanel(context, inCar, homeApps = { homeApps() + extra }, actions = object : SearchPanel.Actions {
            override fun openPhoneApp(pkg: String, label: String) {
                val u = AppWeb.url(pkg)
                tutupCari()
                // Sama seperti ikon layar utama: aplikasi HP masuk ke Ruang Virtual (ditambahkan bila belum ada), bukan ke HP
                if (u != null) openWebApp(WebApp(label, u, chrome = !u.contains("m.youtube"))) else this@HubView.openPhoneApp(pkg, tambah = true)
            }
            override fun playSong(mediaId: String) { tutupCari(); MusicControl.playId(context, mediaId); openMusic() }
            override fun searchYouTube(q: String) { tutupCari(); open("https://m.youtube.com/results?search_query=" + Uri.encode(q), desktop = false) }
            override fun searchWeb(q: String) { tutupCari(); open(toUrl(q), desktop = null) }
            override fun searchPlayStore(q: String) {
                tutupCari()
                // Ada Ruang Virtual: cari di Play Store ruang, supaya yang diunduh terbuka di sana
                if (pakaiRuang()) { openRuang("lihat:market://search?q=" + Uri.encode(q) + "&c=apps"); return }
                if (!inCar) try {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                        Uri.parse("market://search?q=" + Uri.encode(q) + "&c=apps")).setPackage("com.android.vending")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                } catch (_: Throwable) {}
                openWebApp(WebApp("Play Store", "https://play.google.com/store/search?q=" + Uri.encode(q) + "&c=apps", chrome = true))
            }
            override fun close() { closeSearch(); onSuaraSelesai?.invoke(false) }
            override fun notice(msg: String) { this@HubView.notice(msg) }
            override fun driving(): Boolean = driving
            override fun media(cmd: String) {
                closeSearch(); onSuaraSelesai?.invoke(false)
                // "jeda" dan "lanjut" dari dalam Netflix atau YouTube: video di halaman itu, bukan musik HP
                if ((cmd == "pause" || cmd == "play") && (webTampil || chromePanel != null && LinuxSession.running)) {
                    val js = if (cmd == "pause") DRIVE_PAUSE_JS else "document.querySelectorAll('video').forEach(v => { if (v.paused && v.readyState > 0) v.play() })"
                    Log.i("AutoHub", "SUARA $cmd di halaman")
                    if (webTampil) web?.evaluateJavascript(js, null) else LinuxSession.evaluate(js) { }
                    return
                }
                MusicControl.with(context) { m ->
                    when (cmd) {
                        "pause" -> m.pause()
                        "play" -> if (m.mediaItemCount == 0) MusicControl.playId(context, MusicLibrary.RESUME) else m.play()
                        "next" -> m.seekToNext()
                        "prev" -> m.seekToPrevious()
                    }
                }
                if (cmd == "pause" && LinuxSession.running) LinuxSession.evaluate(DRIVE_PAUSE_JS) { }
            }
            override fun navigate(place: String) {
                tutupCari()
                val i = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(place)))
                    .setPackage("com.google.android.apps.maps").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                // Di mobil: aplikasi navigasi Android Auto di layar mobil (tidak melempar ke Maps HP lewat Mirroring)
                if (inCar && onNavigate?.invoke(place) == true) return
                if (inCar) { try { context.startActivity(i) } catch (_: Throwable) {}; onPhoneAppRequest?.invoke("com.google.android.apps.maps") }
                else try { context.startActivity(i) } catch (_: Throwable) { notice("Google Maps tidak ditemukan") }
            }
            override fun home() { tutupCari(); showHome() }
            override fun putar(a: Aksi.Putar) { tutupCari(); putarJudul(a) }
            override fun tv(saluran: String) { tutupCari(); TvPanel.daftar(context).firstOrNull { it.name == saluran }?.let { playTv(it.url) } }
            override fun tutupPapan() { keyboard.visibility = GONE }
            override fun bukaPapan() { if (inCar && !driving) { editingAddress = false; keyboard.visibility = VISIBLE } }
        })
        searchPanel = p
        showPanel(p)
        // Di mobil: keyboard AutoHub langsung muncul (hanya saat parkir). Untuk suara tidak, supaya satu kali Kembali cukup
        if (inCar && !driving && !voice) { editingAddress = false; keyboard.visibility = VISIBLE }
        updateCovers()
        if (voice) p.post { if (dipanggil) p.dipanggil() else p.findViewWithTag<View>("mic")?.performClick() }
    }

    /** Kotak cari ditutup karena ada perintah yang dijalankan. */
    private fun tutupCari() { closeSearch(); onSuaraSelesai?.invoke(true) }

    /** Di mobil: suara dipanggil selama Mirroring. true = ada perintah yang dijalankan, false = ditutup begitu saja. */
    var onSuaraSelesai: ((Boolean) -> Unit)? = null

    /** Tombol mikrofon Android Auto: perintah suara dari halaman mana pun, lalu kembali ke halaman itu bila ditutup. */
    fun bicara(dipanggil: Boolean = false) {
        Log.i("AutoHub", "SUARA dipanggil dari ${remoteKeadaan()}")
        hideMirrorGuard()
        val p = searchPanel
        if (p != null && panels.lastOrNull() === p) { if (dipanggil) p.dipanggil() else p.findViewWithTag<View>("mic")?.performClick() }
        else openSearch(voice = true, dipanggil = dipanggil)
    }

    /** Ucapan dari tombol 🎤 Chrome komputer, bila tidak ada kolom yang sedang diisi. false = bukan perintah. */
    private fun perintahDariHalaman(teks: String): Boolean {
        openSearch()
        val p = searchPanel ?: return false
        if (SetelanAsisten.adaKunci(context)) { p.paham(teks); return true }
        if (p.command(teks)) return true
        closeSearch()
        return false
    }

    fun tutupSuara() = closeSearch()

    private fun closeSearch() {
        val p = searchPanel ?: return
        searchPanel = null
        p.release()
        keyboard.visibility = GONE
        if (panels.lastOrNull() === p) popPanel()
    }

    private fun popPanel(): Boolean {
        val top = panels.removeLastOrNull() ?: return false
        if (top is PlayerPanel) top.release()
        if (top is ViewerPanel) top.release()
        if (top is MusicPanel) top.release()
        if (top is PdfPanel) top.release()
        if (top is GamepadPanel) top.release()
        if (top is RuangPanel) top.release()
        if (top is SearchPanel) { top.release(); keyboard.visibility = GONE; if (searchPanel === top) searchPanel = null }
        if (top is ChromePanel) { top.release(); setChromeMode(false); setImmersive(false) }
        content.removeView(top)
        val prev = panels.lastOrNull()
        if (prev != null) { prev.visibility = VISIBLE; setChromeMode(prev is ChromePanel || prev is RuangPanel || prev is GamepadPanel) } else if (top !is SearchPanel || !pulihkanAsal()) showHome()
        periksaRuangPenuh(); terapkanArea(); updateCovers()
        return true
    }

    private fun clearPanels() {
        asalCari = null
        while (panels.isNotEmpty()) {
            val top = panels.removeAt(panels.size - 1)
            if (top is PlayerPanel) top.release()
            if (top is ViewerPanel) top.release()
            if (top is MusicPanel) top.release()
            if (top is RuangPanel) top.release()
            if (top is PdfPanel) top.release()
            if (top is GamepadPanel) top.release()
            if (top is SearchPanel) { top.release(); keyboard.visibility = GONE; if (searchPanel === top) searchPanel = null }
            if (top is ChromePanel) { top.release(); setChromeMode(false); setImmersive(false) }
            content.removeView(top)
        }
        periksaRuangPenuh()
    }

    private fun hasMediaPermission(): Boolean {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES
            else android.Manifest.permission.READ_EXTERNAL_STORAGE
        val pm = android.content.pm.PackageManager.PERMISSION_GRANTED
        val all = android.os.Environment.isExternalStorageManager()
        val video = android.os.Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO) == pm
        val ok = all || context.checkSelfPermission(perm) == pm || video
        if (ok && !video && !all)
            notice("Video belum diizinkan. Buka AutoHub di HP, lalu izinkan \"Foto dan video\" → Izinkan semua.")
        if (!ok) notice("Izin media belum ada. Buka AutoHub di ponsel lalu izinkan akses foto & media.")
        return ok
    }

    private fun openFolder(dir: java.io.File) {
        val canAll = android.os.Environment.isExternalStorageManager()
        if (!canAll && !hasMediaPermission()) return
        val panel = ListPanel(context, "📁  " + dir.absolutePath.removePrefix("/storage/emulated/0").ifEmpty { "Penyimpanan" },
            grid = false) { e -> openEntry(e, null) }
        showPanel(panel)
        MediaQueries.listDir(dir) { list ->
            panel.show(list, if (canAll) "Folder kosong" else "Folder kosong atau butuh izin semua file (Terapkan ulang pengaturan di ponsel)")
            currentFolderItems = list
        }
    }

    private var currentFolderItems: List<Entry> = emptyList()

    private fun openFiles() {
        if (!android.os.Environment.isExternalStorageManager() && !hasMediaPermission()) return
        showPanel(FilesPanel(context, onOpen = { e, list -> openEntry(e, list) }, confirm = { msg, yes -> confirmNotice(msg, yes) }))
    }

    /** Konfirmasi sebelum tindakan yang tidak bisa diurungkan (mis. hapus file). */
    private fun confirmNotice(msg: String, yes: () -> Unit) {
        notice("$msg  ·  ketuk di sini untuk YA")
        removeCallbacks(hideNotice); postDelayed(hideNotice, 6000)
        noticeView.setOnClickListener { noticeView.visibility = GONE; noticeView.setOnClickListener(null); yes() }
    }

    private fun openEntry(e: Entry, group: List<Entry>?) {
        val list = group ?: currentFolderItems
        val ext = e.title.substringAfterLast('.', "").lowercase()
        when {
            e.kind == Entry.Kind.FOLDER -> e.file?.let { openFolder(it) }
            // Foto dan video: penampil Galeri, bisa digeser ke file berikutnya di folder yang sama
            e.kind == Entry.Kind.IMAGE || e.kind == Entry.Kind.VIDEO -> {
                val media = list.filter { it.kind == Entry.Kind.IMAGE || it.kind == Entry.Kind.VIDEO }
                showPanel(ViewerPanel(context, media, media.indexOf(e).coerceAtLeast(0)) { popPanel() })
            }
            e.kind == Entry.Kind.AUDIO -> {
                val media = list.filter { it.kind == Entry.Kind.AUDIO }
                val p = PlayerPanel(context)
                showPanel(p)
                p.play(media, media.indexOf(e).coerceAtLeast(0))
            }
            ext == "pdf" && e.file != null -> showPanel(PdfPanel(context, e.file))
            ext in FilesPanel.TEXT_EXT && e.file != null -> showPanel(TextFilePanel(context, e.file))
            !inCar && e.file != null -> try {
                val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", e.file)
                val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
                val i = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, mime)
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(android.content.Intent.createChooser(i, "Buka dengan").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Throwable) { notice("Belum ada aplikasi di HP untuk membuka file ini") }
            else -> notice("File ini bisa dibuka dari AutoHub di HP")
        }
    }

    private fun openGallery() {
        if (!hasMediaPermission()) return
        val panel = ListPanel(context, "🖼  Galeri", grid = true) { e ->
            showPanel(ViewerPanel(context, galleryItems, galleryItems.indexOf(e).coerceAtLeast(0)) { popPanel() })
        }
        showPanel(panel)
        MediaQueries.load(context, setOf(Entry.Kind.IMAGE, Entry.Kind.VIDEO)) {
            galleryItems = it
            panel.show(it, "Belum ada foto atau video")
        }
    }

    private var galleryItems: List<Entry> = emptyList()
    private var mediaItems: List<Entry> = emptyList()

    /** Membuka panel tertentu (dipakai uji otomatis dan pintasan). */
    /** Layar HP akan dibuat ulang oleh Android. */
    fun ingatRuang() { (panels.lastOrNull() as? RuangPanel)?.ingatUntukLanjut() }

    fun openNamed(name: String) = when (name) {
        "apps" -> openApps()
        "music" -> openMusic()
        "tv" -> openTv()
        "higeely" -> openHiGeely()
        "gallery" -> openGallery()
        "files" -> openFiles()
        "settings" -> openSettings()
        "tema" -> openSettings("tema")
        "search" -> openSearch()
        "gamepad" -> openGamepad()
        "ruang" -> openRuang()
        else -> {}
    }

    /** Uji: perintah suara seolah diucapkan. */
    fun testCommand(t: String) {
        if (searchPanel == null) openSearch()
        val ok = searchPanel?.command(t) == true
        Log.i("AutoHub", "PERINTAH \"$t\" dijalankan=$ok")
    }

    private fun openMusic() {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
            else android.Manifest.permission.READ_EXTERNAL_STORAGE
        if (context.checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            notice("Izin musik belum ada. Buka AutoHub di ponsel lalu izinkan akses musik & audio.")
        showPanel(MusicPanel(context))
    }

    private fun openMedia() {
        if (!hasMediaPermission()) return
        val panel = ListPanel(context, "🎵  Musik & Video", grid = false) { e -> openEntry(e, mediaItems) }
        showPanel(panel)
        MediaQueries.load(context, setOf(Entry.Kind.AUDIO, Entry.Kind.VIDEO)) {
            mediaItems = it
            panel.show(it, "Belum ada musik atau video")
        }
    }

    private val noticeView = TextView(context).apply {
        textSize = 16f
        setTextColor(Color.WHITE)
        setPadding(dp(18), dp(10), dp(18), dp(10))
        background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xE0303A46.toInt()) }
        visibility = GONE
    }
    private val hideNotice = Runnable { noticeView.visibility = GONE }

    /** Pesan dengan tombol Urungkan (seperti di HP setelah menghapus). */
    fun undoNotice(msg: String, undo: () -> Unit) {
        notice("$msg  ·  ketuk di sini untuk URUNGKAN")
        removeCallbacks(hideNotice); postDelayed(hideNotice, 6000)
        noticeView.setOnClickListener { noticeView.visibility = GONE; noticeView.setOnClickListener(null); undo() }
    }

    /** Pesan singkat di dalam tampilan (Toast tidak tampil di layar mobil). */
    fun notice(msg: String, ms: Long = 2500) {
        if (noticeView.parent == null) addView(noticeView, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        // Di atas keyboard, supaya tidak menutupi (dan menelan ketukan) tombol spasi
        noticeView.layoutParams = (noticeView.layoutParams as LayoutParams).apply {
            bottomMargin = if (keyboard.visibility == VISIBLE) (if (keyboard.height > 0) keyboard.height else dp(232)) + dp(12) else dp(24)
        }
        noticeView.text = msg
        noticeView.setOnClickListener(null)
        noticeView.visibility = VISIBLE
        noticeView.bringToFront()
        removeCallbacks(hideNotice)
        postDelayed(hideNotice, ms)
    }

    // ---------------- browser ----------------

    /** desktop: true/false memaksa mode, null = pakai pilihan pengguna. */
    fun open(url: String, desktop: Boolean?) {
        onSuaraSelesai?.invoke(true)
        hideGecko()
        clearPanels()
        val w = ensureWeb()
        if (desktop != null && desktop != desktopMode) setDesktop(desktop, reload = false)
        home?.let { content.removeView(it) }
        home = null
        setChromeMode(false)
        w.visibility = VISIBLE
        w.onResume()
        w.loadUrl(url)
        addressText.text = url
    }

    private var rendererMati = 0
    private var rendererMatiPada = 0L

    private fun ensureWeb(): WebView {
        web?.let { return it }
        val w = WebView(context)
        configure(w)
        content.addView(w, 0, LayoutParams(-1, -1))
        web = w
        if (inCar) WebKunci.web = w
        return w
    }

    private fun configure(w: WebView) {
        w.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        // Digulir saat mobil berjalan: kotak penutup video langsung ikut pindah
        w.setOnScrollChangeListener { _, _, _, _, _ -> if (driving) maskWeb(w) }
        w.setBackgroundColor(Color.BLACK)
        w.isFocusable = true
        w.isFocusableInTouchMode = true
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.setSupportMultipleWindows(false)
        s.javaScriptCanOpenWindowsAutomatically = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.cacheMode = WebSettings.LOAD_DEFAULT
        applyUserAgent(w, desktopMode)
        // Hilangkan tanda "aplikasi WebView" agar login Google & Netflix diperlakukan seperti Chrome
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet())
        }
        // Di Chrome asli ada objek window.chrome; sebagian situs streaming memeriksanya
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(w, CHROME_SHIM,
                    setOf("https://*.netflix.com", "https://netflix.com"))
                // Penjaga video: catat sebab berhenti & lanjutkan bila berhenti sendiri (bukan diketuk)
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(w, PLAY_GUARD, setOf("*"))
                // Iframe berisi video melapor ke induknya, supaya penutup saat jalan ikut menutupnya
                if (inCar) androidx.webkit.WebViewCompat.addDocumentStartJavaScript(w, DriveMask.FRAME_JS, setOf("*"))
            } catch (t: Throwable) { Log.w("AutoHub", "shim gagal", t) }
        }
        w.addJavascriptInterface(MediaBridge(), "AutoHubMedia")
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)

        val assets = androidx.webkit.WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", androidx.webkit.WebViewAssetLoader.AssetsPathHandler(context))
            .build()

        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest) =
                assets.shouldInterceptRequest(req.url)

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val scheme = req.url.scheme ?: return false
                // Netflix tidak bisa diputar di WebView (sesi login malah terhapus): alihkan ke Chrome asli
                if ((req.url.host ?: "").endsWith("netflix.com")) {
                    val u = req.url.toString()
                    post { showChrome(u) }
                    return true
                }
                // Tautan intent:// dan aplikasi lain (mis. "buka di aplikasi YouTube") diabaikan
                return scheme != "http" && scheme != "https" && scheme != "about" && scheme != "data" && scheme != "blob"
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (driving && webMaskOk) { webMaskOk = false; updateCovers() } // halaman baru: tutup dulu sampai letak videonya diketahui
                if (!editingAddress) addressText.text = url
            }

            override fun onPageFinished(view: WebView, url: String) {
                // Mobil: kolom teks halaman disentuh -> keyboard AutoHub muncul sendiri (seperti di Chrome komputer)
                if (inCar) view.evaluateJavascript(FIELD_JS, null)
                if (inCar) lepasRujukanHuruf()
                if (!editingAddress) addressText.text = url
                remember(url)
                CookieManager.getInstance().flush()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Anti-crash: mesin browser mati -> buat ulang, aplikasi tetap hidup
                Log.w("AutoHub", "Renderer mati, crash=${detail.didCrash()}")
                val last = view.url
                val tampil = view.visibility == VISIBLE && panels.isEmpty() && home == null
                content.removeView(view)
                view.destroy()
                web = null
                if (WebKunci.web === view) WebKunci.web = null
                // Hanya muat ulang bila browser memang sedang dilihat (jangan melempar pengguna keluar dari Chrome/Ruang),
                // dan jangan berulang tanpa henti untuk halaman yang selalu membuat mesin browser mati
                val now = android.os.SystemClock.uptimeMillis()
                rendererMati = if (now - rendererMatiPada < 60_000) rendererMati + 1 else 1
                rendererMatiPada = now
                if (!tampil) return true
                if (last != null && rendererMati <= 2) open(last, desktop = null)
                else { showHome(); notice("Halaman ini membuat browser berhenti berulang kali, jadi tidak dibuka lagi") }
                return true
            }
        }

        w.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                // DRM (Widevine) untuk Netflix dan layanan streaming lain
                val allowed = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                if (allowed.isNotEmpty()) request.grant(allowed.toTypedArray()) else request.deny()
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                exitFullscreen()
                customView = view
                customCallback = callback
                fullscreenBox.addView(view, LayoutParams(-1, -1))
                fullscreenBox.visibility = VISIBLE
            }

            override fun onHideCustomView() = exitFullscreen()

            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                Log.i("AutoHubWeb", m.message())
                return true
            }

            override fun getDefaultVideoPoster(): Bitmap =
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
    }

    // ---------------- mesin Firefox (Netflix) ----------------

    fun openGecko(url: String) {
        clearPanels()
        exitFullscreen()
        hideKeyboard()
        home?.let { content.removeView(it) }
        home = null
        web?.onPause()
        web?.visibility = GONE
        val g = gecko ?: GeckoBrowser(context, desktop = true).also { b ->
            b.onUrl = { u -> if (!editingAddress && geckoVisible) addressText.text = u; remember(u) }
            b.onFullScreen = { full ->
                topBar.visibility = if (full) GONE else VISIBLE
                (content.layoutParams as LayoutParams).topMargin = if (full) 0 else dp(52)
                content.requestLayout()
            }
            content.addView(b, LayoutParams(-1, -1))
            gecko = b
        }
        g.visibility = VISIBLE
        g.setActive(true)
        g.load(url)
        addressText.text = url
    }

    private fun hideGecko() {
        val g = gecko ?: return
        if (g.visibility != VISIBLE) return
        g.visibility = GONE
        g.setActive(false)
        topBar.visibility = VISIBLE
        (content.layoutParams as LayoutParams).topMargin = dp(52)
    }

    private fun exitFullscreen() {
        val v = customView ?: return
        fullscreenBox.removeView(v)
        fullscreenBox.visibility = GONE
        customView = null
        try { customCallback?.onCustomViewHidden() } catch (_: Throwable) {}
        customCallback = null
    }

    private fun userAgent(desktop: Boolean): String {
        val def = WebSettings.getDefaultUserAgent(context)
        val chrome = Regex("Chrome/[0-9.]+").find(def)?.value ?: "Chrome/131.0.0.0"
        return if (desktop) {
            // Sama dengan "Situs desktop" di Chrome Android: Linux, cocok dengan DRM Widevine ponsel
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
        } else {
            def.replace("; wv", "").replace(Regex("Version/[0-9.]+ "), "")
        }
    }

    private fun applyUserAgent(w: WebView, desktop: Boolean) {
        w.settings.userAgentString = userAgent(desktop)
        // Petunjuk perangkat (Client Hints) diselaraskan agar situs tidak melihat data yang bertentangan
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            try {
                val meta = WebSettingsCompat.getUserAgentMetadata(w.settings)
                // Hapus merek "Android WebView" agar situs memperlakukannya seperti Chrome
                val major = Regex("Chrome/([0-9]+)").find(WebSettings.getDefaultUserAgent(context))
                    ?.groupValues?.get(1) ?: "131"
                fun brand(name: String, v: String) =
                    androidx.webkit.UserAgentMetadata.BrandVersion.Builder()
                        .setBrand(name).setMajorVersion(v).setFullVersion("$v.0.0.0").build()
                val b = androidx.webkit.UserAgentMetadata.Builder(meta)
                    .setBrandVersionList(listOf(brand("Not_A Brand", "24"), brand("Chromium", major), brand("Google Chrome", major)))
                    .setMobile(!desktop)
                    .setPlatform(if (desktop) "Linux" else "Android")
                if (desktop) b.setModel("")
                WebSettingsCompat.setUserAgentMetadata(w.settings, b.build())
            } catch (t: Throwable) {
                Log.w("AutoHub", "UA metadata gagal", t)
            }
        }
    }

    private fun toggleDesktop() {
        setDesktop(!desktopMode, reload = true)
        notice(if (desktopMode) "Mode desktop" else "Mode ponsel")
    }

    private fun setDesktop(on: Boolean, reload: Boolean) {
        desktopMode = on
        prefs.edit().putBoolean("desktop", on).apply()
        web?.let { applyUserAgent(it, on) }
        if (reload) web?.reload()
    }

    fun goBack(): Boolean {
        if (customView != null) { exitFullscreen(); return true }
        if (keyboard.visibility == VISIBLE) { hideKeyboard(); return true }
        if ((panels.lastOrNull() as? MusicPanel)?.back() == true) return true
        if ((panels.lastOrNull() as? SettingsPanel)?.back() == true) return true
        if ((panels.lastOrNull() as? FilesPanel)?.back() == true) return true
        if ((panels.lastOrNull() as? RuangPanel)?.back() == true) return true
        (panels.lastOrNull() as? ChromePanel)?.let { cp -> if (cp.full) { cp.setFull(false); return true }; if (cp.pageBack()) return true }
        if (panels.isNotEmpty()) return popPanel()
        gecko?.let { g ->
            if (g.visibility == VISIBLE) { if (g.canGoBack) g.goBack() else showHome(); return true }
        }
        val w = web
        if (w != null && w.visibility == VISIBLE) {
            if (w.canGoBack()) w.goBack() else showHome()
            return true
        }
        return false
    }

    private fun scrollPage(dir: Int) {
        if (geckoVisible) {
            gecko?.view?.let { v -> sendKey(v, if (dir > 0) KeyEvent.KEYCODE_PAGE_DOWN else KeyEvent.KEYCODE_PAGE_UP) }
            return
        }
        web?.evaluateJavascript("window.scrollBy({top: ${dir} * window.innerHeight * 0.8, behavior: 'smooth'})", null)
    }

    // ---------------- remote dari HP (RemoteActivity) ----------------
    // Semua tekanan lewat jalur sentuhan layar mobil, jadi kunci saat mobil berjalan berlaku sama.

    /** Diisi oleh layar mobil: ketukan dan geseran seperti dari jari di layar mobil. */
    var onRemoteKetuk: ((Float, Float) -> Unit)? = null
    var onRemoteGeser: ((Float, Float) -> Unit)? = null
    private val sorot = RemoteSorot(context)
    private val mirroring get() = MirrorController.isActive && !MirrorController.paused
    private val ruangAplikasi get() = (panels.lastOrNull() as? RuangPanel)?.takeIf { it.remoteKeAplikasi }
    private val webTampil get() = panels.isEmpty() && web?.visibility == VISIBLE
    private var arahSibuk = false

    /**
     * Bingkai remote digambar di atas SELURUH HubView, tanpa padding daerah aman Android Auto: kotak pilihan dan
     * titik tekan dihitung dari tepi luar HubView, jadi bila ikut padding bingkai tampak lebih rendah (foto Geely).
     */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (sorot.parent === this) sorot.layout(0, 0, width, height)
    }

    private fun siapkanSorot() { if (sorot.parent == null) addView(sorot, LayoutParams(-1, -1)) }

    fun remoteKeadaan(): String {
        val top = panels.lastOrNull()
        return when {
            mirroring -> "Mirroring. Layar HP ini yang tampil di mobil, jadi pakai HP seperti biasa"
            top is RuangPanel -> "Ruang Virtual"
            top is ChromePanel -> LinuxSession.currentUrl?.let { AppWeb.host(it) } ?: "Chrome"
            top is SearchPanel -> "Cari"
            top is MusicPanel -> "Musik"
            top is TvPanel -> "TV"
            top is PlayerPanel || top is ViewerPanel -> "Galeri dan video"
            top != null -> "Menu AutoHub"
            webTampil -> web?.url?.let { AppWeb.host(it) } ?: "Browser"
            else -> "Beranda"
        } + if (driving) " · mobil berjalan" else ""
    }

    /** Keyboard AutoHub sedang terbuka di layar mobil: ada kolom yang menunggu diisi. */
    fun remoteMenungguTeks() = keyboard.visibility == VISIBLE && !driving

    fun remoteBeranda() { sorot.lupakan(); if (MirrorController.isActive) onMirrorStop?.invoke(); showHome() }
    fun remoteKembali() { sorot.lupakan(); if (mirroring) TouchService.instance?.back() else goBack() }

    /** Sasaran asli + sasaran halaman web yang sedang tampil. penuh = video layar penuh, tidak ada yang dipilih. */
    private fun sasaran(hasil: (List<Sasaran>, Boolean) -> Unit) {
        if (fullscreenBox.visibility == VISIBLE) { hasil(emptyList(), true); return }
        val asli = Sasarans.asli(this)
        val chrome = chromePanel?.gambar; val w = web
        val wadah: View = when { chrome != null && LinuxSession.running -> chrome; webTampil && w != null -> w; else -> { hasil(asli, false); return } }
        var dijawab = false
        fun jawab(teks: String?) {
            if (dijawab) return
            dijawab = true
            val j = try { org.json.JSONObject(teks ?: "{}") } catch (_: Throwable) { org.json.JSONObject() }
            val asal = IntArray(2).also { getLocationInWindow(it) }; val letak = IntArray(2).also { wadah.getLocationInWindow(it) }
            val dasar = if (keyboard.visibility == VISIBLE) keyboard.top.toFloat() else height.toFloat()
            val arr = j.optJSONArray("r") ?: org.json.JSONArray()
            val skala = wadah.width / j.optDouble("w", 1.0).toFloat().coerceAtLeast(1f)
            val dariWeb = (0 until arr.length()).map { i ->
                val a = arr.getJSONArray(i); val x = a.getDouble(0).toFloat(); val y = a.getDouble(1).toFloat(); val l = a.getDouble(2).toFloat(); val t = a.getDouble(3).toFloat()
                val k = if (chrome != null) chrome.keTampilan(x, y, l, t) else android.graphics.RectF(x * skala, y * skala, (x + l) * skala, (y + t) * skala)
                k.offset((letak[0] - asal[0]).toFloat(), (letak[1] - asal[1]).toFloat())
                Sasaran(k, a.optString(4))
            }.filter { s -> s.kotak.centerY() < dasar && asli.none { it.kotak.contains(s.kotak.centerX(), s.kotak.centerY()) } }
            hasil(asli + dariWeb, j.optBoolean("p"))
        }
        postDelayed({ jawab(null) }, 1200) // halaman tidak menjawab: tombol AutoHub tetap bisa dipilih
        if (chrome != null) LinuxSession.evaluate(Sasarans.WEB_JS) { r -> post { jawab(r) } }
        else w!!.evaluateJavascript(Sasarans.WEB_JS) { r -> jawab(try { org.json.JSONTokener(r).nextValue() as? String } catch (_: Throwable) { null }) }
    }

    fun remoteArah(a: Arah) {
        if (mirroring) { mirrorHint(); return }
        ruangAplikasi?.let { it.remoteTombol(when (a) { Arah.ATAS -> KeyEvent.KEYCODE_DPAD_UP; Arah.BAWAH -> KeyEvent.KEYCODE_DPAD_DOWN; Arah.KIRI -> KeyEvent.KEYCODE_DPAD_LEFT; Arah.KANAN -> KeyEvent.KEYCODE_DPAD_RIGHT }); return }
        if (arahSibuk) return
        arahSibuk = true
        sasaran { semua, penuh ->
            arahSibuk = false
            if (penuh) { if (a.dx != 0) remoteMedia(if (a.dx > 0) "next" else "prev"); return@sasaran }
            siapkanSorot()
            val s = Sasarans.berikutnya(sorot.kotak, a, semua, width, height)
            Log.i("AutoHub", "REMOTE arah $a dari ${semua.size} sasaran: ${s?.nama?.replace('\n', ' ')?.take(40)}")
            if (s != null) { sorot.sorot(s.kotak); pilihan = s.nama; segarkanSorot(); return@sasaran }
            sorot.kotak?.let { sorot.sorot(it) }
            if (Sasarans.gulir(this, a)) return@sasaran
            val js = Sasarans.GULIR_JS.replace("DX", a.dx.toString()).replace("DY", a.dy.toString())
            if (chromePanel != null) { if (LinuxSession.running) LinuxSession.evaluate(js) {} } else if (webTampil) web?.evaluateJavascript(js, null)
        }
    }

    fun remoteOk() {
        if (mirroring) { mirrorHint(); return }
        ruangAplikasi?.let { it.remoteTombol(KeyEvent.KEYCODE_DPAD_CENTER); return }
        if (fullscreenBox.visibility == VISIBLE) { remoteMedia("play"); return }
        if (sorot.titik() == null) { remoteArah(Arah.BAWAH); return }
        remoteTekan()
    }

    /** Touchpad; jarak = bagian dari lebar touchpad, jadi sama di HP dan layar mobil ukuran apa pun. */
    fun remoteGerak(dx: Float, dy: Float) { if (mirroring) { mirrorHint(); return }; siapkanSorot(); sorot.gerak(dx * width * 1.1f, dy * width * 1.1f) }
    fun remoteGulir(dx: Float, dy: Float) { if (!mirroring) onRemoteGeser?.invoke(-dx * width, -dy * width) }
    /**
     * Pilihan remote mengikuti letak terbaru benda yang dipilih. Halaman sering masih bergerak saat dipilih (animasi
     * masuk, gambar dimuat, gulir), sehingga bingkai lama bergeser dari bendanya dan ketukan meleset (foto Netflix).
     */
    private var pilihan: String? = null
    private fun cariUlang(lama: android.graphics.RectF, nama: String, lanjut: (Sasaran?) -> Unit) = sasaran { semua, _ ->
        lanjut(semua.filter { it.nama == nama }.minByOrNull { Math.hypot((it.kotak.centerX() - lama.centerX()).toDouble(), (it.kotak.centerY() - lama.centerY()).toDouble()) })
    }
    private fun segarkanSorot() {
        for (t in longArrayOf(350, 1000, 2500)) postDelayed({
            val k = sorot.kotak; val n = pilihan
            if (k != null && n != null && !arahSibuk) cariUlang(k, n) { b -> if (b != null && sorot.kotak === k && b.kotak != k) sorot.sorot(b.kotak) }
        }, t)
    }

    fun remoteTekan() {
        if (mirroring) { mirrorHint(); return }
        val k = sorot.kotak; val n = pilihan
        // Bingkai pilihan: letaknya dibaca ulang tepat sebelum ditekan
        if (k != null && n != null && sorot.titik() != null) {
            cariUlang(k, n) { b ->
                val r = b?.kotak ?: k
                if (b != null && b.kotak != k) { Log.i("AutoHub", "REMOTE pilihan bergeser ${k.toShortString()} -> ${r.toShortString()}"); sorot.sorot(r) }
                Log.i("AutoHub", "REMOTE tekan ${r.centerX().toInt()},${r.centerY().toInt()}")
                onRemoteKetuk?.invoke(r.centerX(), r.centerY())
            }
            return
        }
        val (x, y) = sorot.titik() ?: run { siapkanSorot(); sorot.gerak(0f, 0f); return }
        Log.i("AutoHub", "REMOTE tekan ${x.toInt()},${y.toInt()}")
        onRemoteKetuk?.invoke(x, y)
    }

    private fun mirrorHint() = Log.i("AutoHub", "REMOTE diabaikan: Mirroring menampilkan HP")

    private var chromeDijeda = false
    fun remoteMedia(a: String) {
        val top = panels.lastOrNull()
        val js = if (a == "play") DRIVE_TOGGLE_JS else SEEK_JS.replace("SEC", if (a == "next") "10" else "-10")
        fun catat(di: String) = { r: String? -> Log.i("AutoHub", "REMOTE media $a di $di: $r"); Unit }
        val chromeBersuara = LinuxSession.running && (chromeDijeda || System.currentTimeMillis() - LinuxSession.lastSoundAt < 5_000)
        when {
            mirroring -> {
                val kode = when (a) { "play" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; "next" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD; else -> KeyEvent.KEYCODE_MEDIA_REWIND }
                for (t in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) audio.dispatchMediaKeyEvent(KeyEvent(t, kode))
            }
            top is RuangPanel && top.remoteKeAplikasi -> top.remoteMedia(a)
            top is PlayerPanel -> { top.control(a); catat("pemutar")("ok") }
            top is ViewerPanel && top.showingVideo -> { top.control(a); catat("galeri")("ok") }
            webTampil -> web?.evaluateJavascript(js, catat("browser"))
            top is ChromePanel && LinuxSession.running -> LinuxSession.evaluate(js, catat("Chrome"))
            // Di Beranda atau menu: yang sedang bersuara di belakang, selain itu musik HP
            MusicControl.current()?.isPlaying != true && chromeBersuara -> LinuxSession.evaluate(js) { r -> if (a == "play") chromeDijeda = r == "jeda"; catat("Chrome belakang")(r) }
            else -> MusicControl.with(context) { m ->
                when (a) {
                    "play" -> if (m.isPlaying) m.pause() else if (m.mediaItemCount == 0) MusicControl.playId(context, MusicLibrary.RESUME) else m.play()
                    "next" -> m.seekTo(m.currentPosition + 10_000)
                    else -> m.seekTo(maxOf(0, m.currentPosition - 10_000))
                }
                catat("musik")("ok")
            }
        }
    }

    /**
     * Teks dari keyboard HP ke kolom yang aktif di layar mobil. Tidak ada kolom aktif: dicarikan (YouTube bila sedang di
     * YouTube, selain itu kolom cari AutoHub). hasil(null) = diterima, selain itu pesan untuk pengguna.
     */
    fun remoteTulis(teks: String?, hapus: Boolean, enter: Boolean, hasil: (String?) -> Unit) {
        if (driving) { hasil("Mengetik tersedia saat mobil berhenti"); return }
        if (mirroring) { hasil("Mirroring sedang menampilkan HP ini. Ketik langsung di aplikasinya"); return }
        val isi = teks.orEmpty()
        val top = panels.lastOrNull()
        fun tombol() {
            if (hapus) onKeyboard(HubKeyboard.Key.Backspace)
            if (isi.isNotEmpty()) onKeyboard(HubKeyboard.Key.Text(isi))
            if (enter) onKeyboard(HubKeyboard.Key.Enter)
            Log.i("AutoHub", "REMOTE teks ${isi.length} huruf hapus=$hapus enter=$enter ke ${remoteKeadaan()}")
            hasil(null)
        }
        if (editingAddress || top is SearchPanel) { tombol(); return }
        if (top is RuangPanel) {
            val app = ruangAplikasi ?: run { hasil("Buka aplikasinya dulu, lalu pilih kolom yang mau diisi"); return }
            if (hapus) { app.remoteTombol(KeyEvent.KEYCODE_DEL); hasil(null); return }
            app.remoteTulis(isi, enter) { ok -> hasil(if (ok) null else "Belum terkirim. Pilih kolom teks di layar mobil dulu") }
            return
        }
        fun tanpaKolom() {
            if (isi.isBlank()) { hasil("Pilih kolom teks di layar mobil dulu"); return }
            val url = if (top is ChromePanel) LinuxSession.currentUrl else if (webTampil) web?.url else null
            Log.i("AutoHub", "REMOTE tanpa kolom aktif, ${isi.length} huruf dicari")
            if (url?.contains("youtube.com") == true) {
                val q = Uri.encode(isi)
                if (top is ChromePanel) LinuxSession.navigate("https://www.youtube.com/results?search_query=$q") else web?.loadUrl("https://m.youtube.com/results?search_query=$q")
            } else { openSearch(); searchPanel?.type(isi); if (enter) searchPanel?.enter() }
            hasil(null)
        }
        var dijawab = false
        fun periksa(r: String?) { if (dijawab) return; dijawab = true; if (r == "true") tombol() else tanpaKolom() }
        if (top is ChromePanel || webTampil) postDelayed({ if (!dijawab) { dijawab = true; hasil("Halaman di mobil belum menjawab. Coba kirim lagi") } }, 3000)
        when {
            top is ChromePanel && LinuxSession.running -> LinuxSession.evaluate(ChromePanel.FOCUS_JS) { r -> post { periksa(r) } }
            webTampil -> web?.evaluateJavascript(ChromePanel.FOCUS_JS) { r -> periksa(r) }
            else -> tanpaKolom()
        }
    }

    // ---------------- keyboard ----------------

    private fun startAddressEdit() {
        if (driving) { notice("Mengetik tersedia saat mobil berhenti"); return }
        editingAddress = true
        addressDraft = StringBuilder()
        addressText.text = "▌"
        keyboard.visibility = VISIBLE
    }

    /** Layar mobil: kolom teks di Chrome disentuh -> keyboard AutoHub muncul (hanya saat parkir), dilepas -> turun. */
    private fun onChromeField(focused: Boolean) {
        if (focused) {
            if (driving || keyboard.visibility == VISIBLE) return
            editingAddress = false; keyboard.visibility = VISIBLE
        } else if (keyboard.visibility == VISIBLE && !editingAddress) {
            keyboard.visibility = GONE
        }
        syncKeyboardSpace()
    }

    /** Halaman Chrome menyusut di atas keyboard (seperti HP), lalu kembali penuh saat keyboard turun. */
    private fun syncKeyboardSpace() {
        post { chromePanel?.coverBottomBy(keyboard) }
    }

    private fun toggleKeyboard() {
        if (driving) { notice("Mengetik tersedia saat mobil berhenti"); return }
        if (keyboard.visibility == VISIBLE) hideKeyboard()
        else { editingAddress = false; keyboard.visibility = VISIBLE }
        syncKeyboardSpace()
    }

    private fun hideKeyboard() {
        keyboard.visibility = GONE
        syncKeyboardSpace()
        addingTv = false
        addingApp = false
        addingHiGeely = false
        if (editingAddress) {
            editingAddress = false
            addressText.text = web?.url ?: "Cari atau ketik alamat"
            if (home != null && panels.isEmpty()) setChromeMode(true)
        }
    }

    private fun onKeyboard(key: HubKeyboard.Key) {
        if (key is HubKeyboard.Key.Close) { hideKeyboard(); return }
        if (editingAddress) {
            when (key) {
                is HubKeyboard.Key.Text -> addressDraft.append(key.s)
                HubKeyboard.Key.Backspace -> if (addressDraft.isNotEmpty()) addressDraft.setLength(addressDraft.length - 1)
                HubKeyboard.Key.Enter -> {
                    val q = addressDraft.toString().trim()
                    val tv = addingTv
                    val app = addingApp
                    val mobil = addingHiGeely
                    hideKeyboard()
                    if (tv) { tvPanel?.add(q); return }
                    if (mobil) { hiGeelyPanel?.tambah(q); return }
                    if (app) { if (appsPanel?.add(q) == false) notice("Tulis alamat situs, mis. vidio.com, atau nama seperti Play Store"); return }
                    homeApps().firstOrNull { it.id != "add" && it.label.equals(q, ignoreCase = true) }?.let { it.action(); return }
                    if (q.isNotEmpty()) open(toUrl(q), desktop = null)
                    return
                }
                else -> {}
            }
            addressText.text = "$addressDraft▌"
            return
        }
        // Ketik ke kolom cari layar utama
        (panels.lastOrNull() as? SearchPanel)?.let { sp ->
            when (key) {
                is HubKeyboard.Key.Text -> sp.type(key.s)
                HubKeyboard.Key.Backspace -> sp.backspace()
                HubKeyboard.Key.Enter -> sp.enter()
                else -> {}
            }
            return
        }
        // Ketik ke Chrome komputer
        chromePanel?.let { cp ->
            when (key) {
                is HubKeyboard.Key.Text -> cp.typeText(key.s)
                HubKeyboard.Key.Backspace -> cp.backspace()
                HubKeyboard.Key.Enter -> cp.enter()
                else -> {}
            }
            return
        }
        // Ketik ke halaman web (kolom pencarian YouTube, email, kode OTP, dll)
        if (geckoVisible) {
            val gv = gecko!!.view
            gv.requestFocus()
            when (key) {
                is HubKeyboard.Key.Text -> KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
                    .getEvents(key.s.toCharArray())?.forEach { gv.dispatchKeyEvent(it) }
                HubKeyboard.Key.Backspace -> sendKey(gv, KeyEvent.KEYCODE_DEL)
                HubKeyboard.Key.Enter -> sendKey(gv, KeyEvent.KEYCODE_ENTER)
                else -> {}
            }
            return
        }
        val w = web ?: return
        w.requestFocus()
        when (key) {
            is HubKeyboard.Key.Text -> {
                val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(key.s.toCharArray())
                if (events != null) events.forEach { w.dispatchKeyEvent(it) }
                else w.evaluateJavascript("document.execCommand('insertText', false, ${jsString(key.s)})", null)
            }
            HubKeyboard.Key.Backspace -> sendKey(w, KeyEvent.KEYCODE_DEL)
            HubKeyboard.Key.Enter -> sendKey(w, KeyEvent.KEYCODE_ENTER)
            else -> {}
        }
    }

    private fun sendKey(w: View, code: Int) {
        val t = SystemClock.uptimeMillis()
        w.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        w.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    private fun jsString(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"

    private fun toUrl(q: String): String = when {
        q.startsWith("http://") || q.startsWith("https://") -> q
        WebApps.known(q) != null -> WebApps.known(q)!!.second
        !q.contains(' ') && q.contains('.') -> "https://$q"
        else -> "https://www.google.com/search?q=" + Uri.encode(q)
    }

    // ---------------- riwayat ----------------

    private fun history(): List<String> =
        prefs.getString("history", "")!!.split('\n').filter { it.isNotBlank() }

    private fun remember(url: String) {
        if (!url.startsWith("http")) return
        val host = Uri.parse(url).host ?: return
        val list = history().filter { Uri.parse(it).host != host }.toMutableList()
        list.add(0, url)
        prefs.edit().putString("history", list.take(30).joinToString("\n")).apply()
    }

    // ---------------- keselamatan ----------------

    /** Saat mobil berjalan: gambar ditutup, suara tetap jalan. */
    // ---------------- layar penuh ----------------

    private val area = IntArray(4)
    private var immersive = false

    /** Batas area aman dari Android Auto (tombol di pinggir). Diabaikan saat layar penuh. */
    fun applyVisibleArea(l: Int, t: Int, r: Int, b: Int) {
        area[0] = l; area[1] = t; area[2] = r; area[3] = b
        terapkanArea()
    }

    /**
     * Ruang Virtual (game, aplikasi) di layar mobil memakai SELURUH layar: tanpa pita kosong untuk tombol
     * Android Auto di atas (tombolnya kecil dan melayang di atas gambar) maupun sisa di bawah/kiri/kanan.
     */
    private var ruangPenuh = false

    /** Tinggi tombol Android Auto di tepi atas, juga selama tombolnya sedang memudar. */
    private var batasAtas = 0
    fun aturBatasAtas(px: Int) {
        if (px == batasAtas) return
        batasAtas = px
        Log.i("AutoHub", "TOMBOL batas atas Android Auto=$px")
        (panels.lastOrNull() as? RuangPanel)?.batasBerubah()
    }

    /** Di mobil: game mulai atau berhenti dimainkan, supaya tombol Android Auto bisa diringkas. */
    var onPermainan: ((Boolean) -> Unit)? = null
    private var permainan = false
    private fun laporPermainan() {
        val on = (panels.lastOrNull() as? RuangPanel)?.permainan == true
        if (on != permainan) { permainan = on; onPermainan?.invoke(on) }
    }
    /** Tombol Android Auto dimunculkan dari dalam game: baris bawah ikut menyala. */
    fun nyalakanBaris() { (panels.lastOrNull() as? RuangPanel)?.nyalakanBaris() }

    private fun periksaRuangPenuh() {
        laporPermainan()
        val on = inCar && panels.lastOrNull() is RuangPanel
        if (on == ruangPenuh) return
        ruangPenuh = on
        Log.i("AutoHub", "RUANG layar penuh di mobil=$on")
        terapkanArea()
    }
    private fun terapkanArea() {
        // Kotak cari di atas Netflix layar penuh tetap di dalam batas aman, supaya tidak tertutup tombol Android Auto
        if ((immersive || ruangPenuh) && panels.lastOrNull() !is SearchPanel) setPadding(0, 0, 0, 0) else setPadding(area[0], area[1], area[2], area[3])
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (ow > 0 && (w > h) != (ow > oh) && home != null && panels.isEmpty() && web?.visibility != VISIBLE) post { showHome() }
    }

    fun setImmersive(on: Boolean) {
        immersive = on
        terapkanArea()
    }

    // ---------------- Saat mobil berjalan ----------------
    // Tampilan AutoHub tetap seperti biasa. Yang ditutup hanya kotak gambar (video, halaman web, Chrome),
    // dengan tombol kecil di dalamnya. Menu, bilah atas, Musik, TV, File tetap bisa dipakai, jadi tidak pernah terjebak.

    private val webCover = DriveCover(context) { a -> coverAction(a) }
    private val driveTick = object : Runnable {
        override fun run() {
            if (!driving) return
            updateCovers()
            web?.takeIf { it.visibility == VISIBLE && panels.isEmpty() }?.let { maskWeb(it) }
            postDelayed(this, 300)
        }
    }

    fun setDriving(moving: Boolean) {
        if (!inCar || moving == driving) return
        driving = moving
        DriveState.moving = moving
        removeCallbacks(driveTick)
        if (moving) {
            keyboard.visibility = GONE
            webMaskOk = false
            // Video layar penuh di browser AutoHub: keluar dulu supaya yang ditutup hanya kotak videonya
            if (fullscreenBox.visibility == VISIBLE) { Log.i("AutoHub", "PENUTUP keluar layar penuh karena mobil jalan"); exitFullscreen() }
        }
        updateCovers()
        if (moving) post(driveTick)
        Log.i("AutoHub", "mode berkendara: ${if (moving) "jalan" else "parkir"}")
    }

    // Browser ringan: kotak hitam asli ditaruh tepat di atas setiap video/gambar bergerak; sisa halaman tetap bisa dipakai
    private val webBoxes = FrameLayout(context).apply { isClickable = false; isFocusable = false }
    private var webMaskOk = false
    private var gagalUkur = 0

    private fun maskWeb(w: WebView) {
        w.evaluateJavascript(DriveMask.js(true), null) // subtitle disembunyikan, video ikut dihitamkan bila bisa
        w.evaluateJavascript(DriveMask.RECTS_JS) { raw ->
            if (!driving || web !== w || w.visibility != VISIBLE) return@evaluateJavascript
            val boxes = try {
                val j = org.json.JSONObject(org.json.JSONTokener(raw).nextValue() as String)
                val scale = w.width.toFloat() / j.getDouble("w").toFloat().coerceAtLeast(1f)
                val arr = j.getJSONArray("r")
                (0 until arr.length()).map { i -> arr.getJSONArray(i).let { a -> IntArray(4) { k -> (a.getInt(k) * scale).toInt() } } }
            } catch (_: Throwable) { null }
            // Gagal membaca sesekali (halaman sedang berganti): kotak terakhir dipertahankan; penutup penuh hanya
            // bila letak video belum pernah terbaca, supaya halaman tidak tiba-tiba tertutup hampir seluruhnya
            if (boxes == null) {
                gagalUkur++
                if (webMaskOk && gagalUkur >= 4) { webMaskOk = false; updateCovers() }
                return@evaluateJavascript
            }
            gagalUkur = 0
            if (!webMaskOk) { webMaskOk = true; updateCovers() }
            if (webBoxes.parent == null) content.addView(webBoxes, LayoutParams(-1, -1))
            webBoxes.visibility = VISIBLE; webBoxes.bringToFront()
            val ox = w.left; val oy = w.top
            while (webBoxes.childCount > boxes.size) webBoxes.removeViewAt(webBoxes.childCount - 1)
            boxes.forEachIndexed { i, b ->
                val v = webBoxes.getChildAt(i) ?: TextView(context).apply {
                    setBackgroundColor(Color.BLACK); setTextColor(0x99FFFFFF.toInt()); textSize = 13f; gravity = Gravity.CENTER
                    text = "Video ditutup selama mobil berjalan"; isClickable = false
                }.also { webBoxes.addView(it) }
                v.layoutParams = LayoutParams(b[2] + 2, b[3] + 2).apply { leftMargin = ox + b[0] - 1; topMargin = oy + b[1] - 1 }
            }
            webBoxes.requestLayout()
        }
    }

    private fun unmaskWeb() {
        webBoxes.removeAllViews(); webBoxes.visibility = GONE
        web?.evaluateJavascript(DriveMask.js(false), null)
    }

    /** Tutup hanya gambar bergerak: video di halaman, video penuh layar, dan pemutar video AutoHub. */
    private fun updateCovers() {
        val top = panels.lastOrNull()
        (top as? ChromePanel)?.setCovered(driving)
        (top as? RuangPanel)?.perbaruiPenutup()
        val webShown = top == null && web?.visibility == VISIBLE
        if (!driving || !webShown) unmaskWeb()
        val needWebCover = driving && when {
            fullscreenBox.visibility == VISIBLE -> true
            top is ChromePanel -> false
            top is PlayerPanel -> true
            top is ViewerPanel -> top.showingVideo
            top != null -> false
            webShown -> !webMaskOk // letak video belum bisa dipastikan: tutup dulu
            else -> geckoVisible
        }
        if (needWebCover) {
            val parentBox = if (fullscreenBox.visibility == VISIBLE) this else content
            if (webCover.parent !== parentBox) { (webCover.parent as? ViewGroup)?.removeView(webCover); parentBox.addView(webCover, LayoutParams(-1, -1)) }
            if (webCover.visibility != VISIBLE) {
                webCover.visibility = VISIBLE
                webCover.setTitle(when (top) { is PlayerPanel -> top.nowTitle; null -> web?.title; else -> null })
            }
            webCover.bringToFront()
        } else webCover.visibility = GONE
    }

    private fun coverAction(a: String) {
        if (a == "menu") { showHome(); updateCovers(); return }
        when (val top = panels.lastOrNull()) {
            is PlayerPanel -> top.control(a)
            is ViewerPanel -> top.control(a)
            null -> web?.evaluateJavascript(when (a) {
                "play" -> DRIVE_TOGGLE_JS
                "prev" -> DRIVE_SEEK_JS.replace("STEP", "-10")
                else -> DRIVE_SEEK_JS.replace("STEP", "10")
            }, null)
            else -> {}
        }
    }

    /** Dipakai uji otomatis: tombol di penutup kotak Chrome. */
    fun drivingPressForTest(a: String) {
        val top = panels.lastOrNull()
        if (top is ChromePanel) LinuxSession.evaluate(if (a == "play") DRIVE_TOGGLE_JS else DRIVE_STATE_JS) { r -> Log.i("AutoHub", "kendali Chrome $a: $r") }
        else coverAction(a)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------------- suara ----------------

    private val audio = context.getSystemService(android.media.AudioManager::class.java)
    private var focus: android.media.AudioFocusRequest? = null
    init { semuaHub += this; if (inCar) diMobil = this }

    /** Tema dan susunan ikon diubah di HP atau di mobil: layar utama yang sedang tampil di sini ikut digambar ulang. */
    private val gambarUlang = Runnable { if (home != null && panels.isEmpty() && web?.visibility != VISIBLE && !geckoVisible) showHome() }
    private val pantauTema = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
        if (k in Tema.KUNCI) { removeCallbacks(gambarUlang); postDelayed(gambarUlang, 100) }
    }
    init { HomeTheme.prefs(context).registerOnSharedPreferenceChangeListener(pantauTema) }

    /** Dipanggil dari halaman web lewat PLAY_GUARD. */
    /**
     * Saat halaman memuat huruf (mis. "Google Sans" di YouTube), WebView membuka berkas huruf dari penyedia huruf
     * layanan Google. Selama berkas itu belum dibebaskan, AutoHub memegang rujukan stabil ke penyedia itu, dan bila
     * layanan Google dimulai ulang, Android ikut mematikan AutoHub (layar mobil putus). Rujukan yang tidak dipakai
     * lagi baru dilepas saat GC; dugaan (cocok dengan uji s1/s0 yang berganti-ganti): GC dipercepat setelah halaman dimuat.
     */
    private val gcHuruf = Runnable {
        System.gc(); System.runFinalization(); System.gc()
        Log.i("AutoHub", "GC-HURUF rujukan berkas huruf dilepas")
    }
    private fun lepasRujukanHuruf() {
        removeCallbacks(gcHuruf)
        // Terbukti di uji: rujukan stabil lepas sesudah GC. Dimulai 1 dtk (huruf biasanya sudah diambil), diulang 3 dan 12 dtk
        postDelayed(gcHuruf, 1000); postDelayed({ post(gcHuruf) }, 3000); postDelayed({ post(gcHuruf) }, 12000)
    }

    private val FIELD_JS = """(() => { if (window.__ahKolom) return; window.__ahKolom = 1;
        const isi = t => t && (t.isContentEditable || t.tagName == 'TEXTAREA' || (t.tagName == 'INPUT' && !/^(button|checkbox|radio|submit|reset|range|file|color|image|hidden)${'$'}/i.test(t.type || '')));
        document.addEventListener('focusin', e => { if (isi(e.target)) AutoHubMedia.field(true); }, true);
        document.addEventListener('focusout', e => { if (isi(e.target)) setTimeout(() => { if (!isi(document.activeElement)) AutoHubMedia.field(false); }, 150); }, true);
        if (isi(document.activeElement)) AutoHubMedia.field(true); })()"""

    private inner class MediaBridge {
        @android.webkit.JavascriptInterface
        fun playing() = post { holdAudioFocus() }

        @android.webkit.JavascriptInterface
        fun log(msg: String) { Log.i("AutoHub", "media: $msg") }

        @android.webkit.JavascriptInterface
        fun field(focused: Boolean) = post {
            if (web?.visibility != VISIBLE || panels.isNotEmpty()) return@post
            Log.i("AutoHub", "KOLOM web ${if (focused) "disentuh" else "dilepas"}")
            onChromeField(focused)
        }
    }

    /** Ambil fokus suara agar Android Auto memberi jalur suara ke AutoHub (Spotify dll. berhenti). */
    private fun holdAudioFocus() {
        if (focus != null) return
        val attrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build()
        val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change ->
                Log.i("AutoHub", "media: fokus suara berubah $change")
                if (change == android.media.AudioManager.AUDIOFOCUS_LOSS) {
                    focus = null
                    // Aplikasi lain (mis. Spotify) mulai main: video yang terjeda karenanya tidak dilanjutkan sendiri
                    post { web?.evaluateJavascript("window.__ahHilang = Date.now()", null) }
                }
            }.build()
        val r = audio.requestAudioFocus(req)
        Log.i("AutoHub", "media: minta fokus suara hasil=$r")
        if (r == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = req
    }

    companion object {
        /** AutoHub yang sedang tampil di layar mobil; remote di HP mengendalikannya. */
        @Volatile var diMobil: HubView? = null
            private set
        /** Tampilan AutoHub yang masih hidup (HP dan mobil). */
        private val semuaHub = java.util.Collections.newSetFromMap(java.util.WeakHashMap<HubView, Boolean>())
        private const val DIAM_JS = "(() => { window.__ahDiam = 1; const v = [...document.querySelectorAll('video,audio')].filter(v => !v.paused); v.forEach(x => x.pause()); return v.length; })()"
        private val PLAYERS = listOf(
            Triple("hp", "Musik HP", "com.android.music"),
            Triple("spotify", "Spotify", "https://open.spotify.com"),
            Triple("ytmusic", "YouTube Music", "https://music.youtube.com"),
        )
        /** Maju/mundur video sebanyak SEC detik (Netflix lewat pemutarnya sendiri; mengubah currentTime langsung membuat Netflix galat). */
        const val SEEK_JS = """(function(S){try{var n=window.netflix;if(n&&n.appContext){var vp=n.appContext.state.playerApp.getAPI().videoPlayer;var p=vp.getVideoPlayerBySessionId(vp.getAllPlayerSessionIds()[0]);p.seek(Math.max(0,p.getCurrentTime()+S*1000));return 'netflix'}}catch(e){}var vs=Array.prototype.slice.call(document.querySelectorAll('video')).sort(function(a,b){return b.clientWidth*b.clientHeight-a.clientWidth*a.clientHeight});var v=vs[0];if(!v)return 'tanpa video';var d=isFinite(v.duration)?v.duration:1e9;v.currentTime=Math.max(0,Math.min(d-1,v.currentTime+S));return 'ok '+Math.round(v.currentTime)})(SEC)"""
        private const val DRIVE_VIDEO = "[...document.querySelectorAll('video')].filter(v => v.clientWidth > 100).sort((a, b) => b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight)[0]"
        const val DRIVE_STATE_JS = "(() => { const v = $DRIVE_VIDEO; return (v ? (v.paused ? 'jeda' : 'main') : 'tanpa-video') + '\\u0001' + document.title; })()"
        const val DRIVE_TOGGLE_JS = "(() => { const v = $DRIVE_VIDEO; if (!v) return 'tanpa-video'; if (v.paused) { window.__ahDiam = 0; v.play(); return 'main'; } window.__ahDiam = 1; v.pause(); return 'jeda'; })()"
        const val DRIVE_PAUSE_JS = "(() => { const v = $DRIVE_VIDEO; if (v) v.pause(); return 'jeda'; })()"
        const val DRIVE_SEEK_JS = "(() => { const v = $DRIVE_VIDEO; if (!v) return 'tanpa-video'; v.currentTime = Math.max(0, v.currentTime + (STEP)); return 'ok ' + Math.round(v.currentTime); })()"
        const val TV_UNMUTE_JS = """(() => {
  let n = 0;
  document.querySelectorAll('video').forEach(v => { if (v.muted || v.volume === 0) { v.muted = false; v.volume = 1; n++; } });
  [...document.querySelectorAll('button,div,span,a')].filter(e => /unmute|nyalakan suara|aktifkan suara/i.test(e.textContent || '') && e.children.length < 3 && e.offsetParent)
    .slice(0, 2).forEach(e => { e.click(); n++; });
  const v = [...document.querySelectorAll('video')].find(v => !v.paused);
  // Siaran yang belum pernah mulai diputar lagi; sesudah pernah jalan, jeda dari pengguna dibiarkan
  if (v && v.currentTime > 0) window.__ahMulai = 1;
  if (!v && !window.__ahMulai) [...document.querySelectorAll('video')].filter(v => v.clientWidth > 100).slice(0, 1).forEach(v => v.play().catch(() => {}));
  return 'diubah=' + n + ' main=' + (v ? (v.muted ? 'bisu' : 'bersuara') : 'tidak');
})()"""
        /** Cari video terbesar, nyalakan suara, putar, lalu jadikan layar penuh. Hasil: penuh / main / tunggu / tanpa-video. */
        const val CHROME_HOME = "https://www.google.com"
        const val TV_JS = """(() => {
  const vs = [...document.querySelectorAll('video')].filter(v => v.clientWidth > 100);
  if (!vs.length) {
    if (window.__ahPindah) return 'pindah';
    const buka = (u, h) => { window.__ahPindah = 1; location.href = u; return h; };
    // Kanal YouTube resmi stasiun (tvOne, Kompas TV, Metro TV): siaran 24 jamnya, atau siaran teratas bila namanya berubah
    if (/(^|\.)youtube\.com$/.test(location.host) && /\/streams$/.test(location.pathname)) {
      const s = [...document.querySelectorAll('a[href*="/watch?v="]')].filter(a => (a.title || a.textContent).trim());
      const a = s.find(a => /24\s*jam/i.test(a.title || a.textContent)) || (BINGKAI ? s[0] : null);
      return a ? buka('https://www.youtube.com/watch?v=' + a.href.match(/[?&]v=([\w-]{11})/)[1], 'youtube') : 'tunggu';
    }
    // Siaran di dalam bingkai (Trans7, CNN, Metro TV): buka pemutar resminya langsung supaya bisa layar penuh
    const f = [...document.querySelectorAll('iframe')].filter(f => f.clientWidth > 300 && f.clientHeight > 150 && /^https:/.test(f.src) && !/doubleclick|googlesyndication|googleads|adservice/.test(f.src))
      .sort((a, b) => b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight)[0];
    if (!f || !BINGKAI) return 'tanpa-video';
    const yt = f.src.match(/youtube(?:-nocookie)?\.com\/embed\/([\w-]{11})/);
    return buka(yt ? 'https://www.youtube.com/watch?v=' + yt[1] : f.src, 'bingkai');
  }
  const v = vs.sort((a, b) => b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight)[0];
  v.muted = false; v.volume = 1;
  if (v.paused) v.play().catch(() => {});
  if (document.fullscreenElement) return 'penuh';
  // Wadah pemutar ikut penuh layar supaya iklan pembuka dan tombol "Lewati" tetap terlihat
  const box = v.parentElement && v.parentElement.clientWidth <= v.clientWidth * 1.3 ? v.parentElement : v;
  box.requestFullscreen().catch(() => {});
  return 'main';
})()"""

        private const val CHROME_SHIM = """
            (function(){ try {
              if (!window.chrome) {
                Object.defineProperty(window, 'chrome', { value: {
                  app: { isInstalled: false, InstallState: {}, RunningState: {} },
                  runtime: {}, loadTimes: function(){ return {}; }, csi: function(){ return {}; }
                }, configurable: true, writable: true });
              }
            } catch (e) {} })();
        """

        /** Video yang berhenti sendiri (tanpa diketuk/ditekan) dilanjutkan lagi, maksimal 6x per menit. */
        private const val PLAY_GUARD = """
            (function(){ try {
              if (window.__ahGuard) return; window.__ahGuard = 1;
              var B = window.AutoHubMedia, lastInput = 0, resumes = [];
              function log(m){ try { B && B.log(location.host + ' ' + m); } catch(e){} }
              ['pointerdown','touchstart','mousedown','keydown','click'].forEach(function(t){
                window.addEventListener(t, function(){ lastInput = Date.now(); window.__ahDiam = 0; }, true);
              });
              document.addEventListener('visibilitychange', function(){ log('visibility=' + document.visibilityState); }, true);
              document.addEventListener('playing', function(e){
                if (window.__ahDiam) { e.target.pause(); return; }
                if (e.target && !e.target.muted) { try { B && B.playing(); } catch(x){} }
              }, true);
              document.addEventListener('pause', function(e){
                var v = e.target; if (!v || v.ended) return;
                var user = Date.now() - lastInput < 1500;
                log('pause t=' + (v.currentTime||0).toFixed(1) + ' user=' + user + ' hidden=' + document.hidden);
                if (user || window.__ahDiam) return;
                var now = Date.now(); resumes = resumes.filter(function(x){ return now - x < 60000; });
                if (resumes.length >= 6) { log('berhenti terus, tidak dilanjutkan lagi'); return; }
                resumes.push(now);
                setTimeout(function(){ if (Date.now() - (window.__ahHilang || 0) < 2500) { log('suara dipakai aplikasi lain, tidak dilanjutkan'); return; } if (v.paused && !v.ended && !window.__ahDiam) v.play().then(function(){ log('dilanjutkan'); }, function(x){ log('gagal lanjut ' + x); }); }, 300);
              }, true);
              document.addEventListener('error', function(e){
                var v = e.target; if (v && v.error) log('error video ' + v.error.code + ' ' + (v.error.message||''));
              }, true);
            } catch (e) {} })();
        """
    }

    fun destroy() {
        HomeTheme.prefs(context).unregisterOnSharedPreferenceChangeListener(pantauTema)
        removeCallbacks(gambarUlang)
        if (diMobil === this) diMobil = null
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
        gecko?.close()
        gecko = null
        clearPanels()
        exitFullscreen()
        web?.let { content.removeView(it); it.destroy() }
        web = null
        CookieManager.getInstance().flush()
    }


}
