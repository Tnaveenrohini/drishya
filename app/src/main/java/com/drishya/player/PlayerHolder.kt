package com.drishya.player

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * Okate player app motham ki. Activity close ayina (background play) idi
 * PlaybackService lo bratike untundi.
 */
@OptIn(UnstableApi::class)
object PlayerHolder {
    private var player: ExoPlayer? = null
    private var playbackDoctor: PlaybackDoctor? = null
    private val handler = Handler(Looper.getMainLooper())

    private var sleepAt = 0L
    var sleepAtEnd = false
        private set

    /** Video kept playing in the small player on the library screen. */
    var miniVideo = false

    // Sleep timer: chivari 10 seconds lo volume nemmadiga taggi, tarvata pause
    private const val FADE_MS = 10_000L
    private var fadeFromVolume = -1f
    private val fadeStart = Runnable { startFade() }
    private val fadeStep = object : Runnable {
        var step = 0
        override fun run() {
            val p = player ?: return
            step++
            val steps = 20
            p.volume = (fadeFromVolume * (1f - step / steps.toFloat())).coerceAtLeast(0f)
            if (step >= steps) {
                p.pause()
                p.volume = fadeFromVolume
                fadeFromVolume = -1f
                sleepAt = 0L
            } else {
                handler.postDelayed(this, FADE_MS / steps)
            }
        }
    }

    private fun startFade() {
        val p = player ?: return
        fadeFromVolume = p.volume
        fadeStep.step = 0
        handler.post(fadeStep)
    }

    fun get(context: Context): ExoPlayer {
        player?.let { return it }
        val app = context.applicationContext
        // FFmpeg: phone decode cheyyaleni audio (AC3, DTS…) ki
        val renderers = FlikkRenderers(app)
            .setExtensionRendererMode(
                if (PlaybackPrefs.softwareFirst(app)) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        // smb:// (PC / NAS) + content / file / http anni okate factory lo
        val dataSources = DataSource.Factory { FlikkDataSource(app) }
        val p = ExoPlayer.Builder(app, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSources, FilmExtractors()))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        playbackDoctor = PlaybackDoctor(p)
        appCtx = app
        openSystemSession(p.audioSessionId)
        p.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                // Kotha session: phone effects (Dolby Atmos) + mana surround malli attach
                openSystemSession(audioSessionId)
                val lvl = surround
                releaseEffects()
                if (lvl > 0) setSurround(lvl)
            }

