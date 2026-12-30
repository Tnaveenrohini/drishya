package com.drishya.player

import android.Manifest
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.media.AudioManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.Rational
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.TimeBar
import androidx.mediarouter.app.MediaRouteChooserDialog
import androidx.mediarouter.app.MediaRouteControllerDialog
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URIS = "uris"
        const val PREF_SUB_SIZE = "sub_size"
        const val PREF_SUB_COLOR = "sub_color"
        const val PREF_SUB_BG = "sub_bg"
        const val EXTRA_TITLES = "titles"
        const val EXTRA_INDEX = "index"
        const val EXTRA_AUDIO = "audio"
        const val EXTRA_ARTISTS = "artists"
        const val EXTRA_SIZES = "sizes"
        internal const val RESUME_MIN_MS = 5_000L
        private const val KEY_SIZE = "size"
        private const val MAIN = -1
        private val SPEEDS = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
    }

    // ---- views
    private lateinit var root: View
    private lateinit var playerView: PlayerView
    private lateinit var playerView360: PlayerView
    private lateinit var controls: View
    private lateinit var topBar: View
    private lateinit var titleView: TextView
    private lateinit var btnLock: View
    private lateinit var bottomBox: View
    private lateinit var posText: TextView
    private lateinit var durText: TextView
    private lateinit var timeBar: PopcornLine
    private var lineMs = 0L
    private lateinit var btnPlay: ImageButton
    private lateinit var btnMute: ImageButton
    private lateinit var hud: TextView
    private lateinit var levelLeft: View
    private lateinit var levelLeftFill: View
    private lateinit var levelLeftText: TextView
    private lateinit var levelRight: View
    private lateinit var levelRightFill: View
    private lateinit var levelRightText: TextView
    private lateinit var unlockPill: View
    private lateinit var panelDim: View
    private lateinit var panelSettings: View
    private lateinit var panelSettingsContent: LinearLayout
    private lateinit var panelQueue: View
    private lateinit var queueList: RecyclerView
    private lateinit var audio: AudioManager
    private lateinit var seekPreview: View
    private lateinit var seekPreviewImg: ImageView
    private lateinit var seekPreviewTime: TextView

    // Seek preview thumbnails
    private val thumbExec = Executors.newSingleThreadExecutor()
    @Volatile private var retriever: MediaMetadataRetriever? = null
    private var thumbBusy = false
    @Volatile private var thumbWanted = -1L

    // Long-press 2x speed
    private var fastHold = false
    private var holdSpeed = 1f

    // Cast to TV
    private var castCtx: CastContext? = null
    private var castSession: CastSession? = null
    private lateinit var btnCast: ImageButton
    private val castListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) { startCasting(session); Widgets.remote(this@PlayerActivity) }
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) { startCasting(session); Widgets.remote(this@PlayerActivity) }
        override fun onSessionEnded(session: CastSession, error: Int) { stopCasting(); Widgets.remote(this@PlayerActivity) }
        override fun onSessionStartFailed(session: CastSession, error: Int) {
            showHud(getString(R.string.fp_cast_failed), 2000)
        }
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionResuming(session: CastSession, sessionId: String) {}
        override fun onSessionResumeFailed(session: CastSession, error: Int) {}
        override fun onSessionSuspended(session: CastSession, reason: Int) {}
    }

    // A-B repeat
    private var abA = C.TIME_UNSET
    private var abB = C.TIME_UNSET
    private val abTick = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && abA != C.TIME_UNSET && abB != C.TIME_UNSET && p.currentPosition >= abB) {
                p.seekTo(abA)
            }
            if (abB != C.TIME_UNSET) handler.postDelayed(this, 150)
        }
    }

    // ---- state
    private var player: ExoPlayer? = null
    private val resumePrefs by lazy { getSharedPreferences(Prefs.RESUME, MODE_PRIVATE) }
    private val settings by lazy { getSharedPreferences(Prefs.SETTINGS, MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())

    private var pendingItems: List<MediaItem>? = null
    private var pendingIndex = 0
    private var lastMediaId: String? = null
    private var manualOrientation = false
    private var locked = false
    private var scrubbing = false
    private var audioOnly = false
    private var muted = false
    private var savedVolume = 1f
    private var is360 = false
    private val activeView get() = if (is360) playerView360 else playerView
    private var zoom = 1f
    private var zooming = false

    private var redirected = false
    private var subOriginal: Uri? = null
    private var subName = ""
    private var subDelayMs = 0L

    private val resizeModes = intArrayOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
    )
    private val resizeNames = intArrayOf(R.string.resize_fit, R.string.resize_zoom, R.string.resize_stretch)
    private var resizeIdx = 0

    private val bgPlay get() = settings.getBoolean(Prefs.BG_PLAY, false)

    private val pickSubtitle =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                attachSubtitle(uri)
                if (translateAfterPick) translateSubtitles()
            }
            translateAfterPick = false
        }
    private var translateAfterPick = false

    /** Subtitles → Translate: the loaded English file into Telugu / Hindi / Tamil, on the phone. */
    private fun translateSubtitles() {
        val src = subOriginal
        if (src == null) {
            translateAfterPick = true
            showHud(getString(R.string.tr_pick), 1800)
            pickSubtitle.launch(arrayOf("*/*"))
            return
        }
        closePanels()
        SubTranslate.start(this, src, subName.ifBlank { "subtitles.srt" }) { uri, name ->
            subOriginal = uri
            subName = name
            subDelayMs = 0L
            applySubtitle(uri, name)
        }
    }
    private var scenePickerMediaId: String? = null
    private val pickSceneSubtitle =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val id = scenePickerMediaId
            scenePickerMediaId = null
            if (uri != null && id != null && currentId() == id) showSceneSearch(id, uri, 0L)
        }

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                locked -> showUnlock()
                panelOpen() -> closePanels()
            }
        }
    }

    private val saveTick = object : Runnable {
        override fun run() {
            savePosition()
            // Kids mode: count watch time, stop when today's time is used up
            if (KidsMode.on(this@PlayerActivity) && player?.isPlaying == true) {
                KidsMode.addUsed(this@PlayerActivity, 5_000)
                if (KidsMode.timeUp(this@PlayerActivity)) kidsTimeUp()
            }
            handler.postDelayed(this, 5_000)
        }
    }

    private var kidsDialogOpen = false

    private fun kidsTimeUp() {
        player?.pause()
        if (kidsDialogOpen || isFinishing) return
        kidsDialogOpen = true
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.kids_time_up)
            .setMessage(R.string.kids_time_up_msg)
            .setCancelable(false)
            .setPositiveButton(R.string.kids_add_time) { _, _ ->
                kidsDialogOpen = false
                PinScreen(this, setMode = false) {
                    KidsMode.extend(this)
                    player?.play()
                }.show()
            }
            .setNegativeButton(R.string.close) { _, _ ->
                kidsDialogOpen = false
                finish()
            }
            .show()
    }
    private val progressTick = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }
    private val autoHide = Runnable { hideControls() }
    private val hideHud = Runnable { hud.visibility = View.GONE }
    private val hideLevels = Runnable {
        levelLeft.visibility = View.INVISIBLE
        levelRight.visibility = View.INVISIBLE
    }
    private val hideUnlock = Runnable { unlockPill.visibility = View.GONE }

    // ================================================================ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        // A video is watched on a dark screen, whichever theme the rest of the app has.
        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        ThemeColors.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)
        root = findViewById(R.id.root)
        playerView = findViewById(R.id.player_view)
        playerView360 = findViewById(R.id.player_view_360)
        val pipLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updatePipParams()
        }
        playerView.addOnLayoutChangeListener(pipLayoutListener)
        playerView360.addOnLayoutChangeListener(pipLayoutListener)
        // SubtitleView follows the video bounds, which can differ from the PiP window
        // for portrait or letterboxed videos. Refit the text on each PiP resize.
        val pipCaptionLayoutListener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            if (pipCaptionPresentation) updatePipCaptionSize(view as SubtitleView)
        }
        playerView.subtitleView?.addOnLayoutChangeListener(pipCaptionLayoutListener)
        playerView360.subtitleView?.addOnLayoutChangeListener(pipCaptionLayoutListener)
        controls = findViewById(R.id.controls)
        topBar = findViewById(R.id.top_bar)
        titleView = findViewById(R.id.player_title)
        btnLock = findViewById(R.id.btn_lock)
        bottomBox = findViewById(R.id.bottom_box)
        posText = findViewById(R.id.pos_text)
        durText = findViewById(R.id.dur_text)
        timeBar = findViewById(R.id.time_bar)
        btnPlay = findViewById(R.id.btn_play)
        btnMute = findViewById(R.id.btn_mute)
        hud = findViewById(R.id.hud)
        levelLeft = findViewById(R.id.level_left)
        levelLeftFill = findViewById(R.id.level_left_fill)
        levelLeftText = findViewById(R.id.level_left_text)
        levelRight = findViewById(R.id.level_right)
        levelRightFill = findViewById(R.id.level_right_fill)
        levelRightText = findViewById(R.id.level_right_text)
        unlockPill = findViewById(R.id.unlock_pill)
        panelDim = findViewById(R.id.panel_dim)
        panelSettings = findViewById(R.id.panel_settings)
        panelSettingsContent = findViewById(R.id.panel_settings_content)
        panelQueue = findViewById(R.id.panel_queue)
        queueList = findViewById(R.id.queue_list)
        seekPreview = findViewById(R.id.seek_preview)
        seekPreviewImg = findViewById(R.id.seek_preview_img)
        seekPreviewImg.clipToOutline = true
        seekPreviewTime = findViewById(R.id.seek_preview_time)
        queueList.layoutManager = LinearLayoutManager(this)
        audio = getSystemService(AUDIO_SERVICE) as AudioManager

        if (PlaybackPrefs.awake(this)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)

        ViewCompat.setOnApplyWindowInsetsListener(controls) { _, insets ->
            val c = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            topBar.setPadding(dp(20) + c.left, dp(16) + c.top, dp(20) + c.right, 0)
            cutout = c
            placeBottomBox()
            insets
        }

        // top bar
        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }
        PlayerHolder.miniVideo = false
        findViewById<View>(R.id.btn_minimize).setOnClickListener { goMini() }
        setupSeries()
        applySubtitleStyle()
        findViewById<View>(R.id.btn_pip).setOnClickListener { enterPip() }
        btnCast = findViewById(R.id.btn_cast)
        castCtx = Cast.context(this)
        btnCast.visibility = if (castCtx != null) View.VISIBLE else View.GONE
        btnCast.setOnClickListener { castClicked() }
        findViewById<View>(R.id.btn_more).setOnClickListener { openSettings() }
        // middle + bottom
        btnLock.setOnClickListener { lock() }
        findViewById<View>(R.id.btn_rotate).setOnClickListener { rotate(); bumpHide() }
        findViewById<View>(R.id.btn_fit).setOnClickListener { cycleResize(); bumpHide() }
        findViewById<View>(R.id.btn_prev).setOnClickListener { previous(); bumpHide() }
        findViewById<View>(R.id.btn_next).setOnClickListener { player?.seekToNextMediaItem(); bumpHide() }
        btnPlay.setOnClickListener { togglePlay(); bumpHide() }
        btnMute.setOnClickListener { toggleMute(); bumpHide() }
        setupGlassControls()
        arrangeControls()
        unlockPill.setOnLongClickListener { unlock(); true }
        unlockPill.setOnClickListener { showUnlock() }
        panelDim.setOnClickListener { closePanels() }
        onBackPressedDispatcher.addCallback(this, backCallback)

        timeBar.color = UiColors.accent(this)
        timeBar.track = 0x59FFFFFF
        timeBar.ground = 0xFF08090D.toInt()
        timeBar.onSeek = { part, done ->
            val position = (lineMs * part).toLong()
            if (!done) {
                posText.text = formatTime(position)
                if (!scrubbing) {
                    scrubbing = true
                    handler.removeCallbacks(autoHide)
                    startPreview(position)
                } else movePreview(position)
            } else {
                scrubbing = false
                stopPreview()
                val remote = castSession?.remoteMediaClient
                if (lineMs > 0) {
                    if (remote != null) remote.seek(MediaSeekOptions.Builder().setPosition(position).build())
                    else player?.seekTo(position)
                }
                bumpHide()
            }
        }

        setupGestures()
        handleIntent(intent)
        PlayerHolder.applyPlayMode(settings.getInt("play_mode", PlayerHolder.MODE_ALL))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (BuildConfig.DEBUG && intent.hasExtra("debug_panel") && intent.data == null &&
            intent.getStringArrayListExtra(EXTRA_URIS) == null) { debugPanel(intent); return }
        setIntent(intent)
        savePosition()
        handleIntent(intent)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) applyPending()
    }

    override fun onStart() {
        super.onStart()
        try {
            startService(Intent(this, PlaybackService::class.java))
        } catch (_: Exception) {
        }
        attachPlayer()
        showControls()
        castCtx?.sessionManager?.let { sm ->
            sm.addSessionManagerListener(castListener, CastSession::class.java)
            val cur = sm.currentCastSession
            if (cur != null && cur.isConnected) {
                castSession = cur
                btnCast.setImageResource(R.drawable.ic_cast_connected)
            } else if (castSession != null) {
                castSession = null
                btnCast.setImageResource(R.drawable.ic_cast)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        updatePipParams()
    }

    override fun onStop() {
        super.onStop()
        savePosition()
        handler.removeCallbacks(saveTick)
        handler.removeCallbacks(progressTick)
        handler.removeCallbacks(abTick)
        handler.removeCallbacks(seriesTick)
        handler.removeCallbacks(upNextTick)
        castCtx?.sessionManager?.removeSessionManagerListener(castListener, CastSession::class.java)
        if (fastHold) endFastHold()
        val p = player
        if (p != null) {
            val keep = (bgPlay || audioOnly || playingAudio() || PlayerHolder.miniVideo) && p.isPlaying
            p.removeListener(listener)
            if (!keep) p.pause()
        }
        playerView.player = null
        playerView360.player = null
        player = null
        updatePipParams()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        val r = retriever
        retriever = null
        thumbExec.execute { try { r?.release() } catch (_: Exception) {} }
        thumbExec.shutdown()
        if (isFinishing && !redirected) {
            PlayerHolder.peek()?.let {
                it.stop()
                it.clearMediaItems()
            }
            stopService(Intent(this, PlaybackService::class.java))
            PlayerHolder.release()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ================================================================ media

    /** Debug builds only: open the settings panel on a tab (0-3), or 9 for the Info dialog, for screenshots. */
    private fun debugPanel(i: Intent) {
        if (!BuildConfig.DEBUG || !i.hasExtra("debug_panel")) return
        val tab = i.getIntExtra("debug_panel", 0)
        handler.postDelayed({
            if (tab == 9) showInfo() else openSettings(tab)
        }, 1500)
    }

    private fun handleIntent(i: Intent) {
        debugPanel(i)
        val uris = i.getStringArrayListExtra(EXTRA_URIS)
        val data = i.data
        when {
            !uris.isNullOrEmpty() -> {
                val titles = i.getStringArrayListExtra(EXTRA_TITLES)
                val artists = i.getStringArrayListExtra(EXTRA_ARTISTS)
                val sizes = i.getLongArrayExtra(EXTRA_SIZES)
                val audioFlag = i.getBooleanExtra(EXTRA_AUDIO, false)
                pendingItems = uris.mapIndexed { idx, u ->
                    buildItem(
                        Uri.parse(u), titles?.getOrNull(idx) ?: "Video",
                        audio = audioFlag || isAudioName(u),
                        artist = artists?.getOrNull(idx),
                        size = sizes?.getOrNull(idx) ?: 0L,
                    )
                }
                pendingIndex = i.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, uris.size - 1)
            }
            data != null -> {
                val name = displayName(data)
                val audioFlag = isAudioName(name) || i.type?.startsWith("audio/") == true
                pendingItems = listOf(buildItem(data, name, audio = audioFlag))
                pendingIndex = 0
            }
            // Notification nunchi vachhamu: paata aithe music screen, video aithe ide
            PlayerHolder.peek()?.currentMediaItem?.mediaMetadata?.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC -> {
                redirected = true
                startActivity(Intent(this, MusicActivity::class.java))
                finish()
            }
            (PlayerHolder.peek()?.mediaItemCount ?: 0) > 0 -> pendingItems = null
            else -> finish()
        }
        // Intent ni malli process cheyyakunda (rotation / notification)
        i.removeExtra(EXTRA_URIS)
        i.data = null
    }

    private fun buildItem(
        uri: Uri,
        title: String,
        audio: Boolean = false,
        artist: String? = null,
        size: Long = 0L,
    ): MediaItem {
        val meta = MediaMetadata.Builder().setTitle(title)
        if (audio) meta.setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        if (!artist.isNullOrBlank()) meta.setArtist(artist)
        if (size > 0) meta.setExtras(Bundle().apply { putLong(KEY_SIZE, size) })
        val b = MediaItem.Builder()
            .setUri(uri)
            .setMediaId(PlayerHolder.resumeKey(uri.toString()))
            .setMediaMetadata(meta.build())
        // Network streams: link lo .m3u8 / .mpd unte HLS / DASH ani cheppali
        val s = uri.toString().lowercase()
        if (uri.scheme == "http" || uri.scheme == "https") {
            when {
                ".m3u8" in s -> b.setMimeType(MimeTypes.APPLICATION_M3U8)
                ".mpd" in s -> b.setMimeType(MimeTypes.APPLICATION_MPD)
            }
        }
        return b.build()
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment ?: "Video"
    }

    private fun attachPlayer() {
        if (player != null) return
        val p = PlayerHolder.get(this)
        player = p
        activeView.player = p
        playerView.resizeMode = resizeModes[resizeIdx]
        p.addListener(listener)
        applyPending()
        // Mundu select chesina Flikk Surround mode malli on
        val sm = settings.getInt("surround", 0)
        if (sm > 0 && PlayerHolder.surround != sm) PlayerHolder.setSurround(sm)
        p.currentMediaItem?.let { titleView.text = displayTitle(it.mediaMetadata.title) }
        updatePlayIcon()
        updateMarkers()
        if (abB != C.TIME_UNSET) {
            handler.removeCallbacks(abTick)
            handler.post(abTick)
        }
        handler.removeCallbacks(saveTick)
        handler.post(saveTick)
        handler.removeCallbacks(progressTick)
        handler.post(progressTick)
        handler.removeCallbacks(seriesTick)
        handler.post(seriesTick)
        if (KidsMode.timeUp(this)) kidsTimeUp()
    }

    private fun applyPending() {
        val p = player ?: return
        val items = pendingItems ?: return
        pendingItems = null
        val first = items[pendingIndex]
        val saved = resumePrefs.getLong(first.mediaId, 0L)
        if (BuildConfig.DEBUG) android.util.Log.d("FilmiResume", "open id=${first.mediaId} saved=$saved mode=${PlaybackPrefs.resume(this)}")
        val mode = PlaybackPrefs.resume(this)
        val pos = if (saved > RESUME_MIN_MS && mode == 0) saved else 0L
        if (saved > RESUME_MIN_MS && mode != 2) showResumePill(saved, ask = mode == 1)
        lastMediaId = first.mediaId
        titleView.text = displayTitle(first.mediaMetadata.title)
        subOriginal = null
        subDelayMs = 0L
        p.setMediaItems(items, pendingIndex, pos)
        applyAudioLanguage(p)
        PlayerHolder.applyPlayMode(PlayerHolder.playMode)
        p.pauseAtEndOfMediaItems = !PlaybackPrefs.autoNext(this)
        PlaybackPrefs.speed(this).takeIf { it != 1f }?.let { p.playbackParameters = PlaybackParameters(it) }
        p.prepare()
        p.play()
        Library.markPlayed(this, first.mediaId)
        showControls()
    }

    /** Me > Playback > Audio language: pick that track first when a video has several. */
    private fun applyAudioLanguage(p: ExoPlayer) {
        val lang = settings.getString(Prefs.AUDIO_LANG, "").orEmpty()
        val sub = PlaybackPrefs.subLang(this)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(lang.ifEmpty { null })
            .setPreferredTextLanguage(sub.ifEmpty { null })
            .setSelectUndeterminedTextLanguage(false)
            .build()
    }

    // ---- "Resumed from 50:21 · Start over" pill (stays for a few seconds, never blocks playback)
    private var resumePill: View? = null
    private val hideResumePill = Runnable {
        resumePill?.let { pill -> pill.animate().alpha(0f).setDuration(200).withEndAction { (pill.parent as? ViewGroup)?.removeView(pill) }.start() }
        resumePill = null
    }

    private fun showResumePill(saved: Long, ask: Boolean = false) {
        handler.removeCallbacks(hideResumePill)
        resumePill?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val host = findViewById<ViewGroup>(R.id.root) ?: return
        val pill = LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = Afterlight.shape(this@PlayerActivity, 0xE6141219.toInt(), 24, 0x33FFFFFF)
            setPadding(dp(16), dp(5), dp(5), dp(5))
        }
        pill.addView(TextView(this).apply {
            text = getString(if (ask) R.string.resume_saved_at else R.string.resume_from, formatTime(saved))
            setTextColor(0xFFFFFFFF.toInt()); textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        pill.addView(TextView(this).apply {
            setText(if (ask) R.string.resume else R.string.start_over)
            setTextColor(AccentColour.onBright); textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = android.view.Gravity.CENTER
            minHeight = dp(40)
            setPadding(dp(14), 0, dp(14), 0)
            background = Afterlight.shape(this@PlayerActivity, AccentColour.bright, 20)
            isFocusable = true
            setOnClickListener {
                val target = if (ask) saved else 0L
                player?.seekTo(target)
                // Make sure it sticks: check again shortly after (a late reload would start from 0).
                handler.postDelayed({
                    val p = player ?: return@postDelayed
                    if (ask && p.currentPosition < target - 3000) p.seekTo(target)
                }, 2500)
                handler.post(hideResumePill)
            }
        }, LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(12) })
        host.addView(pill, host.indexOfChild(panelDim), FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(76)
        })
        resumePill = pill
        handler.postDelayed(hideResumePill, 7000)
    }

    private fun savePosition() {
        val p = player ?: return
        val item = p.currentMediaItem ?: return
        val pos = p.currentPosition
        val dur = p.duration
        PlayerHolder.savePosition(this, p, songsToo = true)
        if (BuildConfig.DEBUG) android.util.Log.d("FilmiResume", "save id=${item.mediaId} pos=$pos dur=$dur")
        val tail = if (dur > 0) (dur / 20).coerceIn(RESUME_MIN_MS, 180_000L) else RESUME_MIN_MS
        val finished = dur != C.TIME_UNSET && dur > 0 && pos > dur - tail
        if (!playingAudio() && (finished || pos > RESUME_MIN_MS)) Widgets.rememberLast(this, item.mediaId,
            item.mediaMetadata.title?.toString() ?: "", pos, if (dur == C.TIME_UNSET) 0L else dur, finished)
    }

    // ================================================================ subtitle style

    private var pipCaptionPresentation = false

    /** Size, colour and outline/box of subtitles, from Settings → Subtitle style. */
    private fun applySubtitleStyle(inPip: Boolean = isInPictureInPictureMode) {
        val color = settings.getInt(PREF_SUB_COLOR, 0).coerceIn(0, 2)
        val fg = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFE066.toInt(), 0xFFFFD97A.toInt())[color]
        val wasInPip = pipCaptionPresentation
        pipCaptionPresentation = inPip
        if (inPip) {
            val compactStyle = CaptionStyleCompat(
                fg, 0xDB000000.toInt(), 0, CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                0xFF000000.toInt(), null,
            )
            // Keep Media3's cue handling so selected text/bitmap tracks, seeking and
            // disabling subtitles work exactly as they do in the full player.
            listOfNotNull(playerView.subtitleView, playerView360.subtitleView).forEach {
                it.setApplyEmbeddedStyles(false)
                it.setStyle(compactStyle)
                it.setBottomPaddingFraction(.12f)
                updatePipCaptionSize(it)
            }
            return
        }

        // 360° previously used Media3 defaults; do not give it the fullscreen
        // player overrides just because we temporarily styled it for PiP.
        if (wasInPip) {
            playerView360.subtitleView?.apply {
                setApplyEmbeddedStyles(true)
                setUserDefaultStyle()
                setBottomPaddingFraction(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
                setUserDefaultTextSize()
            }
        }

        val sv = playerView.subtitleView ?: return
        val size = settings.getInt(PREF_SUB_SIZE, 1).coerceIn(0, 3)
        val bg = settings.getInt(PREF_SUB_BG, 0).coerceIn(0, 2)
        val edge = when (bg) {
            0 -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
            2 -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            else -> CaptionStyleCompat.EDGE_TYPE_NONE
        }
        sv.setStyle(
            CaptionStyleCompat(
                fg,
                if (bg == 1) 0xB3000000.toInt() else 0,
                0,
                edge,
                0xFF000000.toInt(),
                null,
            )
        )
        sv.setApplyEmbeddedStyles(false)
        sv.setBottomPaddingFraction(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
        sv.setFractionalTextSize(
            SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * floatArrayOf(0.8f, 1f, 1.25f, 1.55f)[size]
        )
    }

    private fun updatePipCaptionSize(view: SubtitleView) {
        val size = settings.getInt(PREF_SUB_SIZE, 1).coerceIn(0, 3)
        val heightScale = when (size) { 0 -> .09f; 2 -> .115f; 3 -> .13f; else -> .105f }
        val width = view.width - view.paddingLeft - view.paddingRight
        val height = view.height - view.paddingTop - view.paddingBottom
        if (width > 0 && height > 0) {
            // Height sets readability; width caps wrapping in narrow/portrait PiP.
            val pixels = min(height * heightScale, width * .08f)
            view.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, pixels)
        } else {
            view.setFractionalTextSize(heightScale)
        }
    }

    // ================================================================ series: skip intro · up next · mini player

    private lateinit var skipPill: TextView
    private lateinit var upNext: View
    private lateinit var upNextTitle: TextView
    private lateinit var upNextPlay: TextView
    private var seriesKeyFor: String? = null
    private var seriesKey = ""
    private var nextEpFor: String? = null
    private var nextEp: Episodes.Next? = null
    private var upNextLeft = 0
    private var skipTarget = 0 // 1 = intro, 2 = credits

    private val seriesTick = object : Runnable {
        override fun run() {
            checkSkip()
            handler.postDelayed(this, 500)
        }
    }

    private val upNextTick = object : Runnable {
        override fun run() {
            upNextLeft--
            if (upNextLeft <= 0) {
                playNextEpisode()
            } else {
                upNextPlay.text = getString(R.string.up_next_in, upNextLeft)
                handler.postDelayed(this, 1000)
            }
        }
    }

    private fun setupSeries() {
        skipPill = findViewById(R.id.skip_pill)
        upNext = findViewById(R.id.up_next)
        upNextTitle = findViewById(R.id.up_next_title)
        upNextPlay = findViewById(R.id.up_next_play)
        skipPill.setOnClickListener {
            val p = player ?: return@setOnClickListener
            when (skipTarget) {
                1 -> currentKey()?.let { p.seekTo(Episodes.intro(this, it)) }
                2 -> when {
                    p.hasNextMediaItem() -> p.seekToNextMediaItem()
                    findNext() != null -> playNextEpisode()
                    else -> if (p.duration > 0) p.seekTo((p.duration - 500).coerceAtLeast(0L))
                }
            }
            skipPill.visibility = View.GONE
        }
        upNextPlay.setOnClickListener { playNextEpisode() }
        findViewById<View>(R.id.up_next_cancel).setOnClickListener { cancelUpNext() }
    }

    /** Folder key of the current video (cached per video). */
    private fun currentKey(): String? {
        val item = player?.currentMediaItem ?: return null
        if (item.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC) return null
        if (seriesKeyFor != item.mediaId) {
            seriesKeyFor = item.mediaId
            seriesKey = Episodes.folderKey(this, Uri.parse(item.mediaId))
        }
        return seriesKey
    }

    /** Next episode in the same folder (S01E02 → S01E03 …), cached per video. */
    private fun findNext(): Episodes.Next? {
        val item = player?.currentMediaItem ?: return null
        if (item.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC) return null
        if (nextEpFor != item.mediaId) {
            nextEpFor = item.mediaId
            val uri = Uri.parse(item.mediaId)
            nextEp = Episodes.next(this, uri, item.mediaMetadata.title?.toString() ?: displayName(uri))
        }
        return nextEp
    }

    private fun checkSkip() {
        if (isInPictureInPictureMode) return
        val p = player ?: return
        val key = currentKey()
        if (key == null || upNext.visibility == View.VISIBLE) {
            skipPill.visibility = View.GONE
            return
        }
        val pos = p.currentPosition
        val dur = p.duration
        val intro = Episodes.intro(this, key)
        val credits = Episodes.credits(this, key)
        skipTarget = when {
            intro > 2000 && pos in 1000 until intro - 1000 -> 1
            credits > 0 && dur != C.TIME_UNSET && dur > credits && pos >= dur - credits && pos < dur - 1500 -> 2
            else -> 0
        }
        if (skipTarget == 0) {
            skipPill.visibility = View.GONE
            return
        }
        skipPill.text = getString(
            when {
                skipTarget == 1 -> R.string.skip_intro
                p.hasNextMediaItem() || findNext() != null -> R.string.next_episode
                else -> R.string.skip_credits
            }
        )
        skipPill.visibility = View.VISIBLE
    }

    /** Video finished and nothing queued: offer the next episode with a 5 s countdown. */
    private fun onEnded() {
        val p = player ?: return
        if (p.hasNextMediaItem()) return
        val n = findNext() ?: return
        upNextTitle.text = n.name
        upNextLeft = 5
        upNextPlay.text = getString(R.string.up_next_in, upNextLeft)
        upNext.visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
        handler.removeCallbacks(upNextTick)
        handler.postDelayed(upNextTick, 1000)
    }

    private fun cancelUpNext() {
        handler.removeCallbacks(upNextTick)
        if (::upNext.isInitialized) upNext.visibility = View.GONE
    }

    private fun playNextEpisode() {
        cancelUpNext()
        val p = player ?: return
        val n = findNext() ?: return
        p.addMediaItem(buildItem(n.uri, n.name))
        p.seekTo(p.mediaItemCount - 1, 0L)
        p.play()
    }

    /** Keep playing in the small player on the library screen. */
    private fun goMini() {
        val p = player ?: return
        if (p.mediaItemCount == 0) return
        savePosition()
        PlayerHolder.miniVideo = true
        redirected = true
        finish()
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED, Player.EVENT_TRACKS_CHANGED,
                    Player.EVENT_VIDEO_SIZE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                )
            ) updatePipParams()
        }

        override fun onRenderedFirstFrame() {
            refreshGlass()
            updatePipParams()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            titleView.text = displayTitle(mediaItem?.mediaMetadata?.title)
            titleView.post { bindPortrait() }
            restoreAudioAfterError()
            cancelUpNext()
            refreshGlass()
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                subOriginal = null
                subDelayMs = 0L
            }
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                lastMediaId?.let { resumePrefs.edit().remove(it).apply() }
            }
            if (mediaItem != null &&
                (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            ) {
                Library.markPlayed(this@PlayerActivity, mediaItem.mediaId)
                val saved = resumePrefs.getLong(mediaItem.mediaId, 0L)
                val mode = PlaybackPrefs.resume(this@PlayerActivity)
                if (saved > RESUME_MIN_MS && mode != 2) {
                    if (mode == 0) player?.seekTo(saved)
                    showResumePill(saved, ask = mode == 1)
                }
            }
            if (mediaItem?.mediaId != lastMediaId) {
                clearAb(silent = true)
                releaseRetriever()
            }
            lastMediaId = mediaItem?.mediaId
            updateMarkers()
            if (panelQueue.visibility == View.VISIBLE) fillQueue()
            if (playingAudio()) showControls()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                player?.currentMediaItem?.let { resumePrefs.edit().remove(it.mediaId).apply() }
                showControls()
                onEnded()
            }
            updateProgress()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updatePlayIcon()
            if (isPlaying) bumpHide() else showControls()
        }

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            refreshGlass()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width == 0 || videoSize.height == 0) return
            refreshGlass()
            arrangePortraitPanel()
            if (manualOrientation || isInPictureInPictureMode) return
            val w = videoSize.width * videoSize.pixelWidthHeightRatio
            requestedOrientation = when (PlaybackPrefs.rotate(this@PlayerActivity)) {
                1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                2 -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                else -> if (w >= videoSize.height) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (recoverFromError(error)) return
            showHud(getString(R.string.play_error, error.errorCodeName), 3500)
        }
    }

    // ================================================================ controls overlay

    // ================================================================ glass controls (top chips, ±10, quick row)

    private fun setupGlassControls() {
        findViewById<View>(R.id.btn_rew).setOnClickListener {
            player?.let { it.seekTo((it.currentPosition - 10_000L).coerceAtLeast(0L)) }
            showHud("−10s")
            bumpHide()
        }
        findViewById<View>(R.id.btn_fwd).setOnClickListener {
            player?.let { p ->
                val d = p.duration
                p.seekTo(if (d > 0) (p.currentPosition + 10_000L).coerceAtMost(d) else p.currentPosition + 10_000L)
            }
            showHud("+10s")
            bumpHide()
        }
        val cycleSpeed = View.OnClickListener {
            val cur = player?.playbackParameters?.speed ?: 1f
            val list = floatArrayOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f)
            val i = list.indexOfFirst { abs(it - cur) < 0.01f }
            val next = list[(i + 1) % list.size]
            player?.playbackParameters = PlaybackParameters(next)
            showHud(speedText(next))
            refreshGlass()
            bumpHide()
        }
        findViewById<View>(R.id.q_speed).setOnClickListener(cycleSpeed)
        findViewById<View>(R.id.chip_cc).setOnClickListener { trackDialog(C.TRACK_TYPE_TEXT, R.string.subtitle_track) }
        findViewById<View>(R.id.chip_audio).setOnClickListener { trackDialog(C.TRACK_TYPE_AUDIO, R.string.audio_track) }
        findViewById<View>(R.id.q_sleep).setOnClickListener { sleepDialog() }
        findViewById<View>(R.id.q_bg).setOnClickListener { toggleBackground(); refreshGlass(); bumpHide() }
        findViewById<View>(R.id.q_surround).setOnClickListener {
            val on = PlayerHolder.surround != PlayerHolder.SURROUND_OFF
            applySurround(if (on) PlayerHolder.SURROUND_OFF else PlayerHolder.SURROUND_MOVIE)
            refreshGlass()
            bumpHide()
        }
        listOf(R.id.btn_lock, R.id.q_speed, R.id.q_sleep, R.id.q_bg, R.id.btn_pip, R.id.btn_fit, R.id.q_surround).forEach { id ->
            val tv = findViewById<TextView>(id)
            val dr = tv.compoundDrawablesRelative[0]?.mutate() ?: return@forEach
            dr.setTint(0xFFFFFFFF.toInt())
            dr.setBounds(0, 0, dp(20), dp(20))
            tv.setCompoundDrawablesRelative(dr, null, null, null)
        }
    }

    // ================================================================ playback recovery

    private var errorItemIndex = -1
    private var errorRetries = 0
    private var audioOffForError = false

    /** Audio was switched off for one broken file; the next video gets its sound back. */
    private fun restoreAudioAfterError() {
        if (!audioOffForError) return
        audioOffForError = false
        player?.let {
            it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .build()
        }
    }

    /**
     * Try to keep playing instead of freezing on an error screen:
     * live window → jump to live edge, broken audio codec → play video without it,
     * network drop → retry once, anything else in a playlist → skip to the next video.
     */
    private fun recoverFromError(error: PlaybackException): Boolean {
        val p = player ?: return false
        val index = p.currentMediaItemIndex
        if (index != errorItemIndex) {
            errorItemIndex = index
            errorRetries = 0
        }
        if (errorRetries >= 2) return skipBrokenItem(p, error)
        errorRetries++
        val position = p.currentPosition.coerceAtLeast(0L)
        when {
            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                p.seekToDefaultPosition()
                p.prepare()
                return true
            }
            error is ExoPlaybackException && error.type == ExoPlaybackException.TYPE_RENDERER &&
                MimeTypes.isAudio(error.rendererFormat?.sampleMimeType) -> {
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
                audioOffForError = true
                p.seekTo(index, position)
                p.prepare()
                p.play()
                showHud(getString(R.string.play_audio_unsupported), 3500)
                return true
            }
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT -> {
                handler.postDelayed({
                    val q = player ?: return@postDelayed
                    if (q.playerError == null) return@postDelayed
                    q.seekTo(index, position)
                    q.prepare()
                }, 1500)
                showHud(getString(R.string.play_retrying), 2000)
                return true
            }
        }
        return skipBrokenItem(p, error)
    }

    private fun skipBrokenItem(p: ExoPlayer, error: PlaybackException): Boolean {
        if (!p.hasNextMediaItem()) return false
        showHud(getString(R.string.play_error_skipped, error.errorCodeName), 3000)
        p.seekToNextMediaItem()
        p.prepare()
        p.play()
        return true
    }

    private fun speedText(sp: Float): String =
        if (abs(sp * 10 - (sp * 10).toInt()) < 0.01f) String.format(java.util.Locale.US, "%.1f×", sp)
        else String.format(java.util.Locale.US, "%.2f×", sp)

    /** Glass chips state: speed text, Background / Sleep / Surround pink when on, prev/next/queue only with a playlist. */
    private fun refreshGlass() {
        val sp = speedText(player?.playbackParameters?.speed ?: 1f)
        findViewById<TextView>(R.id.q_speed).text = sp
        fun state(id: Int, on: Boolean) {
            val tv = findViewById<TextView>(id) ?: return
            tv.setBackgroundResource(if (on) R.drawable.player_pill_on else R.drawable.player_pill_off)
            tv.isSelected = on
            val fg = if (on) UiColors.accent(this@PlayerActivity) else 0xFFFFFFFF.toInt()
            tv.setTextColor(fg)
            tv.compoundDrawablesRelative[0]?.setTint(fg)
        }
        val fast = abs((player?.playbackParameters?.speed ?: 1f) - 1f) > 0.01f
        state(R.id.q_speed, fast)
        state(R.id.q_bg, bgPlay)
        state(R.id.q_sleep, PlayerHolder.sleepActive())
        state(R.id.q_surround, PlayerHolder.surround != PlayerHolder.SURROUND_OFF)
        val p = player
        val many = (p?.mediaItemCount ?: 0) > 1
        findViewById<View>(R.id.btn_prev).visibility = if (many) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btn_next).visibility = if (many) View.VISIBLE else View.GONE
        // 1080p · AC3 5.1 · te
        val vf = p?.videoFormat
        val af = p?.audioFormat
        val parts = ArrayList<String>()
        if (!audioOnly && !playingAudio()) {
            val quality = vf?.let { VideoResolution.label(it.width, it.height) }
                ?: p?.videoSize?.let { VideoResolution.label(it.width, it.height) }
            quality?.let(parts::add)
        }
        if (af != null) {
            val codec = af.sampleMimeType?.substringAfter('/')?.uppercase()?.replace("MP4A-LATM", "AAC")?.replace("EAC3", "E-AC3")
            val ch = when (af.channelCount) { 1 -> "1.0"; 2 -> "2.0"; 6 -> "5.1"; 8 -> "7.1"; else -> "" }
            listOfNotNull(codec, ch.ifEmpty { null }).joinToString(" ").takeIf { it.isNotBlank() }?.let { parts += it }
            af.language?.takeIf { it.isNotBlank() && it != "und" }?.let {
                parts += java.util.Locale(it).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { it }
            }
        }
        findViewById<TextView>(R.id.player_meta).apply {
            text = parts.joinToString(" · ")
            visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
        }
        bindPortrait()
    }

    private fun showControls() {
        if (locked || isInPictureInPictureMode) return
        controls.visibility = View.VISIBLE
        refreshGlass()
        updateProgress()
        updatePlayIcon()
        bumpHide()
    }

    private fun hideControls() {
        if (scrubbing || panelOpen()) return
        if (playingAudio() || player?.isPlaying != true) return
        controls.visibility = View.GONE
    }

    private fun toggleControls() {
        if (controls.visibility == View.VISIBLE) {
            handler.removeCallbacks(autoHide)
            controls.visibility = View.GONE
        } else {
            showControls()
        }
    }

    private fun bumpHide() {
        handler.removeCallbacks(autoHide)
        handler.postDelayed(autoHide, 4000)
    }

    private fun updateProgress() {
        val p = player ?: return
        if (controls.visibility != View.VISIBLE) return
        val remote = castSession?.remoteMediaClient
        if (remote != null && remote.hasMediaSession()) {
            val rd = remote.streamDuration
            val rp = remote.approximateStreamPosition
            if (rd > 0) {
                lineMs = rd
                durText.text = formatTime(rd)
            }
            if (!scrubbing) {
                timeBar.part = if (rd > 0) rp.toFloat() / rd else 0f
                posText.text = formatTime(rp)
            }
            btnPlay.setImageResource(if (remote.isPlaying) R.drawable.pi_pause else R.drawable.pi_play)
            return
        }
        val dur = p.duration
        val pos = p.currentPosition
        if (dur != C.TIME_UNSET && dur > 0) {
            lineMs = dur
            durText.text = formatTime(dur)
        }
        if (!scrubbing) {
            timeBar.part = if (dur > 0) pos.toFloat() / dur else 0f
            posText.text = formatTime(pos)
        }
        timeBar.buffered = if (dur > 0) p.bufferedPosition.toFloat() / dur else 0f
        if (dur != markMs) updateMarkers()
    }

    private fun updatePlayIcon() {
        val playing = player?.isPlaying == true
        btnPlay.setImageResource(if (playing) R.drawable.pi_pause else R.drawable.pi_play)
    }

    private fun togglePlay() {
        castSession?.remoteMediaClient?.let {
            it.togglePlayback()
            return
        }
        val p = player ?: return
        if (p.isPlaying) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(p.currentMediaItemIndex, 0)
            p.play()
        }
    }

    private fun previous() {
        val p = player ?: return
        if (p.currentPosition > 3000 || !p.hasPreviousMediaItem()) p.seekTo(0) else p.seekToPreviousMediaItem()
    }

    private fun toggleMute() {
        val p = player ?: return
        muted = !muted
        if (muted) {
            savedVolume = p.volume
            p.volume = 0f
        } else {
            p.volume = if (savedVolume > 0f) savedVolume else 1f
        }
        btnMute.setImageResource(if (muted) R.drawable.pi_mute else R.drawable.pi_spk)
    }

    // ================================================================ panels

    private fun panelOpen() =
        panelSettings.visibility == View.VISIBLE || panelQueue.visibility == View.VISIBLE

    private fun openPanel(panel: View) {
        closePanels()
        controls.visibility = View.GONE
        panelDim.visibility = View.VISIBLE
        panel.visibility = View.VISIBLE
        val land = landscapeNow()
        // Turned sideways the video stays in view beside the panel; upright the panel comes up from below.
        panelDim.setBackgroundColor(if (land) android.graphics.Color.TRANSPARENT else 0x80000000.toInt())
        (panel.layoutParams as FrameLayout.LayoutParams).let { lp ->
            val m = resources.displayMetrics
            lp.gravity = if (land) Gravity.END else Gravity.BOTTOM
            lp.width = if (land) min(dp(380) + cutout.right, (m.widthPixels * 0.62f).toInt()) else ViewGroup.LayoutParams.MATCH_PARENT
            lp.height = if (land) ViewGroup.LayoutParams.MATCH_PARENT else (m.heightPixels * 0.62f).toInt()
            panel.layoutParams = lp
        }
        panel.setPadding(0, 0, if (land) cutout.right else 0, 0)
        paintPanel(panel)
        panel.alpha = 0f; panel.translationX = 0f; panel.translationY = 0f
        if (land) panel.translationX = dp(60).toFloat() else panel.translationY = dp(60).toFloat()
        panel.animate().alpha(1f).translationX(0f).translationY(0f).setDuration(260)
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        backCallback.isEnabled = true
    }

    /** 0 clear, 1 light, 2 solid: how much of the video shows through the panel. */
    private fun glassLevel() = settings.getInt("panel_glass", 2).coerceIn(0, 2)

    private fun paintPanel(panel: View) {
        val fill = intArrayOf(0x8008090D.toInt(), 0xBF08090D.toInt(), 0xFF08090D.toInt())[glassLevel()]
        val r = dp(24).toFloat()
        panel.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(fill)
            cornerRadii = if (landscapeNow()) FloatArray(8) else floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }

    /** Words stay readable over a bright picture. */
    private fun shadeText(v: View) {
        if (v is TextView) v.setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
        if (v is ViewGroup) for (i in 0 until v.childCount) shadeText(v.getChildAt(i))
    }

    private fun closePanels() {
        panelSettings.visibility = View.GONE
        panelQueue.visibility = View.GONE
        panelDim.visibility = View.GONE
        backCallback.isEnabled = locked
    }

    private fun openQueue() {
        findViewById<ViewGroup>(R.id.queue_head).apply { removeAllViews(); addView(panelHead(getString(R.string.pg_up_next)) { openSettings() }) }
        fillQueue()
        openPanel(panelQueue)
        player?.currentMediaItemIndex?.let { queueList.scrollToPosition(it) }
    }

    private fun fillQueue() {
        val p = player ?: return
        val items = (0 until p.mediaItemCount).map { i ->
            val m = p.getMediaItemAt(i)
            val size = m.mediaMetadata.extras?.getLong(KEY_SIZE) ?: 0L
            val sub = listOfNotNull(
                m.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() },
                if (size > 0) formatSize(size) else null,
            ).joinToString(" · ")
            QueueItem(Uri.parse(m.mediaId), displayTitle(m.mediaMetadata.title)?.toString().orEmpty(), sub)
        }
        queueList.adapter = QueueAdapter(items, p.currentMediaItemIndex, getString(R.string.now_playing)) { i ->
            if (i in 0 until p.mediaItemCount && i != p.currentMediaItemIndex) {
                savePosition()
                p.seekTo(i, C.TIME_UNSET)
                p.play()
            }
            closePanels()
        }
    }

    private fun openSettings(page: Int = MAIN) {
        settingsTab = page
        buildSettings()
        openPanel(panelSettings)
    }

    private fun surroundName(m: Int) = getString(
        when (m) {
            PlayerHolder.SURROUND_MOVIE -> R.string.surround_movie
            PlayerHolder.SURROUND_MUSIC -> R.string.surround_music
            PlayerHolder.SURROUND_VOICE -> R.string.surround_voice
            PlayerHolder.SURROUND_NIGHT -> R.string.surround_night
            PlayerHolder.SURROUND_3D -> R.string.surround_3d
            else -> R.string.surround_off
        }
    )

    private fun applySurround(m: Int) {
        val ok = PlayerHolder.setSurround(m)
        if (!ok && m != PlayerHolder.SURROUND_OFF) {
            showHud(getString(R.string.surround_unsupported), 1800)
            return
        }
        settings.edit().putInt("surround", m).apply()
        showHud(if (m == PlayerHolder.SURROUND_OFF) getString(R.string.surround_title) + " · " + surroundName(m)
        else getString(R.string.surround_title) + " · " + surroundName(m), 1200)
    }

    /** Phone lo unna Dolby Atmos / sound effects screen open cheyyi. */
    private fun openPhoneEffects() {
        val i = Intent(android.media.audiofx.AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
            putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, PlayerHolder.audioSession())
            putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            putExtra(android.media.audiofx.AudioEffect.EXTRA_CONTENT_TYPE, android.media.audiofx.AudioEffect.CONTENT_TYPE_MOVIE)
        }
        try {
            startActivity(i)
            return
        } catch (_: Exception) {
        }
        for (pkg in listOf("com.dolby.daxappui", "com.dolby.atmos", "com.dolby.daxappUI", "com.dolby.ds1appUI")) {
            val launch = packageManager.getLaunchIntentForPackage(pkg) ?: continue
            try {
                startActivity(launch)
                return
            } catch (_: Exception) {
            }
        }
        showHud(getString(R.string.phone_effects_none), 1800)
    }

    /** Which page of the options panel is open: [MAIN], or 0 Sound, 1 Subtitles, 2 Picture, 3 Tools. */
    private var settingsTab = MAIN

    private fun landscapeNow() =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    private fun onOff(on: Boolean) = getString(if (on) R.string.on else R.string.off)

    /** Title of a panel page: a back arrow when it was opened from another page, always a close button. */
    private fun panelHead(title: String, back: (() -> Unit)?) = Neo.row(this).apply {
        setPadding(dp(if (back != null) 10 else 24), dp(12), dp(14), dp(4))
        back?.let { b -> addView(Neo.iconButton(context, R.drawable.pi_back, getString(R.string.back), UiColors.text(context)) { b() }, LinearLayout.LayoutParams(dp(44), dp(44))) }
        addView(Neo.head(context, title, 21f), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(if (back != null) 6 else 0) })
        addView(Neo.iconButton(context, R.drawable.pi_close, getString(R.string.close), UiColors.text(context)) { closePanels() }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    private fun small(c: LinearLayout, text: String) =
        c.addView(Neo.text(this, text, 14f, UiColors.muted(this)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(8) })

    /** Outlined choices; the picked one has the accent colour. They wrap when the words are long. */
    private fun choices(c: LinearLayout, labels: List<String>, picked: Int, row: Int = 0, pick: (Int) -> Unit) {
        val accent = UiColors.accent(this)
        val perRow = if (row > 0) row else if (labels.size > 5 || labels.sumOf { it.length } > 34) (labels.size + 1) / 2 else labels.size
        labels.withIndex().chunked(perRow).forEachIndexed { r, part ->
            c.addView(Neo.row(this).apply {
                part.forEachIndexed { n, (i, l) ->
                    val on = i == picked
                    addView(Neo.text(context, l, 14f, if (on) accent else UiColors.text(context), 600).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(4), 0, dp(4), 0)
                        background = Neo.press(context, if (on) accent else UiColors.line(context), 22)
                        isSelected = on; isFocusable = true
                        Neo.asButton(this)
                        setOnClickListener { pick(i) }
                    }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { if (n > 0) marginStart = dp(6) })
                }
                repeat(perRow - part.size) { addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6) }) }
            }, LinearLayout.LayoutParams(-1, -2).apply { if (r > 0) topMargin = dp(6) })
        }
    }

    /** One option: coloured icon, name, and its present value on the right. */
    private fun option(c: LinearLayout, icon: Int, color: Int, label: Int, value: String? = null, act: () -> Unit) =
        c.addView(Neo.row(this).apply {
            minimumHeight = dp(52)
            background = Neo.press(context, null, 14)
            isFocusable = true
            addView(Neo.icon(context, icon, color), LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(Neo.text(context, getString(label), 16f, weight = 600, lines = 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14); marginEnd = dp(10) })
            if (value != null) addView(Neo.text(context, value, 14f, UiColors.muted(context)).apply { maxWidth = dp(150) })
            else addView(Neo.icon(context, R.drawable.pi_next, UiColors.muted(context)), LinearLayout.LayoutParams(dp(18), dp(18)))
            Neo.asButton(this)
            setOnClickListener { act() }
        }, LinearLayout.LayoutParams(-1, -2))

    private fun optionSwitch(c: LinearLayout, icon: Int, color: Int, label: Int, on: Boolean, sub: String? = null, act: () -> Unit) =
        c.addView(Neo.toggle(this, icon, color, getString(label), on, sub) { act(); buildSettings() })

    /** The language now playing or shown; "Off" when there is none. */
    private fun trackName(type: Int): String {
        val p = player ?: return getString(R.string.off)
        if (p.trackSelectionParameters.disabledTrackTypes.contains(type)) return getString(R.string.off)
        p.currentTracks.groups.filter { it.type == type }.forEachIndexed { n, g ->
            for (i in 0 until g.length) if (g.isTrackSelected(i)) {
                val f = g.getTrackFormat(i)
                return f.label ?: f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).displayLanguage } ?: getString(R.string.track_n, n + 1)
            }
        }
        return getString(R.string.off)
    }

    private fun buildSettings() {
        val c = panelSettingsContent
        c.removeAllViews()
        val page = settingsTab
        val title = when (page) {
            0 -> R.string.section_sound
            1 -> R.string.section_subtitles
            2 -> R.string.pg_picture
            3 -> R.string.ps_tab_tools
            else -> R.string.pg_options
        }
        c.addView(panelHead(getString(title), if (page == MAIN) null else ({ openPage(MAIN) })))
        val list = Neo.column(this).apply { setPadding(dp(24), 0, dp(24), dp(24) + cutout.bottom) }
        c.addView(list)
        when (page) {
            0 -> settingsSound(list)
            1 -> settingsSubtitles(list)
            2 -> settingsVideo(list)
            3 -> settingsTools(list)
            else -> settingsMain(list)
        }
        if (glassLevel() < 2) shadeText(c)
    }

    private fun openPage(page: Int) {
        settingsTab = page
        buildSettings()
        panelSettings.scrollTo(0, 0)
    }

    private fun settingsMain(c: LinearLayout) {
        small(c, getString(R.string.speed))
        val current = player?.playbackParameters?.speed ?: 1f
        val row = Neo.column(this)
        choices(row, SPEEDS.map { speedText(it).replace(".0×", "×") }, SPEEDS.indexOfFirst { abs(it - current) < 0.01f }, SPEEDS.size) { i ->
            player?.playbackParameters = PlaybackParameters(SPEEDS[i])
            buildSettings()
        }
        c.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            (row.getChildAt(0) as ViewGroup).let { r ->
                for (i in 0 until r.childCount) r.getChildAt(i).let { v -> v.layoutParams = LinearLayout.LayoutParams(dp(62), dp(44)).apply { if (i > 0) marginStart = dp(6) } }
            }
            addView(row)
            // Bring the picked speed into view.
            post { scrollTo(dp(68 * (SPEEDS.indexOfFirst { abs(it - current) < 0.01f } - 2).coerceAtLeast(0)), 0) }
        })
        c.addView(View(this), LinearLayout.LayoutParams(1, dp(8)))
        option(c, R.drawable.pi_cc, Neo.cyan(this), R.string.section_subtitles, trackName(C.TRACK_TYPE_TEXT)) { trackDialog(C.TRACK_TYPE_TEXT, R.string.subtitle_track) }
        option(c, R.drawable.pi_globe, Neo.violet(this), R.string.audio_language, trackName(C.TRACK_TYPE_AUDIO)) { trackDialog(C.TRACK_TYPE_AUDIO, R.string.audio_track) }
        option(c, R.drawable.pi_moon, Neo.pink(this), R.string.sleep_timer, onOff(PlayerHolder.sleepActive())) { sleepDialog() }
        val left = player?.let { it.mediaItemCount - it.currentMediaItemIndex - 1 } ?: 0
        if ((player?.mediaItemCount ?: 0) > 1)
            option(c, R.drawable.pi_queue, Neo.green(this), R.string.pg_up_next, resources.getQuantityString(R.plurals.pl_videos, left, left)) { openQueue() }
        c.addView(Neo.dashes(this), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(8) })
        option(c, R.drawable.pi_spk, Neo.orange(this), R.string.section_sound) { openPage(0) }
        option(c, R.drawable.pi_pencil, Neo.cyan(this), R.string.pg_sub_look) { openPage(1) }
        option(c, R.drawable.pi_film, Neo.yellow(this), R.string.pg_picture) { openPage(2) }
        option(c, R.drawable.pi_tune, Neo.green(this), R.string.ps_tab_tools) { openPage(3) }
    }

    private fun settingsSound(c: LinearLayout) {
        val sm = PlayerHolder.surround
        val on = sm > 0
        optionSwitch(c, R.drawable.pi_sur, Neo.pink(this), R.string.surround_title, on,
            if (on) getString(R.string.surround_on, surroundName(sm)) else getString(R.string.surround_desc_off)) {
            applySurround(if (on) PlayerHolder.SURROUND_OFF else PlayerHolder.SURROUND_MOVIE)
        }
        val modes = listOf(PlayerHolder.SURROUND_MOVIE, PlayerHolder.SURROUND_MUSIC, PlayerHolder.SURROUND_VOICE,
            PlayerHolder.SURROUND_NIGHT, PlayerHolder.SURROUND_3D)
        choices(c, modes.map { surroundName(it) }, modes.indexOf(sm)) { i ->
            applySurround(if (modes[i] == sm) PlayerHolder.SURROUND_OFF else modes[i])
            buildSettings()
        }
        c.addView(View(this), LinearLayout.LayoutParams(1, dp(8)))
        option(c, R.drawable.pi_globe, Neo.violet(this), R.string.audio_track, trackName(C.TRACK_TYPE_AUDIO)) { trackDialog(C.TRACK_TYPE_AUDIO, R.string.audio_track) }
        option(c, R.drawable.pi_eq, Neo.green(this), R.string.equalizer, onOff(PlayerHolder.eqPreset >= 0)) { equalizerDialog() }
        option(c, R.drawable.pi_spk, Neo.orange(this), R.string.volume_boost, onOff(PlayerHolder.boostLevel > 0)) { boostDialog() }
        option(c, R.drawable.pi_clock, Neo.cyan(this), R.string.audio_delay) { audioDelayDialog() }
        c.addView(Neo.line(this, R.drawable.pi_tune, UiColors.muted(this), getString(R.string.phone_effects), getString(R.string.phone_effects_sub)) { openPhoneEffects() })
    }

    private fun settingsSubtitles(c: LinearLayout) {
        option(c, R.drawable.pi_cc, Neo.cyan(this), R.string.subtitle_track, trackName(C.TRACK_TYPE_TEXT)) { trackDialog(C.TRACK_TYPE_TEXT, R.string.subtitle_track) }
        option(c, R.drawable.pi_plusline, Neo.green(this), R.string.load_subtitles) { pickSubtitle.launch(arrayOf("*/*")) }
        option(c, R.drawable.ic_ai, Neo.violet(this), R.string.ai_subs,
            if (SubtitleService.state == SubtitleService.RUNNING) onOff(true) else null) { aiSubtitlesDialog() }
        option(c, R.drawable.pi_chat, Neo.pink(this), R.string.tr_tile) { translateSubtitles() }
        option(c, R.drawable.pi_clock, Neo.orange(this), R.string.subtitle_delay) { subtitleDelayDialog() }
        fun pick(key: String, v: Int) {
            settings.edit().putInt(key, v).apply()
            applySubtitleStyle()
            buildSettings()
        }
        small(c, getString(R.string.sub_style))
        choices(c, listOf(R.string.sub_small, R.string.sub_medium, R.string.sub_large, R.string.sub_huge).map { getString(it) }, settings.getInt(PREF_SUB_SIZE, 1)) { pick(PREF_SUB_SIZE, it) }
        c.addView(View(this), LinearLayout.LayoutParams(1, dp(8)))
        choices(c, listOf(R.string.sub_white, R.string.sub_yellow, R.string.sub_violet).map { getString(it) }, settings.getInt(PREF_SUB_COLOR, 0)) { pick(PREF_SUB_COLOR, it) }
        c.addView(View(this), LinearLayout.LayoutParams(1, dp(8)))
        choices(c, listOf(R.string.sub_outline, R.string.sub_box, R.string.sub_shadow).map { getString(it) }, settings.getInt(PREF_SUB_BG, 0)) { pick(PREF_SUB_BG, it) }
    }

    private fun settingsVideo(c: LinearLayout) {
        option(c, R.drawable.pi_fit, Neo.cyan(this), R.string.resize) { cycleResize() }
        option(c, R.drawable.pi_lock, Neo.yellow(this), R.string.lock) { closePanels(); lock() }
        optionSwitch(c, R.drawable.ic_360, Neo.violet(this), R.string.mode_360, is360) { toggle360() }
        optionSwitch(c, R.drawable.pi_head, Neo.orange(this), R.string.audio_only, audioOnly) { toggleAudioOnly() }
        option(c, R.drawable.pi_info, Neo.green(this), R.string.info) { showInfo() }
        option(c, R.drawable.ic_diagnostics, Neo.pink(this), R.string.playback_doctor) { openPlaybackDoctor() }
        small(c, getString(R.string.pg_panel_see))
        choices(c, listOf(R.string.glass_clear, R.string.glass_light, R.string.off).map { getString(it) }, glassLevel()) { i ->
            settings.edit().putInt("panel_glass", i).apply()
            paintPanel(panelSettings)
            buildSettings()
        }
    }

    private fun settingsTools(c: LinearLayout) {
        val marks = currentId()?.let { Bookmarks.list(this, it).size } ?: 0
        optionSwitch(c, R.drawable.pi_head, Neo.orange(this), R.string.background_play, bgPlay) { toggleBackground() }
        option(c, R.drawable.ic_ab, Neo.violet(this), R.string.ab_repeat, onOff(abA != C.TIME_UNSET)) { abStep(); buildSettings() }
        option(c, R.drawable.pi_flag, Neo.yellow(this), R.string.add_bookmark) { addBookmark(); buildSettings() }
        option(c, R.drawable.pi_star, Neo.pink(this), R.string.bookmarks, marks.toString()) { bookmarksDialog() }
        option(c, R.drawable.ic_cut, Neo.green(this), R.string.trim) { trimDialog() }
        option(c, R.drawable.pi_search, Neo.cyan(this), R.string.nex_scene_search) { startSceneSearch() }
        option(c, R.drawable.pi_album, Neo.violet(this), R.string.nex_scene_grid) { startSceneGrid() }
        option(c, R.drawable.pi_share, Neo.orange(this), R.string.share) { shareCurrent() }

        small(c, getString(R.string.ps_play_order))
        val order = listOf(PlayerHolder.MODE_ALL to R.string.mode_all, PlayerHolder.MODE_ONE to R.string.mode_one,
            PlayerHolder.MODE_ONCE to R.string.mode_once, PlayerHolder.MODE_SHUFFLE to R.string.mode_shuffle)
        order.forEachIndexed { i, (m, label) ->
            val on = m == PlayerHolder.playMode
            option(c, intArrayOf(R.drawable.pi_rep, R.drawable.ic_repeat_one, R.drawable.pi_play, R.drawable.pi_shuffle)[i],
                if (on) UiColors.accent(this) else UiColors.muted(this), label, if (on) onOff(true) else "") {
                PlayerHolder.applyPlayMode(m)
                settings.edit().putInt("play_mode", m).apply()
                showHud(getString(label))
                buildSettings()
            }
        }

        currentKey()?.let { key ->
            small(c, getString(R.string.skip_section))
            option(c, R.drawable.pi_skip, Neo.cyan(this), R.string.skip_set_intro, onOff(Episodes.intro(this, key) > 0)) {
                val pos = player?.currentPosition ?: 0L
                Episodes.setIntro(this, key, pos)
                showHud(getString(R.string.skip_intro_saved, formatTime(pos)))
                buildSettings()
            }
            option(c, R.drawable.pi_skip, Neo.pink(this), R.string.skip_set_credits, onOff(Episodes.credits(this, key) > 0)) {
                val p = player ?: return@option
                val d = p.duration
                if (d == C.TIME_UNSET || d <= 0) return@option
                val before = (d - p.currentPosition).coerceAtLeast(0L)
                Episodes.setCredits(this, key, before)
                showHud(getString(R.string.skip_credits_saved, formatTime(before)))
                buildSettings()
            }
            option(c, R.drawable.pi_close, UiColors.muted(this), R.string.skip_clear, "") {
                Episodes.clear(this, key)
                showHud(getString(R.string.skip_cleared))
                buildSettings()
            }
        }
    }

    // ================================================================ A-B repeat + bookmarks

    private fun abStep() {
        val p = player ?: return
        when {
            abA == C.TIME_UNSET -> {
                abA = p.currentPosition
                showHud(getString(R.string.ab_set_a, formatTime(abA)))
            }
            abB == C.TIME_UNSET -> {
                val pos = p.currentPosition
                if (pos <= abA + 500) {
                    // B, A kanna mundu undakudadu
                    abA = pos
                    showHud(getString(R.string.ab_set_a, formatTime(abA)))
                } else {
                    abB = pos
                    p.seekTo(abA)
                    showHud(getString(R.string.ab_set_b, formatTime(abA), formatTime(abB)))
                    handler.removeCallbacks(abTick)
                    handler.post(abTick)
                }
            }
            else -> clearAb(silent = false)
        }
        updateMarkers()
    }

    private fun clearAb(silent: Boolean) {
        val had = abA != C.TIME_UNSET
        abA = C.TIME_UNSET
        abB = C.TIME_UNSET
        handler.removeCallbacks(abTick)
        if (had && !silent) showHud(getString(R.string.ab_cleared))
        updateMarkers()
    }

    private fun currentId(): String? = player?.currentMediaItem?.mediaId

    private fun addBookmark() {
        val p = player ?: return
        val id = currentId() ?: return
        Bookmarks.add(this, id, p.currentPosition)
        showHud(getString(R.string.bookmark_added, formatTime(p.currentPosition)))
        updateMarkers()
    }

    private fun bookmarksDialog() {
        val id = currentId() ?: return
        val list = Bookmarks.list(this, id)
        if (list.isEmpty()) {
            showHud(getString(R.string.no_bookmarks))
            return
        }
        val clearIndex = list.size
        Afterlight.menu(this, getString(R.string.bookmarks),
            list.map { Afterlight.Option(formatTime(it), icon = R.drawable.ic_bookmark) } +
                Afterlight.Option(getString(R.string.bookmark_clear), icon = R.drawable.ic_delete, danger = true)) { which ->
            if (which == clearIndex) {
                Bookmarks.clear(this, id)
                updateMarkers()
            } else {
                player?.seekTo(list[which])
                closePanels()
            }
        }
    }

    /** Time bar meeda bookmark + A/B gurthulu. */
    private var markMs = 0L

    private fun updateMarkers() {
        val id = currentId()
        val marks = ArrayList<Long>()
        if (id != null) marks += Bookmarks.list(this, id)
        if (abA != C.TIME_UNSET) marks += abA
        if (abB != C.TIME_UNSET) marks += abB
        marks.sort()
        markMs = player?.duration ?: 0L
        timeBar.marks = if (markMs > 0) marks.map { (it.toFloat() / markMs).coerceIn(0f, 1f) } else emptyList()
    }

    // ================================================================ seek preview

    private fun previewUri(): Uri? {
        val id = currentId() ?: return null
        val u = Uri.parse(id)
        if (playingAudio() || is360) return null
        return if (u.scheme == "content" || u.scheme == "file" || u.scheme == null) u else null
    }

    private fun releaseRetriever() {
        val r = retriever
        retriever = null
        thumbWanted = -1L
        if (r != null && !thumbExec.isShutdown) thumbExec.execute { try { r.release() } catch (_: Exception) {} }
    }

    private fun startPreview(position: Long) {
        val uri = previewUri()
        seekPreviewImg.visibility = if (uri != null) View.VISIBLE else View.GONE
        if (uri == null) seekPreviewImg.setImageDrawable(null)
        seekPreview.visibility = View.VISIBLE
        movePreview(position)
    }

    private fun movePreview(position: Long) {
        seekPreviewTime.text = formatTime(position)
        // Time bar meeda, thumb unna chota
        val bar = IntArray(2)
        val rootLoc = IntArray(2)
        timeBar.getLocationInWindow(bar)
        root.getLocationInWindow(rootLoc)
        val dur = player?.duration?.takeIf { it > 0 && it != C.TIME_UNSET } ?: 1L
        val frac = (position.toFloat() / dur).coerceIn(0f, 1f)
        val w = if (seekPreview.width > 0) seekPreview.width else dp(212)
        val h = if (seekPreview.height > 0) seekPreview.height else dp(170)
        val x = bar[0] - rootLoc[0] + frac * timeBar.width - w / 2f
        seekPreview.translationX = x.coerceIn(dp(8).toFloat(), (root.width - w - dp(8)).toFloat().coerceAtLeast(0f))
        seekPreview.translationY = (bar[1] - rootLoc[1] - h - dp(2)).toFloat()
        if (seekPreviewImg.visibility == View.VISIBLE) requestThumb(position)
    }

    private fun requestThumb(position: Long) {
        thumbWanted = position
        if (thumbBusy || thumbExec.isShutdown) return
        val uri = previewUri() ?: return
        thumbBusy = true
        val ctx = applicationContext
        thumbExec.execute {
            var bmp: Bitmap? = null
            val pos = thumbWanted
            try {
                val r = retriever ?: MediaMetadataRetriever().also {
                    it.setDataSource(ctx, uri)
                    retriever = it
                }
                val us = pos * 1000
                bmp = if (Build.VERSION.SDK_INT >= 27) {
                    r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180)
                } else {
                    r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            } catch (_: Exception) {
            }
            handler.post {
                thumbBusy = false
                if (isDestroyed) return@post
                if (bmp != null && seekPreview.visibility == View.VISIBLE) seekPreviewImg.setImageBitmap(bmp)
                // Kotha position adigithe malli teeyi
                if (scrubbing && thumbWanted != pos && thumbWanted >= 0) requestThumb(thumbWanted)
            }
        }
    }

    /** Swipe-to-seek: the landing frame in the middle of the screen, with a white ring. */
    private var controlsHiddenForSwipe = false

    private fun swipePreview(position: Long, label: String) {
        // The play / ±10 buttons sat behind the preview and showed through; hide the controls while swiping.
        if (controls.visibility == View.VISIBLE) {
            controlsHiddenForSwipe = true
            handler.removeCallbacks(autoHide)
            controls.visibility = View.GONE
        }
        seekPreviewImg.visibility = View.VISIBLE
        seekPreview.visibility = View.VISIBLE
        seekPreviewTime.text = label
        val w = if (seekPreview.width > 0) seekPreview.width else dp(212)
        seekPreview.translationX = (root.width - w) / 2f
        seekPreview.translationY = root.height * 0.2f
        requestThumb(position)
    }

    private fun stopPreview() {
        seekPreview.visibility = View.GONE
        thumbWanted = -1L
    }

    // ================================================================ panel actions

    private fun shareCurrent() {
        val item = player?.currentMediaItem ?: return
        val uri = Uri.parse(item.mediaId)
        val intent = if (uri.scheme == "content" || uri.scheme == "file") {
            Intent(Intent.ACTION_SEND).setType(if (playingAudio()) "audio/*" else "video/*")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, uri.toString())
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.share)))
        } catch (_: Exception) {
        }
    }

    private fun toggleAudioOnly() {
        val p = player ?: return
        audioOnly = !audioOnly
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
            .build()
        updatePipParams()
        showHud(getString(if (audioOnly) R.string.audio_only_on else R.string.audio_only_off), 1500)
    }

    private fun openPlaybackDoctor() {
        val diagnostics = player?.let(PlayerHolder::diagnosticsFor)
        if (castSession != null || diagnostics == null) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.playback_doctor)
                .setMessage(if (castSession != null) R.string.doctor_cast_note else R.string.doctor_no_video_sample)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        diagnostics.show(this)
    }

    private fun showInfo() {
        val p = player ?: return
        val item = p.currentMediaItem ?: return
        val uri = Uri.parse(item.mediaId)
        val rows = ArrayList<Pair<Int, String>>()
        rows += R.string.info_file to (item.mediaMetadata.title?.toString() ?: "")
        val size = item.mediaMetadata.extras?.getLong(KEY_SIZE) ?: 0L
        if (size > 0) rows += R.string.info_size to formatSize(size)
        if (p.duration > 0) rows += R.string.info_duration to formatTime(p.duration)
        p.videoFormat?.let { f ->
            if (f.width > 0) rows += R.string.info_resolution to "${f.width} × ${f.height}"
            val fps = if (f.frameRate > 0) String.format(Locale.US, " · %.0f fps", f.frameRate) else ""
            rows += R.string.info_video to "${f.sampleMimeType?.substringAfter('/') ?: "?"}$fps"
        }
        p.audioFormat?.let { f ->
            val ch = if (f.channelCount > 0) " · ${f.channelCount} ch" else ""
            val hz = if (f.sampleRate > 0) " · ${f.sampleRate / 1000.0} kHz" else ""
            rows += R.string.info_audio to "${f.sampleMimeType?.substringAfter('/') ?: "?"}$ch$hz"
        }
        rows += R.string.info_location to Uri.decode(uri.toString())
        val raw = rows.firstOrNull()?.second.orEmpty()
        val title = if (raw.isBlank()) getString(R.string.info) else PlaybackService.cleanTitle(raw)
        val name = Uri.decode(uri.lastPathSegment ?: "").substringAfterLast('/')
        val shown = rows.drop(1).map { (k, v) -> getString(k) to v }
            .let { if (name.isNotBlank() && name != title) listOf(getString(R.string.info_file) to name) + it else it }
        closePanels()
        val view = android.widget.ScrollView(this).apply {
            isFillViewport = false
            addView(UiKit.infoView(this@PlayerActivity, title, shown))
        }
        MaterialAlertDialogBuilder(this)
            .setView(view)
            .setPositiveButton(R.string.ok, null)
            .show()
    }


    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        arrangePortraitPanel()
        ViewCompat.requestApplyInsets(controls)
    }

    // ---------------------------------------------------------------- portrait player (design)

    private var portrait: PortraitPanel? = null

    private fun portraitWanted(): Boolean {
        if (resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT || isInPictureInPictureMode) return false
        val vs = player?.videoSize ?: return false
        if (vs.width == 0 || vs.height == 0) return false
        return vs.width * vs.pixelWidthHeightRatio >= vs.height
    }

    /** Landscape video held upright: video on top in 16:9, details and Up next underneath. */
    private fun arrangePortraitPanel() {
        val want = portraitWanted()
        val base = root as? FrameLayout
        val top = ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.systemBars())?.top ?: 0
        val boxH = resources.displayMetrics.widthPixels * 9 / 16 + top
        listOf(R.id.player_view, R.id.player_view_360, R.id.controls, R.id.cast_overlay).forEach { id ->
            val v = findViewById<View>(id) ?: return@forEach
            (v.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.height = if (want) boxH else ViewGroup.LayoutParams.MATCH_PARENT
                lp.gravity = Gravity.TOP
                v.layoutParams = lp
            }
        }
        if (want && base != null) {
            val panel = portrait ?: PortraitPanel(this).also { pp ->
                pp.setActions(listOf(
                    PortraitPanel.Action(R.drawable.pi_speed, R.string.pp_speed) { findViewById<View>(R.id.q_speed).performClick() },
                    PortraitPanel.Action(R.drawable.pi_globe, R.string.pp_audio) { findViewById<View>(R.id.chip_audio).performClick() },
                    PortraitPanel.Action(R.drawable.pi_cc, R.string.pp_subtitles) { findViewById<View>(R.id.chip_cc).performClick() },
                    PortraitPanel.Action(R.drawable.pi_moon, R.string.pp_sleep) { findViewById<View>(R.id.q_sleep).performClick() },
                    PortraitPanel.Action(R.drawable.pi_pip, R.string.pp_pip) { findViewById<View>(R.id.btn_pip).performClick() },
                ))
                portrait = pp
            }
            if (panel.view.parent == null) {
                base.addView(panel.view, base.indexOfChild(controls) + 1, FrameLayout.LayoutParams(-1, -1).apply { topMargin = boxH })
            } else (panel.view.layoutParams as FrameLayout.LayoutParams).let { it.topMargin = boxH; panel.view.layoutParams = it }
            bindPortrait()
        } else portrait?.view?.let { base?.removeView(it) }
        arrangeControls()
    }

    private fun bindPortrait() {
        val pp = portrait ?: return
        if (pp.view.parent == null) return
        pp.bind(titleView.text, findViewById<TextView>(R.id.player_meta).text, player, null)
    }

    private var cutout = androidx.core.graphics.Insets.NONE
    private var titleRow: LinearLayout? = null

    /**
     * Sideways: title in the top bar, buttons over the middle, seek line and quick pills below.
     * Upright there is no room beside six buttons, so the title sits above the seek line;
     * with [PortraitPanel] under the video, the panel already has the title and the quick buttons.
     */
    private fun arrangeControls() {
        val inPanel = portrait?.view?.parent != null
        val land = landscapeNow()
        val title = findViewById<View>(R.id.title_block)
        val bar = topBar as LinearLayout
        val floor = bottomBox as LinearLayout
        val spare = bar.findViewWithTag<View>("spare") ?: View(this).apply { tag = "spare" }.also { bar.addView(it, 2, LinearLayout.LayoutParams(0, 1, 1f)) }
        // Upright: title, mute and rotate share a row, which leaves the whole width to the seek line.
        val row = titleRow ?: Neo.row(this).also { titleRow = it; floor.addView(it, 0, LinearLayout.LayoutParams(-1, -2)) }
        val seekRow = findViewById<LinearLayout>(R.id.seek_row)
        val home: ViewGroup = if (land || inPanel) bar else row
        val buttons: ViewGroup = if (land || inPanel) seekRow else row
        if (title.parent !== home) {
            (title.parent as ViewGroup).removeView(title)
            if (home === bar) bar.addView(title, 2, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14); marginEnd = dp(6) })
            else row.addView(title, 0, LinearLayout.LayoutParams(0, -2, 1f))
        }
        listOf(R.id.btn_mute, R.id.btn_rotate).forEach { id ->
            val v = findViewById<View>(id)
            if (v.parent !== buttons) { (v.parent as ViewGroup).removeView(v); buttons.addView(v) }
        }
        spare.visibility = if (home === bar && !inPanel) View.GONE else View.VISIBLE
        title.visibility = if (inPanel) View.GONE else View.VISIBLE
        findViewById<View>(R.id.quick_row).visibility = if (inPanel) View.GONE else View.VISIBLE
        listOf(R.id.chip_cc, R.id.chip_audio, R.id.btn_minimize, R.id.btn_mute).forEach { findViewById<View>(it).visibility = if (inPanel) View.GONE else View.VISIBLE }
        val round = if (inPanel) 48 else 56
        fun size(id: Int, d: Int, gap: Int) = findViewById<View>(id).let { v ->
            v.layoutParams = (v.layoutParams as LinearLayout.LayoutParams).apply { width = dp(d); height = dp(d); marginStart = dp(gap); marginEnd = dp(gap) }
        }
        val gap = if (land) 17 else 8
        size(R.id.btn_prev, 48, gap); size(R.id.btn_next, 48, gap)
        size(R.id.btn_rew, round, gap); size(R.id.btn_fwd, round, gap)
        size(R.id.btn_play, if (inPanel) 68 else 84, gap)
        dp(if (inPanel) 19 else 24).let { btnPlay.setPadding(it, it, it, it) }
        placeBottomBox()
    }

    private fun placeBottomBox() {
        val c = cutout
        bottomBox.setPadding(dp(20) + c.left, dp(if (landscapeNow()) 40 else 20), dp(20) + c.right,
            if (portrait?.view?.parent != null) dp(6) else dp(18) + c.bottom)
    }

    /** "Trip day 2.mp4" → "Trip day 2": the design shows names without video file extensions. */
    private fun displayTitle(t: CharSequence?): CharSequence? {
        val str = t?.toString() ?: return t
        val ext = str.substringAfterLast('.', "").lowercase()
        return if (ext in setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "3gp", "ts", "flv", "wmv")) str.substringBeforeLast('.') else t
    }

    private class TrackChoice(val label: String, val detail: String, val group: Tracks.Group, val index: Int)

    private fun trackDialog(type: Int, titleRes: Int) {
        val p = player ?: return
        val audioTrack = type == C.TRACK_TYPE_AUDIO
        val list = ArrayList<TrackChoice>()
        p.currentTracks.groups.filter { it.type == type }.forEach { group ->
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val f = group.getTrackFormat(i)
                val lang = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).displayLanguage }
                val label = f.label ?: lang ?: getString(R.string.track_n, list.size + 1)
                val detail = if (audioTrack) when (f.channelCount) {
                    2 -> getString(R.string.afterlight_stereo)
                    6 -> getString(R.string.afterlight_surround)
                    else -> if (f.channelCount > 0) "${f.channelCount} ch" else ""
                } else ""
                list += TrackChoice(label, detail, group, i)
            }
        }
        if (list.isEmpty()) {
            showHud(getString(R.string.no_tracks), 1500)
            return
        }
        val options = list.map { Afterlight.Option(it.label, it.detail) } +
            Afterlight.Option(getString(R.string.off), if (audioTrack) getString(R.string.afterlight_no_audio) else "")
        val disabled = p.trackSelectionParameters.disabledTrackTypes.contains(type)
        val active = list.indexOfFirst { it.group.isTrackSelected(it.index) }
        val selected = if (disabled) list.size else active
        val wide = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        Afterlight.choose(this, getString(titleRes), options, selected, side = wide,
            delay = if (audioTrack && castSession == null) Afterlight.Delay({ PlayerHolder.audioDelayMs }, PlayerHolder::setAudioDelay) else null
        ) { which ->
            if (player !== p) return@choose
            val params = p.trackSelectionParameters.buildUpon()
            if (which == list.size) params.setTrackTypeDisabled(type, true)
            else {
                val t = list[which]
                if (t.group !in p.currentTracks.groups) return@choose
                params.setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index))
            }
            p.trackSelectionParameters = params.build()
            bumpHide()
        }
    }

    // ---- Trim (Edit): current video lo oka part ni kotha clip ga save
    private fun trimDialog() {
        val p = player ?: return
        val item = p.currentMediaItem ?: return
        val uri = Uri.parse(item.mediaId)
        if (uri.scheme != "content" && uri.scheme != "file") {
            showHud(getString(R.string.trim_unsupported), 2000)
            return
        }
        val dur = p.duration.takeIf { it > 0 } ?: return
        val start = p.currentPosition
        val end = min(dur, start + 30_000)
        val startField = EditText(this)
        startField.setText(formatTime(start))
        val endField = EditText(this)
        endField.setText(formatTime(end))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val l1 = TextView(this)
        l1.text = getString(R.string.trim_start)
        l1.setTextColor(0xFFA3A3A3.toInt())
        val l2 = TextView(this)
        l2.text = getString(R.string.trim_end)
        l2.setTextColor(0xFFA3A3A3.toInt())
        box.addView(l1)
        box.addView(startField)
        box.addView(l2)
        box.addView(endField)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.trim)
            .setView(box)
            .setPositiveButton(R.string.trim_save) { _, _ ->
                val a = parseTime(startField.text.toString())
                val b = parseTime(endField.text.toString())
                if (a == null || b == null || b <= a || b > dur + 1000) {
                    showHud(getString(R.string.trim_bad_time), 1800)
                } else {
                    exportClip(uri, item.mediaMetadata.title?.toString() ?: "clip", a, min(b, dur))
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun parseTime(s: String): Long? {
        val parts = s.trim().split(':').map { it.trim().toLongOrNull() ?: return null }
        if (parts.isEmpty() || parts.size > 3) return null
        var t = 0L
        parts.forEach { t = t * 60 + it }
        return t * 1000
    }

    private var transformer: Transformer? = null
    private val progressHolder = ProgressHolder()
    private val exportPoll = object : Runnable {
        override fun run() {
            val t = transformer ?: return
            if (t.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                showHud(getString(R.string.trim_saving, progressHolder.progress), 1200)
            }
            handler.postDelayed(this, 700)
        }
    }

    private fun exportClip(uri: Uri, title: String, startMs: Long, endMs: Long) {
        if (transformer != null) return
        val out = File(cacheDir, "flikk_clip_${System.currentTimeMillis()}.mp4")
        val clip = MediaItem.Builder()
            .setUri(uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build()
            )
            .build()
        val t = MediaExport.transformer(this)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacks(exportPoll)
                    transformer = null
                    val name = title.substringBeforeLast('.') + "_clip_" + (startMs / 1000) + ".mp4"
                    if (saveToMovies(out, name)) showHud(getString(R.string.trim_saved), 2500)
                    else showHud(getString(R.string.trim_failed, ""), 2500)
                    out.delete()
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    handler.removeCallbacks(exportPoll)
                    transformer = null
                    out.delete()
                    showHud(getString(R.string.trim_failed, exportException.errorCodeName), 3000)
                }
            })
            .build()
        transformer = t
        showHud(getString(R.string.trim_saving, 0), 1200)
        t.start(EditedMediaItem.Builder(clip).build(), out.absolutePath)
        handler.postDelayed(exportPoll, 700)
    }

    /** Clip ni Movies/Flikk lo save chesi gallery lo kanipinchela chestham. */
    private fun saveToMovies(src: File, name: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues()
            values.put(MediaStore.Video.Media.DISPLAY_NAME, name)
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/LotusPlay")
            values.put(MediaStore.Video.Media.IS_PENDING, 1)
            val dest = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
            contentResolver.openOutputStream(dest)!!.use { o -> src.inputStream().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            contentResolver.update(dest, values, null, null)
        } else {
            val dir = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "LotusPlay")
            dir.mkdirs()
            val f = File(dir, name)
            src.copyTo(f, overwrite = true)
            MediaScannerConnection.scanFile(this, arrayOf(f.absolutePath), null, null)
        }
        true
    } catch (_: Exception) {
        false
    }

    // ================================================================ lock, sleep, background

    private fun lock() {
        locked = true
        backCallback.isEnabled = true
        handler.removeCallbacks(autoHide)
        controls.visibility = View.GONE
        showUnlock()
    }

    private fun unlock() {
        locked = false
        backCallback.isEnabled = panelOpen()
        handler.removeCallbacks(hideUnlock)
        unlockPill.visibility = View.GONE
        showControls()
    }

    private fun showUnlock() {
        unlockPill.visibility = View.VISIBLE
        handler.removeCallbacks(hideUnlock)
        handler.postDelayed(hideUnlock, 2500)
    }

    private fun sleepDialog() {
        val minutes = intArrayOf(15, 30, 45, 60)
        val labels = arrayOf(getString(R.string.sleep_off)) +
            minutes.map { getString(R.string.sleep_minutes, it) } +
            getString(R.string.sleep_end)
        Afterlight.choose(this, getString(R.string.sleep_timer), labels.map { Afterlight.Option(it) }, -1,
            side = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) { which ->
                when (which) {
                    0 -> {
                        PlayerHolder.cancelSleep()
                        showHud(getString(R.string.sleep_cancelled))
                    }
                    labels.size - 1 -> {
                        PlayerHolder.setSleepAtEnd()
                        showHud(getString(R.string.sleep_set_end), 1500)
                    }
                    else -> {
                        val m = minutes[which - 1]
                        PlayerHolder.setSleep(m)
                        showHud(getString(R.string.sleep_set, formatTime(m * 60_000L)), 1500)
                    }
                }
                if (panelSettings.visibility == View.VISIBLE) buildSettings()
            }
    }

    private fun toggleBackground() {
        val on = !bgPlay
        settings.edit().putBoolean(Prefs.BG_PLAY, on).apply()
        if (on && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        showHud(getString(if (on) R.string.background_on else R.string.background_off), 1800)
    }

    // ================================================================ equalizer / boost / delays

    private fun equalizerDialog() {
        val names = PlayerHolder.presetNames()
        if (names.isEmpty()) {
            showHud(getString(R.string.eq_unavailable), 1500)
            return
        }
        val labels = (listOf(getString(R.string.eq_off)) + names).toTypedArray()
        Afterlight.choose(this, getString(R.string.equalizer), labels.map { Afterlight.Option(it) }, PlayerHolder.eqPreset + 1,
            side = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) { which ->
                if (PlayerHolder.setPreset(which - 1)) showHud(labels[which])
                else showHud(getString(R.string.eq_unavailable), 1500)
        }
    }

    private fun boostDialog() {
        val labels = arrayOf(
            getString(R.string.boost_normal),
            getString(R.string.boost_mid),
            getString(R.string.boost_high),
        )
        Afterlight.choose(this, getString(R.string.volume_boost), labels.map { Afterlight.Option(it) }, PlayerHolder.boostLevel,
            side = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) { which ->
                if (PlayerHolder.setBoost(which)) showHud("${getString(R.string.volume_boost)}: ${labels[which]}")
                else showHud(getString(R.string.eq_unavailable), 1500)
        }
    }

    private fun delayDialog(
        title: Int,
        hint: Int,
        stepMs: Long,
        current: () -> Long,
        onChange: (Long) -> Unit,
    ) {
        val pad = dp(20)
        val value = TextView(this)
        value.textSize = 30f
        value.setTypeface(value.typeface, Typeface.BOLD)
        value.gravity = Gravity.CENTER
        value.setTextColor(0xFFFFFFFF.toInt())
        val refresh = { value.text = String.format(Locale.US, "%+.2f s", current() / 1000.0) }
        fun btn(label: String, delta: Long): MaterialButton {
            val b = MaterialButton(this)
            b.text = label
            b.setOnClickListener {
                onChange(if (delta == 0L) 0L else current() + delta)
                refresh()
            }
            return b
        }
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER
        listOf(btn("−", -stepMs), btn(getString(R.string.reset), 0L), btn("+", stepMs)).forEach {
            row.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = pad / 4
                marginEnd = pad / 4
            })
        }
        val hintView = TextView(this)
        hintView.text = getString(hint)
        hintView.gravity = Gravity.CENTER
        hintView.setTextColor(0xFFA3A3A3.toInt())
        hintView.textSize = 13f
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(value)
        box.addView(row)
        box.addView(hintView)
        refresh()
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(R.string.done, null)
            .show()
    }

    private fun audioDelayDialog() {
        delayDialog(R.string.audio_delay, R.string.audio_delay_hint, 50L,
            current = { PlayerHolder.audioDelayMs },
            onChange = { PlayerHolder.setAudioDelay(it.coerceIn(-5_000L, 5_000L)) })
    }

    private fun subtitleDelayDialog() {
        if (subOriginal == null) {
            showHud(getString(R.string.subtitle_delay_need), 2000)
            return
        }
        delayDialog(R.string.subtitle_delay, R.string.subtitle_delay_hint, 250L,
            current = { subDelayMs },
            onChange = { ms ->
                subDelayMs = ms.coerceIn(-60_000L, 60_000L)
                shiftSubtitles()
            })
    }

    // ================================================================ subtitles

    private fun currentSceneUri(): Uri? {
        if (castSession?.isConnected == true || playingAudio()) return null
        return player?.currentMediaItem?.localConfiguration?.uri?.takeIf(SceneTools::isLocalUri)
    }

    private fun chooseSceneSubtitle(id: String) {
        if (currentId() != id || currentSceneUri() == null) return
        scenePickerMediaId = id
        try {
            pickSceneSubtitle.launch(arrayOf("*/*"))
        } catch (_: android.content.ActivityNotFoundException) {
            scenePickerMediaId = null
            showHud(getString(R.string.nex_scene_choose_subtitles))
        }
    }

    private fun showSceneSearch(id: String, uri: Uri, offsetMs: Long) {
        if (currentId() != id || currentSceneUri() == null) return
        closePanels()
        SceneTools.search(this, uri, onChooseAnother = { chooseSceneSubtitle(id) }) { position ->
            seekToScene(id, (position + offsetMs).coerceAtLeast(0L))
        }
    }

    private fun startSceneSearch() {
        val id = currentId()
        if (id == null || currentSceneUri() == null) {
            showHud(getString(R.string.nex_scene_local_only))
            return
        }
        val source = subOriginal?.takeIf(SceneTools::isLocalUri)
        if (source != null) showSceneSearch(id, source, subDelayMs)
        else {
            closePanels()
            chooseSceneSubtitle(id)
        }
    }

    private fun startSceneGrid() {
        val id = currentId()
        val uri = currentSceneUri()
        if (id == null || uri == null) {
            showHud(getString(R.string.nex_scene_local_only))
            return
        }
        val duration = player?.duration ?: 0L
        if (duration <= 0L) {
            showHud(getString(R.string.nex_scene_need_duration))
            return
        }
        closePanels()
        SceneTools.grid(this, uri, duration) { position -> seekToScene(id, position) }
    }

    private fun seekToScene(id: String, position: Long) {
        val p = player ?: return
        if (currentId() != id || currentSceneUri() == null) return
        val duration = p.duration
        p.seekTo(if (duration > 0L) position.coerceIn(0L, duration) else position.coerceAtLeast(0L))
        showControls()
    }

    private fun attachSubtitle(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        subOriginal = uri
        subName = displayName(uri)
        subDelayMs = 0L
        applySubtitle(uri, subName)
        showHud(getString(R.string.subtitles_loaded, subName), 1500)
    }

    private fun applySubtitle(uri: Uri, name: String) {
        val p = player ?: return
        val lower = name.lowercase()
        val mime = when {
            lower.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            lower.endsWith(".ass") || lower.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val sub = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setLanguage("und")
            .setLabel(name)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val idx = p.currentMediaItemIndex
        val pos = p.currentPosition
        val list = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }.toMutableList()
        if (idx !in list.indices) return
        list[idx] = list[idx].buildUpon().setSubtitleConfigurations(listOf(sub)).build()
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguage("und")
            .build()
        p.setMediaItems(list, idx, pos)
        p.prepare()
    }

    // ================================================================ AI subtitles

    private var aiWatching: String? = null
    private val aiWatch = object : Runnable {
        override fun run() {
            val id = aiWatching ?: return
            when (SubtitleService.state) {
                SubtitleService.DONE -> {
                    aiWatching = null
                    if (player?.currentMediaItem?.mediaId == id && AiSubs.has(this@PlayerActivity, id)) {
                        attachSubtitle(Uri.fromFile(AiSubs.file(this@PlayerActivity, id)))
                        showHud(getString(R.string.ai_ready), 2500)
                    }
                    return
                }
                SubtitleService.FAILED -> {
                    aiWatching = null
                    SubtitleService.error?.let { showHud(it, 3000) }
                    return
                }
            }
            handler.postDelayed(this, 2000)
        }
    }

    private fun aiSubtitlesDialog() {
        val id = player?.currentMediaItem?.mediaId ?: return
        val title = player?.currentMediaItem?.mediaMetadata?.title?.toString() ?: ""
        if (!WhisperLib.available) {
            MaterialAlertDialogBuilder(this).setTitle(R.string.ai_subs)
                .setMessage(R.string.ai_unsupported).setPositiveButton(android.R.string.ok, null).show()
            return
        }
        if (SubtitleService.state == SubtitleService.RUNNING) {
            showHud(getString(R.string.ai_working, SubtitleService.progress), 2000)
            return
        }
        val langs = listOf("auto" to getString(R.string.ai_lang_auto), "en" to "English", "hi" to "हिन्दी",
            "te" to "తెలుగు", "ta" to "தமிழ்", "bn" to "বাংলা", "mr" to "मराठी", "kn" to "ಕನ್ನಡ", "ml" to "മലയാളം")
        val prefs = settings
        var lang = prefs.getString("ai_lang", "auto") ?: "auto"
        var model = prefs.getString("ai_model", "base") ?: "base"
        var translate = false

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(6), dp(22), 0)
        }
        fun label(t: String) = Neo.text(this, t, 14f, UiColors.muted(this)).apply {
            setPadding(0, dp(14), 0, dp(8))
        }
        val langBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val modelBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun drawLang() {
            langBox.removeAllViews()
            choices(langBox, langs.map { it.second }, langs.indexOfFirst { it.first == lang }, 3) { lang = langs[it].first; drawLang() }
        }
        fun drawModel() {
            modelBox.removeAllViews()
            val names = mapOf("tiny" to R.string.ai_fast, "base" to R.string.ai_better, "small" to R.string.ai_best)
            choices(modelBox, ModelStore.models.map { m ->
                getString(names[m.id]!!) + if (ModelStore.ready(this, m)) " ✓" else " · ${m.sizeMb}MB"
            }, ModelStore.models.indexOfFirst { it.id == model }, 1) { model = ModelStore.models[it].id; drawModel() }
        }
        drawLang()
        drawModel()
        box.addView(label(getString(R.string.ai_spoken)))
        box.addView(langBox)
        box.addView(label(getString(R.string.ai_quality)))
        box.addView(modelBox)
        val tr = com.google.android.material.materialswitch.MaterialSwitch(this).apply {
            text = getString(R.string.ai_translate)
            setTextColor(0xFFFFFFFF.toInt())
            setOnCheckedChangeListener { _, c -> translate = c }
        }
        box.addView(tr, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(10) })
        box.addView(TextView(this).apply {
            text = getString(R.string.ai_note)
            setTextColor(0xFF8A8A8A.toInt())
            textSize = 12f
            setPadding(0, dp(6), 0, dp(4))
        })
        val scroll = android.widget.ScrollView(this).apply { addView(box) }
        val b = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_subs)
            .setView(scroll)
            .setPositiveButton(R.string.ai_generate) { _, _ ->
                prefs.edit().putString("ai_lang", lang).putString("ai_model", model).apply()
                if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                SubtitleService.start(this, id, title, model, lang, translate)
                aiWatching = id
                handler.removeCallbacks(aiWatch)
                handler.postDelayed(aiWatch, 3000)
                showHud(getString(R.string.ai_started), 2500)
                closePanels()
            }
            .setNegativeButton(R.string.cancel, null)
        if (AiSubs.has(this, id)) {
            b.setNeutralButton(R.string.ai_use_saved) { _, _ ->
                attachSubtitle(Uri.fromFile(AiSubs.file(this, id)))
                closePanels()
            }
        }
        b.show()
    }

    /** Subtitle file lo timings anni shift chesi kotha file ga load chestham. */
    private fun shiftSubtitles() {
        val src = subOriginal ?: return
        val ms = subDelayMs
        if (ms == 0L) {
            applySubtitle(src, subName)
            return
        }
        try {
            val text = contentResolver.openInputStream(src)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return
            val ass = subName.lowercase().let { it.endsWith(".ass") || it.endsWith(".ssa") }
            val shifted = if (ass) {
                Regex("(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2})").replace(text) { m ->
                    val (h, mi, se, cs) = m.destructured
                    val t = ((h.toLong() * 3600 + mi.toLong() * 60 + se.toLong()) * 1000 + cs.toLong() * 10 + ms)
                        .coerceAtLeast(0L)
                    String.format(Locale.US, "%d:%02d:%02d.%02d",
                        t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, t % 1000 / 10)
                }
            } else {
                Regex("(\\d{1,2}):(\\d{2}):(\\d{2})([,.])(\\d{3})").replace(text) { m ->
                    val (h, mi, se, sep, mil) = m.destructured
                    val t = ((h.toLong() * 3600 + mi.toLong() * 60 + se.toLong()) * 1000 + mil.toLong() + ms)
                        .coerceAtLeast(0L)
                    String.format(Locale.US, "%02d:%02d:%02d%s%03d",
                        t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, sep, t % 1000)
                }
            }
            val ext = subName.substringAfterLast('.', "srt")
            cacheDir.listFiles { f -> f.name.startsWith("sub_shift_") }?.forEach { it.delete() }
            val out = File(cacheDir, "sub_shift_${System.currentTimeMillis()}.$ext")
            out.writeText(shifted, Charsets.UTF_8)
            applySubtitle(Uri.fromFile(out), subName)
        } catch (_: Exception) {
        }
    }

    // ================================================================ view modes

    private fun toggle360() {
        val p = player ?: return
        val from = activeView
        is360 = !is360
        val to = activeView
        PlayerView.switchTargetView(p, from, to)
        from.visibility = View.GONE
        to.visibility = View.VISIBLE
        resetZoom()
        showHud(getString(if (is360) R.string.on_360 else R.string.off_360), 1800)
    }

    private fun applyZoom() {
        playerView.videoSurfaceView?.let {
            it.scaleX = zoom
            it.scaleY = zoom
        }
    }

    private fun resetZoom() {
        zoom = 1f
        applyZoom()
    }

    private fun playingAudio() =
        player?.currentMediaItem?.mediaMetadata?.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC

    private fun cycleResize() {
        resetZoom()
        resizeIdx = (resizeIdx + 1) % resizeModes.size
        playerView.resizeMode = resizeModes[resizeIdx]
        showHud(getString(resizeNames[resizeIdx]))
    }

    private fun rotate() {
        manualOrientation = true
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation =
            if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    // ================================================================ picture-in-picture

    private val pipSupported by lazy {
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    /** Video takes the floating path; background audio remains available for audio-only playback. */
    private fun shouldAutoEnterPip(): Boolean {
        val p = player ?: return false
        return pipSupported && PlaybackPrefs.pipOnHome(this) && !isFinishing && !isInPictureInPictureMode &&
            castSession == null && !audioOnly && !playingAudio() &&
            p.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) && p.playWhenReady &&
            p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
            (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING)
    }

    private fun pipParams(): PictureInPictureParams {
        val vs = player?.videoSize
        val width = vs?.let { (it.width * it.pixelWidthHeightRatio).roundToInt() } ?: 0
        val height = vs?.height ?: 0
        val ratio = if (width > 0 && height > 0) width.toDouble() / height else 16.0 / 9.0
        val aspect = when {
            ratio > 2.39 -> Rational(239, 100)
            ratio < 1.0 / 2.39 -> Rational(100, 239)
            width > 0 && height > 0 -> Rational(width, height)
            else -> Rational(16, 9)
        }
        val b = PictureInPictureParams.Builder().setAspectRatio(aspect)
        val source = Rect()
        val videoSurface = activeView.videoSurfaceView ?: activeView
        if (videoSurface.getGlobalVisibleRect(source) && !source.isEmpty) {
            b.setSourceRectHint(source)
        }
        if (Build.VERSION.SDK_INT >= 31) {
            b.setAutoEnterEnabled(shouldAutoEnterPip())
            b.setSeamlessResizeEnabled(true)
        }
        return b.build()
    }

    private fun updatePipParams() {
        if (!pipSupported || isFinishing) return
        try {
            setPictureInPictureParams(pipParams())
        } catch (_: IllegalStateException) {
            // The activity may already be stopping or switching window modes.
        } catch (_: IllegalArgumentException) {
            // A device may reject a ratio or source rectangle during a resize.
        }
    }

    private fun enterPip(showFailure: Boolean = true) {
        if (!pipSupported) {
            if (showFailure) showHud(getString(R.string.no_pip))
            return
        }
        if (isInPictureInPictureMode || isFinishing) return
        val entered = try {
            enterPictureInPictureMode(pipParams())
        } catch (_: IllegalStateException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
        if (!entered && showFailure) showHud(getString(R.string.pip_failed))
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ owns the Home/gesture transition via setAutoEnterEnabled.
        if (Build.VERSION.SDK_INT < 31 && shouldAutoEnterPip()) enterPip(showFailure = false)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        applySubtitleStyle(inPip = isInPictureInPictureMode)
        if (isInPictureInPictureMode) {
            closePanels()
            controls.visibility = View.GONE
            hud.visibility = View.GONE
            unlockPill.visibility = View.GONE
            skipPill.visibility = View.GONE
            upNext.visibility = View.GONE
            levelLeft.visibility = View.INVISIBLE
            levelRight.visibility = View.INVISIBLE
        } else if (lifecycle.currentState == Lifecycle.State.CREATED) {
            // The floating window was closed rather than expanded.
            finishAndRemoveTask()
        } else {
            if (locked) showUnlock() else showControls()
        }
        updatePipParams()
    }

    // ================================================================ gestures

    private enum class Mode { NONE, BRIGHTNESS, VOLUME, SEEK, ZOOM }

    private var mode = Mode.NONE
    private var startBright = 0.5f
    private var startVol = 0
    private var seekStart = 0L
    private var seekTarget = 0L

    private fun currentBrightness(): Float {
        val b = window.attributes.screenBrightness
        if (b >= 0f) return b
        return try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (_: Exception) {
            0.5f
        }
    }

    private fun showLevel(left: Boolean, fraction: Float) {
        val track = if (left) levelLeft else levelRight
        val fill = if (left) levelLeftFill else levelRightFill
        val text = if (left) levelLeftText else levelRightText
        track.visibility = View.VISIBLE
        val inner = (track.height - track.paddingTop - track.paddingBottom).coerceAtLeast(1)
        fill.layoutParams = fill.layoutParams.apply {
            height = (inner * fraction.coerceIn(0f, 1f)).toInt().coerceAtLeast(1)
        }
        text.text = "${(fraction * 100).roundToInt()}%"
        // The fill is white: once it reaches the number, the number turns dark.
        text.setTextColor(if (fraction > 0.86f) 0xFF15171F.toInt() else 0xFFFFFFFF.toInt())
        text.setShadowLayer(if (fraction > 0.86f) 0f else 3f, 0f, 0f, 0x99000000.toInt())
        handler.removeCallbacks(hideLevels)
        handler.postDelayed(hideLevels, 900)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                mode = Mode.NONE
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                toggleControls()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                val p = player ?: return
                if (mode != Mode.NONE || zooming || !p.isPlaying || castSession != null) return
                holdSpeed = p.playbackParameters.speed
                p.playbackParameters = PlaybackParameters(2f)
                fastHold = true
                root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                showHud("2x  ▶▶", 60_000)
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val p = player ?: return true
                val w = root.width
                when {
                    e.x < w * 0.35f -> {
                        val step = PlaybackPrefs.skipMs(this@PlayerActivity)
                        p.seekTo((p.currentPosition - step).coerceAtLeast(0L))
                        showHud("−" + step / 1000 + " s")
                    }
                    e.x > w * 0.65f -> {
                        val step = PlaybackPrefs.skipMs(this@PlayerActivity)
                        val d = p.duration
                        p.seekTo(if (d > 0) (p.currentPosition + step).coerceAtMost(d) else p.currentPosition + step)
                        showHud("+" + step / 1000 + " s")
                    }
                    else -> togglePlay()
                }
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                val s = e1 ?: return false
                val p = player ?: return false
                val w = root.width.toFloat()
                val h = root.height.toFloat()
                if (w <= 0f || h <= 0f) return false
                val dx = e2.x - s.x
                val dy = e2.y - s.y

                if (mode == Mode.ZOOM || e2.pointerCount > 1) return false
                if (mode == Mode.NONE) {
                    if (s.y < h * 0.08f || s.y > h * 0.92f) return false
                    // Me > Playback > Swipe for brightness and volume off: only side-to-side seeking stays
                    if (!PlaybackPrefs.swipe(this@PlayerActivity) && abs(dy) > abs(dx)) return false
                    mode = when {
                        abs(dx) > abs(dy) -> Mode.SEEK
                        s.x < w / 2 -> Mode.BRIGHTNESS
                        else -> Mode.VOLUME
                    }
                    startBright = currentBrightness()
                    startVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    seekStart = p.currentPosition
                    seekTarget = seekStart
                }

                when (mode) {
                    Mode.BRIGHTNESS -> {
                        val b = (startBright - dy / h).coerceIn(0.01f, 1f)
                        window.attributes = window.attributes.apply { screenBrightness = b }
                        showLevel(true, b)
                    }
                    Mode.VOLUME -> {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val v = (startVol - dy / h * max * 1.2f).roundToInt().coerceIn(0, max)
                        try {
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                        } catch (_: SecurityException) {
                        }
                        showLevel(false, v.toFloat() / max)
                    }
                    Mode.SEEK -> {
                        val dur = p.duration
                        if (dur == C.TIME_UNSET || dur <= 0) return true
                        seekTarget = (seekStart + (dx / w * 90_000f).toLong()).coerceIn(0L, dur)
                        val diff = seekTarget - seekStart
                        val sign = if (diff >= 0) "+" else "−"
                        val big = "$sign${formatTime(diff)}"
                        val span = SpannableString("$big\n${formatTime(seekTarget)} / ${formatTime(dur)}")
                        span.setSpan(RelativeSizeSpan(2f), 0, big.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        // With a picture: the frame you will land on, "+0:20 · 38:32" under it. Without (streams): the text HUD.
                        if (previewUri() != null && !is360) swipePreview(seekTarget, "$big  ·  ${formatTime(seekTarget)}") else showHud(span)
                    }
                    Mode.NONE, Mode.ZOOM -> Unit
                }
                return true
            }
        })

        // Two-finger pinch: zoom in / zoom out (50% – 400%)
        val scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                mode = Mode.ZOOM
                return !is360
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(0.5f, 4f)
                if (abs(zoom - 1f) < 0.04f) zoom = 1f
                applyZoom()
                showHud(getString(R.string.zoom_level, (zoom * 100).roundToInt()))
                return true
            }
        })

        val touch = View.OnTouchListener { _, ev ->
            if (locked) {
                if (ev.actionMasked == MotionEvent.ACTION_UP) showUnlock()
                return@OnTouchListener true
            }
            scaleDetector.onTouchEvent(ev)
            if (!zooming && (ev.pointerCount > 1 || scaleDetector.isInProgress)) {
                zooming = true
                mode = Mode.ZOOM
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                detector.onTouchEvent(cancel)
                cancel.recycle()
            }
            if (!zooming) detector.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                if (fastHold) endFastHold()
                if (mode == Mode.SEEK) {
                    player?.seekTo(seekTarget)
                    stopPreview()
                    if (controlsHiddenForSwipe) { controlsHiddenForSwipe = false; showControls() }
                }
                mode = Mode.NONE
                zooming = false
            }
            true
        }
        // Controls overlay khaali chotu + video rendu meedha gestures
        controls.setOnTouchListener(touch)
        playerView.setOnTouchListener(touch)
    }

    private fun endFastHold() {
        fastHold = false
        player?.playbackParameters = PlaybackParameters(holdSpeed)
        handler.removeCallbacks(hideHud)
        hud.visibility = View.GONE
    }

    // ================================================================ cast to TV

    private fun castClicked() {
        val ctx = castCtx ?: return
        val session = ctx.sessionManager.currentCastSession
        try {
            CastSheet(this, ctx,
                onPrev = { castSkip(-1) },
                onNext = { castSkip(1) },
            ).show()
        } catch (_: Exception) {
            showHud(getString(R.string.fp_cast_failed), 2000)
        }
    }

    /** TV lo next / previous video: local playlist lo maari, TV ki kotha video pampu. */
    private fun castSkip(dir: Int) {
        val p = player ?: return
        val s = castSession ?: return
        if (dir > 0 && p.hasNextMediaItem()) p.seekToNextMediaItem()
        else if (dir < 0 && p.hasPreviousMediaItem()) p.seekToPreviousMediaItem()
        else return
        p.pause()
        startCasting(s)
    }

    private fun mimeOf(uri: Uri): String {
        val t = try { contentResolver.getType(uri) } catch (_: Exception) { null }
        if (!t.isNullOrBlank() && t != "application/octet-stream") return t
        val s = uri.toString().lowercase()
        return when {
            ".m3u8" in s -> "application/x-mpegURL"
            ".mpd" in s -> "application/dash+xml"
            s.endsWith(".mkv") -> "video/x-matroska"
            s.endsWith(".webm") -> "video/webm"
            s.endsWith(".mp3") -> "audio/mpeg"
            else -> "video/mp4"
        }
    }

    private fun startCasting(session: CastSession) {
        castSession = session
        updatePipParams()
        btnCast.setImageResource(R.drawable.ic_cast_connected)
        val p = player
        val item = p?.currentMediaItem ?: PlayerHolder.peek()?.currentMediaItem ?: return
        val remote = session.remoteMediaClient ?: return
        // TV lo ippatike ide play avuthunte malli load cheyyoddu
        if (remote.hasMediaSession() && remote.mediaInfo?.customData?.optString("id") == item.mediaId) {
            p?.pause()
            return
        }
        val uri = Uri.parse(item.mediaId)
        val mime = mimeOf(uri)
        val url = when (uri.scheme) {
            "http", "https" -> uri.toString()
            "content", "file" -> LocalServer.serve(this, uri, mime)
            else -> {
                showHud(getString(R.string.fp_cast_unsupported), 2500)
                return
            }
        }
        if (url == null) {
            showHud(getString(R.string.fp_cast_no_wifi), 2500)
            return
        }
        val meta = com.google.android.gms.cast.MediaMetadata(com.google.android.gms.cast.MediaMetadata.MEDIA_TYPE_MOVIE)
        meta.putString(com.google.android.gms.cast.MediaMetadata.KEY_TITLE, item.mediaMetadata.title?.toString() ?: "Filmi Play")
        val info = MediaInfo.Builder(url)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(mime)
            .setMetadata(meta)
            .setCustomData(org.json.JSONObject().put("id", item.mediaId))
            .build()
        val pos = p?.currentPosition ?: 0L
        remote.load(
            MediaLoadRequestData.Builder()
                .setMediaInfo(info)
                .setAutoplay(true)
                .setCurrentTime(pos)
                .build()
        )
        p?.pause()
        val name = session.castDevice?.friendlyName ?: "TV"
        showHud(getString(R.string.fp_casting_to, name), 2500)
        findViewById<View>(R.id.cast_overlay).visibility = View.VISIBLE
        findViewById<TextView>(R.id.cast_label).text = getString(R.string.fp_casting_to, name)
        com.bumptech.glide.Glide.with(this).load(uri).centerCrop().into(findViewById<ImageView>(R.id.cast_bg))
        showControls()
    }

    private fun stopCasting() {
        val last = castSession?.remoteMediaClient?.approximateStreamPosition ?: -1L
        castSession = null
        updatePipParams()
        LocalServer.stop()
        btnCast.setImageResource(R.drawable.ic_cast)
        findViewById<View>(R.id.cast_overlay).visibility = View.GONE
        if (last > 0) player?.seekTo(last)
        showHud(getString(R.string.fp_cast_stopped), 1500)
        updatePlayIcon()
        showControls()
    }

    private fun showHud(text: CharSequence, ms: Long = 700) {
        if (isInPictureInPictureMode) return
        hud.text = text
        hud.visibility = View.VISIBLE
        handler.removeCallbacks(hideHud)
        handler.postDelayed(hideHud, ms)
    }
}
