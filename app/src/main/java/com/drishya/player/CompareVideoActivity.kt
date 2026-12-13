package com.drishya.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.google.android.material.button.MaterialButton

/** Two independent local decoders, with one transport and a shared time base. */
@OptIn(UnstableApi::class)
class CompareVideoActivity : AppCompatActivity() {
    private val files = arrayOfNulls<Uri>(2)
    private val players = arrayOfNulls<ExoPlayer>(2)
    private val errors = booleanArrayOf(false, false)
    private val pictures = arrayOfNulls<PlayerView>(2)
    private lateinit var transport: MaterialButton
    private lateinit var audio: MaterialButton
    private lateinit var seek: SeekBar
    private lateinit var time: TextView
    private lateinit var status: TextView
    private var audioSource = 0 // left, right, muted
    private var position = 0L
    private var wantsPlay = false
    private var scrubbing = false
    private val main = Handler(Looper.getMainLooper())

    private class OpenLocalVideo : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    }

    private val pickLeft = registerForActivityResult(OpenLocalVideo()) {
        if (it?.scheme == "content") select(0, it)
    }
    private val pickRight = registerForActivityResult(OpenLocalVideo()) {
        if (it?.scheme == "content") select(1, it)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!scrubbing && players[0] != null) position = players[0]?.currentPosition ?: position
            val end = sharedEnd()
            if (wantsPlay && end > 0 && position >= end) stopAtEnd(end)
            if (wantsPlay && isReady() && !scrubbing) {
                val right = players[1]!!
                if (kotlin.math.abs(right.currentPosition - position) > MAX_DRIFT_MS) {
                    right.seekTo(position.coerceIn(0L, end))
                }
            }
            updateUi()
            main.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppAppearance.applyPalette(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        files[0] = savedInstanceState?.getString(KEY_LEFT)?.let(Uri::parse)
        files[1] = savedInstanceState?.getString(KEY_RIGHT)?.let(Uri::parse)
        position = savedInstanceState?.getLong(KEY_POSITION, 0L) ?: 0L
        audioSource = (savedInstanceState?.getInt(KEY_AUDIO, 0) ?: 0).coerceIn(0, 2)
        setContentView(makeContent())
    }

    override fun onStart() {
        super.onStart()
        files.forEachIndexed { i, uri -> if (uri != null) prepare(i, uri) }
        updateUi()
        main.post(tick)
    }

    override fun onPause() {
        super.onPause()
        wantsPlay = false
        updatePlayback()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        files[0]?.let { outState.putString(KEY_LEFT, it.toString()) }
        files[1]?.let { outState.putString(KEY_RIGHT, it.toString()) }
        outState.putLong(KEY_POSITION, currentPosition())
        outState.putInt(KEY_AUDIO, audioSource)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        super.onStop()
        position = currentPosition()
        main.removeCallbacks(tick)
        release(0)
        release(1)
    }

    private fun select(index: Int, uri: Uri) {
        wantsPlay = false
        updatePlayback()
        position = 0L
        players[1 - index]?.seekTo(0L)
        files[index] = uri
        prepare(index, uri)
        updateUi()
    }

    private fun release(index: Int) {
        val old = players[index]
        players[index] = null
        pictures[index]?.player = null
        old?.release()
    }

    private fun prepare(index: Int, uri: Uri) {
        release(index)
        errors[index] = false
        // No persisted URI grants and no network requests: only the picked document.
        try {
            val player = ExoPlayer.Builder(this).build()
            players[index] = player
            pictures[index]?.player = player
            applyVolumes()
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (players[index] !== player) return
                    val end = sharedEnd()
                    if (playbackState == Player.STATE_ENDED && wantsPlay && end > 0) stopAtEnd(end)
                    updatePlayback()
                    updateUi()
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (players[index] !== player) return
                    showError(index)
                }
            })
            player.setMediaItem(MediaItem.fromUri(uri), position.coerceAtLeast(0L))
            player.prepare()
        } catch (_: RuntimeException) {
            release(index)
            showError(index)
        }
    }

    private fun showError(index: Int) {
        errors[index] = true
        wantsPlay = false
        updatePlayback()
        updateUi()
    }

    private fun sharedEnd(): Long {
        val left = players[0]?.duration ?: C.TIME_UNSET
        val right = players[1]?.duration ?: C.TIME_UNSET
        return if (left > 0 && right > 0) minOf(left, right) else 0L
    }

    private fun currentPosition() = players[0]?.currentPosition ?: position

    private fun hasTimeline() = sharedEnd() > 0 && players.all { it?.isCurrentMediaItemSeekable == true }

    private fun isReady() =
        hasTimeline() && players.all { it?.playbackState == Player.STATE_READY } && errors.none { it }

    private fun updatePlayback() {
        val play = wantsPlay && !scrubbing && isReady()
        players.forEach { player ->
            if (player != null && player.playWhenReady != play) player.playWhenReady = play
        }
    }

    private fun stopAtEnd(end: Long) {
        wantsPlay = false
        updatePlayback()
        seekTo(end)
    }

    private fun seekTo(ms: Long) {
        position = ms.coerceIn(0L, sharedEnd())
        players.forEach { it?.seekTo(position) }
    }

    private fun togglePlayback() {
        if (wantsPlay) {
            wantsPlay = false
        } else {
            val end = sharedEnd()
            if (!hasTimeline() || errors.any { it }) return
            val current = currentPosition()
            if (current >= end - END_TOLERANCE_MS || players.any { it?.playbackState == Player.STATE_ENDED }) {
                seekTo(0L)
            } else {
                seekTo(current)
            }
            wantsPlay = true
        }
        updatePlayback()
        updateUi()
    }

    private fun applyVolumes() {
        players.forEachIndexed { i, player -> player?.volume = if (audioSource == i) 1f else 0f }
    }

    private fun updateUi() {
        val end = sharedEnd()
        transport.isEnabled = hasTimeline() && errors.none { it }
        transport.showText(getText(if (wantsPlay) R.string.compare_pause else R.string.compare_play))
        audio.showText(getText(when (audioSource) {
            0 -> R.string.compare_audio_left
            1 -> R.string.compare_audio_right
            else -> R.string.compare_audio_mute
        }))
        seek.isEnabled = transport.isEnabled
        if (!scrubbing) {
            val now = position.coerceIn(0L, end)
            val progress = if (end > 0) (now.toDouble() / end * SEEK_STEPS).toInt() else 0
            if (seek.progress != progress) seek.progress = progress
            time.showText(getString(R.string.compare_time, formatTime(now), formatTime(end)))
        }
        status.showText(getText(when {
            errors[0] && errors[1] -> R.string.compare_error_both
            errors[0] -> R.string.compare_error_left
            errors[1] -> R.string.compare_error_right
            files.any { it == null } -> R.string.compare_select_both
            !hasTimeline() && players.all { it?.playbackState == Player.STATE_READY } -> R.string.compare_no_duration
            !hasTimeline() || (wantsPlay && !isReady()) -> R.string.compare_loading
            else -> R.string.compare_shorter_clip
        }))
    }

    private fun TextView.showText(next: CharSequence) {
        if (!android.text.TextUtils.equals(text, next)) text = next
    }

    private fun makeContent(): View {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(dp(16) + bars.left, dp(12) + bars.top, dp(16) + bars.right, dp(16) + bars.bottom)
            insets
        }
        // Design: back arrow and title on one row; the two videos stacked A over B
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(android.widget.ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            imageTintList = android.content.res.ColorStateList.valueOf(UiColors.text(this@CompareVideoActivity))
            background = null
            contentDescription = getString(R.string.compare_back)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        header.addView(TextView(this).apply {
            setText(R.string.compare_title)
            textSize = 22f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(UiColors.text(this@CompareVideoActivity))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        content.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val pair = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val height = ((resources.configuration.screenWidthDp - 32) * 9 / 16).coerceIn(108, 360)
        for (i in 0..1) {
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val view = PlayerView(this).apply {
                useController = false
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                contentDescription = getString(if (i == 0) R.string.compare_left else R.string.compare_right)
            }
            pictures[i] = view
            val frame = android.widget.FrameLayout(this).apply {
                clipToOutline = true
                background = Afterlight.shape(this@CompareVideoActivity, 0xFF000000.toInt(), 14)
            }
            frame.addView(view, android.widget.FrameLayout.LayoutParams(-1, -1))
            frame.addView(TextView(this).apply {
                text = if (i == 0) "A" else "B"
                textSize = 15f; gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(UiColors.onAccent(this@CompareVideoActivity))
                background = Afterlight.shape(this@CompareVideoActivity, UiColors.accent(this@CompareVideoActivity), 10)
            }, android.widget.FrameLayout.LayoutParams(dp(32), dp(32)).apply { leftMargin = dp(12); topMargin = dp(12) })
            column.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(height)))
            column.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                setText(if (i == 0) R.string.compare_pick_left else R.string.compare_pick_right)
                setOnClickListener {
                    if (i == 0) pickLeft.launch(VIDEO_TYPES) else pickRight.launch(VIDEO_TYPES)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            pair.addView(column, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (i == 0) bottomMargin = dp(8)
            })
        }
        content.addView(pair)
        time = TextView(this).apply { gravity = Gravity.CENTER }
        content.addView(time)
        seek = SeekBar(this).apply {
            max = SEEK_STEPS
            contentDescription = getString(R.string.compare_seek)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar) {
                    scrubbing = true
                    updatePlayback()
                }

                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val end = sharedEnd()
                    val target = (progress.toDouble() / SEEK_STEPS * end).toLong()
                    time.text = getString(R.string.compare_time, formatTime(target), formatTime(end))
                    // Keyboard/accessibility adjustments can arrive without a touch lifecycle.
                    if (!scrubbing) seekTo(target)
                }

                override fun onStopTrackingTouch(bar: SeekBar) {
                    val end = sharedEnd()
                    val target = (bar.progress.toDouble() / SEEK_STEPS * end).toLong()
                    if (end > 0 && target >= end) wantsPlay = false
                    seekTo(target)
                    scrubbing = false
                    updatePlayback()
                    updateUi()
                }
            })
        }
        content.addView(seek)
        transport = MaterialButton(this).apply { setOnClickListener { togglePlayback() } }
        audio = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setOnClickListener {
                audioSource = (audioSource + 1) % 3
                applyVolumes()
                updateUi()
            }
        }
        content.addView(transport)
        content.addView(audio)
        status = TextView(this).apply {
            setTextColor(UiColors.muted(this@CompareVideoActivity))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        content.addView(status)
        return ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(UiColors.background(this@CompareVideoActivity))
            addView(content)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    companion object {
        private val VIDEO_TYPES = arrayOf("video/*")
        private const val SEEK_STEPS = 1000
        private const val TICK_MS = 150L
        private const val MAX_DRIFT_MS = 220L
        private const val END_TOLERANCE_MS = 150L
        private const val KEY_LEFT = "compare_left_uri"
        private const val KEY_RIGHT = "compare_right_uri"
        private const val KEY_POSITION = "compare_position"
        private const val KEY_AUDIO = "compare_audio_source"
    }
}
