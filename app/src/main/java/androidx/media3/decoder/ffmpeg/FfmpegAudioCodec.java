package androidx.media3.decoder.ffmpeg;

import android.media.MediaCodec.BufferInfo;
import android.view.Surface;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoderOutputBuffer;
import androidx.media3.transformer.Codec;
import androidx.media3.transformer.ExportException;
import java.nio.ByteBuffer;

/**
 * Lets Transformer read sound the phone has no decoder for (AC3, E-AC3, DTS, TrueHD), with the same
 * FFmpeg decoder the player uses. It sits in this package because that decoder is package-private.
 */
@UnstableApi
public final class FfmpegAudioCodec implements Codec {
  /** Large enough for a TrueHD or DTS-HD packet. */
  private static final int INPUT_SIZE = 256 * 1024;

  private final Format input;
  private final FfmpegAudioDecoder decoder;
  private final BufferInfo info = new BufferInfo();
  @Nullable private DecoderInputBuffer pendingInput;
  @Nullable private SimpleDecoderOutputBuffer output;
  @Nullable private Format outputFormat;
  private boolean inputEnded;
  private boolean ended;

  public static boolean supports(Format format) {
    return format.sampleMimeType != null
        && FfmpegLibrary.isAvailable()
        && FfmpegLibrary.supportsFormat(format.sampleMimeType);
  }

  public FfmpegAudioCodec(Format format) throws ExportException {
    input = format;
    try {
      decoder = new FfmpegAudioDecoder(format, 8, 8, Math.max(INPUT_SIZE, format.maxInputSize), false);
    } catch (FfmpegDecoderException e) {
      throw failed(e, ExportException.ERROR_CODE_DECODER_INIT_FAILED);
    }
  }

  private ExportException failed(Throwable e, int code) {
    return ExportException.createForCodec(
        e, code, new ExportException.CodecInfo(input.toString(), false, true, "ffmpeg"));
  }

  @Override
  public Format getConfigurationFormat() {
    return input;
  }

  @Override
  public String getName() {
    return decoder.getName();
  }

  @Override
  public Surface getInputSurface() {
    throw new UnsupportedOperationException();
  }

  @Override
  public boolean maybeDequeueInputBuffer(DecoderInputBuffer buffer) throws ExportException {
    if (inputEnded) return false;
    if (pendingInput == null) {
      try {
        pendingInput = decoder.dequeueInputBuffer();
      } catch (FfmpegDecoderException e) {
        throw failed(e, ExportException.ERROR_CODE_DECODING_FAILED);
      }
      if (pendingInput == null) return false;
      buffer.data = pendingInput.data;
      buffer.clear();
    }
    return true;
  }

  @Override
  public void queueInputBuffer(DecoderInputBuffer buffer) throws ExportException {
    DecoderInputBuffer next = pendingInput;
    if (next == null) throw new IllegalStateException();
    pendingInput = null;
    if (buffer.isEndOfStream()) {
      inputEnded = true;
      next.addFlag(C.BUFFER_FLAG_END_OF_STREAM);
    } else {
      next.timeUs = buffer.timeUs; // the bytes were read straight into next.data
    }
    buffer.data = null;
    try {
      decoder.queueInputBuffer(next);
    } catch (FfmpegDecoderException e) {
      throw failed(e, ExportException.ERROR_CODE_DECODING_FAILED);
    }
  }

  @Override
  public void signalEndOfInputStream() {
    throw new UnsupportedOperationException();
  }

  @Override
  public Format getInputFormat() {
    return input;
  }

  /** Makes sure [output] holds decoded sound, if there is any yet. */
  private boolean fill() throws ExportException {
    if (output != null) return true;
    if (ended) return false;
    try {
      output = decoder.dequeueOutputBuffer();
    } catch (FfmpegDecoderException e) {
      throw failed(e, ExportException.ERROR_CODE_DECODING_FAILED);
    }
    if (output == null) return false;
    if (output.isEndOfStream()) {
      output.release();
      output = null;
      ended = true;
      if (outputFormat == null) {
        throw failed(new IllegalStateException("No sound decoded"), ExportException.ERROR_CODE_DECODING_FAILED);
      }
      return false;
    }
    if (outputFormat == null) {
      outputFormat =
          new Format.Builder()
              .setSampleMimeType(MimeTypes.AUDIO_RAW)
              .setChannelCount(decoder.getChannelCount())
              .setSampleRate(decoder.getSampleRate())
              .setPcmEncoding(decoder.getEncoding())
              .setLanguage(input.language)
              .build();
    }
    ByteBuffer data = output.data;
    info.set(0, data == null ? 0 : data.remaining(), output.timeUs, 0);
    return true;
  }

  @Override
  @Nullable
  public Format getOutputFormat() throws ExportException {
    if (outputFormat == null) fill();
    return outputFormat;
  }

  @Override
  @Nullable
  public ByteBuffer getOutputBuffer() throws ExportException {
    return fill() && output != null ? output.data : null;
  }

  @Override
  @Nullable
  public BufferInfo getOutputBufferInfo() throws ExportException {
    return fill() ? info : null;
  }

  @Override
  public void releaseOutputBuffer(boolean render) {
    if (output != null) output.release();
    output = null;
  }

  @Override
  public void releaseOutputBuffer(long renderPresentationTimeUs) {
    releaseOutputBuffer(false);
  }

  @Override
  public boolean isEnded() {
    return ended && output == null;
  }

  @Override
  public void release() {
    releaseOutputBuffer(false);
    decoder.release();
  }
}
