package id.autohub.app.linux

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.view.Choreographer
import android.view.View
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Menampilkan layar Linux (Xvfb) dengan membaca langsung berkas layarnya (format XWD, -fbdir).
 * Tanpa jaringan, tanpa salin antarproses: cukup baca memori bersama ~30 kali per detik.
 */
class FrameView(context: Context, private val file: File) : View(context), Choreographer.FrameCallback {
    private var map: MappedByteBuffer? = null
    private var offset = 0
    var frameWidth = 0; private set
    var frameHeight = 0; private set
    private var stride = 0
    private var bitmap: Bitmap? = null
    private var running = false
    private var lastDraw = 0L
    private var lastSig = 0L
    private var bitmapFilled = false
    private val src = Rect()
    private val dst = Rect()
    // Xvfb menyimpan piksel sebagai B,G,R,X: tukar merah-biru, alfa penuh
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            0f, 0f, 1f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            1f, 0f, 0f, 0f, 0f,
            0f, 0f, 0f, 0f, 255f)))
    }

    private var lastCopy = 0L
    @Volatile private var activeUntil = 0L

    /** Ada sentuhan atau ketikan: perbarui gambar setiap frame selama 2 detik. */
    fun poke() { activeUntil = System.nanoTime() + 2_000_000_000L }

    fun start() { if (!running) { running = true; Choreographer.getInstance().postFrameCallback(this) } }
    fun stop() { running = false; Choreographer.getInstance().removeFrameCallback(this) }

    private var mappedKey: Any? = null
    private var lastKeyCheck = 0L

    private fun fileKey(): Any? = try {
        java.nio.file.Files.readAttributes(file.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java).fileKey()
    } catch (_: Throwable) { null }

    private fun open(): Boolean {
        // Layar Linux bisa dibuat ulang (HP diputar, Chrome dimulai ulang). File lama yang sudah terpetakan
        // tidak pernah berubah lagi, jadi gambar akan membeku. Periksa tiap 0,5 detik apakah file sudah berganti.
        if (map != null) {
            val now = System.nanoTime()
            if (now - lastKeyCheck < 500_000_000L) return true
            lastKeyCheck = now
            val k = fileKey()
            if (k != null && k == mappedKey) return true
            map = null; bitmap = null; bitmapFilled = false; frameWidth = 0; frameHeight = 0
            android.util.Log.i("AutoHub", "layar Linux berganti, gambar dipetakan ulang")
        }
        if (!file.exists() || file.length() < 100) return false
        mappedKey = fileKey()
        try {
            RandomAccessFile(file, "r").use { raf ->
                val m = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
                // Header XWD: 25 angka 32-bit. Urutan byte ditebak dari file_version (=7)
                m.order(ByteOrder.BIG_ENDIAN)
                if (m.getInt(4) != 7) m.order(ByteOrder.LITTLE_ENDIAN)
                val headerSize = m.getInt(0)
                val bpp = m.getInt(44)
                stride = m.getInt(48)
                frameWidth = m.getInt(16)
                frameHeight = m.getInt(20)
                val ncolors = m.getInt(76)
                offset = headerSize + ncolors * 12
                if (bpp != 32 || frameWidth <= 0 || frameHeight <= 0) return false
                if (offset.toLong() + stride.toLong() * frameHeight > raf.length()) return false
                map = m
                bitmap = Bitmap.createBitmap(stride / 4, frameHeight, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) }
            }
            return true
        } catch (t: Throwable) { return false }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        Choreographer.getInstance().postFrameCallback(this)
        val now = System.nanoTime()
        if (now - lastDraw < 30_000_000L) return  // ~30 fps
        lastDraw = now
        if (!open()) return
        val m = map ?: return
        val b = bitmap ?: return
        // Lewati bila gambar tidak berubah (hemat CPU di halaman diam)
        var sig = 0L
        var row = 0
        while (row < frameHeight) {
            val base = offset + row * stride
            var col = 0
            while (col < stride) { sig = sig * 31 + m.getInt(base + col); col += 64 }
            row += 9
        }
        // Sampel di atas jarang (tiap 9 baris, tiap 16 piksel), jadi perubahan kecil seperti satu huruf bisa terlewat.
        // Karena itu gambar tetap disalin paling lambat tiap 200 ms, dan tiap frame selama 2 detik setelah sentuhan/ketikan.
        val forced = now - lastCopy > 200_000_000L || now < activeUntil
        if (sig == lastSig && bitmapFilled && !forced) return
        lastSig = sig; bitmapFilled = true; lastCopy = now
        val slice: ByteBuffer = m.duplicate().apply { position(offset); limit(offset + stride * frameHeight) }
        b.copyPixelsFromBuffer(slice)
        b.setHasAlpha(false)
        invalidate()
    }

    init { setBackgroundColor(android.graphics.Color.BLACK) }

    // Kursor buatan untuk mode mouse (kursor asli Linux disembunyikan)
    var showCursor = false
        set(v) { field = v; invalidate() }
    private var curX = -1f; private var curY = -1f
    private val cursorPath = android.graphics.Path()
    private val cursorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    private val cursorEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f }

    fun moveCursorBy(dx: Float, dy: Float) {
        if (curX < 0) { curX = width / 2f; curY = height / 2f }
        curX = (curX + dx * 1.4f).coerceIn(0f, width - 1f)
        curY = (curY + dy * 1.4f).coerceIn(0f, height - 1f)
        invalidate()
    }

    fun cursorFrame(): Pair<Int, Int> {
        if (curX < 0) { curX = width / 2f; curY = height / 2f }
        return toFrame(curX, curY)
    }

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        src.set(0, 0, frameWidth, shownHeight)
        layoutDst()
        canvas.drawBitmap(b, src, dst, paint)
        if (showCursor) {
            if (curX < 0) { curX = width / 2f; curY = height / 2f }
            val k = resources.displayMetrics.density * 1.6f
            cursorPath.reset()
            cursorPath.moveTo(curX, curY)
            cursorPath.lineTo(curX, curY + 18 * k)
            cursorPath.lineTo(curX + 5 * k, curY + 14 * k)
            cursorPath.lineTo(curX + 9 * k, curY + 22 * k)
            cursorPath.lineTo(curX + 12 * k, curY + 20 * k)
            cursorPath.lineTo(curX + 8 * k, curY + 13 * k)
            cursorPath.lineTo(curX + 14 * k, curY + 13 * k)
            cursorPath.close()
            canvas.drawPath(cursorPath, cursorFill); canvas.drawPath(cursorPath, cursorEdge)
        }
    }

    /** Salinan gambar saat ini (warna sudah benar), untuk diagnosa. */
    fun snapshot(): Bitmap? {
        val b = bitmap ?: return null
        val out = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, Rect(0, 0, frameWidth, frameHeight), Rect(0, 0, frameWidth, frameHeight), paint)
        return out
    }

    /** Cara gambar mengisi layar: PAS (proporsional), TARIK (penuh, bisa melebar), ISI (penuh, tepi terpotong). */
    enum class Scale(val label: String) { FIT("Pas"), STRETCH("Tarik"), FILL("Isi") }
    var scale = Scale.FIT
        set(v) { field = v; invalidate() }

    /** Bagian atas layar Linux yang ditampilkan (1 = semua). Dipakai saat keyboard muncul: halaman naik, bawah tertutup keyboard. */
    /** Letak gambar Chrome di dalam tampilan (piksel tampilan). */
    fun drawnTop() = dst.top
    fun drawnHeight() = dst.height()

    var visibleFrac = 1f
        set(v) { field = v.coerceIn(0.2f, 1f); invalidate() }
    private val shownHeight get() = maxOf(1, (frameHeight * visibleFrac).toInt())

    private fun layoutDst() {
        if (frameWidth <= 0 || frameHeight <= 0 || scale == Scale.STRETCH) { dst.set(0, 0, width, height); return }
        val fh = shownHeight
        val sx = width.toFloat() / frameWidth; val sy = height.toFloat() / fh
        val k = if (scale == Scale.FIT) minOf(sx, sy) else maxOf(sx, sy)
        val w = (frameWidth * k).toInt(); val h = (fh * k).toInt()
        val l = (width - w) / 2; val t = (height - h) / 2
        dst.set(l, t, l + w, t + h)
    }

    /** Kebalikan [toFrame]: kotak di layar Linux menjadi kotak di tampilan. */
    fun keTampilan(x: Float, y: Float, w: Float, h: Float): android.graphics.RectF {
        layoutDst()
        val kx = dst.width().toFloat() / maxOf(frameWidth, 1); val ky = dst.height().toFloat() / shownHeight
        return android.graphics.RectF(dst.left + x * kx, dst.top + y * ky, dst.left + (x + w) * kx, dst.top + (y + h) * ky)
    }

    /** Ubah titik di tampilan menjadi titik di layar Linux. */
    fun toFrame(x: Float, y: Float): Pair<Int, Int> {
        layoutDst()
        val fx = ((x - dst.left) * frameWidth / maxOf(dst.width(), 1)).toInt().coerceIn(0, maxOf(frameWidth - 1, 0))
        val fy = ((y - dst.top) * shownHeight / maxOf(dst.height(), 1)).toInt().coerceIn(0, maxOf(shownHeight - 1, 0))
        return fx to fy
    }
}
