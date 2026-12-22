package id.autohub.app.music

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import id.autohub.app.R
import java.util.concurrent.Executors

/**
 * Pemutar musik AutoHub. Tampil sebagai aplikasi musik di Android Auto (aman dipakai saat berkendara,
 * tampilan diatur Android Auto sendiri) dan dipakai juga oleh layar Musik di AutoHub.
 */
class MusicService : MediaLibraryService() {
    private lateinit var player: ExoPlayer
    private var session: MediaLibrarySession? = null
    private val io = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
    private val main = Handler(Looper.getMainLooper())

    private val saver = object : Runnable {
        override fun run() {
            saveResume()
            main.postDelayed(this, 10_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        val prefs = getSharedPreferences("music", MODE_PRIVATE)
        player.shuffleModeEnabled = prefs.getBoolean("shuffle", false)
        player.repeatMode = prefs.getInt("repeat", Player.REPEAT_MODE_OFF)
        player.setPlaybackSpeed(prefs.getFloat("speed", 1f))
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { saveResume(); refreshButtons() }
            override fun onIsPlayingChanged(isPlaying: Boolean) { saveResume() }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // Anti-macet: file rusak dilewati
                if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.play() }
            }
        })
        session = MediaLibrarySession.Builder(this, player, Callback()).build()
        refreshButtons()
        main.postDelayed(saver, 10_000)
        instance = this
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        instance = null
        main.removeCallbacks(saver)
        saveResume()
        session?.release(); session = null
        player.release()
        io.shutdown()
        super.onDestroy()
    }

    private fun saveResume() {
        val item = player.currentMediaItem ?: return
        Resume.save(this, item.mediaId, item.mediaMetadata.title?.toString(), player.currentPosition)
    }

    private fun refreshButtons() {
        val fav = MusicLibrary.isFav(this, player.currentMediaItem?.mediaId)
        val speed = player.playbackParameters.speed
        val buttons = ImmutableList.of(
            button(CMD_FAV, if (fav) "Hapus favorit" else "Favorit", if (fav) R.drawable.ic_fav_on else R.drawable.ic_fav_off),
            button(CMD_SHUFFLE, if (player.shuffleModeEnabled) "Acak: nyala" else "Acak: mati", R.drawable.ic_shuffle),
            button(CMD_REPEAT, when (player.repeatMode) { Player.REPEAT_MODE_ONE -> "Ulangi satu"; Player.REPEAT_MODE_ALL -> "Ulangi semua"; else -> "Ulangi: mati" },
                if (player.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat),
            button(CMD_SPEED, "Kecepatan ${speedLabel(speed)}", R.drawable.ic_speed),
        )
        session?.setCustomLayout(buttons)
    }

    private fun button(cmd: String, name: String, icon: Int) = CommandButton.Builder()
        .setSessionCommand(SessionCommand(cmd, Bundle.EMPTY)).setDisplayName(name).setIconResId(icon).build()

    /** Menjalankan perintah tombol tambahan (favorit, acak, ulangi, kecepatan). */
    fun command(action: String) {
        val prefs = getSharedPreferences("music", MODE_PRIVATE).edit()
        when (action) {
            CMD_FAV -> MusicLibrary.toggleFav(this, player.currentMediaItem?.mediaId)
            CMD_SHUFFLE -> { player.shuffleModeEnabled = !player.shuffleModeEnabled; prefs.putBoolean("shuffle", player.shuffleModeEnabled) }
            CMD_REPEAT -> {
                player.repeatMode = when (player.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
                prefs.putInt("repeat", player.repeatMode)
            }
            CMD_SPEED -> {
                val i = SPEEDS.indexOfFirst { it >= player.playbackParameters.speed - 0.01f }
                val next = SPEEDS[(i + 1) % SPEEDS.size]
                player.setPlaybackSpeed(next); prefs.putFloat("speed", next)
            }
        }
        prefs.apply()
        refreshButtons()
    }

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val base = super.onConnect(session, controller)
            val cmds = base.availableSessionCommands.buildUpon()
            listOf(CMD_FAV, CMD_SHUFFLE, CMD_REPEAT, CMD_SPEED).forEach { cmds.add(SessionCommand(it, Bundle.EMPTY)) }
            return MediaSession.ConnectionResult.accept(cmds.build(), base.availablePlayerCommands)
        }

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo,
                                     customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            command(customCommand.customAction)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
                                      params: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(MusicLibrary.folder(MusicLibrary.ROOT, "AutoHub Musik"), params))

        override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
                                   page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            io.submit<LibraryResult<ImmutableList<MediaItem>>> {
                val all = MusicLibrary.children(this@MusicService, parentId)
                val from = (page * pageSize).coerceAtMost(all.size)
                val to = (from + pageSize).coerceAtMost(all.size)
                LibraryResult.ofItemList(ImmutableList.copyOf(if (pageSize in 1 until Int.MAX_VALUE) all.subList(from, to) else all), params)
            }

        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String): ListenableFuture<LibraryResult<MediaItem>> =
            io.submit<LibraryResult<MediaItem>> {
                val found = MusicLibrary.expand(this@MusicService, mediaId)?.let { it.first[it.second] }
                if (found != null) LibraryResult.ofItem(found, null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            }

        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
                                     mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
            io.submit<MutableList<MediaItem>> {
                mediaItems.mapNotNull { m -> MusicLibrary.expand(this@MusicService, m.mediaId)?.let { it.first[it.second] } }.toMutableList()
            }

        override fun onSetMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
                                     mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = io.submit<MediaSession.MediaItemsWithStartPosition> {
            val ctx = this@MusicService
            val one = mediaItems.singleOrNull()
            when {
                one?.mediaId == MusicLibrary.RESUME -> Resume.load(ctx)?.let { (l, i, p) -> MediaSession.MediaItemsWithStartPosition(l, i, p) }
                one != null -> MusicLibrary.expand(ctx, one.mediaId)?.let { (l, i) -> MediaSession.MediaItemsWithStartPosition(l, i, startPositionMs) }
                else -> null
            } ?: MediaSession.MediaItemsWithStartPosition(
                mediaItems.mapNotNull { m -> MusicLibrary.expand(ctx, m.mediaId)?.let { it.first[it.second] } },
                startIndex, startPositionMs)
        }

        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = io.submit<MediaSession.MediaItemsWithStartPosition> {
            Resume.load(this@MusicService)?.let { (l, i, p) -> MediaSession.MediaItemsWithStartPosition(l, i, p) }
                ?: throw IllegalStateException("belum ada riwayat")
        }
    }

    companion object {
        const val CMD_FAV = "autohub.fav"
        const val CMD_SHUFFLE = "autohub.shuffle"
        const val CMD_REPEAT = "autohub.repeat"
        const val CMD_SPEED = "autohub.speed"
        val SPEEDS = floatArrayOf(0.75f, 1f, 1.25f, 1.5f)
        fun speedLabel(s: Float) = if (s == 1f) "1x" else "${s}x"
        @Volatile var instance: MusicService? = null
    }
}
