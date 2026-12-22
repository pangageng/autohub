package id.autohub.app.music

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Executors

/** Satu sambungan ke MusicService, dipakai layar Musik dan kontrol saat berkendara. */
object MusicControl {
    private var controller: MediaController? = null
    private var pending = false
    private val waiters = ArrayList<(MediaController) -> Unit>()

    fun with(ctx: Context, block: (MediaController) -> Unit) {
        controller?.let { if (it.isConnected) { block(it); return } }
        waiters += block
        if (pending) return
        pending = true
        val token = SessionToken(ctx.applicationContext, ComponentName(ctx.applicationContext, MusicService::class.java))
        val f = MediaController.Builder(ctx.applicationContext, token).buildAsync()
        f.addListener({
            pending = false
            val c = try { f.get() } catch (_: Throwable) { null }
            controller = c
            val list = ArrayList(waiters); waiters.clear()
            if (c != null) list.forEach { it(c) }
        }, MoreExecutors.directExecutor())
    }

    fun current(): MediaController? = controller?.takeIf { it.isConnected }

    fun command(ctx: Context, action: String) = with(ctx) { it.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), Bundle.EMPTY) }

    fun playId(ctx: Context, mediaId: String) = with(ctx) {
        it.setMediaItem(MediaItem.Builder().setMediaId(mediaId).build())
        it.prepare(); it.play()
    }
}

