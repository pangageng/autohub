package id.autohub.app.hub

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.concurrent.Executors

/**
 * File seperti Files by Google: kategori di atas (Unduhan, Gambar, Video, Audio, Dokumen, Kamera, WhatsApp, Penyimpanan),
 * folder dengan tombol naik, urutkan (terbaru, nama, ukuran), gambar mini, hapus dengan konfirmasi.
 * Foto/video dibuka di penampil Galeri (bisa digeser), PDF dan teks dibuka di AutoHub, jenis lain lewat aplikasi di HP.
 */
@SuppressLint("ViewConstructor")
class FilesPanel(
    context: Context,
    private val onOpen: (Entry, List<Entry>) -> Unit,
    private val confirm: (String, () -> Unit) -> Unit,
) : LinearLayout(context) {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val root = Environment.getExternalStorageDirectory()
    private val adapter = FileAdapter()
    private val pathView = TextView(context)
    private val upBtn = TextView(context)
    private val sortBtn = TextView(context)
    private val empty = TextView(context)
    private val chips = LinearLayout(context)
    private var items: List<Entry> = emptyList()
    private var category = "storage"
    private var dir: File = root
    private var sort = context.getSharedPreferences("files", Context.MODE_PRIVATE).getString("sort", "baru") ?: "baru"

    private val cats = listOf(
        "storage" to "🏠 Penyimpanan", "download" to "⬇️ Unduhan", "image" to "🖼 Gambar", "video" to "🎬 Video",
        "audio" to "🎵 Audio", "doc" to "📄 Dokumen", "camera" to "📷 Kamera", "wa" to "💬 WhatsApp",
    )

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF101418.toInt())
        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(12), dp(4)) }
        top.addView(TextView(context).apply { text = "📁  File"; textSize = 20f; setTextColor(Color.WHITE) }, LayoutParams(0, -2, 1f))
        sortBtn.apply { textSize = 15f; setTextColor(Color.WHITE); setPadding(dp(14), dp(8), dp(14), dp(8)); background = pill(0x33FFFFFF); setOnClickListener { nextSort() } }
        top.addView(sortBtn)
        addView(top)
        chips.setPadding(dp(12), 0, dp(12), 0)
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        val pathRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(6), dp(16), dp(2)) }
        upBtn.apply { text = "⬆ Naik"; textSize = 15f; setTextColor(Color.WHITE); setPadding(dp(14), dp(6), dp(14), dp(6)); background = pill(0x33FFFFFF); setOnClickListener { up() } }
        pathRow.addView(upBtn)
        pathView.apply { textSize = 14f; setTextColor(Color.LTGRAY); setSingleLine(true); setPadding(dp(10), 0, 0, 0) }
        pathRow.addView(pathView, LayoutParams(0, -2, 1f))
        addView(pathRow)
        empty.apply { textSize = 16f; setTextColor(Color.GRAY); gravity = Gravity.CENTER; setPadding(0, dp(40), 0, 0); visibility = GONE }
        addView(empty)
        addView(RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context); adapter = this@FilesPanel.adapter; itemAnimator = null; setHasFixedSize(true)
        }, LayoutParams(-1, 0, 1f))
        renderChips(); updateSortLabel(); load()
    }

    /** Kembali: naik satu folder dulu, baru keluar dari File (seperti di HP). */
    fun back(): Boolean {
        if (category == "storage" && dir != root && dir.parentFile != null) { up(); return true }
        return false
    }

    fun reload() = load()

    private fun up() {
        if (category != "storage" || dir == root) return
        dir = dir.parentFile ?: root; load()
    }

    private fun renderChips() {
        chips.removeAllViews()
        cats.forEach { (k, label) ->
            chips.addView(TextView(context).apply {
                text = label; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = pill(if (k == category) 0xFF2F80ED.toInt() else 0x26FFFFFF)
                setOnClickListener { pick(k) }
            }, LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
    }

    private fun pick(k: String) {
        category = k
        dir = when (k) {
            "download" -> File(root, Environment.DIRECTORY_DOWNLOADS)
            "camera" -> File(root, "DCIM/Camera").takeIf { it.isDirectory } ?: File(root, "DCIM")
            "wa" -> listOf("Android/media/com.whatsapp/WhatsApp/Media", "WhatsApp/Media").map { File(root, it) }.firstOrNull { it.isDirectory } ?: root
            else -> root
        }
        if (k == "download" || k == "camera" || k == "wa") category = "storage"
        renderChips(); load()
    }

    private fun nextSort() {
        sort = when (sort) { "baru" -> "nama"; "nama" -> "ukuran"; else -> "baru" }
        context.getSharedPreferences("files", Context.MODE_PRIVATE).edit().putString("sort", sort).apply()
        updateSortLabel(); items = sorted(items); adapter.notifyDataSetChanged()
    }

    private fun updateSortLabel() { sortBtn.text = "↕ " + when (sort) { "nama" -> "Nama"; "ukuran" -> "Ukuran"; else -> "Terbaru" } }

    private fun sorted(l: List<Entry>): List<Entry> = when (sort) {
        "nama" -> l.sortedWith(compareBy<Entry>({ it.kind != Entry.Kind.FOLDER }, { it.title.lowercase() }))
        "ukuran" -> l.sortedWith(compareBy<Entry>({ it.kind != Entry.Kind.FOLDER }, { -(it.file?.length() ?: 0L) }))
        else -> l.sortedWith(compareBy<Entry>({ it.kind != Entry.Kind.FOLDER }, { -(it.file?.lastModified() ?: 0L) }))
    }

    private fun load() {
        val inFolder = category == "storage"
        upBtn.visibility = if (inFolder && dir != root) VISIBLE else GONE
        pathView.text = if (inFolder) "Penyimpanan" + dir.absolutePath.removePrefix(root.absolutePath) else cats.first { it.first == category }.second
        empty.text = "Memuat…"; empty.visibility = VISIBLE
        val cat = category; val d = dir
        io.execute {
            val list = if (cat == "storage") listDir(d) else byType(cat)
            main.post {
                if (cat != category || d != dir) return@post
                items = sorted(list); adapter.notifyDataSetChanged()
                empty.text = if (Environment.isExternalStorageManager()) "Kosong" else "Kosong, atau AutoHub belum diizinkan membaca semua file (buka AutoHub di HP)"
                empty.visibility = if (items.isEmpty()) VISIBLE else GONE
            }
        }
    }

    private fun entry(f: File): Entry {
        val kind = if (f.isDirectory) Entry.Kind.FOLDER else kindOf(f.name)
        val sub = if (f.isDirectory) "${f.list()?.count { !it.startsWith(".") } ?: 0} item"
            else "${MediaQueries.humanSize(f.length())} · ${fmt.format(java.util.Date(f.lastModified()))}"
        return Entry(f.name, sub, Uri.fromFile(f), kind, f)
    }

    private fun listDir(d: File) = (d.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }.map { entry(it) }

    /** Semua file satu jenis di HP (lewat indeks media Android, berisi path asli). */
    private fun byType(cat: String): List<Entry> {
        val sel = when (cat) {
            "image" -> "${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}"
            "video" -> "${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"
            "audio" -> "${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}"
            else -> DOC_EXT.joinToString(" OR ") { "${MediaStore.Files.FileColumns.DATA} LIKE '%.$it'" }
        }
        val out = mutableListOf<Entry>()
        try {
            context.contentResolver.query(MediaStore.Files.getContentUri("external"), arrayOf(MediaStore.Files.FileColumns.DATA),
                sel, null, "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")?.use { c ->
                while (c.moveToNext() && out.size < 3000) {
                    val f = File(c.getString(0) ?: continue)
                    if (f.isFile) out += entry(f)
                }
            }
        } catch (t: Throwable) { android.util.Log.w("AutoHub", "FILE kategori $cat gagal: $t") }
        return out
    }

    private fun open(e: Entry) {
        if (e.kind == Entry.Kind.FOLDER) { e.file?.let { if (category != "storage") { category = "storage"; renderChips() }; dir = it; load() }; return }
        onOpen(e, items)
    }

    private fun delete(e: Entry) {
        val f = e.file ?: return
        confirm("Hapus \"${e.title}\"${if (f.isDirectory) " beserta isinya" else ""}?") {
            io.execute {
                val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
                if (ok) try { context.contentResolver.delete(MediaStore.Files.getContentUri("external"), "${MediaStore.Files.FileColumns.DATA}=?", arrayOf(f.absolutePath)) } catch (_: Throwable) {}
                main.post { load() }
            }
        }
    }

    private inner class FileAdapter : RecyclerView.Adapter<FileAdapter.H>() {
        inner class H(val row: LinearLayout, val inner: EntryAdapter.Holder, val del: TextView) : RecyclerView.ViewHolder(row)
        private val base = EntryAdapter(false) { open(it) }
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): H {
            val h = base.onCreateViewHolder(parent, viewType)
            val row = LinearLayout(parent.context).apply { gravity = Gravity.CENTER_VERTICAL; layoutParams = RecyclerView.LayoutParams(-1, dp(68)) }
            h.root.layoutParams = LayoutParams(0, -1, 1f)
            row.addView(h.root)
            val del = TextView(parent.context).apply {
                text = "🗑"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            }
            row.addView(del, LayoutParams(dp(60), -1))
            return H(row, h, del)
        }
        override fun onBindViewHolder(h: H, position: Int) {
            base.items = items
            base.onBindViewHolder(h.inner, position)
            h.del.setOnClickListener { delete(items[position]) }
        }
    }

    private fun pill(color: Int) = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(color) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        val DOC_EXT = listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "odt", "rtf", "epub", "apk", "zip")
        val TEXT_EXT = setOf("txt", "log", "csv", "json", "md", "m3u", "xml", "ini", "srt")
        private val fmt = java.text.SimpleDateFormat("d MMM yyyy HH:mm", java.util.Locale("id"))
    }
}

