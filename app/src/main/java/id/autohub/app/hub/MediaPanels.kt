package id.autohub.app.hub

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.concurrent.Executors

/** Satu item media/file yang bisa ditampilkan di daftar. */
data class Entry(
    val title: String,
    val subtitle: String,
    val uri: Uri,
    val kind: Kind,
    val file: File? = null,
) {
    enum class Kind { FOLDER, IMAGE, VIDEO, AUDIO, OTHER }
}

private val ioPool = Executors.newFixedThreadPool(3)
private val mainHandler = Handler(Looper.getMainLooper())
private val thumbCache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

fun kindOf(name: String): Entry.Kind {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "jpg", "jpeg", "png", "webp", "gif", "heic", "bmp" -> Entry.Kind.IMAGE
        "mp4", "mkv", "webm", "3gp", "mov", "avi", "ts" -> Entry.Kind.VIDEO
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus" -> Entry.Kind.AUDIO
        else -> Entry.Kind.OTHER
    }
}

private fun icon(kind: Entry.Kind) = when (kind) {
    Entry.Kind.FOLDER -> "📁"; Entry.Kind.IMAGE -> "🖼"; Entry.Kind.VIDEO -> "🎬"
    Entry.Kind.AUDIO -> "🎵"; Entry.Kind.OTHER -> "📄"
}

private fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

/** Daftar/grid yang dipakai File Manager, Galeri, dan Media. */
class EntryAdapter(
    private val grid: Boolean,
    private val onClick: (Entry) -> Unit,
) : RecyclerView.Adapter<EntryAdapter.Holder>() {

    var items: List<Entry> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class Holder(val root: LinearLayout, val thumb: ImageView, val title: TextView, val sub: TextView) :
        RecyclerView.ViewHolder(root) { var key: String? = null }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val c = parent.context
        val root = LinearLayout(c).apply {
            orientation = if (grid) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (grid) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
            setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6))
            layoutParams = RecyclerView.LayoutParams(-1, if (grid) dp(c, 150) else dp(c, 64))
        }
        val thumb = ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { cornerRadius = dp(c, 8).toFloat(); setColor(0xFF2B3440.toInt()) }
            clipToOutline = true
        }
        root.addView(thumb, if (grid) LinearLayout.LayoutParams(-1, dp(c, 112))
            else LinearLayout.LayoutParams(dp(c, 52), dp(c, 52)))
        val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(c, 10), 0, 0, 0) }
        val title = TextView(c).apply { textSize = if (grid) 13f else 17f; setTextColor(Color.WHITE); setSingleLine(true) }
        val sub = TextView(c).apply { textSize = 13f; setTextColor(Color.GRAY); setSingleLine(true) }
        texts.addView(title)
        if (!grid) texts.addView(sub)
        root.addView(texts, LinearLayout.LayoutParams(if (grid) -1 else 0, -2, if (grid) 0f else 1f))
        return Holder(root, thumb, title, sub)
    }

    override fun onBindViewHolder(h: Holder, position: Int) {
        val e = items[position]
        h.title.text = if (grid) e.title else "${icon(e.kind)}  ${e.title}"
        h.sub.text = e.subtitle
        h.root.setOnClickListener { onClick(e) }
        h.thumb.setImageDrawable(null)
        val key = e.uri.toString()
        h.key = key
        if (e.kind != Entry.Kind.IMAGE && e.kind != Entry.Kind.VIDEO) return
        thumbCache.get(key)?.let { h.thumb.setImageBitmap(it); return }
        val c = h.root.context.applicationContext
        val size = if (grid) 256 else 128
        ioPool.execute {
            val bmp = try {
                if (e.file != null) {
                    if (e.kind == Entry.Kind.IMAGE) decodeSampled(e.file.absolutePath, size)
                    else android.media.ThumbnailUtils.createVideoThumbnail(e.file, Size(size, size), null)
                } else c.contentResolver.loadThumbnail(e.uri, Size(size, size), null)
            } catch (_: Throwable) { null }
            if (bmp != null) {
                thumbCache.put(key, bmp)
                mainHandler.post { if (h.key == key) h.thumb.setImageBitmap(bmp) }
            }
        }
    }
}

fun decodeSampled(path: String, target: Int): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, o)
    var s = 1
    while (o.outWidth / (s * 2) >= target && o.outHeight / (s * 2) >= target) s *= 2
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
}

/** Panel daftar dengan judul. */
class ListPanel(context: Context, title: String, grid: Boolean, onClick: (Entry) -> Unit) : LinearLayout(context) {
    val adapter = EntryAdapter(grid, onClick)
    private val header = TextView(context)
    private val empty = TextView(context)

    init {
        orientation = VERTICAL
        header.apply {
            text = title; textSize = 18f; setTextColor(Color.WHITE)
            setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 6))
        }
        addView(header)
        empty.apply {
            text = "Memuat…"; textSize = 16f; setTextColor(Color.GRAY); gravity = Gravity.CENTER
            setPadding(0, dp(context, 40), 0, 0)
        }
        addView(empty, LayoutParams(-1, -2))
        val rv = RecyclerView(context).apply {
            layoutManager = if (grid) GridLayoutManager(context, 5) else LinearLayoutManager(context)
            adapter = this@ListPanel.adapter
            setHasFixedSize(true)
            itemAnimator = null // anti berkedip saat daftar diperbarui
        }
        addView(rv, LayoutParams(-1, 0, 1f))
    }

    fun setTitle(t: String) { header.text = t }

    fun show(items: List<Entry>, emptyText: String) {
        adapter.items = items
        empty.text = emptyText
        empty.visibility = if (items.isEmpty()) VISIBLE else GONE
    }
}

