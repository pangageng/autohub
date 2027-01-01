package id.autohub.app.hub

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Kotak bercahaya gaya Dinamis: isi berwarna, garis tepi bergradasi, garis terang di bawah. */
class KotakCahaya(private val isi: IntArray, private val tepi: IntArray, private val sudut: Float, private val tebal: Float) : Drawable() {
    private val pIsi = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pTepi = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = tebal }
    private val pBawah = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = tebal * 2f; strokeCap = Paint.Cap.ROUND }
    private val r = RectF()

    override fun onBoundsChange(b: android.graphics.Rect) {
        r.set(b); r.inset(tebal, tebal)
        pIsi.shader = LinearGradient(r.left, r.top, r.left, r.bottom, isi, null, Shader.TileMode.CLAMP)
        pTepi.shader = LinearGradient(r.left, r.top, r.right, r.bottom, tepi, null, Shader.TileMode.CLAMP)
        pBawah.shader = LinearGradient(r.left, 0f, r.right, 0f, intArrayOf(tepi.first() and 0xFFFFFF, tepi.last(), tepi.last() and 0xFFFFFF), null, Shader.TileMode.CLAMP)
    }

    override fun draw(c: Canvas) {
        c.drawRoundRect(r, sudut, sudut, pIsi)
        c.drawRoundRect(r, sudut, sudut, pTepi)
        c.drawLine(r.left + sudut, r.bottom - tebal / 2, r.right - sudut, r.bottom - tebal / 2, pBawah)
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Latar gelap dengan semburat hijau laut dan ungu. Diam: tidak ada animasi terus-menerus yang membebani HP. */
class LatarDinamis(private val malam: Boolean, private val palet: Palet) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c: Canvas) {
        val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
        if (w <= 0 || h <= 0) return
        c.drawColor(if (malam) palet.malam else palet.siang)
        fun cahaya(x: Float, y: Float, r: Float, warna: Int) {
            p.shader = RadialGradient(x, y, r, warna, warna and 0xFFFFFF, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p)
        }
        val a = if (malam) 0x55000000 else 0x80000000.toInt()
        cahaya(w * 0.45f, 0f, w * 0.5f, a or palet.cahaya[0])
        cahaya(w, h * 0.55f, w * 0.55f, a or palet.cahaya[1])
        cahaya(0f, h, w * 0.4f, a or palet.cahaya[2])
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
}

object WarnaIkon {
    /** Warna khas sebuah ikon: rona yang paling banyak dipakai, putih/abu/hitam diabaikan. null = ikon tanpa warna. */
    fun khas(d: Drawable): Int? = try {
        val n = 24
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val lama = android.graphics.Rect(d.bounds)
        d.setBounds(0, 0, n, n); d.draw(Canvas(bmp)); d.bounds = lama
        val bobot = FloatArray(12); val jumlah = Array(12) { FloatArray(3) }
        val hsv = FloatArray(3)
        for (y in 0 until n) for (x in 0 until n) {
            val c = bmp.getPixel(x, y)
            if (Color.alpha(c) < 128) continue
            Color.colorToHSV(c, hsv)
            if (hsv[1] < 0.35f || hsv[2] < 0.25f) continue
            val i = ((hsv[0] + 15) / 30).toInt() % 12; val b = hsv[1] * hsv[2]
            bobot[i] += b
            jumlah[i][0] += Color.red(c) * b; jumlah[i][1] += Color.green(c) * b; jumlah[i][2] += Color.blue(c) * b
        }
        bmp.recycle()
        val i = bobot.indices.maxByOrNull { bobot[it] }!!
        if (bobot[i] < 4f) null else Color.rgb((jumlah[i][0] / bobot[i]).toInt(), (jumlah[i][1] / bobot[i]).toInt(), (jumlah[i][2] / bobot[i]).toInt())
    } catch (_: Throwable) { null }

    /** Warna yang sama, dibuat cukup gelap supaya ikon dan tulisan putih di atasnya terbaca. */
    fun gelap(c: Int, terang: Float): Int {
        val h = FloatArray(3); Color.colorToHSV(c, h)
        h[1] = min(h[1], 0.85f); h[2] = terang
        return Color.HSVToColor(h)
    }
}

