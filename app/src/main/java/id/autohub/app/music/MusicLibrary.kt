package id.autohub.app.music

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.io.File

/**
 * Pustaka musik dari MediaStore: semua lagu, per folder, favorit, playlist M3U.
 * Id item: "<induk>|<audioId>" supaya saat satu lagu diputar, satu daftar induknya ikut jadi antrean.
 */
object MusicLibrary {
    data class Song(val id: Long, val title: String, val artist: String, val album: String,
                    val durationMs: Long, val path: String, val dir: String, val uri: Uri, val albumId: Long)

    const val ROOT = "root"
    const val ALL = "all"
    const val FAV = "fav"
    const val FOLDERS = "folders"
    const val PLAYLISTS = "playlists"
    const val RESUME = "resume"

    @Volatile private var songs: List<Song> = emptyList()
    @Volatile private var loadedAt = 0L
    @Volatile private var playlists: List<File> = emptyList()

    fun songs(ctx: Context): List<Song> {
        if (songs.isEmpty() || System.currentTimeMillis() - loadedAt > 60_000) reload(ctx)
        return songs
    }

    @Synchronized fun reload(ctx: Context) {
        val out = ArrayList<Song>()
        try {
            val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DISPLAY_NAME)
            ctx.contentResolver.query(base, cols, null, null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE")?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val path = c.getString(5) ?: ""
                    val title = c.getString(1)?.takeIf { it.isNotBlank() } ?: c.getString(7) ?: "Tanpa judul"
                    val artist = c.getString(2)?.takeIf { it != "<unknown>" } ?: ""
                    out += Song(id, title, artist, c.getString(3) ?: "", c.getLong(4), path,
                        File(path).parent ?: "", ContentUris.withAppendedId(base, id), c.getLong(6))
                }
            }
        } catch (t: Throwable) { Log.w("AutoHub", "musik gagal dimuat", t) }
        songs = out
        playlists = findPlaylists(ctx)
        loadedAt = System.currentTimeMillis()
    }

    private fun findPlaylists(ctx: Context): List<File> {
        val out = ArrayList<File>()
        try {
            val cols = arrayOf(MediaStore.Files.FileColumns.DATA)
            val sel = "${MediaStore.Files.FileColumns.DATA} LIKE ? OR ${MediaStore.Files.FileColumns.DATA} LIKE ?"
            ctx.contentResolver.query(MediaStore.Files.getContentUri("external"), cols, sel, arrayOf("%.m3u", "%.m3u8"), null)?.use { c ->
                while (c.moveToNext()) c.getString(0)?.let { out += File(it) }
            }
        } catch (t: Throwable) { Log.w("AutoHub", "playlist gagal dicari", t) }
        return out.distinctBy { it.path }.sortedBy { it.name.lowercase() }
    }

    fun playlistFiles(ctx: Context): List<File> { songs(ctx); return playlists }

    /** Baca M3U: baris tanpa '#' adalah path (relatif terhadap folder playlist) atau URL. */
    fun readM3u(ctx: Context, f: File): List<MediaItem> {
        val byPath = songs(ctx).associateBy { it.path }
        val lines = try { f.readLines() } catch (_: Throwable) { return emptyList() }
        val parent = "pl:${f.path}"
        return lines.map { it.trim().removePrefix("\uFEFF") }.filter { it.isNotEmpty() && !it.startsWith("#") }.mapNotNull { l ->
            if (l.startsWith("http://") || l.startsWith("https://")) {
                MediaItem.Builder().setMediaId("$parent|url:$l").setUri(l)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(l.substringAfterLast('/').ifEmpty { l })
                        .setIsBrowsable(false).setIsPlayable(true).build()).build()
            } else {
                val path = File(l.replace('\\', '/')).let { if (it.isAbsolute) it else File(f.parentFile, it.path) }.canonicalPath
                byPath[path]?.let { songItem(it, parent) }
                    ?: File(path).takeIf { it.exists() }?.let { file ->
                        MediaItem.Builder().setMediaId("$parent|file:${file.path}").setUri(Uri.fromFile(file))
                            .setMediaMetadata(MediaMetadata.Builder().setTitle(file.nameWithoutExtension)
                                .setIsBrowsable(false).setIsPlayable(true).build()).build()
                    }
            }
        }
    }

    fun folder(id: String, title: String, sub: String? = null, type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED): MediaItem =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setSubtitle(sub).setIsBrowsable(true).setIsPlayable(false)
                .setMediaType(type).build()).build()

    fun songItem(s: Song, parent: String): MediaItem = MediaItem.Builder()
        .setMediaId("$parent|${s.id}")
        .setUri(s.uri)
        .setMediaMetadata(MediaMetadata.Builder()
            .setTitle(s.title).setArtist(s.artist).setAlbumTitle(s.album)
            .setArtworkUri(ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), s.albumId))
            .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(Bundle().apply { putLong("dur", s.durationMs) })
            .build())
        .build()

    fun favorites(ctx: Context): Set<String> =
        ctx.getSharedPreferences("music", Context.MODE_PRIVATE).getStringSet("fav", emptySet()) ?: emptySet()

    fun isFav(ctx: Context, mediaId: String?): Boolean = songIdOf(mediaId)?.let { it in favorites(ctx) } ?: false

    fun toggleFav(ctx: Context, mediaId: String?): Boolean {
        val id = songIdOf(mediaId) ?: return false
        val p = ctx.getSharedPreferences("music", Context.MODE_PRIVATE)
        val set = HashSet(favorites(ctx))
        val now = if (!set.remove(id)) { set.add(id); true } else false
        p.edit().putStringSet("fav", set).apply()
        return now
    }

    fun songIdOf(mediaId: String?): String? = mediaId?.substringAfterLast('|')?.takeIf { it.isNotEmpty() }

    /** Isi sebuah simpul pustaka (dipakai layar musik AutoHub dan menu musik Android Auto). */
    fun children(ctx: Context, parentId: String): List<MediaItem> {
        val all = songs(ctx)
        return when {
            parentId == ROOT -> buildList {
                Resume.title(ctx)?.let { add(MediaItem.Builder().setMediaId(RESUME).setMediaMetadata(
                    MediaMetadata.Builder().setTitle("▶ Lanjutkan").setSubtitle(it).setIsBrowsable(false).setIsPlayable(true).build()).build()) }
                add(folder(ALL, "Semua lagu", "${all.size} lagu", MediaMetadata.MEDIA_TYPE_PLAYLIST))
                add(folder(FAV, "Favorit ★", null, MediaMetadata.MEDIA_TYPE_PLAYLIST))
                add(folder(FOLDERS, "Folder"))
                add(folder(PLAYLISTS, "Playlist (M3U)"))
            }
            parentId == ALL -> all.map { songItem(it, ALL) }
            parentId == FAV -> favorites(ctx).let { f -> all.filter { it.id.toString() in f }.map { songItem(it, FAV) } }
            parentId == FOLDERS -> all.groupBy { it.dir }.toSortedMap(compareBy<String>({ File(it).name.lowercase() }, { it }))
                .map { (dir, list) -> folder("dir:$dir", File(dir).name.ifEmpty { dir }, "${list.size} lagu", MediaMetadata.MEDIA_TYPE_ALBUM) }
            parentId.startsWith("dir:") -> parentId.removePrefix("dir:").let { d -> all.filter { it.dir == d }.map { songItem(it, parentId) } }
            parentId == PLAYLISTS -> playlistFiles(ctx).map { folder("pl:${it.path}", it.nameWithoutExtension, null, MediaMetadata.MEDIA_TYPE_PLAYLIST) }
            parentId.startsWith("pl:") -> readM3u(ctx, File(parentId.removePrefix("pl:")))
            else -> emptyList()
        }
    }

    /** Ubah item yang dipilih jadi antrean penuh induknya, mulai dari item itu. */
    fun expand(ctx: Context, mediaId: String): Pair<List<MediaItem>, Int>? {
        if (!mediaId.contains('|')) return null
        val parent = mediaId.substringBeforeLast('|')
        val list = children(ctx, parent)
        val idx = list.indexOfFirst { it.mediaId == mediaId }
        return if (idx < 0) null else list to idx
    }
}

/** Menyimpan posisi terakhir (antrean induk, lagu, detik) untuk "Lanjutkan". */
object Resume {
    private fun p(ctx: Context) = ctx.getSharedPreferences("music", Context.MODE_PRIVATE)

    fun save(ctx: Context, mediaId: String?, title: String?, posMs: Long) {
        if (mediaId == null || !mediaId.contains('|')) return
        p(ctx).edit().putString("r_id", mediaId).putString("r_title", title ?: "").putLong("r_pos", posMs).apply()
    }

    fun title(ctx: Context): String? = p(ctx).getString("r_id", null)?.let { p(ctx).getString("r_title", "") }

    fun load(ctx: Context): Triple<List<MediaItem>, Int, Long>? {
        val id = p(ctx).getString("r_id", null) ?: return null
        val (list, idx) = MusicLibrary.expand(ctx, id) ?: return null
        return Triple(list, idx, p(ctx).getLong("r_pos", 0))
    }
}
