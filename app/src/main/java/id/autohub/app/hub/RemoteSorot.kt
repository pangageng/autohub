package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.hypot

enum class Arah(val dx: Int, val dy: Int) { ATAS(0, -1), BAWAH(0, 1), KIRI(-1, 0), KANAN(1, 0) }

/** Yang bisa dipilih remote di layar mobil, dalam piksel layar itu. */
class Sasaran(val kotak: RectF, val nama: String)

/** Mencari tombol, ikon, dan tautan yang sedang terlihat, lalu memilih yang terdekat ke arah yang ditekan. */
object Sasarans {
    /** Tombol asli AutoHub. Yang tertutup menu atau keyboard di atasnya tidak ikut. */
    fun asli(akar: ViewGroup): List<Sasaran> {
        val asal = IntArray(2).also { akar.getLocationInWindow(it) }
        class Isi(val v: View, val k: RectF, val jalur: List<View>)
        val semua = ArrayList<Isi>()
        fun telusuri(v: View, jalur: List<View>) {
            if (v.visibility != View.VISIBLE || v.alpha < 0.05f) return
            val r = android.graphics.Rect()
            if (v !== akar) {
                if (!v.getGlobalVisibleRect(r)) return
                r.offset(-asal[0], -asal[1])
                if (v.isClickable || v.hasOnClickListeners() || v.parent is AdapterView<*>) semua += Isi(v, RectF(r), jalur)
            }
            if (v is ViewGroup && v !is WebView) { val j = jalur + v; for (i in 0 until v.childCount) telusuri(v.getChildAt(i), j) }
        }
        telusuri(akar, emptyList())
        val luas = akar.width.toFloat() * akar.height
        val kecil = 14 * akar.resources.displayMetrics.density
        return semua.filterIndexed { i, a ->
            a.v !is WebView && a.v !is AdapterView<*> && a.k.width() >= kecil && a.k.height() >= kecil && a.k.width() * a.k.height() < luas * 0.6f &&
                (i + 1 until semua.size).none { n -> val b = semua[n]; b.k.contains(a.k.centerX(), a.k.centerY()) && a.v !in b.jalur }
        }.map { Sasaran(it.k, nama(it.v)) }
    }

