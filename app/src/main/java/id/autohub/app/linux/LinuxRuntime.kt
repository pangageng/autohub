package id.autohub.app.linux

import android.content.Context
import android.os.Build
import android.system.Os
import android.util.Log
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Lingkungan Linux kecil (Debian) di dalam AutoHub, dijalankan dengan proot.
 * Dipakai untuk menjalankan Google Chrome versi Linux (desktop), cara yang sama dengan Velvet.
 *
 * Susunan folder (semua di penyimpanan internal aplikasi):
 *   linux/rootfs   sistem Debian
 *   linux/tmp      dipasang sebagai /tmp di Linux (berisi layar Xvfb: tmp/fb/Xvfb_screen0)
 */
class LinuxRuntime(private val context: Context) {
    val base = File(context.filesDir, "linux")
    val rootfs = File(base, "rootfs")
    val tmp = File(base, "tmp")
    private val logFile = File(context.getExternalFilesDir(null), "linux-log.txt")
    private val nativeDir = context.applicationInfo.nativeLibraryDir
    private val proot = File(nativeDir, "libproot.so")

    val debArch: String get() = if (Build.SUPPORTED_ABIS.first().startsWith("arm64")) "arm64" else "amd64"
    private val rootfsUrl: String get() =
        // Debian resmi (citra docker "debian:trixie-slim"), ~30 MB
        "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/dist-" +
            (if (debArch == "arm64") "arm64v8" else "amd64") + "/trixie/slim/oci/blobs/rootfs.tar.gz"

    val isInstalled get() = File(rootfs, "opt/google/chrome/chrome").exists() && File(rootfs, "usr/bin/Xvfb").exists()
    val hasProot get() = proot.exists()

    fun log(msg: String) {
        Log.i(TAG, msg)
        try { logFile.appendText(msg + "\n") } catch (_: Throwable) {}
    }

    /** Pasang semuanya. Lama (unduhan ~300 MB). Panggil dari thread latar. */
    fun install(progress: (String) -> Unit) = synchronized(INSTALL_LOCK) {
        // Satu pemasangan saja dalam satu waktu; pemanggil kedua menunggu lalu selesai
        if (isInstalled) return@synchronized
        installInner(progress)
    }

    private fun installInner(progress: (String) -> Unit) {
        if (!hasProot) throw IllegalStateException("proot tidak ada di APK ($proot)")
        // Penanda selesai: ekstraksi yang terputus di tengah (bin/sh sudah ada) tidak boleh dianggap jadi
        val tanda = File(rootfs.parentFile, ".rootfs-lengkap")
        if (!tanda.exists() || (!File(rootfs, "bin/sh").exists() && !File(rootfs, "usr/bin/sh").exists())) {
            progress("Mengunduh sistem Linux…")
            rootfs.deleteRecursively(); rootfs.mkdirs()
            extractTarGz(rootfsUrl, rootfs)
            tanda.writeText("ok")
            log("rootfs selesai diekstrak")
        }
        prepareFiles()
        progress("Memasang Chrome dan tampilan… (beberapa menit)")
        val script = """
            set -e
            export DEBIAN_FRONTEND=noninteractive
            # Jam HP/emulator yang meleset atau cermin Debian yang terlambat membuat "Release file ... expired"
            # menggagalkan pemasangan; tanda tangan paket tetap diperiksa.
            # Cermin Debian yang sedang sinkron ("unexpected size") gagal sesaat: ulangi, lalu lanjut dengan indeks yang ada
            for n in 1 2 3; do apt-get -o Acquire::Check-Valid-Until=false update && break; echo "apt update gagal, ulangi"; sleep 15; done
            apt-get install -y --no-install-recommends ca-certificates curl xvfb xdotool x11-utils \
                pulseaudio pulseaudio-utils python3 fonts-noto-core fonts-liberation
            if [ ! -x /opt/google/chrome/chrome ]; then
              F=${'$'}(curl -fsSL https://dl.google.com/linux/chrome/deb/dists/stable/main/binary-$debArch/Packages | \
                   awk '/^Package: google-chrome-stable${'$'}/{p=1} p&&/^Filename:/{print ${'$'}2; exit}')
              echo "chrome deb: ${'$'}F"
              curl -fL -o /tmp/chrome.deb "https://dl.google.com/linux/chrome/deb/${'$'}F"
              apt-get install -y --no-install-recommends /tmp/chrome.deb
              rm -f /tmp/chrome.deb
            fi
            ls -la /opt/google/chrome | head -50
            apt-get clean
        """.trimIndent()
        val code = run(script)
        log("pemasangan selesai kode=$code")
        if (code != 0) throw IllegalStateException("Pemasangan gagal (kode $code), lihat linux-log.txt")
    }