/** Layar Musik AutoHub: tab pustaka di atas, daftar, dan bilah "sedang diputar" bertombol besar. */
@SuppressLint("ViewConstructor")
class MusicPanel(context: Context) : LinearLayout(context) {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val tabs = LinearLayout(context)
    private val list = RecyclerView(context)
    private val adapter = Adapter()
    private val nowTitle = TextView(context)
    private val playBtn = ctl("⏯") { MusicControl.with(context) { if (it.isPlaying) it.pause() else { if (it.mediaItemCount == 0) MusicControl.playId(context, MusicLibrary.RESUME) else it.play() } } }
    private val favBtn = ctl("☆") { MusicControl.command(context, MusicService.CMD_FAV); main.postDelayed({ refresh() }, 200) }
    private val shuffleBtn = ctl("🔀") { MusicControl.command(context, MusicService.CMD_SHUFFLE) }
    private val repeatBtn = ctl("🔁") { MusicControl.command(context, MusicService.CMD_REPEAT) }
    private val speedBtn = ctl("1x") { MusicControl.command(context, MusicService.CMD_SPEED) }
    private val stack = ArrayList<Pair<String, String>>() // (id, judul) untuk tombol kembali di dalam folder
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF101418.toInt())
        tabs.orientation = HORIZONTAL
        tabs.setPadding(dp(8), dp(6), dp(8), dp(6))
        addView(android.widget.HorizontalScrollView(context).apply { addView(tabs) })
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        addView(list, LayoutParams(-1, 0, 1f))
        addView(nowBar())
        buildTabs()
        open(MusicLibrary.ALL, "Semua lagu", reset = true)
        MusicControl.with(context) { it.addListener(listener); refresh() }
    }

    fun release() {
        MusicControl.current()?.removeListener(listener)
        io.shutdown()
    }

    /** Kembali satu tingkat di dalam folder; false bila sudah di atas. */
    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        val (id, t) = stack.removeAt(stack.lastIndex)
        open(id, t, reset = false)
        return true
    }

    private fun buildTabs() {
        tabs.removeAllViews()
        Resume.title(context)?.let { t -> tabs.addView(tab("▶ Lanjutkan: ${t.take(28)}", 0xFF2D6BE0.toInt()) { MusicControl.playId(context, MusicLibrary.RESUME) }) }
        tabs.addView(tab("Semua lagu") { open(MusicLibrary.ALL, "Semua lagu", true) })
        tabs.addView(tab("★ Favorit") { open(MusicLibrary.FAV, "Favorit", true) })
        tabs.addView(tab("📁 Folder") { open(MusicLibrary.FOLDERS, "Folder", true) })
        tabs.addView(tab("📃 Playlist") { open(MusicLibrary.PLAYLISTS, "Playlist", true) })
    }

    private fun open(id: String, title: String, reset: Boolean) {
        if (reset) stack.clear()
        stack += id to title
        adapter.set(emptyList(), "Memuat…")
        io.execute {
            val items = try { MusicLibrary.children(context, id) } catch (_: Throwable) { emptyList() }
            main.post {
                adapter.set(items, when (id) {
                    MusicLibrary.FAV -> "Belum ada favorit. Saat lagu diputar, ketuk ☆ di bawah."
                    MusicLibrary.PLAYLISTS -> "Tidak ada file playlist .m3u di HP."
                    else -> "Belum ada lagu di HP ini."
                })
                list.scrollToPosition(0)
            }
        }
    }

    private fun refresh() {
        val c = MusicControl.current() ?: return
        val m = c.currentMediaItem?.mediaMetadata
        nowTitle.text = if (m == null) "Belum ada lagu diputar" else listOfNotNull(m.title, m.artist?.takeIf { it.isNotBlank() }).joinToString("  ·  ")
        playBtn.text = if (c.isPlaying) "⏸" else "▶"
        favBtn.text = if (MusicLibrary.isFav(context, c.currentMediaItem?.mediaId)) "★" else "☆"
        shuffleBtn.alpha = if (c.shuffleModeEnabled) 1f else 0.45f
        repeatBtn.text = if (c.repeatMode == Player.REPEAT_MODE_ONE) "🔂" else "🔁"
        repeatBtn.alpha = if (c.repeatMode == Player.REPEAT_MODE_OFF) 0.45f else 1f
        speedBtn.text = MusicService.speedLabel(c.playbackParameters.speed)
        adapter.playingId = c.currentMediaItem?.mediaId
    }

    private fun nowBar() = LinearLayout(context).apply {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(0xFF1A2129.toInt()); setPadding(dp(12), dp(6), dp(8), dp(6))
        nowTitle.apply { textSize = 17f; setTextColor(Color.WHITE); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; text = "Belum ada lagu diputar" }
        addView(nowTitle, LayoutParams(0, -2, 1f))
        addView(ctl("⏮") { MusicControl.with(context) { it.seekToPrevious() } })
        addView(playBtn)
        addView(ctl("⏭") { MusicControl.with(context) { it.seekToNext() } })
        addView(favBtn); addView(shuffleBtn); addView(repeatBtn); addView(speedBtn)
    }

    private fun ctl(s: String, click: () -> Unit) = TextView(context).apply {
        text = s; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        layoutParams = LayoutParams(dp(60), dp(60))
        setOnClickListener { click() }
    }

    private fun tab(s: String, color: Int = 0xFF2B3440.toInt(), click: () -> Unit) = TextView(context).apply {
        text = s; textSize = 17f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(18), dp(12), dp(18), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(color) }
        layoutParams = LayoutParams(-2, -2).apply { rightMargin = dp(8) }
        setOnClickListener { click() }
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<MediaItem> = emptyList()
        var empty = ""
        var playingId: String? = null
            set(v) { if (v != field) { field = v; notifyDataSetChanged() } }

        fun set(l: List<MediaItem>, emptyText: String) { items = l; empty = emptyText; notifyDataSetChanged() }

        override fun getItemCount() = if (items.isEmpty()) 1 else items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(TextView(parent.context).apply {
            textSize = 19f; setTextColor(Color.WHITE); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(20), dp(14), dp(20), dp(14))
            layoutParams = RecyclerView.LayoutParams(-1, -2)
        }) {}

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val tv = h.itemView as TextView
            if (items.isEmpty()) { tv.text = empty; tv.setTextColor(Color.LTGRAY); tv.setOnClickListener(null); return }
            val m = items[position]
            val md = m.mediaMetadata
            val playing = m.mediaId == playingId
            tv.setTextColor(if (playing) 0xFF6FB3FF.toInt() else Color.WHITE)
            val sub = md.artist?.takeIf { it.isNotBlank() } ?: md.subtitle
            tv.text = (if (md.isBrowsable == true) "📁  " else if (playing) "▶  " else "♪  ") + md.title + (sub?.let { "\n     $it" } ?: "")
            tv.setOnClickListener {
                if (md.isBrowsable == true) open(m.mediaId, md.title.toString(), reset = false)
                else MusicControl.playId(context, m.mediaId)
            }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