/** Spedometer: angka dan lengkung berwarna, status, dan catatan perjalanan. */
@SuppressLint("ViewConstructor")
class Spedometer(context: Context, private val diMobil: Boolean) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val teks = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Color.WHITE }
    private val tebal = Typeface.create("sans-serif-medium", Typeface.BOLD)
    private val busur = RectF()
    private var tampil = 0f
    private var tujuan = 0f
    private var gerak: ValueAnimator? = null
    private val aksen = Tema.palet(context).aksen

    private val ubah: () -> Unit = { segarkan() }
    /** Tanpa bacaan baru pun tampilan diperiksa, supaya angka lama tidak tertinggal di layar. */
    private val detak = object : Runnable { override fun run() { segarkan(); postDelayed(this, 2000) } }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Laju.muat(context); Laju.pendengar.add(ubah)
        tampil = Laju.sekarang() ?: 0f; tujuan = tampil
        detak.run()
    }

    override fun onDetachedFromWindow() {
        Laju.pendengar.remove(ubah); removeCallbacks(detak); gerak?.cancel()
        super.onDetachedFromWindow()
    }

    private var terakhir = ""
    private fun segarkan() {
        val k = Laju.sekarang() ?: 0f
        if (!isShown) { tampil = k; tujuan = k; terakhir = ""; return }
        if (abs(k - tujuan) >= 0.5f || (k == 0f && tujuan != 0f)) {
            tujuan = k
            gerak?.cancel()
            gerak = ValueAnimator.ofFloat(tampil, k).apply {
                duration = 400
                addUpdateListener { tampil = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        val kini = "${Laju.sekarang() == null}|${Laju.keterangan(context, diMobil)}|${perjalanan()}"
        if (kini != terakhir) { terakhir = kini; contentDescription = "Spedometer ${Math.round(k)} km/j, ${perjalanan()}"; invalidate() }
    }

    private fun perjalanan(): String {
        val m = Laju.jalanMs / 60_000
        val waktu = if (m >= 60) "${m / 60} j ${m % 60} mnt" else "$m mnt"
        return String.format(java.util.Locale("id", "ID"), "%.1f km  ·  %s", Laju.meter / 1000, waktu) + (Laju.rataRata().let { if (it > 0) "  ·  rata-rata $it" else "" })
    }

    private fun warna(k: Float) = when { k < 100 -> aksen[1]; k < 120 -> 0xFFFFC857.toInt(); else -> 0xFFFF5A5A.toInt() }

    private fun tulis(c: Canvas, s: String, x: Float, y: Float, ukuran: Float, warna: Int, lebarMaks: Float, huruf: Typeface = Typeface.DEFAULT) {
        teks.typeface = huruf; teks.textSize = ukuran; teks.color = warna
        val l = teks.measureText(s)
        if (l > lebarMaks) teks.textSize = ukuran * lebarMaks / l
        c.drawText(s, x, y, teks)
    }

    override fun onDraw(c: Canvas) {
        val dp = resources.displayMetrics.density
        val bawah = 30 * dp // baris perjalanan
        val w = width.toFloat(); val h = height - bawah
        val r = min(w / 2, h / (1 + SISA)) - 10 * dp
        if (r <= 0) return
        val cx = w / 2; val cy = (h - r * (1 + SISA)) / 2 + r
        val ada = Laju.sekarang() != null
        val k = tampil.coerceIn(0f, MAKS)

        busur.set(cx - r, cy - r, cx + r, cy + r)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = r * 0.055f
        p.shader = null; p.color = 0x26FFFFFF
        c.drawArc(busur, AWAL, SAPU, false, p)
        if (ada && k > 0.5f) {
            p.color = Color.WHITE // gradasi ikut pudar bila warna dasarnya tembus pandang
            p.shader = SweepGradient(cx, cy, intArrayOf(aksen[0], warna(k)), floatArrayOf(0f, (SAPU * k / MAKS / 360f).coerceAtLeast(0.02f))).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setRotate(AWAL - 4, cx, cy) })
            }
            c.drawArc(busur, AWAL, SAPU * k / MAKS, false, p)
            p.shader = null
        }
        // Garis dan angka skala
        var v = 0
        while (v <= MAKS) {
            val a = Math.toRadians((AWAL + SAPU * v / MAKS).toDouble()); val co = cos(a).toFloat(); val si = sin(a).toFloat()
            val besar = v % 20 == 0
            p.strokeWidth = (if (besar) 2f else 1f) * dp; p.color = if (besar) 0xCCFFFFFF.toInt() else 0x66FFFFFF
            val luar = r * 0.93f; val dalam = r * (if (besar) 0.85f else 0.89f)
            c.drawLine(cx + co * luar, cy + si * luar, cx + co * dalam, cy + si * dalam, p)
            if (besar && (r > 70 * dp || v % 40 == 0)) tulis(c, "$v", cx + co * r * 0.72f, cy + si * r * 0.72f + r * 0.04f, r * 0.12f, 0xB3FFFFFF.toInt(), r)
            v += 10
        }
        tulis(c, if (ada) "${Math.round(tampil)}" else "––", cx, cy + r * 0.14f, r * 0.52f, if (ada) Color.WHITE else 0x80FFFFFF.toInt(), r, tebal)
        tulis(c, "km/j", cx, cy + r * 0.34f, r * 0.14f, 0xB3FFFFFF.toInt(), r)
        tulis(c, Laju.keterangan(context, diMobil), cx, cy + r * 0.66f, r * 0.12f, if (ada) 0x99FFFFFF.toInt() else 0xFFFFC857.toInt(), if (ada) r else r * 1.5f)
        tulis(c, perjalanan(), cx, height - 11 * dp, 14 * dp, 0xDDFFFFFF.toInt(), w - 24 * dp)
    }

    private companion object { const val MAKS = 180f; const val AWAL = 150f; const val SAPU = 240f; const val SISA = 0.72f }
}