    /** Berkas pendukung: DNS, pengaturan apt, folder tmp. */
    fun prepareFiles() {
        tmp.mkdirs()
        File(rootfs, "etc").mkdirs()
        File(rootfs, "etc/resolv.conf").apply { delete(); writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n") }
        File(rootfs, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
        File(rootfs, "etc/apt/apt.conf.d").mkdirs()
        File(rootfs, "etc/apt/apt.conf.d/99autohub").writeText(
            "APT::Sandbox::User \"root\";\nAcquire::Retries \"3\";\nDpkg::Use-Pty \"0\";\n")
        File(rootfs, "root").mkdirs()
        // Kebijakan Chrome: kotak izin/simpan sandi/terjemah adalah bagian Chrome (bukan halaman), sentuhan tidak sampai ke sana.
        // Supaya pengguna tidak terjebak, kotak-kotak itu dimatikan dari awal (notifikasi dan lokasi otomatis ditolak).
        File(rootfs, "etc/opt/chrome/policies/managed").mkdirs()
        File(rootfs, "etc/opt/chrome/policies/managed/autohub.json").writeText("""{
          "DefaultNotificationsSetting": 2,
          "DefaultGeolocationSetting": 2,
          "PasswordManagerEnabled": false,
          "AutofillAddressEnabled": false,
          "AutofillCreditCardEnabled": false,
          "TranslateEnabled": false,
          "PromptForDownloadLocation": false,
          "BrowserSignin": 0,
          "PromotionalTabsEnabled": false
        }""")
    }

    /** Jalankan skrip sh di Linux, tunggu selesai, keluaran masuk ke log. */
    fun run(script: String): Int {
        val p = start(script)
        p.inputStream.bufferedReader().forEachLine { log("| $it") }
        return p.waitFor()
    }

    /** Mulai skrip sh di Linux tanpa menunggu. stdout+stderr digabung. */
    fun start(script: String): Process {
        val cmd = listOf(
            proot.absolutePath,
            "--kill-on-exit", "--link2symlink", "-0",
            "-r", rootfs.absolutePath,
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-b", "/dev/urandom:/dev/random",
            "-b", "/proc/self/fd:/dev/fd",
            "-b", "${tmp.absolutePath}:/tmp",
            "-b", "${tmp.absolutePath}:/dev/shm",
            "-w", "/root",
            "/usr/bin/env", "-i",
            "HOME=/root", "USER=root", "LANG=C.UTF-8", "TERM=xterm",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "TMPDIR=/tmp",
            "/bin/sh", "-c", script,
        )
        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        val env = pb.environment()
        env["PROOT_TMP_DIR"] = File(context.cacheDir, "proot").apply { mkdirs() }.absolutePath
        env["PROOT_LOADER"] = File(nativeDir, "libproot-loader.so").absolutePath
        env["LD_LIBRARY_PATH"] = nativeDir
        return pb.start()
    }

    /** Layar Linux + Chrome. Mengembalikan proses (hentikan dengan destroy()). */
    fun startChrome(url: String, width: Int, height: Int): Process {
        File(tmp, "fb").mkdirs()
        File(tmp, "fb/Xvfb_screen0").delete()
        val script = """
            export DISPLAY=:1
            rm -f /tmp/.X1-lock /tmp/.X11-unix/X1
            Xvfb :1 -screen 0 ${width}x${height}x24 -fbdir /tmp/fb -nolisten tcp -ac &
            for i in 1 2 3 4 5 6 7 8 9 10; do [ -e /tmp/.X11-unix/X1 ] && break; sleep 1; done
            echo "Xvfb siap"
            exec /opt/google/chrome/chrome ${CHROME_FLAGS} --window-size=$width,$height --window-position=0,0 \
                --user-data-dir=/root/chrome-profile "$url"
        """.trimIndent()
        return start(script)
    }

    /** Unduh .tar.gz lalu ekstrak langsung (tanpa menyimpan arsip). */
    private fun extractTarGz(url: String, dest: File) {
        var u = URL(url)
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = u.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20000; conn.readTimeout = 60000
            val code = conn.responseCode
            if (code in 300..399 && hops++ < 8) { u = URL(u, conn.getHeaderField("Location")); conn.disconnect(); continue }
            if (code != 200) throw IllegalStateException("Unduh gagal $code: $u")
            break
        }
        log("unduh rootfs dari $u")
        val canonicalDest = dest.canonicalPath
        TarArchiveInputStream(GZIPInputStream(BufferedInputStream(conn.inputStream, 1 shl 16), 1 shl 16)).use { tar ->
            val hardLinks = ArrayList<Pair<File, String>>()
            while (true) {
                val e = tar.nextEntry ?: break
                val name = e.name.removePrefix("./")
                if (name.isEmpty()) continue
                val f = File(dest, name)
                if (!f.canonicalPath.startsWith(canonicalDest) && !e.isSymbolicLink) continue
                when {
                    e.isDirectory -> f.mkdirs()
                    e.isSymbolicLink -> {
                        f.parentFile?.mkdirs(); f.delete()
                        try { Os.symlink(e.linkName, f.absolutePath) } catch (t: Throwable) { log("symlink gagal $name: $t") }
                    }
                    e.isLink -> hardLinks.add(f to e.linkName.removePrefix("./"))
                    e.isFile -> {
                        f.parentFile?.mkdirs()
                        f.outputStream().use { tar.copyTo(it, 1 shl 16) }
                        try { Os.chmod(f.absolutePath, e.mode and 0x1FF or 0x180) } catch (_: Throwable) {}
                    }
                }
            }
            for ((f, target) in hardLinks) {
                val src = File(dest, target)
                f.parentFile?.mkdirs(); f.delete()
                try { Os.link(src.absolutePath, f.absolutePath) } catch (_: Throwable) {
                    try { src.copyTo(f, overwrite = true); Os.chmod(f.absolutePath, 0x1ED) } catch (t: Throwable) { log("link gagal ${f.name}: $t") }
                }
            }
        }
        conn.disconnect()
    }

    companion object {
        const val TAG = "AutoHubLinux"
        private val INSTALL_LOCK = Any()

        // Bendera Chrome yang terbukti berjalan di dalam proot (tanpa GPU, tanpa sandbox)
        val CHROME_FLAGS = listOf(
            "--no-sandbox", "--test-type", "--no-first-run", "--no-default-browser-check",
            // WebGL lewat SwiftShader (perangkat lunak): Chrome baru tidak lagi beralih sendiri, game web (Poki) gelap tanpa ini
            "--use-gl=angle", "--use-angle=swiftshader", "--enable-unsafe-swiftshader", "--disable-gpu-compositing", "--disable-dev-shm-usage",
            "--disable-breakpad", "--disable-crash-reporter", "--disable-crashpad",
            "--disable-background-timer-throttling", "--disable-renderer-backgrounding",
            "--disable-backgrounding-occluded-windows", "--disable-hang-monitor",
            "--disable-namespace-sandbox", "--disable-sync", "--password-store=basic",
            "--enable-features=NetworkServiceInProcess2",
            "--disable-features=NetworkServiceSandbox,AudioServiceOutOfProcess,MediaRouter,GlobalMediaControls,HardwareMediaKeyHandling,VaapiVideoDecoder,Translate,TranslateUI",
            "--autoplay-policy=no-user-gesture-required",
            "--enable-logging=stderr", "--v=0", "--start-fullscreen",
            "--hide-crash-restore-bubble", "--disable-session-crashed-bubble", "--deny-permission-prompts",
        ).joinToString(" ")
    }
}
