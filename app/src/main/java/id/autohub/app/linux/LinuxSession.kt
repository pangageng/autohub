package id.autohub.app.linux

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.io.File
import java.io.OutputStreamWriter

/**
 * Satu sesi Chrome Linux untuk seluruh aplikasi (dipakai bersama layar mobil dan ponsel).
 * Isi sesi: Xvfb (layar), PulseAudio (suara), Chrome, plus jalur sentuhan (xdotool) dan suara ke Android.
 */
object LinuxSession {
    private const val TAG = "AutoHubLinux"
    private var main: Process? = null
    private var input: Process? = null
    private var inputWriter: OutputStreamWriter? = null
    private var audio: Process? = null
    private var track: AudioTrack? = null
    @Volatile var width = 0; private set
    private var appCtx: Context? = null
    private var focusReq: android.media.AudioFocusRequest? = null

    // Suara sudah diserahkan ke aplikasi lain (mis. Spotify). Sisa suara video yang sedang dijeda tidak boleh langsung
    // merebutnya kembali; baru boleh setelah sempat hening, atau setelah pengguna menyentuh halaman.
    @Volatile private var diserahkan = false
    @Volatile private var keras = 0L
    private fun jedaMedia() = evaluate("document.querySelectorAll('video,audio').forEach(v => v.pause())") {}

