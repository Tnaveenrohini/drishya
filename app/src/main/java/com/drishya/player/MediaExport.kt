package com.drishya.player

import android.content.Context
import android.media.metrics.LogSessionId
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioCodec
import androidx.media3.transformer.Codec
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.Transformer

/** Shared set-up for everything that writes a new media file: cut, status clip, make smaller, save audio. */
@OptIn(UnstableApi::class)
internal object MediaExport {
    /** A Transformer that can read every sound format the player can, not only the ones the phone knows. */
    fun transformer(c: Context): Transformer.Builder = Transformer.Builder(c)
        .setAssetLoaderFactory(DefaultAssetLoaderFactory(c, Decoders(c), Clock.DEFAULT, null))

    /** Sound mixed down to two channels: phones' AAC encoders and chat apps are unsure about more. */
    fun effects(video: List<Effect> = emptyList()): Effects {
        val stereo = ChannelMixingAudioProcessor()
        // Channel order: left, right, centre, bass, then the surrounds. Bass is left out, as TVs do.
        val c = .5f
        val s = .5f
        val l = .7f
        listOf(
            floatArrayOf(1f, 0f, 0f, 1f), // 2
            floatArrayOf(l, 0f, 0f, l, c, c), // 3
            floatArrayOf(l, 0f, 0f, l, s, 0f, 0f, s), // 4
            floatArrayOf(l, 0f, 0f, l, c, c, s, 0f, 0f, s), // 5
            floatArrayOf(l, 0f, 0f, l, c, c, 0f, 0f, s, 0f, 0f, s), // 5.1
            floatArrayOf(l, 0f, 0f, l, c, c, 0f, 0f, s / 2, s / 2, s, 0f, 0f, s), // 6.1
            floatArrayOf(l, 0f, 0f, l, c, c, 0f, 0f, s, 0f, 0f, s, s, 0f, 0f, s), // 7.1
        ).forEach { stereo.putChannelMixingMatrix(ChannelMixingMatrix(it.size / 2, 2, it)) }
        stereo.putChannelMixingMatrix(ChannelMixingMatrix(1, 1, floatArrayOf(1f)))
        return Effects(listOf(stereo), video)
    }

    private class Decoders(c: Context) : Codec.DecoderFactory {
        private val phone = DefaultDecoderFactory.Builder(c).setEnableDecoderFallback(true).build()

        override fun createForAudioDecoding(format: Format, logSessionId: LogSessionId?): Codec = try {
            phone.createForAudioDecoding(format, logSessionId)
        } catch (e: ExportException) {
            if (!FfmpegAudioCodec.supports(format)) throw e
            FfmpegAudioCodec(format)
        }

        override fun createForVideoDecoding(format: Format, outputSurface: Surface, requestSdrToneMapping: Boolean, logSessionId: LogSessionId?): Codec =
            phone.createForVideoDecoding(format, outputSurface, requestSdrToneMapping, logSessionId)
    }
}
