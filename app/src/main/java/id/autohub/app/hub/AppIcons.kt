package id.autohub.app.hub

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Aplikasi HP yang punya versi web: dibuka di dalam AutoHub (tidak melompat ke layar HP), tetap dengan ikon
 * asli aplikasinya. Pintasan situs yang sama dan aplikasinya digabung jadi satu ikon.
 */
object AppWeb {
    private val MAP = mapOf(
        "com.vidio.android" to "https://www.vidio.com",
        "com.spotify.music" to "https://open.spotify.com",
        "com.google.android.apps.youtube.music" to "https://music.youtube.com",
        "com.google.android.youtube" to "https://m.youtube.com",
        "com.netflix.mediaclient" to "https://www.netflix.com",
        "com.amazon.avod.thirdpartyclient" to "https://www.primevideo.com",
        "in.startv.hotstar" to "https://www.hotstar.com/id",
        "in.startv.hotstar.dplus" to "https://www.hotstar.com/id",
        "com.disney.disneyplus" to "https://www.disneyplus.com",
        "com.viu.phone" to "https://www.viu.com",
        "com.tencent.qqlivei18n" to "https://wetv.vip",
        "com.wbd.stream" to "https://www.hbomax.com",
        "com.iqiyi.i18n" to "https://www.iq.com",
        "com.rctiplus" to "https://www.rctiplus.com",
        "com.google.android.apps.maps" to "https://www.google.com/maps",
        "com.android.vending" to "https://play.google.com/store/apps",
        "com.google.android.apps.photos" to "https://photos.google.com",
        "com.google.android.gm" to "https://mail.google.com",
        "com.twitter.android" to "https://x.com",
        "com.instagram.android" to "https://www.instagram.com",
        "com.facebook.katana" to "https://m.facebook.com",
        "com.zhiliaoapp.musically" to "https://www.tiktok.com",
        "com.ss.android.ugc.trill" to "https://www.tiktok.com",
        "com.joox.music" to "https://www.joox.com",
        "deezer.android.app" to "https://www.deezer.com",
        "com.soundcloud.android" to "https://soundcloud.com",
    )

    fun url(pkg: String): String? = MAP[pkg]

    fun host(url: String): String = try {
        (Uri.parse(url).host ?: "").removePrefix("www.").removePrefix("m.").removePrefix("open.")
    } catch (_: Throwable) { "" }

    /** Paket HP terpasang yang versi webnya sama dengan alamat ini (untuk ikon asli). */
    fun installedFor(c: Context, url: String): String? {
        val h = host(url); if (h.isEmpty()) return null
        return MAP.entries.firstOrNull { host(it.value) == h && PhoneApps.installed(c, it.key) }?.key
    }
}

/** Aplikasi HP yang ditambahkan ke layar AutoHub (dibuka di HP, di mobil tampil lewat Mirroring). */
object PhoneApps {
    private fun prefs(c: Context) = c.getSharedPreferences("phoneapps", Context.MODE_PRIVATE)

    fun list(c: Context): List<String> = prefs(c).getString("list", "")!!.split(',').filter { it.isNotBlank() && launch(c, it) != null }

    fun add(c: Context, pkg: String) {
        val l = list(c); if (pkg in l) return
        prefs(c).edit().putString("list", (l + pkg).joinToString(",")).apply()
    }

    fun remove(c: Context, pkg: String) = prefs(c).edit().putString("list", list(c).filter { it != pkg }.joinToString(",")).apply()

    fun label(c: Context, pkg: String): String = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Throwable) { pkg }

    /** Ikon asli aplikasi, persis seperti di layar HP. */
    fun installed(c: Context, pkg: String): Boolean = try { c.packageManager.getPackageInfo(pkg, 0); true } catch (_: Throwable) { false }

    fun icon(c: Context, pkg: String): Drawable? = try { c.packageManager.getApplicationIcon(pkg) } catch (_: Throwable) { null }

    fun launch(c: Context, pkg: String): Intent? = try { c.packageManager.getLaunchIntentForPackage(pkg) } catch (_: Throwable) { null }

    /** Sudah pernah ditawarkan (ditambahkan atau dipilih "Nanti"): tidak ditanya lagi. */
    fun offered(c: Context, pkg: String) = prefs(c).getStringSet("offered", emptySet())!!.contains(pkg)
    fun markOffered(c: Context, pkg: String) {
        val s = prefs(c).getStringSet("offered", emptySet())!!.toMutableSet(); s.add(pkg)
        prefs(c).edit().putStringSet("offered", s).apply()
    }

    /** Aplikasi yang baru dipasang sejak pemeriksaan terakhir (juga saat AutoHub sedang tidak dibuka). */
    fun newlyInstalled(c: Context): List<String> {
        val pm = c.packageManager
        val p = prefs(c)
        val seq = p.getInt("seq", -1)
        val since = p.getLong("since", 0L)
        val changed = try { pm.getChangedPackages(maxOf(seq, 0)) } catch (_: Throwable) { null }
        val now = System.currentTimeMillis()
        p.edit().putInt("seq", changed?.sequenceNumber ?: seq).putLong("since", now).apply()
        if (seq < 0 || since == 0L || changed == null) return emptyList() // pertama kali: hanya mulai mencatat
        return changed.packageNames.filter { pkg -> isFreshInstall(c, pkg, since) }
    }

    /** Benar-benar baru dipasang (bukan aplikasi bawaan yang sekadar berubah/diperbarui). */
    fun isFreshInstall(c: Context, pkg: String, since: Long = System.currentTimeMillis() - 5 * 60_000L): Boolean {
        if (pkg == c.packageName || offered(c, pkg) || pkg in list(c) || launch(c, pkg) == null) return false
        return try {
            val i = c.packageManager.getPackageInfo(pkg, 0)
            i.firstInstallTime >= since
        } catch (_: PackageManager.NameNotFoundException) { false }
    }
}