    // Fokus suara: saat telepon atau suara navigasi, suara Chrome mengecil/diam lalu kembali sendiri.
    // Saat aplikasi musik lain mulai main, video Chrome dijeda.
    private fun requestFocus() {
        val ctx = appCtx ?: return
        val am = ctx.getSystemService(android.media.AudioManager::class.java) ?: return
        val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { f ->
                val t = track
                when (f) {
                    android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> t?.setVolume(0.25f)
                    android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> t?.setVolume(0f)
                    android.media.AudioManager.AUDIOFOCUS_GAIN -> t?.setVolume(1f)
                    android.media.AudioManager.AUDIOFOCUS_LOSS -> {
                        diserahkan = true
                        t?.setVolume(0f)
                        jedaMedia()
                        releaseFocus()
                    }
                }
                Log.i(TAG, "fokus suara: $f")
            }.build()
        if (am.requestAudioFocus(req) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { focusReq = req; track?.setVolume(1f) }
    }

    private fun releaseFocus() {
        val req = focusReq ?: return
        focusReq = null
        try { appCtx?.getSystemService(android.media.AudioManager::class.java)?.abandonAudioFocusRequest(req) } catch (_: Throwable) {}
    }
    @Volatile var height = 0; private set
    @Volatile var ready = false; private set
    var onStatus: ((String) -> Unit)? = null

    val running get() = main?.isAlive == true

    // ---- Hemat daya: Chrome komputer berat. Dulu ia terus berjalan di latar belakang setelah panel ditutup
    // (bahkan setelah Android Auto lepas) sehingga HP panas dan boros. Sekarang dihentikan bila tidak ada
    // panel Chrome yang terbuka dan tidak ada suara selama 2 menit. Login tetap tersimpan di profil.
    @Volatile private var users = 0
    @Volatile private var lastUseAt = 0L
    @Volatile var lastSoundAt = 0L; private set
    private val idleHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val idleCheck = object : Runnable {
        override fun run() {
            if (!running || users > 0) return
            val now = System.currentTimeMillis()
            if (now - lastUseAt > IDLE_MS && now - lastSoundAt > IDLE_MS) {
                Log.i(TAG, "Chrome komputer dihentikan: tidak dipakai ${IDLE_MS / 1000} detik")
                Thread { stop() }.start()
            } else idleHandler.postDelayed(this, 20_000)
        }
    }

    /** Dipanggil saat panel Chrome tampil. */
    fun attach() { users++; idleHandler.removeCallbacks(idleCheck) }

    /** Dipanggil saat panel Chrome ditutup. */
    fun detach() {
        users = maxOf(0, users - 1)
        lastUseAt = System.currentTimeMillis()
        // Chrome TIDAK dimatikan otomatis lagi: menyalakan ulang Chrome di HP butuh waktu lama dan membuat
        // AutoHub terasa lemot (keluhan 0.1.59). Sama seperti 0.1.41, Chrome tetap siap di latar belakang.
    }
    private const val IDLE_MS = 120_000L

    fun frameFile(ctx: Context) = File(LinuxRuntime(ctx).tmp, "fb/Xvfb_screen0")

    /** Mulai sesi (bila belum) lalu buka alamat. Panggil dari thread latar. */
    @Synchronized
    fun open(ctx: Context, url: String, w: Int, h: Int) {
        val rt = LinuxRuntime(ctx.applicationContext)
        // Sesi sudah jalan: tampilkan apa adanya. Jangan buka tab baru (Netflix menolak banyak tab: M7020)
        appCtx = ctx.applicationContext
        // Sesi jalan dengan arah layar lain (mobil mendatar <-> HP tegak): mulai ulang dengan ukuran baru.
        // Chrome ditutup rapi dulu, jadi login tetap tersimpan.
        if (running && (w > h) != (width > height)) { Log.i(TAG, "arah layar berubah, Chrome dimulai ulang ${width}x$height -> ${w}x$h"); stop() }
        if (running) return
        ready = false
        width = w; height = h
        rt.prepareFiles()
        writePulseConfig(rt)
        markCleanExit(rt)
        File(rt.tmp, "fb").mkdirs()
        File(rt.tmp, "fb/Xvfb_screen0").delete()
        File(rt.tmp, "xdg").mkdirs()
        // Jembatan kendali Chrome (sentuhan asli, navigasi) lewat pipa, bukan port jaringan
        File(rt.rootfs, "root/.autohub").mkdirs()
        ctx.assets.open("cdp_relay.py").use { i -> File(rt.rootfs, "root/.autohub/cdp_relay.py").outputStream().use { i.copyTo(it) } }
        val script = """
            export DISPLAY=:1 PULSE_SERVER=unix:/tmp/pulse.sock XDG_RUNTIME_DIR=/tmp/xdg
            rm -f /tmp/.X1-lock /tmp/.X11-unix/X1 /tmp/pulse.sock
            Xvfb :1 -screen 0 ${w}x${h}x24 -fbdir /tmp/fb -nolisten tcp -ac -nocursor &
            for i in $(seq 1 20); do [ -e /tmp/.X11-unix/X1 ] && break; sleep 0.5; done
            pulseaudio --daemonize=no --exit-idle-time=-1 -n --disable-shm=yes --log-level=error \
              --load="module-native-protocol-unix socket=/tmp/pulse.sock auth-anonymous=1" \
              --load="module-null-sink sink_name=out rate=48000 channels=2" \
              --load="module-always-sink" &
            for i in $(seq 1 20); do pactl info >/dev/null 2>&1 && break; sleep 0.5; done
            pactl set-default-sink out || true
            echo "SESI SIAP"
            exec python3 -u /root/.autohub/cdp_relay.py ${LinuxRuntime.CHROME_FLAGS} --touch-events=enabled \
                --window-size=$w,$h --window-position=0,0 --user-data-dir=/root/chrome-profile ${quote(url)}
        """.trimIndent()
        val p = rt.start(script)
        main = p
        cdpOut = OutputStreamWriter(p.outputStream)
        Thread {
            try {
                p.inputStream.bufferedReader().forEachLine { line ->
                    when {
                        line.startsWith("{") -> onCdp(line)
                        line.contains("SESI SIAP") -> { ready = true; onStatus?.invoke("Chrome dimulai…") }
                        line.contains("CDP SIAP") -> Thread { Thread.sleep(1500); attachPage() }.start()
                        line.contains("CONSOLE") || !line.contains(":INFO:") -> Log.i(TAG, "[chrome] $line")
                    }
                }
            } catch (_: Throwable) {}
            Log.i(TAG, "sesi Chrome berhenti")
            ready = false; pageSession = null
        }.start()
        startInput(rt)
        startAudio(rt)
    }

    // ---------------- kendali Chrome (DevTools lewat pipa) ----------------

    private var cdpOut: OutputStreamWriter? = null
    private val cdpQueue = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val nextId = java.util.concurrent.atomic.AtomicInteger(1)
    private val pending = java.util.concurrent.ConcurrentHashMap<Int, (org.json.JSONObject?) -> Unit>()
    @Volatile private var pageSession: String? = null
    @Volatile private var pageTarget: String? = null

    private fun cdp(method: String, params: org.json.JSONObject = org.json.JSONObject(), session: String? = null,
                    cb: ((org.json.JSONObject?) -> Unit)? = null) {
        val w = cdpOut ?: return
        val id = nextId.getAndIncrement()
        if (cb != null) pending[id] = cb
        val msg = org.json.JSONObject().put("id", id).put("method", method).put("params", params)
        if (session != null) msg.put("sessionId", session)
        cdpQueue.execute { try { w.write(msg.toString() + "\n"); w.flush() } catch (t: Throwable) { Log.w(TAG, "cdp: $t") } }
    }

    private fun onCdp(line: String) {
        try {
            val j = org.json.JSONObject(line)
            if (j.has("id")) {
                pending.remove(j.getInt("id"))?.invoke(j.optJSONObject("result"))
                j.optJSONObject("error")?.let { Log.w(TAG, "cdp galat: $it") }
            } else when (j.optString("method")) {
                "Target.targetCreated", "Target.targetDestroyed" -> attachPage()
            }
        } catch (_: Throwable) {}
    }

    /** Sambungkan ke tab yang tampil, lalu aktifkan sentuhan seperti layar HP. */
    private fun attachPage() {
        cdp("Target.setDiscoverTargets", org.json.JSONObject().put("discover", true))
        cdp("Target.getTargets") { r ->
            val infos = r?.optJSONArray("targetInfos") ?: return@cdp
            var target: String? = null
            for (i in 0 until infos.length()) {
                val t = infos.getJSONObject(i)
                if (t.optString("type") == "page") { target = t.getString("targetId"); break }
            }
            if (target == null || target == pageTarget) return@cdp
            cdp("Target.attachToTarget", org.json.JSONObject().put("targetId", target).put("flatten", true)) { a ->
                val sid = a?.optString("sessionId") ?: return@cdp
                pageTarget = target; pageSession = sid
                cdp("Emulation.setTouchEmulationEnabled", org.json.JSONObject().put("enabled", true).put("maxTouchPoints", 5), sid)
                Log.i(TAG, "CDP tersambung ke tab $target")
            }
        }
    }

    // Anti-macet sentuhan: paling banyak satu geseran yang sedang diproses Chrome. Geseran yang datang
    // saat Chrome masih sibuk tidak diantrekan, hanya posisi terakhir yang dikirim. Tanpa ini, halaman berat
    // membuat antrean menumpuk dan sentuhan terasa membeku.
    private val touchLock = Any()
    private var moveInFlight = false
    private var moveSentAt = 0L
    private var pendingMove: IntArray? = null

    /** Sentuhan asli: type = touchStart / touchMove / touchEnd. */
    fun touch(type: String, x: Int, y: Int) {
        diserahkan = false
        val sid = pageSession ?: run { if (type == "touchEnd") tap(x, y); return }
        if (type == "touchMove") {
            synchronized(touchLock) {
                // Jawaban yang tak kunjung datang (mis. tab berganti) tidak boleh mengunci geseran
                if (moveInFlight && android.os.SystemClock.uptimeMillis() - moveSentAt < 400) { pendingMove = intArrayOf(x, y); return }
                moveInFlight = true; moveSentAt = android.os.SystemClock.uptimeMillis()
            }
            sendTouch(sid, type, x, y) { onMoveDone(sid) }
            return
        }
        synchronized(touchLock) { pendingMove = null }
        sendTouch(sid, type, x, y, null)
    }

    private fun onMoveDone(sid: String) {
        val next = synchronized(touchLock) {
            val p = pendingMove; pendingMove = null
            if (p == null) moveInFlight = false else moveSentAt = android.os.SystemClock.uptimeMillis()
            p
        } ?: return
        sendTouch(sid, "touchMove", next[0], next[1]) { onMoveDone(sid) }
    }

    private fun sendTouch(sid: String, type: String, x: Int, y: Int, done: (() -> Unit)?) {
        val pts = org.json.JSONArray()
        if (type != "touchEnd") pts.put(org.json.JSONObject().put("x", x).put("y", y).put("radiusX", 6).put("radiusY", 6).put("force", 1))
        cdp("Input.dispatchTouchEvent", org.json.JSONObject().put("type", type).put("touchPoints", pts), sid,
            if (done != null) { _ -> done() } else null)
    }

    /** Tinggi tampilan halaman (saat keyboard muncul halaman menyusut; null = kembali penuh). */
    fun setViewportHeight(h: Int?) {
        val sid = pageSession ?: return
        if (h == null) cdp("Emulation.clearDeviceMetricsOverride", org.json.JSONObject(), sid)
        else cdp("Emulation.setDeviceMetricsOverride", org.json.JSONObject().put("width", width).put("height", h)
            .put("deviceScaleFactor", 0).put("mobile", false), sid) {
            cdp("Runtime.evaluate", org.json.JSONObject().put("expression",
                "document.activeElement && document.activeElement.scrollIntoView({block:'center'})"), sid)
        }
    }

    /** Apakah halaman yang tampil punya halaman sebelumnya (untuk tombol kembali HP). */
    @Volatile var canGoBack = false; private set
    private var historyBack: Int? = null
    /** Halaman situs terakhir sebelum masuk ke halaman login Google (untuk dibuka di Chrome HP). */
    @Volatile var siteBeforeGoogle: String? = null; private set
    /** Alamat halaman yang sedang tampil (diperbarui bersama riwayat). */
    @Volatile var currentUrl: String? = null; private set
    /** Halaman Chrome sudah tersambung (DevTools), bukan hanya layar X kosong. */
    val halamanSiap get() = pageSession != null

    fun refreshHistory() {
        val sid = pageSession ?: return
        cdp("Page.getNavigationHistory", org.json.JSONObject(), sid) { r ->
            val i = r?.optInt("currentIndex", 0) ?: 0
            val e = r?.optJSONArray("entries")
            currentUrl = e?.optJSONObject(i)?.optString("url")
            historyBack = if (i > 0 && e != null) e.optJSONObject(i - 1)?.optInt("id") else null
            if (e != null) siteBeforeGoogle = (i downTo 0).mapNotNull { e.optJSONObject(it)?.optString("url") }
                .firstOrNull { it.startsWith("http") && !it.contains("accounts.google.com") }
            canGoBack = historyBack != null
        }
    }

    /** Mundur satu halaman. */
    fun pageBack() {
        val sid = pageSession; val id = historyBack
        if (sid != null && id != null) { cdp("Page.navigateToHistoryEntry", org.json.JSONObject().put("entryId", id), sid); canGoBack = false; historyBack = null }
        else key("alt+Left")
    }

    /** Jalankan JavaScript di tab yang tampil, seolah dipicu sentuhan pengguna (boleh layar penuh). */
    fun evaluate(js: String, cb: (String?) -> Unit) {
        if (".play()" in js) diserahkan = false // tombol putar milik AutoHub
        val sid = pageSession ?: run { cb("belum-tersambung"); return }
        cdp("Runtime.evaluate", org.json.JSONObject().put("expression", js).put("userGesture", true).put("returnByValue", true), sid) { r ->
            cb(r?.optJSONObject("result")?.opt("value")?.toString() ?: "galat")
        }
    }

    /** Skrip yang dijalankan di setiap halaman baru sejak awal dimuat (penutup video saat mobil berjalan). */
    private var newDocScript: String? = null
    fun setNewDocumentScript(js: String?) {
        val sid = pageSession ?: return
        newDocScript?.let { cdp("Page.removeScriptToEvaluateOnNewDocument", org.json.JSONObject().put("identifier", it), sid) }
        newDocScript = null
        if (js != null) cdp("Page.addScriptToEvaluateOnNewDocument", org.json.JSONObject().put("source", js), sid) { r ->
            newDocScript = r?.optString("identifier")?.takeIf { it.isNotBlank() }
        }
    }

    /** Buka alamat di tab yang sedang tampil (tanpa tab baru). */
    fun navigate(url: String) {
        currentUrl = url // perkiraan sampai riwayat dibaca lagi (pindah situs dari Beranda membaca nilai ini)
        val sid = pageSession
        if (sid != null) cdp("Page.navigate", org.json.JSONObject().put("url", url), sid)
        else { send("key ctrl+l"); send("type --delay 5 -- ${quote(url)}"); send("key Return") }
    }

    /** Chrome dihentikan paksa saat sesi selesai; tandai "keluar normal" agar tidak memulihkan tab lama. */
    private fun markCleanExit(rt: LinuxRuntime) {
        try {
            val f = File(rt.rootfs, "root/chrome-profile/Default/Preferences")
            if (f.exists()) {
                val j = org.json.JSONObject(f.readText())
                val prof = j.optJSONObject("profile") ?: org.json.JSONObject().also { j.put("profile", it) }
                prof.put("exited_cleanly", true); prof.put("exit_type", "Normal")
                val sess = j.optJSONObject("session") ?: org.json.JSONObject().also { j.put("session", it) }
                sess.put("restore_on_startup", 5)
                f.writeText(j.toString())
            }
            File(rt.rootfs, "root/chrome-profile/Default/Sessions").deleteRecursively()
        } catch (t: Throwable) { Log.w(TAG, "profil: $t") }
    }

    private fun writePulseConfig(rt: LinuxRuntime) {
        val d = File(rt.rootfs, "etc/pulse/client.conf.d").apply { mkdirs() }
        File(d, "99-autohub.conf").writeText("enable-shm = no\nautospawn = no\n")
    }

    // ---------------- sentuhan & keyboard ----------------

    private fun startInput(rt: LinuxRuntime) {
        val p = rt.start("export DISPLAY=:1; while IFS= read -r line; do eval \"xdotool ${'$'}line\" >/dev/null 2>&1; done")
        input = p
        inputWriter = OutputStreamWriter(p.outputStream)
        Thread { try { p.inputStream.bufferedReader().forEachLine { Log.i(TAG, "[input] $it") } } catch (_: Throwable) {} }.start()
    }

    private val inputQueue = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun send(cmd: String) {
        val w = inputWriter ?: return
        inputQueue.execute {
            try { w.write(cmd + "\n"); w.flush() } catch (t: Throwable) { Log.w(TAG, "input gagal: $t") }
        }
    }

    /** Catat keadaan PulseAudio (sink, aliran suara Chrome, perekam) ke log, untuk laporan diagnosa. */
    fun debugAudio(ctx: Context, label: String) {
        if (!running) return
        Thread {
            try {
                val p = LinuxRuntime(ctx.applicationContext).start("export PULSE_SERVER=unix:/tmp/pulse.sock; " +
                    "echo default=$(pactl get-default-sink); pactl list short sinks; echo '-- aliran:'; pactl list short sink-inputs; " +
                    "echo '-- perekam:'; pactl list short source-outputs; pactl list sink-inputs | grep -iE 'mute|volume|application.name|corked' | head -12")
                p.inputStream.bufferedReader().forEachLine { Log.i(TAG, "SUARA[$label] $it") }
                p.waitFor()
            } catch (t: Throwable) { Log.w(TAG, "SUARA[$label] gagal: $t") }
        }.start()
    }

    fun tap(x: Int, y: Int) { diserahkan = false; send("mousemove $x $y click 1") }
    fun move(x: Int, y: Int) = send("mousemove $x $y")
    /** Roda tetikus: positif = gulir ke bawah. */
    fun wheel(steps: Int) {
        if (steps == 0) return
        val button = if (steps > 0) 5 else 4
        send("click --repeat ${kotlin.math.abs(steps).coerceAtMost(15)} --delay 8 $button")
    }
    /**
     * Ketik teks: langsung ke halaman lewat jalur kendali Chrome (sekali kirim, tanpa menjalankan program per huruf).
     * xdotool hanya cadangan; dulu tiap huruf menjalankan proses baru di proot, sehingga mengetik terasa sangat lambat.
     */
    fun type(text: String) {
        val sid = pageSession ?: return send("type --delay 15 -- ${quote(text)}")
        val t0 = android.os.SystemClock.uptimeMillis()
        cdp("Input.insertText", org.json.JSONObject().put("text", text), sid) {
            Log.i(TAG, "KETIK ${text.length} huruf masuk dalam ${android.os.SystemClock.uptimeMillis() - t0} ms")
        }
    }

    private val CDP_KEYS = mapOf(
        "BackSpace" to Triple("Backspace", 8, ""), "Return" to Triple("Enter", 13, "\r"),
        "Tab" to Triple("Tab", 9, ""), "Escape" to Triple("Escape", 27, ""),
    )

    /**
     * Tekan/lepas satu tombol keyboard di halaman (untuk joystick game web). Nama mengikuti KeyboardEvent.key:
     * "ArrowUp", "ArrowLeft", " " (spasi), "Enter", "Shift", "Control", huruf "a"-"z", angka "0"-"9".
     */
    fun keyEvent(key: String, down: Boolean) {
        val sid = pageSession ?: return
        val (code, vk) = when (key) {
            "ArrowUp" -> "ArrowUp" to 38; "ArrowDown" -> "ArrowDown" to 40
            "ArrowLeft" -> "ArrowLeft" to 37; "ArrowRight" -> "ArrowRight" to 39
            " " -> "Space" to 32; "Enter" -> "Enter" to 13; "Escape" -> "Escape" to 27
            "Shift" -> "ShiftLeft" to 16; "Control" -> "ControlLeft" to 17; "Alt" -> "AltLeft" to 18
            else -> {
                val c = key.firstOrNull() ?: return
                if (c.isLetter()) "Key${c.uppercaseChar()}" to c.uppercaseChar().code
                else if (c.isDigit()) "Digit$c" to c.code else return
            }
        }
        val printable = key.length == 1
        val p = org.json.JSONObject().put("type", if (!down) "keyUp" else if (printable) "keyDown" else "rawKeyDown")
            .put("key", key).put("code", code).put("windowsVirtualKeyCode", vk).put("nativeVirtualKeyCode", vk)
        if (down && printable) p.put("text", key).put("unmodifiedText", key)
        if (key.startsWith("Arrow")) p.put("location", 0)
        cdp("Input.dispatchKeyEvent", p, sid)
    }

    fun key(name: String) {
        val k = CDP_KEYS[name]
        val sid = pageSession
        if (k == null || sid == null) { send("key $name"); return }
        val (key, code, text) = k
        val down = org.json.JSONObject().put("type", if (text.isEmpty()) "rawKeyDown" else "keyDown").put("key", key).put("code", key)
            .put("windowsVirtualKeyCode", code).put("nativeVirtualKeyCode", code)
        if (text.isNotEmpty()) down.put("text", text).put("unmodifiedText", text)
        cdp("Input.dispatchKeyEvent", down, sid)
        cdp("Input.dispatchKeyEvent", org.json.JSONObject().put("type", "keyUp").put("key", key).put("code", key)
            .put("windowsVirtualKeyCode", code).put("nativeVirtualKeyCode", code), sid)
    }

    // ---------------- suara ----------------

    private fun startAudio(rt: LinuxRuntime) {
        val p = rt.start("""
            export PULSE_SERVER=unix:/tmp/pulse.sock
            for i in $(seq 1 40); do pactl info >/dev/null 2>&1 && break; sleep 0.5; done
            exec parec -d out.monitor --raw --format=s16le --rate=48000 --channels=2 --latency-msec=40
        """.trimIndent())
        audio = p
        Thread {
            val minBuf = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minBuf * 2, 19200))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track = t
            t.play()
            val buf = ByteArray(3840) // 20 ms
            var total = 0L; var peak = 0; var lastLog = System.currentTimeMillis()
            try {
                val ins = p.inputStream
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    t.write(buf, 0, n)
                    total += n
                    var i = 0
                    var loud = false
                    while (i + 1 < n) { val s = (buf[i].toInt() and 255) or (buf[i + 1].toInt() shl 8); val a = kotlin.math.abs(s); if (a > peak) peak = a; if (a > 300) loud = true; i += 64 }
                    val now = System.currentTimeMillis()
                    if (loud) {
                        if (diserahkan && now - keras > 5000) diserahkan = false
                        keras = now; lastSoundAt = now
                        if (focusReq == null && !diserahkan) requestFocus()
                    }
                    if (now - lastLog > 10000) { Log.i(TAG, "AUDIO bytes=$total puncak=$peak"); peak = 0; lastLog = now }
                }
            } catch (_: Throwable) {}
            try { t.stop(); t.release() } catch (_: Throwable) {}
            Log.i(TAG, "suara berhenti")
        }.start()
    }

    @Synchronized
    fun stop() {
        // Tutup Chrome dengan rapi dulu supaya cookie login (mis. Netflix) pasti tersimpan ke disk
        if (cdpOut != null && main?.isAlive == true) {
            cdp("Browser.close")
            val until = System.currentTimeMillis() + 4000
            while (main?.isAlive == true && System.currentTimeMillis() < until) Thread.sleep(100)
            Log.i(TAG, "Chrome ditutup rapi: ${main?.isAlive != true}")
        }
        releaseFocus()
        listOf(audio, input, main).forEach { try { it?.destroy() } catch (_: Throwable) {} }
        audio = null; input = null; main = null; inputWriter = null; ready = false
        cdpOut = null; pageSession = null; pageTarget = null; pending.clear()
    }

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
