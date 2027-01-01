package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.View

/** Warna satu tema gaya Dinamis: latar, tiga semburat cahaya, garis tepi kotak, dan warna spedometer. */
class Palet(val id: String, val nama: String, val malam: Int, val siang: Int, val cahaya: IntArray, val tepi: IntArray, val aksen: IntArray)

object Tema {
    private fun w(c: Long) = c.toInt()
    val PALET = listOf(
        Palet("aurora", "Aurora", w(0xFF090C12), w(0xFF111A2B), intArrayOf(0x1F6F78, 0x5B2A86, 0x1E3F7A),
            intArrayOf(w(0xFF3DDCC8), 0x66FFFFFF, w(0xFFB06BFF), w(0xFFFFC857)), intArrayOf(w(0xFF3DA9FC), w(0xFF3DDCC8))),
        Palet("grafit", "Grafit", w(0xFF0B0C0E), w(0xFF1C1F24), intArrayOf(0x3C434D, 0x2B3038, 0x444B55),
            intArrayOf(w(0xFFD5DAE1), 0x40FFFFFF, w(0xFF8C95A3), w(0xFFF2F4F7)), intArrayOf(w(0xFF8C95A3), w(0xFFF2F4F7))),
        Palet("bara", "Bara", w(0xFF100708), w(0xFF241013), intArrayOf(0x6B1420, 0x8A2A12, 0x3D0E1E),
            intArrayOf(w(0xFFFF3B4E), 0x55FFFFFF, w(0xFFFF7A3D), w(0xFFFFC857)), intArrayOf(w(0xFFFF7A3D), w(0xFFFF3B4E))),
        Palet("zamrud", "Zamrud", w(0xFF06100C), w(0xFF0E2119), intArrayOf(0x1C6B4A, 0x54601C, 0x0F4F57),
            intArrayOf(w(0xFF35E08B), 0x55FFFFFF, w(0xFFD9C25A), w(0xFF2FD3D0)), intArrayOf(w(0xFF2FD3D0), w(0xFF35E08B))),
        Palet("sakura", "Sakura", w(0xFF120913), w(0xFF27152B), intArrayOf(0x8A2F6B, 0x5A3296, 0x7A2F45),
            intArrayOf(w(0xFFFF8AC6), 0x66FFFFFF, w(0xFFC79BFF), w(0xFFFFC1A6)), intArrayOf(w(0xFFC79BFF), w(0xFFFF8AC6))),
    )

    fun palet(c: Context): Palet = HomeTheme.prefs(c).getString("palet", null).let { id -> PALET.firstOrNull { it.id == id } } ?: PALET[0]

    /** Semua pilihan dalam satu daftar: lima warna gaya Dinamis, lalu dua gaya lama. */
    val PILIHAN: List<Pair<String, String>> = PALET.map { it.id to it.nama } +
        listOf(HomeTheme.STYLE_TABLET to "Tablet", HomeTheme.STYLE_AIBOX to "AI Box")

    fun terpilih(c: Context) = HomeTheme.style(c).let { if (it == HomeTheme.STYLE_DINAMIS) palet(c).id else it }

    fun pilih(c: Context, id: String) {
        val e = HomeTheme.prefs(c).edit()
        if (PALET.any { it.id == id }) e.putString("gaya", HomeTheme.STYLE_DINAMIS).putString("palet", id) else e.putString("gaya", id)
        e.apply()
    }

    /** Setelan tampilan: bila berubah, layar utama di HP dan di mobil digambar ulang. */
    val KUNCI = setOf("gaya", "palet", "theme", "wall", "round", "order", "hidden")
}

/** Gambar kecil sebuah tema, digambar dengan warna yang sama dengan layar utamanya. */
@SuppressLint("ViewConstructor")
class ContohTema(context: Context, private val id: String) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val potong = Path()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val d = resources.displayMetrics.density
        potong.reset(); potong.addRoundRect(RectF(0f, 0f, w, h), 12 * d, 12 * d, Path.Direction.CW)
        c.save(); c.clipPath(potong)
        val palet = Tema.PALET.firstOrNull { it.id == id }
        val latar = when {
            palet != null -> LatarDinamis(malam = true, palet)
            id == HomeTheme.STYLE_AIBOX -> GradientDrawable().apply { setColor(0xFF0D1117.toInt()) }
            else -> GradientDrawable(GradientDrawable.Orientation.TL_BR, HomeTheme.WALLS.values.first())
        }
        latar.setBounds(0, 0, width, height); latar.draw(c)
        fun kotak(l: Float, a: Float, r: Float, b: Float, warna: Int) {
            val k = RectF(l * w, a * h, r * w, b * h)
            if (palet == null) { p.style = Paint.Style.FILL; p.color = warna; c.drawRoundRect(k, 4 * d, 4 * d, p); return }
            KotakCahaya(intArrayOf(WarnaIkon.gelap(warna, 0.5f), WarnaIkon.gelap(warna, 0.25f)), palet.tepi, 5 * d, d)
                .apply { setBounds(k.left.toInt(), k.top.toInt(), k.right.toInt(), k.bottom.toInt()) }.draw(c)
        }
        val ikon = intArrayOf(0xFFE0002A.toInt(), 0xFFB0060F.toInt(), 0xFFE0703A.toInt(), 0xFF7B5CFF.toInt(), 0xFF34C77B.toInt(), 0xFFFFC845.toInt(), 0xFF2E8BEA.toInt(), 0xFF3DD6C6.toInt())
        if (palet != null) {
            kotak(0.03f, 0.08f, 0.29f, 0.62f, 0xFF1B2433.toInt()); kotak(0.03f, 0.67f, 0.29f, 0.93f, 0xFF1B2433.toInt())
            p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.strokeCap = Paint.Cap.ROUND; p.color = palet.aksen[1]
            val r = minOf(w * 0.09f, h * 0.19f)
            c.drawArc(0.16f * w - r, 0.37f * h - r, 0.16f * w + r, 0.37f * h + r, 150f, 150f, false, p)
            for (i in 0..2) kotak(0.32f + i * 0.155f, 0.08f, 0.46f + i * 0.155f, 0.55f, ikon[i])
            kotak(0.785f, 0.08f, 0.97f, 0.55f, 0xFF2A3550.toInt())
            for (i in 0..2) kotak(0.32f + i * 0.22f, 0.6f, 0.525f + i * 0.22f, 0.93f, ikon[4 + i])
        } else {
            val tablet = id == HomeTheme.STYLE_TABLET
            if (!tablet) kotak(0f, 0f, 0.08f, 1f, 0xFF1E2731.toInt())
            kotak(if (tablet) 0.05f else 0.12f, 0.14f, 0.36f, if (tablet) 0.3f else 0.45f, if (tablet) Color.WHITE else 0xFF232B36.toInt())
            kotak(if (tablet) 0.05f else 0.12f, 0.5f, 0.36f, 0.72f, if (tablet) 0x55FFFFFF else 0xFF2A3B6E.toInt())
            for (i in 0..7) { val x = 0.43f + (i % 4) * 0.135f; val y = 0.14f + (i / 4) * 0.34f; kotak(x, y, x + 0.1f, y + 0.24f, ikon[i]) }
        }
        c.restore()
    }
}
