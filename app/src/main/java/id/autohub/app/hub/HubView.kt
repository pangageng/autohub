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
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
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
import id.autohub.app.gecko.GeckoBrowser
import id.autohub.app.mirror.ChromeLauncher
import id.autohub.app.linux.ChromePanel
import id.autohub.app.music.MusicControl
import id.autohub.app.music.MusicLibrary
import id.autohub.app.music.MusicPanel
import id.autohub.app.music.Resume
import id.autohub.app.linux.LinuxSession
import androidx.webkit.WebViewFeature

/**
 * Tampilan utama AutoHub. Dipakai sama persis di layar mobil (lewat Presentation)
 * dan di ponsel (PhoneHubActivity), jadi apa yang dicoba di ponsel = yang tampil di mobil.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class HubView(context: Context, private val inCar: Boolean) : FrameLayout(context) {

    private val prefs = context.getSharedPreferences("hub", Context.MODE_PRIVATE)
    private val topBar = LinearLayout(context)
    private val content = FrameLayout(context)
    private val addressText = TextView(context)
    private val keyboard = HubKeyboard(context) { onKeyboard(it) }
    private val fullscreenBox = FrameLayout(context)
    private val drivingOverlay = LinearLayout(context)
    private val drivingTitle = TextView(context)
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

    /** Diisi oleh layar mobil: buka alamat di Chrome asli lalu tampilkan lewat mirroring. */
    var onChromeRequest: ((String) -> Unit)? = null

    /** Netflix lewat Chrome komputer (Linux) di dalam AutoHub, cara yang sama dengan Velvet. */
    private fun openNetflix() = showChrome("https://www.netflix.com/browse")

    // ---------------- Chrome komputer (Linux) ----------------

    private val chromePanel get() = panels.lastOrNull() as? ChromePanel

    fun showChrome(url: String) {
        val existing = panels.firstOrNull { it is ChromePanel }
        if (existing != null && LinuxSession.running) {
            // Bawa panel yang sudah ada ke depan
            panels.remove(existing); content.removeView(existing)
        } else if (existing != null) {
            panels.remove(existing); content.removeView(existing)
            (existing as ChromePanel).release()
        }
        val panel = (existing as? ChromePanel)?.takeIf { LinuxSession.running }
            ?: ChromePanel(context, url, onExit = { goBack() }, onKeyboard = { toggleKeyboard() },
                onFullscreen = { setImmersive(it) })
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

    // ---------------- Tambah Aplikasi ----------------

    private var appsPanel: AppsPanel? = null
    private var addingApp = false

    private fun openApps() {
        val p = AppsPanel(context, onAddTyped = {
            addingApp = true; startAddressEdit(); notice("Ketik alamat situs (mis. vidio.com), lalu Enter")
        }, onChanged = {})
        appsPanel = p
        showPanel(p)
    }

    private fun openWebApp(a: WebApp) {
        if (a.chrome) openChannel(a.url) else open(a.url, desktop = null)
    }

    /** TV: buka siaran lalu langsung tampilkan videonya penuh layar (tanpa halaman web di sekitarnya). */
    fun playTv(url: String) {
        openChannel(url)
        val token = Any()
        tvToken = token
        var tries = 0
        val step = object : Runnable {
            override fun run() {
                if (tvToken !== token || chromePanel == null) return
                tries++
                LinuxSession.evaluate(TV_JS) { r ->
                    post {
                        Log.i("AutoHub", "TV coba #$tries: $r")
                        if (r == "penuh") { chromePanel?.setFull(true); tvToken = null }
                        else if (tries < 25) postDelayed(this, 3000)
                        else notice("Siaran belum bisa diputar otomatis. Ketuk videonya, atau masuk akun di situs itu dulu.")
                    }
                }
            }
        }
        postDelayed(step, 4000)
    }
    private var tvToken: Any? = null

    private fun openChannel(url: String) {
        val running = LinuxSession.running
        showChrome(url)
        if (running) LinuxSession.navigate(url)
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
        buildDrivingOverlay()
        addView(drivingOverlay, LayoutParams(-1, -1))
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
        val tiles = listOf(
            Tile("▶  YouTube", 0xFFCC2B2B.toInt()) { openChannel("https://www.youtube.com") },
            Tile("N  Netflix", 0xFF8E0E14.toInt()) { openNetflix() },
            Tile("📺  TV", 0xFF7A3B1F.toInt()) { openTv() },
            Tile("🎤  Karaoke", 0xFF8A2D6B.toInt()) { openChannel("https://www.youtube.com/results?search_query=karaoke+lirik") },
            Tile("🎵  Musik", 0xFF2F4F6B.toInt()) { openMusic() },
            Tile("🖼  Galeri", 0xFF5B2F6B.toInt()) { openGallery() },
            Tile("🌐  Chrome", 0xFF1F5FA8.toInt()) { showChrome("https://www.google.com") },
            Tile("📱  Mirroring", 0xFF2F7A5B.toInt()) { onMirrorRequest?.invoke() ?: notice("Mirroring hanya tersedia di layar mobil") },
            Tile("📁  File", 0xFF6B5B2F.toInt()) { openFolder(MediaQueries.storageRoot) },
        ) + WebApps.load(context).map { a -> Tile("⭐  ${a.name}", 0xFF35506B.toInt()) { openWebApp(a) } } +
            Tile("➕  Tambah Aplikasi", 0xFF2B3440.toInt()) { openApps() }
        val grid = GridLayout(context).apply {
            columnCount = 4
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        tiles.forEach { t ->
            grid.addView(TextView(context).apply {
                text = t.label
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(t.color) }
                setOnClickListener { t.action() }
            }, GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply { width = 0; height = dp(96); setMargins(dp(8), dp(8), dp(8), dp(8)) })
        }
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        box.addView(grid)
        Resume.title(context)?.let { t ->
            box.addView(TextView(context).apply {
                text = "▶  Lanjutkan musik: $t"; textSize = 17f; setTextColor(Color.WHITE)
                setPadding(dp(18), dp(12), dp(18), dp(12))
                background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0xFF2D6BE0.toInt()) }
                setOnClickListener { MusicControl.playId(context, MusicLibrary.RESUME); openMusic() }
            }, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(20), 0, dp(20), dp(8)) })
        }
        val recent = history()
        if (recent.isNotEmpty()) {
            box.addView(TextView(context).apply {
                text = "Terakhir dibuka"; textSize = 16f; setTextColor(Color.LTGRAY)
                setPadding(dp(20), dp(4), dp(20), dp(4))
            })
            val chips = LinearLayout(context).apply { setPadding(dp(14), 0, dp(14), 0) }
            recent.take(12).forEach { url ->
                chips.addView(TextView(context).apply {
                    text = Uri.parse(url).host?.removePrefix("www.") ?: url
                    textSize = 15f; setTextColor(Color.WHITE)
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xFF2B3440.toInt()) }
                    setOnClickListener { open(url, desktop = null) }
                }, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(6), 0, dp(6), 0) })
            }
            box.addView(HorizontalScrollView(context).apply { addView(chips) })
        }
        home = ScrollView(context).apply { addView(box) }
        content.addView(home, LayoutParams(-1, -1))
    }

    // ---------------- File, Galeri, Media ----------------

    private fun showPanel(v: View) {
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
    }

    private fun popPanel(): Boolean {
        val top = panels.removeLastOrNull() ?: return false
        if (top is PlayerPanel) top.release()
        if (top is ViewerPanel) top.release()
        if (top is MusicPanel) top.release()
        if (top is ChromePanel) { top.release(); setChromeMode(false); setImmersive(false) }
        content.removeView(top)
        val prev = panels.lastOrNull()
        if (prev != null) prev.visibility = VISIBLE else showHome()
        return true
    }

    private fun clearPanels() {
        while (panels.isNotEmpty()) {
            val top = panels.removeAt(panels.size - 1)
            if (top is PlayerPanel) top.release()
            if (top is ViewerPanel) top.release()
            if (top is MusicPanel) top.release()
            if (top is ChromePanel) { top.release(); setChromeMode(false); setImmersive(false) }
            content.removeView(top)
        }
    }

    private fun hasMediaPermission(): Boolean {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES
            else android.Manifest.permission.READ_EXTERNAL_STORAGE
        val pm = android.content.pm.PackageManager.PERMISSION_GRANTED
        val ok = context.checkSelfPermission(perm) == pm
        if (ok && android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO) != pm)
            notice("Video belum diizinkan. Buka AutoHub di ponsel lalu izinkan akses video.")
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

    private fun openEntry(e: Entry, group: List<Entry>?) {
        val list = group ?: currentFolderItems
        when (e.kind) {
            Entry.Kind.FOLDER -> e.file?.let { openFolder(it) }
            Entry.Kind.IMAGE -> {
                val images = list.filter { it.kind == Entry.Kind.IMAGE }
                showPanel(PhotoPanel(context, images, images.indexOf(e).coerceAtLeast(0)))
            }
            Entry.Kind.VIDEO, Entry.Kind.AUDIO -> {
                val media = list.filter { it.kind == Entry.Kind.VIDEO || it.kind == Entry.Kind.AUDIO }
                val p = PlayerPanel(context)
                showPanel(p)
                p.play(media, media.indexOf(e).coerceAtLeast(0))
            }
            Entry.Kind.OTHER -> notice("Jenis file ini belum bisa dibuka di AutoHub")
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
    fun openNamed(name: String) = when (name) {
        "apps" -> openApps()
        "music" -> openMusic()
        "tv" -> openTv()
        "gallery" -> openGallery()
        else -> {}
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

    /** Pesan singkat di dalam tampilan (Toast tidak tampil di layar mobil). */
    fun notice(msg: String) {
        if (noticeView.parent == null) addView(noticeView, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(24) })
        noticeView.text = msg
        noticeView.visibility = VISIBLE
        noticeView.bringToFront()
        removeCallbacks(hideNotice)
        postDelayed(hideNotice, 2500)
    }

    // ---------------- browser ----------------

    /** desktop: true/false memaksa mode, null = pakai pilihan pengguna. */
    fun open(url: String, desktop: Boolean?) {
        hideGecko()
        clearPanels()
        val w = ensureWeb()
        if (desktop != null && desktop != desktopMode) setDesktop(desktop, reload = false)
        home?.let { content.removeView(it) }
        home = null
        w.visibility = VISIBLE
        w.onResume()
        w.loadUrl(url)
        addressText.text = url
    }

    private fun ensureWeb(): WebView {
        web?.let { return it }
        val w = WebView(context)
        configure(w)
        content.addView(w, 0, LayoutParams(-1, -1))
        web = w
        return w
    }

    private fun configure(w: WebView) {
        w.setLayerType(View.LAYER_TYPE_HARDWARE, null)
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
                if (!editingAddress) addressText.text = url
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (!editingAddress) addressText.text = url
                remember(url)
                CookieManager.getInstance().flush()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Anti-crash: mesin browser mati -> buat ulang, aplikasi tetap hidup
                Log.w("AutoHub", "Renderer mati, crash=${detail.didCrash()}")
                val last = view.url
                content.removeView(view)
                view.destroy()
                web = null
                if (last != null) open(last, desktop = null) else showHome()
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

    // ---------------- keyboard ----------------

    private fun startAddressEdit() {
        editingAddress = true
        addressDraft = StringBuilder()
        addressText.text = "▌"
        keyboard.visibility = VISIBLE
    }

    private fun toggleKeyboard() {
        if (keyboard.visibility == VISIBLE) hideKeyboard()
        else { editingAddress = false; keyboard.visibility = VISIBLE }
    }

    private fun hideKeyboard() {
        keyboard.visibility = GONE
        addingTv = false
        addingApp = false
        if (editingAddress) {
            editingAddress = false
            addressText.text = web?.url ?: "Cari atau ketik alamat"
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
                    hideKeyboard()
                    if (tv) { tvPanel?.add(q); return }
                    if (app) { appsPanel?.add(q); return }
                    if (q.isNotEmpty()) open(toUrl(q), desktop = null)
                    return
                }
                else -> {}
            }
            addressText.text = "$addressDraft▌"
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
        if (!immersive) setPadding(l, t, r, b)
    }

    fun setImmersive(on: Boolean) {
        immersive = on
        if (on) setPadding(0, 0, 0, 0) else setPadding(area[0], area[1], area[2], area[3])
    }

    // ---------------- Mode Pengemudi (mobil berjalan) ----------------
    // Seperti aplikasi musik di Android Auto: gambar video, halaman web, mirroring dan keyboard ditutup,
    // tetapi suara yang sedang diputar tetap bisa dikendalikan dengan tombol besar.

    private val drivingSub = TextView(context)
    private val drivingPrev = TextView(context)
    private val drivingPlay = TextView(context)
    private val drivingNext = TextView(context)
    private val drivingChips = LinearLayout(context)
    private var chromeSource = false
    private val drivingTick = object : Runnable {
        override fun run() {
            if (!driving) return
            refreshDriving()
            postDelayed(this, 2000)
        }
    }

    private fun buildDrivingOverlay() {
        drivingOverlay.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF0B0E12.toInt())
            visibility = GONE
            isClickable = true
            addView(TextView(context).apply {
                text = "🚗  Mobil berjalan: gambar disembunyikan, suara tetap bisa diatur"
                textSize = 17f; gravity = Gravity.CENTER; setTextColor(Color.GRAY)
            })
            drivingTitle.apply { textSize = 24f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(dp(16), dp(16), dp(16), 0); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
            addView(drivingTitle)
            drivingSub.apply { textSize = 17f; gravity = Gravity.CENTER; setTextColor(Color.LTGRAY); setPadding(dp(16), dp(4), dp(16), dp(12)); maxLines = 1 }
            addView(drivingSub)
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
            fun style(v: TextView, size: Float, click: () -> Unit) = v.apply {
                textSize = size; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                background = GradientDrawable().apply { cornerRadius = dp(48).toFloat(); setColor(0xFF24313D.toInt()) }
                setOnClickListener { click(); postDelayed({ refreshDriving() }, 400) }
            }
            row.addView(style(drivingPrev, 30f) { drivingAction("prev") }, LinearLayout.LayoutParams(dp(130), dp(96)).apply { setMargins(dp(12), 0, dp(12), 0) })
            row.addView(style(drivingPlay, 40f) { drivingAction("play") }, LinearLayout.LayoutParams(dp(150), dp(96)).apply { setMargins(dp(12), 0, dp(12), 0) })
            row.addView(style(drivingNext, 30f) { drivingAction("next") }, LinearLayout.LayoutParams(dp(130), dp(96)).apply { setMargins(dp(12), 0, dp(12), 0) })
            addView(row)
            drivingChips.gravity = Gravity.CENTER
            drivingChips.setPadding(0, dp(18), 0, 0)
            addView(drivingChips)
            addView(TextView(context).apply {
                text = "Penumpang tetap bisa menonton: buka AutoHub di HP → Mode Penumpang. Suaranya lewat speaker mobil."
                textSize = 14f; gravity = Gravity.CENTER; setTextColor(Color.GRAY); setPadding(dp(16), dp(16), dp(16), 0)
            })
        }
    }

    fun setDriving(moving: Boolean) {
        if (!inCar || moving == driving) return
        driving = moving
        drivingOverlay.visibility = if (moving) VISIBLE else GONE
        removeCallbacks(drivingTick)
        if (moving) {
            keyboard.visibility = GONE
            buildDrivingChips()
            post(drivingTick)
        }
        Log.i("AutoHub", "mode berkendara: ${if (moving) "jalan" else "parkir"}")
    }

    /** Sumber suara yang dikendalikan: musik AutoHub bila sedang main, selain itu video di Chrome komputer. */
    private fun refreshDriving() {
        val music = MusicControl.current()
        chromeSource = LinuxSession.running && music?.isPlaying != true
        if (chromeSource) {
            drivingPrev.text = "⏪ 10"; drivingNext.text = "10 ⏩"
            LinuxSession.evaluate(DRIVE_STATE_JS) { r ->
                post {
                    val parts = (r ?: "").split("\u0001")
                    drivingTitle.text = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Chrome"
                    drivingPlay.text = if (parts.getOrNull(0) == "main") "⏸" else "▶"
                    drivingSub.text = if (parts.getOrNull(0) == "tanpa-video") "Tidak ada video yang diputar" else "Suara dari Chrome"
                }
            }
        } else {
            drivingPrev.text = "⏮"; drivingNext.text = "⏭"
            val m = music?.currentMediaItem?.mediaMetadata
            drivingTitle.text = m?.title ?: (Resume.title(context)?.let { "Lanjutkan: $it" } ?: "Musik")
            drivingSub.text = m?.artist?.takeIf { it.isNotBlank() }?.toString() ?: "Musik AutoHub"
            drivingPlay.text = if (music?.isPlaying == true) "⏸" else "▶"
        }
    }

    private fun drivingAction(a: String) {
        if (chromeSource) {
            LinuxSession.evaluate(when (a) {
                "play" -> DRIVE_TOGGLE_JS
                "prev" -> DRIVE_SEEK_JS.replace("STEP", "-10")
                else -> DRIVE_SEEK_JS.replace("STEP", "10")
            }) { r -> Log.i("AutoHub", "kendali Chrome $a: $r") }
            return
        }
        MusicControl.with(context) { c ->
            when (a) {
                "play" -> if (c.isPlaying) c.pause() else if (c.mediaItemCount == 0) MusicControl.playId(context, MusicLibrary.RESUME) else c.play()
                "prev" -> c.seekToPrevious()
                else -> c.seekToNext()
            }
        }
    }

    /** Pilihan singkat (paling banyak 4) supaya tidak perlu menggulir daftar saat berkendara. */
    private fun buildDrivingChips() {
        drivingChips.removeAllViews()
        val ctx = context.applicationContext
        Thread {
            val chips = ArrayList<Pair<String, String>>() // judul ke induk pustaka
            try {
                if (MusicLibrary.children(ctx, MusicLibrary.FAV).isNotEmpty()) chips += "★ Favorit" to MusicLibrary.FAV
                if (MusicLibrary.children(ctx, MusicLibrary.ALL).isNotEmpty()) chips += "🔀 Acak semua lagu" to MusicLibrary.ALL
                MusicLibrary.children(ctx, MusicLibrary.PLAYLISTS).take(2).forEach { chips += "📃 ${it.mediaMetadata.title}" to it.mediaId }
            } catch (_: Throwable) {}
            post {
                chips.take(4).forEach { (label, parent) ->
                    drivingChips.addView(TextView(context).apply {
                        text = label; textSize = 18f; setTextColor(Color.WHITE); maxLines = 1
                        setPadding(dp(18), dp(14), dp(18), dp(14))
                        background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(0xFF2B3440.toInt()) }
                        setOnClickListener { playParent(parent, shuffle = parent == MusicLibrary.ALL) }
                    }, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(8), 0, dp(8), 0) })
                }
            }
        }.start()
    }

    private fun playParent(parent: String, shuffle: Boolean) {
        val ctx = context.applicationContext
        Thread {
            val items = try { MusicLibrary.children(ctx, parent) } catch (_: Throwable) { emptyList() }
            if (items.isEmpty()) return@Thread
            val first = if (shuffle) items.random() else items.first()
            post {
                if (chromeSource) LinuxSession.evaluate(DRIVE_PAUSE_JS) { }
                MusicControl.with(context) { c -> c.shuffleModeEnabled = shuffle; MusicControl.playId(context, first.mediaId) }
                postDelayed({ refreshDriving() }, 600)
            }
        }.start()
    }

    /** Dipakai uji otomatis: tekan tombol putar/jeda layar berkendara. */
    fun drivingPressForTest(a: String) { refreshDriving(); postDelayed({ drivingAction(a) }, 800) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------------- suara ----------------

    private val audio = context.getSystemService(android.media.AudioManager::class.java)
    private var focus: android.media.AudioFocusRequest? = null

    /** Dipanggil dari halaman web lewat PLAY_GUARD. */
    private inner class MediaBridge {
        @android.webkit.JavascriptInterface
        fun playing() = post { holdAudioFocus() }

        @android.webkit.JavascriptInterface
        fun log(msg: String) { Log.i("AutoHub", "media: $msg") }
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
                if (change == android.media.AudioManager.AUDIOFOCUS_LOSS) focus = null
            }.build()
        val r = audio.requestAudioFocus(req)
        Log.i("AutoHub", "media: minta fokus suara hasil=$r")
        if (r == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = req
    }

    companion object {
        private const val DRIVE_VIDEO = "[...document.querySelectorAll('video')].filter(v => v.clientWidth > 100).sort((a, b) => b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight)[0]"
        const val DRIVE_STATE_JS = "(() => { const v = $DRIVE_VIDEO; return (v ? (v.paused ? 'jeda' : 'main') : 'tanpa-video') + '\\u0001' + document.title; })()"
        const val DRIVE_TOGGLE_JS = "(() => { const v = $DRIVE_VIDEO; if (!v) return 'tanpa-video'; if (v.paused) { v.play(); return 'main'; } v.pause(); return 'jeda'; })()"
        const val DRIVE_PAUSE_JS = "(() => { const v = $DRIVE_VIDEO; if (v) v.pause(); return 'jeda'; })()"
        const val DRIVE_SEEK_JS = "(() => { const v = $DRIVE_VIDEO; if (!v) return 'tanpa-video'; v.currentTime = Math.max(0, v.currentTime + (STEP)); return 'ok ' + Math.round(v.currentTime); })()"
        /** Cari video terbesar, nyalakan suara, putar, lalu jadikan layar penuh. Hasil: penuh / main / tunggu / tanpa-video. */
        const val TV_JS = """(() => {
  const vs = [...document.querySelectorAll('video')].filter(v => v.clientWidth > 100);
  if (!vs.length) return 'tanpa-video';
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
                window.addEventListener(t, function(){ lastInput = Date.now(); }, true);
              });
              document.addEventListener('visibilitychange', function(){ log('visibility=' + document.visibilityState); }, true);
              document.addEventListener('playing', function(e){
                if (e.target && !e.target.muted) { try { B && B.playing(); } catch(x){} }
              }, true);
              document.addEventListener('pause', function(e){
                var v = e.target; if (!v || v.ended) return;
                var user = Date.now() - lastInput < 1500;
                log('pause t=' + (v.currentTime||0).toFixed(1) + ' user=' + user + ' hidden=' + document.hidden);
                if (user) return;
                var now = Date.now(); resumes = resumes.filter(function(x){ return now - x < 60000; });
                if (resumes.length >= 6) { log('berhenti terus, tidak dilanjutkan lagi'); return; }
                resumes.push(now);
                setTimeout(function(){ if (v.paused && !v.ended) v.play().then(function(){ log('dilanjutkan'); }, function(x){ log('gagal lanjut ' + x); }); }, 300);
              }, true);
              document.addEventListener('error', function(e){
                var v = e.target; if (v && v.error) log('error video ' + v.error.code + ' ' + (v.error.message||''));
              }, true);
            } catch (e) {} })();
        """
    }

    fun destroy() {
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
