package com.drishya.player

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Notification controls + background play (screen off / in another app).
 * Design "Playing in background": the video's own picture, its clean name,
 * −10 / +10, a sleep shortcut and stop; tapping the notification goes back to the video.
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val frames = Executors.newSingleThreadExecutor()
    private val dressed = HashSet<String>()
    private var dressListener: Player.Listener? = null

    private val sleepCmd = SessionCommand(ACTION_SLEEP, Bundle.EMPTY)
    private val stopCmd = SessionCommand(ACTION_STOP, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        val open = Intent(this, PlayerActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(
            this, 0, open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val player = PlayerHolder.get(this)
        val buttons = ImmutableList.of(
            CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
                .setDisplayName(getString(R.string.notif_back10))
                .setPlayerCommand(Player.COMMAND_SEEK_BACK)
                .setSlots(CommandButton.SLOT_BACK_SECONDARY)
                .build(),
            CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_10)
                .setDisplayName(getString(R.string.notif_fwd10))
                .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
                .setSlots(CommandButton.SLOT_FORWARD_SECONDARY)
                .build(),
            CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(R.drawable.ic_timer)
                .setDisplayName(getString(R.string.notif_sleep30))
                .setSessionCommand(sleepCmd)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build(),
            CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(R.drawable.ic_close)
                .setDisplayName(getString(R.string.notif_stop))
                .setSessionCommand(stopCmd)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build(),
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(pi)
            .setMediaButtonPreferences(buttons)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(s: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(sleepCmd).add(stopCmd).build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(s)
                        .setAvailableSessionCommands(cmds)
                        .setMediaButtonPreferences(buttons)
                        .build()
                }

                override fun onCustomCommand(
                    s: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle,
                ): ListenableFuture<SessionResult> {
                    when (command.customAction) {
                        ACTION_SLEEP -> PlayerHolder.setSleep(30)
                        ACTION_STOP -> { PlayerHolder.savePosition(this@PlaybackService, s.player); s.player.pause(); s.player.stop(); stopSelf() }
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .build()
        // No MediaController ever connects to this session (the app drives PlayerHolder's player directly),
        // so Media3 would never learn about it and would never post the playback notification or move the
        // service to the foreground. Registering it here makes the notification (and mediaPlayback
        // foreground service) appear as soon as playback starts.
        session?.let { addSession(it) }
        // The player outlives this service, so the listener must be taken off again in onDestroy.
        val l = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { dress(player) }
        }
        dressListener = l
        player.addListener(l)
        dress(player)
    }

    /**
     * Gives the current video a clean title ("Appa", not "www.site.com - Appa (2016) 1080p.mkv") and,
     * when it has no picture, a frame from the video itself, so the notification is not a grey music note.
     */
    private fun dress(player: Player) {
        val item = player.currentMediaItem ?: return
        val index = player.currentMediaItemIndex
        val uri = item.localConfiguration?.uri ?: return
        val key = item.mediaId + "|" + uri
        if (!dressed.add(key)) return
        val meta = item.mediaMetadata
        if (meta.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC) return
        val raw = meta.title?.toString() ?: uri.lastPathSegment.orEmpty()
        val clean = cleanTitle(raw)
        val needsArt = meta.artworkData == null && meta.artworkUri == null
        if (clean == raw && !needsArt) return
        if (frames.isShutdown) return
        try { frames.execute {
            val art = if (needsArt) frameOf(uri) else null
            val main = android.os.Handler(mainLooper)
            main.post {
                runCatching {
                    if (player.mediaItemCount <= index || player.getMediaItemAt(index).mediaId != item.mediaId) return@runCatching
                    val b = meta.buildUpon().setTitle(clean).setDisplayTitle(clean)
                    if (art != null) b.setArtworkData(art, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    // Resume bug: if this lands after "Resume" was tapped and the source can't be updated in place,
                    // the player reloads the item from the start. Keep the place, and keep the current item
                    // (it may have subtitles added since) — only its title and picture change.
                    val now = player.getMediaItemAt(index)
                    val wasCurrent = player.currentMediaItemIndex == index
                    val pos = player.currentPosition
                    player.replaceMediaItem(index, now.buildUpon().setMediaMetadata(b.build()).build())
                    if (wasCurrent && player.currentMediaItemIndex == index && kotlin.math.abs(player.currentPosition - pos) > 1500) {
                        player.seekTo(index, pos)
                    }
                }
            }
        } } catch (_: java.util.concurrent.RejectedExecutionException) {
            dressed.remove(key)
        }
    }

    private fun frameOf(uri: android.net.Uri): ByteArray? = runCatching {
        if (uri.scheme != "content" && uri.scheme != "file") return null
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(applicationContext, uri)
            val bmp = r.getScaledFrameAtTime(5_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 512, 288)
                ?: r.getFrameAtTime(0) ?: return null
            ByteArrayOutputStream().use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 82, out); out.toByteArray() }
        } finally {
            runCatching { r.release() }
        }
    }.getOrNull()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** While playing in the background (no player screen), keep the resume point fresh every 10 s. */
    private val saver = android.os.Handler(android.os.Looper.getMainLooper())
    private val saveLoop = object : Runnable {
        override fun run() {
            PlayerHolder.peek()?.takeIf { it.isPlaying }?.let { PlayerHolder.savePosition(this@PlaybackService, it) }
            saver.postDelayed(this, 10_000)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        saver.removeCallbacks(saveLoop)
        saver.postDelayed(saveLoop, 10_000)
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        PlayerHolder.peek()?.let { PlayerHolder.savePosition(this, it) }
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        saver.removeCallbacks(saveLoop)
        PlayerHolder.peek()?.let { PlayerHolder.savePosition(this, it) }
        dressListener?.let { l -> runCatching { PlayerHolder.peek()?.removeListener(l) } }
        dressListener = null
        frames.shutdownNow()
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        private const val ACTION_SLEEP = "filmi.sleep30"
        private const val ACTION_STOP = "filmi.stop"

        private val EXT = Regex("\\.(mp4|mkv|avi|webm|mov|m4v|3gp|ts|flv|wmv|mpg|mpeg)$", RegexOption.IGNORE_CASE)

        /** Site tags, file extensions and release junk off the name. */
        fun cleanTitle(raw: String): String {
            val noExt = raw.replace(EXT, "")
            val cleaned = runCatching { TorrentText.clean(noExt) }.getOrDefault(noExt)
            return cleaned.replace('_', ' ').replace(Regex("\\s{2,}"), " ").trim().ifBlank { noExt }
        }
    }
}