/** Ikon resmi situs (apple-touch-icon / ikon yang dinyatakan situs itu sendiri), disimpan di HP. */
object SiteIcons {
    private val main = Handler(Looper.getMainLooper())
    private val loading = HashSet<String>()

    private fun host(url: String) = Uri.parse(url).host?.removePrefix("www.")
    private fun file(c: Context, host: String) = File(File(c.filesDir, "ikon-situs").apply { mkdirs() }, "$host.png")

    /** Ikon dari simpanan; bila belum ada, diambil di latar lalu onReady dipanggil sekali. */
    fun get(c: Context, url: String, onReady: () -> Unit): Drawable? {
        val h = host(url) ?: return null
        val f = file(c, h)
        if (f.exists() && f.length() > 0) return BitmapFactory.decodeFile(f.path)?.let { BitmapDrawable(c.resources, it) }
        val failed = File(f.path + ".gagal")
        if (failed.exists() && System.currentTimeMillis() - failed.lastModified() < 24 * 3600_000L) return null
        synchronized(loading) { if (!loading.add(h)) return null }
        Thread {
            val bmp = fetch(url)
            try {
                if (bmp != null) { f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }; failed.delete(); main.post(onReady) }
                else failed.writeText("x")
            } catch (_: Throwable) {}
            synchronized(loading) { loading.remove(h) }
        }.start()
        return null
    }

    private fun fetch(url: String): Bitmap? {
        val u = Uri.parse(url); val origin = "${u.scheme ?: "https"}://${u.host}"
        val candidates = mutableListOf<String>()
        // Ikon yang dinyatakan halaman itu sendiri, yang terbesar lebih dulu
        try {
            val html = read(url, 400_000)?.toString(Charsets.UTF_8) ?: ""
            Regex("<link[^>]+>", RegexOption.IGNORE_CASE).findAll(html).map { it.value }
                .filter { Regex("rel=[\"'][^\"']*(apple-touch-icon|icon)[^\"']*[\"']", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                .mapNotNull { tag ->
                    val href = Regex("href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1) ?: return@mapNotNull null
                    val size = Regex("sizes=[\"'](\\d+)", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)?.toIntOrNull()
                        ?: if (tag.contains("apple-touch", true)) 180 else 32
                    URL(URL(url), href.replace("&amp;", "&")).toString() to size
                }
                .filter { !it.first.endsWith(".svg") }
                .sortedByDescending { it.second }.forEach { candidates.add(it.first) }
        } catch (t: Throwable) { Log.i("AutoHub", "ikon situs: halaman gagal dibaca $t") }
        candidates += listOf("$origin/apple-touch-icon.png", "$origin/favicon.ico")
        for (c in candidates.distinct()) {
            val b = read(c, 2_000_000) ?: continue
            val bmp = BitmapFactory.decodeByteArray(b, 0, b.size) ?: continue
            if (bmp.width >= 32) { Log.i("AutoHub", "ikon situs ${u.host}: $c ${bmp.width}px"); return bmp }
        }
        Log.i("AutoHub", "ikon situs ${u.host}: tidak ditemukan")
        return null
    }

    private fun read(url: String, max: Int): ByteArray? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000; c.instanceFollowRedirects = true
        c.setRequestProperty("Accept-Language", "id,en")
        if (c.responseCode in 200..299 && c.contentLengthLong <= max) c.inputStream.use { s ->
            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384); var n = 0
            while (true) { val r = s.read(buf); if (r < 0) break; n += r; if (n > max) return@use null; out.write(buf, 0, r) }
            out.toByteArray()
        } else null
    } catch (_: Throwable) { null }
}
