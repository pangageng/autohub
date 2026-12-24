package id.autohub.app.ruang

import android.annotation.SuppressLint
import android.app.Application
import android.app.Instrumentation
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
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
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Berjalan sebagai proses shell (lewat app_process), bukan di dalam aplikasi: membuat layar virtual tepercaya
 * tempat aplikasi lain boleh dibuka, dan meneruskan sentuhan ke layar itu.
 * Cara menyiapkan konteks dan tanda layar mengikuti scrcpy (Genymobile, lisensi Apache 2.0).
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
object RuangServer {
    const val DESCRIPTOR = "id.autohub.ruang"
    const val BUAT = 1
    const val PERMUKAAN = 2
    const val SENTUH = 3
    const val PERINTAH = 4
    const val TOMBOL = 5
    const val TUTUP = 6

    private lateinit var context: Context
    private var display: VirtualDisplay? = null
    private var appUid = -1

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            appUid = args[0].toInt()
            Looper.prepareMainLooper()
            context = shellContext()
            val app = connect(args[1]) ?: throw IllegalStateException("aplikasi tidak menjawab")
            app.linkToDeath({ println("aplikasi ditutup"); exitProcess(0) }, 0)
            println("tersambung")
            Looper.loop()
        } catch (t: Throwable) {
            t.printStackTrace(System.out)
            exitProcess(1)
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
            val d = display ?: throw IllegalStateException("layar belum dibuat")
            if (surface != null) d.resize(data.readInt(), data.readInt(), data.readInt())
            d.surface = surface
            ""
        }
        SENTUH -> kirim(MotionEvent.CREATOR.createFromParcel(data) as InputEvent).toString()
        TOMBOL -> tombol(data.readInt()).toString()
        PERINTAH -> perintah(data.readString()!!)
        TUTUP -> { display?.release(); display = null; "" }
        else -> throw IllegalArgumentException("kode $code")
    }

    private fun buat(surface: Surface, w: Int, h: Int, dpi: Int): Int {
        display?.release()
        var flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
            (1 shl 6) /* SUPPORTS_TOUCH */ or (1 shl 8) /* DESTROY_CONTENT_ON_REMOVAL */
        if (Build.VERSION.SDK_INT >= 33) flags = flags or (1 shl 10) /* TRUSTED */ or (1 shl 11) /* OWN_DISPLAY_GROUP */ or
            (1 shl 12) /* ALWAYS_UNLOCKED */ or (1 shl 13) /* TOUCH_FEEDBACK_DISABLED */
        if (Build.VERSION.SDK_INT >= 34) flags = flags or (1 shl 14) /* OWN_FOCUS */
        val dm = DisplayManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(context)
        val d = dm.createVirtualDisplay("AutoHubRuang", w, h, dpi, surface, flags) ?: throw IllegalStateException("layar ditolak sistem")
        display = d
        val id = d.display.displayId
        // Keyboard muncul di layar virtual, bukan di layar HP
        try {
            val wm = Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", IBinder::class.java)
                .invoke(null, service("window"))!!
            wm.javaClass.getMethod("setDisplayImePolicy", Int::class.java, Int::class.java).invoke(wm, id, 0)
        } catch (t: Throwable) { println("keyboard: $t") }
        return id
    }

    private fun kirim(e: InputEvent): Boolean {
        val id = display?.display?.displayId ?: return false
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
        if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); return "perintah terlalu lama" }
        baca.join(2000)
        return out.trim()
    }

    private fun service(nama: String): IBinder =
        Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, nama) as IBinder

    /** Serahkan binder ke aplikasi lewat providernya, terima binder aplikasi sebagai tanda masih hidup. */
    private fun connect(authority: String): IBinder? {
        val am = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null)!!
        val holder = am.javaClass.getMethod("getContentProviderExternal", String::class.java, Int::class.java, IBinder::class.java, String::class.java)
            .invoke(am, authority, 0, Binder(), null) ?: return null
        val provider = holder.javaClass.getField("provider").get(holder) ?: return null
        val sumber = AttributionSource.Builder(Process.SHELL_UID).setPackageName("com.android.shell").build()
        val kirim = Bundle().apply { putBinder("binder", binder) }
        val jawab = Class.forName("android.content.IContentProvider")
            .getMethod("call", AttributionSource::class.java, String::class.java, String::class.java, String::class.java, Bundle::class.java)
            .invoke(provider, sumber, authority, "sambung", null, kirim) as Bundle?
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
