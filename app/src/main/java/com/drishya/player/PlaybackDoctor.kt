package com.drishya.player

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** In-memory diagnostics for the current local ExoPlayer. No media, metrics or IDs are stored. */
@OptIn(UnstableApi::class)
internal class PlaybackDoctor(private val player: ExoPlayer) : AnalyticsListener, Player.Listener {

    private var decoder: String? = null
    private var detached = false
    private var origin: DecoderCounters? = null
    private var originFrames = FrameCounts(0, 0)
    private var watchedItemIndex = C.INDEX_UNSET
    private var watchedItem: MediaItem? = null
    private val knownDecoderModes = HashMap<String, DecoderMode>()

    init {
        player.addAnalyticsListener(this)
        player.addListener(this)
        startItem()
    }

    private fun startItem() {
        watchedItem = player.currentMediaItem
        watchedItemIndex = player.currentMediaItemIndex
        origin = player.videoDecoderCounters
        originFrames = origin?.readFrames() ?: FrameCounts(0, 0)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // A video renderer may be reused between videos; its raw counters are not per file.
        startItem()
    }

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        decoder = decoderName
    }

    override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
        if (decoder == decoderName) decoder = null
    }

    override fun onVideoDisabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
        decoder = null
    }

    fun detach() {
        detached = true
        player.removeAnalyticsListener(this)
        player.removeListener(this)
    }

    private fun DecoderCounters.readFrames(): FrameCounts {
        ensureUpdated()
        return FrameCounts(renderedOutputBufferCount.toLong(), droppedBufferCount.toLong())
    }

    private fun current(): Snapshot? {
        if (detached) return null
        val item = player.currentMediaItem ?: return null
        if (!player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) return null
        // Also guard against reading during a pending transition.
        if (item != watchedItem || player.currentMediaItemIndex != watchedItemIndex) startItem()
        val counters = player.videoDecoderCounters ?: return null
        val activeDecoder = decoder
        val measured = counters.readFrames()
        return Snapshot(
            frames = measured.since(if (counters === origin) originFrames else FrameCounts(0, 0)),
            decoderName = activeDecoder,
            mode = if (activeDecoder == null) DecoderMode.UNKNOWN else knownDecoderModes.getOrPut(activeDecoder) {
                decoderMode(activeDecoder)
            },
            buffering = player.playbackState == Player.STATE_BUFFERING,
        )
    }

    private enum class DecoderMode { HARDWARE, SOFTWARE, UNKNOWN }

    private data class Snapshot(
        val frames: FrameCounts,
        val decoderName: String?,
        val mode: DecoderMode,
        val buffering: Boolean,
    )

    private fun decoderMode(name: String): DecoderMode {
        // Android exposes these manufacturer-reported flags on Android 10+.
        // Do not infer from vendor prefixes, which can be wrong.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return DecoderMode.UNKNOWN
        val info = runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { !it.isEncoder && it.name == name }
        }.getOrNull() ?: return DecoderMode.UNKNOWN
        return when {
            info.isHardwareAccelerated && !info.isSoftwareOnly -> DecoderMode.HARDWARE
            info.isSoftwareOnly && !info.isHardwareAccelerated -> DecoderMode.SOFTWARE
            else -> DecoderMode.UNKNOWN
        }
    }

    private fun message(context: Context): String {
        val stats = current() ?: return context.getString(R.string.doctor_no_video_sample)
        val mode = context.getString(when (stats.mode) {
            DecoderMode.HARDWARE -> R.string.doctor_hardware
            DecoderMode.SOFTWARE -> R.string.doctor_software
            DecoderMode.UNKNOWN -> R.string.doctor_unknown
        })
        val tip = when {
            stats.buffering -> R.string.doctor_buffering_tip
            stats.frames.rendered == 0L && stats.frames.dropped == 0L -> R.string.doctor_start_tip
            stats.mode == DecoderMode.SOFTWARE -> R.string.doctor_software_tip
            stats.frames.dropped > 0 -> R.string.doctor_dropped_tip
            else -> R.string.doctor_normal_tip
        }
        return listOf(
            context.getString(R.string.doctor_decoder_line, stats.decoderName ?: context.getString(R.string.doctor_unknown), mode),
            context.getString(R.string.doctor_frames_line, stats.frames.rendered, stats.frames.dropped),
            context.getString(R.string.doctor_sample_note),
            context.getString(tip),
        ).joinToString("\n\n")
    }

    fun show(context: Context) {
        val alert = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.playback_doctor)
            .setMessage(message(context))
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.refresh, null)
            .show()
        alert.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            alert.setMessage(message(context))
        }
    }
}

internal data class FrameCounts(val rendered: Long, val dropped: Long) {
    fun since(before: FrameCounts) = FrameCounts(
        (rendered - before.rendered).coerceAtLeast(0L),
        (dropped - before.dropped).coerceAtLeast(0L),
    )
}