/** PDF dibuka di AutoHub: halaman disusun ke bawah, cukup digulir. */
@SuppressLint("ViewConstructor")
class PdfPanel(context: Context, file: File) : FrameLayout(context) {
    private val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var closed = false

    init {
        setBackgroundColor(0xFF202326.toInt())
        addView(ScrollView(context).apply { addView(col) }, LayoutParams(-1, -1))
        val w = resources.displayMetrics.widthPixels.coerceAtMost(1600)
        Thread {
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { r ->
                        for (i in 0 until minOf(r.pageCount, 60)) {
                            if (closed) break
                            val bmp = r.openPage(i).use { p ->
                                val h = (w.toFloat() * p.height / p.width).toInt()
                                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                                    b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                            main.post { col.addView(ImageView(context).apply { setImageBitmap(bmp); adjustViewBounds = true },
                                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 12 }) }
                        }
                    }
                }
            } catch (t: Throwable) {
                main.post { col.addView(TextView(context).apply { text = "PDF tidak bisa dibuka: ${t.message}"; setTextColor(Color.WHITE); textSize = 17f }) }
            }
        }.start()
    }

    fun release() { closed = true }
}

/** Teks (txt, log, csv, json…) dibuka di AutoHub. */
@SuppressLint("ViewConstructor")
class TextFilePanel(context: Context, file: File) : ScrollView(context) {
    init {
        setBackgroundColor(0xFF101418.toInt())
        val t = TextView(context).apply { setTextColor(Color.WHITE); textSize = 16f; setPadding(32, 24, 32, 48); setTextIsSelectable(false) }
        addView(t)
        Thread {
            val s = try { file.inputStream().use { String(it.readNBytes(300_000)) } } catch (e: Throwable) { "Tidak bisa dibuka: ${e.message}" }
            post { t.text = s }
        }.start()
    }
}
