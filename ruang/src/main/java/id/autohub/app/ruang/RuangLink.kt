package id.autohub.app.ruang

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.view.MotionEvent
import android.view.Surface
import id.autohub.app.adb.AdbManager

/** Sambungan dari aplikasi ke RuangServer. Setiap jawaban diawali "OK " atau "GAGAL ". */
object RuangLink {
    const val AUTHORITY = "id.autohub.ruang.penghubung"
    @Volatile var server: IBinder? = null
    private val token = Binder()

    fun terima(b: IBinder): IBinder {
        server = b
        b.linkToDeath({ if (server === b) server = null }, 0)
        return token
    }

    fun perintahMulai(c: Context) = "CLASSPATH=${c.applicationInfo.sourceDir} nohup setsid app_process /system/bin " +
        "id.autohub.app.ruang.RuangServer ${c.applicationInfo.uid} $AUTHORITY > /data/local/tmp/ruang.log 2>&1 < /dev/null &"

    /** Dipanggil di benang belakang. */
    fun pastikanJalan(c: Context) {
        if (server?.isBinderAlive == true) return
        val adb = AdbManager.connect(c)
        adb.shell(perintahMulai(c))
        for (i in 1..40) { if (server != null) return; Thread.sleep(250) }
        throw IllegalStateException("Izin shell tidak menyala: " + adb.shell("tail -c 600 /data/local/tmp/ruang.log"))
    }

    private fun panggil(kode: Int, oneway: Boolean = false, isi: (Parcel) -> Unit = {}): String {
        val s = server ?: return "GAGAL belum tersambung"
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(RuangServer.DESCRIPTOR)
            isi(data)
            s.transact(kode, data, if (oneway) null else reply, if (oneway) IBinder.FLAG_ONEWAY else 0)
            if (oneway) return "OK "
            reply.readException()
            reply.readString() ?: ""
        } catch (t: Throwable) { "GAGAL $t" } finally { data.recycle(); reply.recycle() }
    }

    fun buat(s: Surface, w: Int, h: Int, dpi: Int) = panggil(RuangServer.BUAT) { s.writeToParcel(it, 0); it.writeInt(w); it.writeInt(h); it.writeInt(dpi) }
    fun permukaan(s: Surface?, w: Int, h: Int, dpi: Int) = panggil(RuangServer.PERMUKAAN) {
        it.writeInt(if (s != null) 1 else 0)
        if (s != null) { s.writeToParcel(it, 0); it.writeInt(w); it.writeInt(h); it.writeInt(dpi) }
    }
    fun sentuh(e: MotionEvent, tunggu: Boolean) = panggil(RuangServer.SENTUH, !tunggu) { e.writeToParcel(it, 0) }
    fun tombol(kode: Int) = panggil(RuangServer.TOMBOL) { it.writeInt(kode) }
    fun perintah(cmd: String) = panggil(RuangServer.PERINTAH) { it.writeString(cmd) }
    fun tutup() = panggil(RuangServer.TUTUP)
}

class RuangProvider : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val uid = Binder.getCallingUid()
        if (uid != 2000 && uid != 0) throw SecurityException("hanya untuk proses shell")
        val b = extras?.getBinder("binder") ?: return null
        return Bundle().apply { putBinder("aplikasi", RuangLink.terima(b)) }
    }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