    private fun nama(v: View): String = (v.contentDescription ?: (v as? TextView)?.text)?.toString()?.takeIf { it.isNotBlank() }
        ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { i -> nama(g.getChildAt(i)).ifEmpty { null } } }.orEmpty()

    /** Sasaran berikutnya dari [kini]; null bila di arah itu sudah tidak ada. Tanpa [kini]: yang paling dekat ke tengah layar. */
    fun berikutnya(kini: RectF?, arah: Arah, semua: List<Sasaran>, lebar: Int, tinggi: Int): Sasaran? {
        fun jarak(s: Sasaran, x: Float, y: Float) = hypot(s.kotak.centerX() - x, s.kotak.centerY() - y)
        if (kini == null) return semua.minByOrNull { jarak(it, lebar / 2f, tinggi / 2f) }
        return semua.mapNotNull { s ->
            val b = s.kotak
            // Maju = jarak dari tepi ke tepi di arah yang ditekan; yang sejajar didahulukan
            val maju = when (arah) {
                Arah.ATAS -> kini.top - b.bottom; Arah.BAWAH -> b.top - kini.bottom
                Arah.KIRI -> kini.left - b.right; Arah.KANAN -> b.left - kini.right
            }
            val pusat = (b.centerX() - kini.centerX()) * arah.dx + (b.centerY() - kini.centerY()) * arah.dy
            val tebal = if (arah.dx != 0) minOf(kini.width(), b.width()) else minOf(kini.height(), b.height())
            if (pusat <= 1f || maju < -tebal / 2) return@mapNotNull null
            val samping = if (arah.dx != 0) maxOf(0f, b.top - kini.bottom, kini.top - b.bottom) else maxOf(0f, b.left - kini.right, kini.left - b.right)
            val geser = if (arah.dx != 0) abs(b.centerY() - kini.centerY()) else abs(b.centerX() - kini.centerX())
            s to maxOf(0f, maju) + samping * 4 + geser * 0.3f
        }.minByOrNull { it.second }?.first
    }

    /** Tidak ada tombol lagi di arah itu: daftar yang masih bisa digulir, digulir. */
    fun gulir(akar: ViewGroup, arah: Arah): Boolean {
        for (i in akar.childCount - 1 downTo 0) {
            val v = akar.getChildAt(i)
            if (v.visibility != View.VISIBLE || v is WebView) continue
            val bisa = if (arah.dx != 0) v.canScrollHorizontally(arah.dx) else v.canScrollVertically(arah.dy)
            val px = (v.width * 0.6f).toInt() * arah.dx; val py = (v.height * 0.6f).toInt() * arah.dy
            if (bisa) when (v) {
                is ScrollView -> { v.smoothScrollBy(0, py); return true }
                is HorizontalScrollView -> { v.smoothScrollBy(px, 0); return true }
                is RecyclerView -> { v.smoothScrollBy(px, py); return true }
                is AbsListView -> { v.smoothScrollBy(py, 250); return true }
            }
            if (v is ViewGroup && gulir(v, arah)) return true
        }
        return false
    }

    /** Tautan, tombol, dan kolom halaman web yang terlihat: {w: lebar halaman, p: video layar penuh, r: [[kiri, atas, lebar, tinggi, nama]]}. */
    const val WEB_JS = """(()=>{const out=[];const S='a[href],button,input:not([type=hidden]),textarea,select,summary,[role=button],[role=link],[role=tab],[role=option],[role=checkbox],[role=menuitem],[role=searchbox],[role=combobox],[contenteditable=true],[onclick],[tabindex]:not([tabindex="-1"]),video';
const w=innerWidth,h=innerHeight;for(const e of document.querySelectorAll(S)){if(out.length>=250)break;const r=e.getBoundingClientRect();
const l=Math.max(0,r.left),t=Math.max(0,r.top),R=Math.min(w,r.right),b=Math.min(h,r.bottom);if(R-l<14||b-t<14||(R-l)*(b-t)>w*h*0.7)continue;
const k=document.elementFromPoint((l+R)/2,(t+b)/2);if(!k||!(e===k||e.contains(k)||(k.contains(e)&&e.tagName==='VIDEO')))continue;
if(out.some(o=>Math.abs(o[0]-l)<4&&Math.abs(o[1]-t)<4&&Math.abs(o[2]-(R-l))<8&&Math.abs(o[3]-(b-t))<8))continue;
const v=window.visualViewport,z=v?v.scale:1,ox=v?v.offsetLeft:0,oy=v?v.offsetTop:0;
out.push([Math.round((l-ox)*z),Math.round((t-oy)*z),Math.round((R-l)*z),Math.round((b-t)*z),(e.getAttribute('aria-label')||e.innerText||e.placeholder||e.tagName).trim().slice(0,40)])}
return JSON.stringify({w:w,p:!!document.fullscreenElement,r:out})})()"""

    const val GULIR_JS = """(()=>{const X=DX,Y=DY;let e=document.elementFromPoint(innerWidth/2,innerHeight/2);
while(e&&e!==document.body&&e!==document.documentElement){const c=getComputedStyle(e);
if(Y&&/(auto|scroll)/.test(c.overflowY)&&e.scrollHeight>e.clientHeight+4||X&&/(auto|scroll)/.test(c.overflowX)&&e.scrollWidth>e.clientWidth+4){e.scrollBy({left:X*e.clientWidth*.7,top:Y*e.clientHeight*.7,behavior:'smooth'});return 'kotak'}e=e.parentElement}
window.scrollBy({left:X*innerWidth*.7,top:Y*innerHeight*.7,behavior:'smooth'});return 'halaman'})()"""
}

/** Bingkai pilihan dan titik penunjuk remote, digambar di atas layar mobil. Tidak menerima sentuhan. */
@SuppressLint("ViewConstructor")
class RemoteSorot(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    var kotak: RectF? = null; private set
    private var px = -1f; private var py = -1f
    private val garis = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4 * d; color = 0xFF4DA3FF.toInt() }
    private val tepi = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 8 * d; color = 0xAA000000.toInt() }
    private val isi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE64DA3FF.toInt() }
    private val sembunyi = Runnable { visibility = GONE }

    init { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO; visibility = GONE }

    private fun tampil() { visibility = VISIBLE; bringToFront(); invalidate(); removeCallbacks(sembunyi); postDelayed(sembunyi, 8000) }
    fun sorot(k: RectF) { kotak = k; px = -1f; tampil() }
    fun lupakan() { kotak = null; px = -1f; visibility = GONE }

    fun gerak(dx: Float, dy: Float) {
        kotak = null
        if (px < 0) { px = width / 2f; py = height / 2f }
        px = (px + dx).coerceIn(1f, maxOf(1f, width - 1f)); py = (py + dy).coerceIn(1f, maxOf(1f, height - 1f))
        tampil()
    }
    /** Titik yang ditekan: penunjuk touchpad, atau tengah pilihan. */
    fun titik(): Pair<Float, Float>? = when { visibility != VISIBLE -> null; px >= 0 -> px to py; else -> kotak?.let { it.centerX() to it.centerY() } }

    override fun onDraw(c: Canvas) {
        kotak?.let { k ->
            val r = RectF(k).apply { inset(-2 * d, -2 * d) }
            r.intersect(4 * d, 4 * d, width - 4 * d, height - 4 * d)
            c.drawRoundRect(r, 10 * d, 10 * d, tepi); c.drawRoundRect(r, 10 * d, 10 * d, garis)
        }
        if (px >= 0) { c.drawCircle(px, py, 12 * d, isi); c.drawCircle(px, py, 12 * d, tepi.also { it.strokeWidth = 3 * d }); tepi.strokeWidth = 8 * d }
    }
}