object MediaQueries {
    fun load(context: Context, kinds: Set<Entry.Kind>, done: (List<Entry>) -> Unit) {
        ioPool.execute {
            val out = mutableListOf<Entry>()
            try {
                if (Entry.Kind.IMAGE in kinds) query(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, Entry.Kind.IMAGE, out)
                if (Entry.Kind.VIDEO in kinds) query(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Entry.Kind.VIDEO, out)
                if (Entry.Kind.AUDIO in kinds) query(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Entry.Kind.AUDIO, out)
            } catch (_: Throwable) {}
            val sorted = out.sortedByDescending { it.subtitle }
            mainHandler.post { done(sorted) }
        }
    }

    private fun query(c: Context, base: Uri, kind: Entry.Kind, out: MutableList<Entry>) {
        val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_MODIFIED)
        c.contentResolver.query(base, cols, null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cur ->
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
            while (cur.moveToNext() && out.size < 3000) {
                val id = cur.getLong(0)
                out += Entry(cur.getString(1) ?: "", fmt.format(java.util.Date(cur.getLong(2) * 1000)),
                    ContentUris.withAppendedId(base, id), kind)
            }
        }
    }

    fun listDir(dir: File, done: (List<Entry>) -> Unit) {
        ioPool.execute {
            val files = (dir.listFiles() ?: emptyArray())
                .filter { !it.name.startsWith(".") }
                .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
            val list = files.map { f ->
                val kind = if (f.isDirectory) Entry.Kind.FOLDER else kindOf(f.name)
                val sub = if (f.isDirectory) "${f.list()?.size ?: 0} item"
                    else "${humanSize(f.length())} · ${fmt.format(java.util.Date(f.lastModified()))}"
                Entry(f.name, sub, Uri.fromFile(f), kind, f)
            }
            mainHandler.post { done(list) }
        }
    }

    fun humanSize(b: Long): String = when {
        b > 1L shl 30 -> String.format("%.1f GB", b / (1L shl 30).toDouble())
        b > 1L shl 20 -> String.format("%.1f MB", b / (1L shl 20).toDouble())
        b > 1L shl 10 -> String.format("%.0f KB", b / 1024.0)
        else -> "$b B"
    }

    val storageRoot: File get() = Environment.getExternalStorageDirectory()
}

/** Pemutar video & musik (ExoPlayer: stabil, hemat, mendukung banyak format). */
class PlayerPanel(context: Context) : FrameLayout(context) {
    private val player = ExoPlayer.Builder(context).build()
    private val view = PlayerView(context)

    init {
        setBackgroundColor(Color.BLACK)
        view.player = player
        view.setShowNextButton(true)
        view.setShowPreviousButton(true)
        view.controllerShowTimeoutMs = 3500
        addView(view, LayoutParams(-1, -1))
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // Anti-crash: lewati file yang rusak
                if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.play() }
            }
        })
    }

    fun play(list: List<Entry>, start: Int) {
        player.setMediaItems(list.map { MediaItem.fromUri(it.uri) }, start, 0L)
        player.prepare()
        player.play()
    }

    fun release() {
        view.player = null
        player.release()
    }
}

/** Penampil foto, geser kiri/kanan lewat tombol. */
class PhotoPanel(context: Context, private val list: List<Entry>, private var index: Int) : FrameLayout(context) {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val label = TextView(context)

    init {
        setBackgroundColor(Color.BLACK)
        addView(image, LayoutParams(-1, -1))
        label.apply { setTextColor(Color.WHITE); textSize = 14f; setPadding(dp(context, 14), dp(context, 8), 0, 0) }
        addView(label, LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        addView(navButton("‹") { step(-1) }, LayoutParams(dp(context, 72), -1, Gravity.START))
        addView(navButton("›") { step(1) }, LayoutParams(dp(context, 72), -1, Gravity.END))
        load()
    }

    private fun navButton(s: String, click: () -> Unit) = TextView(context).apply {
        text = s; textSize = 42f; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER
        setOnClickListener { click() }
    }

    private fun step(d: Int) {
        val n = index + d
        if (n in list.indices) { index = n; load() }
    }

    private fun load() {
        val e = list[index]
        label.text = "${index + 1}/${list.size}  ${e.title}"
        val c = context.applicationContext
        val target = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        ioPool.execute {
            val bmp = try {
                if (e.file != null) decodeSampled(e.file.absolutePath, target)
                else c.contentResolver.openInputStream(e.uri)?.use {
                    val bytes = it.readBytes()
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    var s = 1
                    while (o.outWidth / (s * 2) >= target) s *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
                }
            } catch (_: Throwable) { null }
            mainHandler.post { if (list[index] === e) image.setImageBitmap(bmp) }
        }
    }

}