            // Home-screen widget follows the player
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                NexWidget.update(app)
                countWatching(app, p)
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) songsSkipped = 0
                NexWidget.update(app)
                countWatching(app, p)
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) = skipUnreadableSong(app, p)

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && sleepAtEnd) {
                    cancelSleep()
                }
            }
        })
        player = p
        return p
    }

    fun peek(): ExoPlayer? = player

    internal fun diagnosticsFor(p: ExoPlayer): PlaybackDoctor? =
        if (p === player) playbackDoctor else null

    // ---------------------------------------------------------------- audio delay (lip-sync)

    @Volatile
    internal var delaySink: DelayAudioSink? = null
    var audioDelayMs = 0L
        private set

    /** + = audio late ga vastundi, − = audio mundu vastundi */
    fun setAudioDelay(ms: Long) {
        audioDelayMs = ms
        delaySink?.offsetUs = ms * 1000
    }

    private val MEDIA = Regex("^content://media/[^/]+/(video|audio)/media/(\\d+)$")

    /**
     * One name per video for resume, history and "played": a MediaStore video can arrive as
     * content://media/external/… (library lists) or content://media/external_primary/… (saved downloads).
     * Both become content://media/external/video/media/<id>, so a video resumes wherever it is opened from.
     */
    fun resumeKey(uri: String): String {
        val m = MEDIA.find(uri) ?: return uri
        return "content://media/external/${m.groupValues[1]}/media/${m.groupValues[2]}"
    }

    /**
     * Remember where the current video is, so it opens there next time. Watched to the end (or into the
     * last 5 % / credits, up to 3 min) clears it, so a finished video starts from the beginning. Songs are skipped.
     */
    fun savePosition(c: Context, p: Player? = player, songsToo: Boolean = false) {
        val pl = p ?: return
        val item = pl.currentMediaItem ?: return
        if (!songsToo && item.mediaMetadata.mediaType == androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC) return
        val pos = pl.currentPosition
        val dur = pl.duration
        val min = 5_000L
        val tail = if (dur > 0) (dur / 20).coerceIn(min, 180_000L) else min
        val finished = dur != androidx.media3.common.C.TIME_UNSET && dur > 0 && pos > dur - tail
        val e = c.getSharedPreferences(Prefs.RESUME, Context.MODE_PRIVATE).edit()
        if (finished) e.remove(item.mediaId) else if (pos > min) e.putLong(item.mediaId, pos)
        e.apply()
    }

    /** Monthly recap: only videos count, not songs. */
    private fun countWatching(c: Context, p: Player) {
        val item = p.currentMediaItem
        val song = item?.mediaMetadata?.mediaType == androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC
        WatchStats.playing(c, if (p.isPlaying && !song) item?.mediaId else null)
    }

    fun release() {
        appCtx?.let { savePosition(it) }
        appCtx?.let { WatchStats.playing(it, null) }
        cancelSleep()
        delaySink = null
        audioDelayMs = 0L
        releaseEffects()
        player?.let { closeSystemSession(it.audioSessionId) }
        playbackDoctor?.detach()
        playbackDoctor = null
        player?.release()
        player = null
        appCtx?.let { NexWidget.update(it) }
    }

    // ---------------------------------------------------------------- equalizer + volume boost (VLC style)

    private var eq: Equalizer? = null
    private var boost: LoudnessEnhancer? = null
    var eqPreset = -1
        private set
    var boostLevel = 0
        private set

    private fun equalizer(): Equalizer? {
        val p = player ?: return null
        if (eq == null) eq = try { Equalizer(0, p.audioSessionId) } catch (_: Throwable) { null }
        return eq
    }

    fun presetNames(): List<String> {
        val e = equalizer() ?: return emptyList()
        return try {
            (0 until e.numberOfPresets.toInt()).map { e.getPresetName(it.toShort()) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun setPreset(index: Int): Boolean {
        val e = equalizer() ?: return false
        return try {
            if (index < 0) {
                e.enabled = false
            } else {
                e.usePreset(index.toShort())
                e.enabled = true
            }
            eqPreset = index
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** level 0 = normal, 1 = +50%, 2 = +100% */
    fun setBoost(level: Int): Boolean {
        val p = player ?: return false
        return try {
            val b = boost ?: LoudnessEnhancer(p.audioSessionId).also { boost = it }
            b.setTargetGain(level * 600)
            b.enabled = level > 0
            boostLevel = level
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun releaseEffects() {
        try { eq?.release() } catch (_: Throwable) {}
        try { boost?.release() } catch (_: Throwable) {}
        try { virt?.release() } catch (_: Throwable) {}
        try { bass?.release() } catch (_: Throwable) {}
        eq = null
        boost = null
        virt = null
        bass = null
        eqPreset = -1
        boostLevel = 0
        surround = 0
    }

    // ---------------------------------------------------------------- Flikk Surround (virtual 3D sound)

    const val SURROUND_OFF = 0
    const val SURROUND_MOVIE = 1
    const val SURROUND_MUSIC = 2
    const val SURROUND_VOICE = 3
    const val SURROUND_NIGHT = 4
    const val SURROUND_3D = 5

    private var appCtx: Context? = null
    private var virt: Virtualizer? = null
    private var bass: BassBoost? = null
    var surround = SURROUND_OFF
        private set

    /** Prathi mode: virtualizer, bass, low / mid / high EQ (millibels), loudness gain. */
    private data class Tune(val virt: Int, val bass: Int, val low: Int, val mid: Int, val high: Int, val gain: Int)

    private val tunes = mapOf(
        SURROUND_MOVIE to Tune(1000, 650, 400, 0, 300, 300),
        SURROUND_MUSIC to Tune(600, 800, 500, -100, 400, 0),
        SURROUND_VOICE to Tune(250, 0, -400, 600, 200, 400),
        SURROUND_NIGHT to Tune(350, 0, -500, 300, 0, 800),
        SURROUND_3D to Tune(1000, 300, 200, 0, 500, 200),
    )

    /** true = phone support chesindi. */
    fun setSurround(mode: Int): Boolean {
        val p = player ?: return false
        val session = p.audioSessionId
        if (mode == SURROUND_OFF) {
            try { virt?.enabled = false } catch (_: Throwable) {}
            try { bass?.enabled = false } catch (_: Throwable) {}
            try { eq?.enabled = false } catch (_: Throwable) {}
            setBoost(0)
            surround = SURROUND_OFF
            eqPreset = -1
            return true
        }
        val t = tunes[mode] ?: return false
        var ok = false
        try {
            val v = virt ?: Virtualizer(0, session).also { virt = it }
            if (v.strengthSupported) v.setStrength(t.virt.toShort())
            v.enabled = true
            ok = true
        } catch (_: Throwable) {}
        try {
            val b = bass ?: BassBoost(0, session).also { bass = it }
            if (b.strengthSupported) b.setStrength(t.bass.toShort())
            b.enabled = t.bass > 0
            ok = true
        } catch (_: Throwable) {}
        try {
            val e = equalizer()
            if (e != null) {
                val range = e.bandLevelRange
                for (i in 0 until e.numberOfBands) {
                    val hz = e.getCenterFreq(i.toShort()) / 1000
                    val lvl = when {
                        hz < 250 -> t.low
                        hz < 4000 -> t.mid
                        else -> t.high
                    }.coerceIn(range[0].toInt(), range[1].toInt())
                    e.setBandLevel(i.toShort(), lvl.toShort())
                }
                e.enabled = true
                eqPreset = -2
                ok = true
            }
        } catch (_: Throwable) {}
        try {
            val l = boost ?: LoudnessEnhancer(session).also { boost = it }
            l.setTargetGain(t.gain)
            l.enabled = t.gain > 0
        } catch (_: Throwable) {}
        if (ok) surround = mode
        return ok
    }

    /** Phone lo unna Dolby Atmos / sound effects ki mana audio ni chupinchu. */
    private fun openSystemSession(session: Int) {
        val c = appCtx ?: return
        if (session == C.AUDIO_SESSION_ID_UNSET) return
        try {
            c.sendBroadcast(Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, c.packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MOVIE)
            })
        } catch (_: Throwable) {}
    }

    private fun closeSystemSession(session: Int) {
        val c = appCtx ?: return
        try {
            c.sendBroadcast(Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, c.packageName)
            })
        } catch (_: Throwable) {}
    }

    fun audioSession(): Int = player?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET

    fun setSleep(minutes: Int) {
        cancelSleep()
        val total = minutes * 60_000L
        sleepAt = SystemClock.elapsedRealtime() + total
        handler.postDelayed(fadeStart, (total - FADE_MS).coerceAtLeast(0L))
    }

    fun setSleepAtEnd() {
        cancelSleep()
        sleepAtEnd = true
        updateStopAtEnd()
    }

    fun cancelSleep() {
        handler.removeCallbacks(fadeStart)
        handler.removeCallbacks(fadeStep)
        if (fadeFromVolume >= 0f) {
            player?.volume = fadeFromVolume
            fadeFromVolume = -1f
        }
        sleepAt = 0L
        if (sleepAtEnd) {
            sleepAtEnd = false
            updateStopAtEnd()
        }
    }

    // ---------------------------------------------------------------- playback mode

    const val MODE_ALL = 0
    const val MODE_ONE = 1
    const val MODE_ONCE = 2
    const val MODE_SHUFFLE = 3
    const val MODE_OFF = 4

    var playMode = MODE_ALL
        private set

    /** Videos only: "Play the next video" is switched off. */
    var stopAfterEach = false
        set(v) { field = v; updateStopAtEnd() }

    /** Everything that stops playback after one item, in one place, so no setting undoes another. */
    private fun updateStopAtEnd() {
        player?.pauseAtEndOfMediaItems = playMode == MODE_ONCE || sleepAtEnd || stopAfterEach
    }

    fun applyPlayMode(mode: Int) {
        playMode = mode
        val p = player ?: return
        p.shuffleModeEnabled = mode == MODE_SHUFFLE
        // "Repeat all" is about a list: one film on its own ends when it ends.
        val oneVideo = p.mediaItemCount == 1 && !isSong(p.currentMediaItem)
        p.repeatMode = when (mode) {
            MODE_ALL, MODE_SHUFFLE -> if (oneVideo) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ALL
            MODE_ONE -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        updateStopAtEnd()
    }

    private fun isSong(item: androidx.media3.common.MediaItem?) =
        item?.mediaMetadata?.mediaType == androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC

    /** A song list is about to replace what is loaded: a video's speed, mute and sound choices stay behind. */
    fun beforeSongs() {
        stopAfterEach = false
        val p = player ?: return
        if (p.mediaItemCount == 0 || isSong(p.currentMediaItem)) return
        p.playbackParameters = androidx.media3.common.PlaybackParameters.DEFAULT
        if (fadeFromVolume < 0f) p.volume = 1f
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build()
    }

    /** Songs skipped one after the other because they could not be read. */
    private var songsSkipped = 0

    /** One song that cannot be read must not stop the whole queue. */
    private fun skipUnreadableSong(c: Context, p: ExoPlayer) {
        val item = p.currentMediaItem ?: return
        if (!isSong(item)) return
        if (p.currentPosition > 5_000L) songsSkipped = 0
        songsSkipped++
        val more = p.hasNextMediaItem() && p.mediaItemCount > 1 && songsSkipped < p.mediaItemCount
        val name = item.mediaMetadata.title?.toString().orEmpty()
        android.widget.Toast.makeText(c, c.getString(if (more) R.string.song_skipped else R.string.song_failed, name),
            android.widget.Toast.LENGTH_LONG).show()
        if (!more) { songsSkipped = 0; return }
        p.seekToNextMediaItem()
        p.prepare()
    }

    fun sleepActive() = sleepAt > 0L || sleepAtEnd
}

/** Audio clock ni konchem mundu/venaka chupinchi audio–video sync marchadam. */
@OptIn(UnstableApi::class)
class DelayAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    @Volatile
    var offsetUs = 0L

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val p = super.getCurrentPositionUs(sourceEnded)
        return if (p == AudioSink.CURRENT_POSITION_NOT_SET) p else (p + offsetUs).coerceAtLeast(0L)
    }
}

@OptIn(UnstableApi::class)
private class FlikkRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink? {
        val base = super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
            ?: return null
        return DelayAudioSink(base).also {
            it.offsetUs = PlayerHolder.audioDelayMs * 1000
            PlayerHolder.delaySink = it
        }
    }
}

/** After an error or "Stop" the player has nothing ready; get it ready again so the next tap is heard. */
internal fun Player.wake() {
    if (playbackState == Player.STATE_IDLE && mediaItemCount > 0) prepare()
}

/** Play from any state: stopped, after an error, or at the end (starts that item again). */
internal fun Player.playAgain() {
    if (playbackState == Player.STATE_ENDED) seekTo(currentMediaItemIndex, 0L)
    wake()
    play()
}

/** For buttons that show "pause" while a song is still loading. */
internal fun Player.togglePlayback() {
    val going = playWhenReady && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED
    if (going) pause() else playAgain()
}
