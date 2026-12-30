package com.drishya.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import java.io.File
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import kotlin.math.min

/** The part of a torrent that holds one film which is still on its way. */
class TorrentPart private constructor(private val h: TorrentHandle, val file: File, private val index: Int, val size: Long) {
    private val info = h.torrentFile() // kept: the file list lives inside it
    private val fs = info.files()

    fun paused() = runCatching { h.status().flags().and_(TorrentFlags.PAUSED).to_int() != 0 }.getOrDefault(true)

    private fun piece(pos: Long) = fs.mapFile(index, pos, 1).piece()

    /** How far the file is complete from [pos] on, or [pos] itself when that byte is still missing. */
    fun readyUntil(pos: Long): Long {
        if (!h.isValid) return pos
        val at = fs.mapFile(index, pos, 1)
        if (!h.havePiece(at.piece())) return if (unchecked()) maxOf(pos, min(size, file.length())) else pos
        return min(size, pos + fs.pieceSize(at.piece()) - at.start())
    }

    /** Paused since the app started: the engine has not looked at the files yet, so go by what is on the phone. */
    private fun unchecked() = file.length() > 0 && runCatching { h.status().let { it.flags().and_(TorrentFlags.PAUSED).to_int() != 0 && it.numPieces() == 0 } }.getOrDefault(false)

    /** Fetch this place, and a little after it, before the rest. */
    fun hurry(pos: Long) {
        if (!h.isValid) return
        val last = piece(size - 1)
        val first = piece(pos)
        for (i in 0 until 4) if (first + i <= last && !h.havePiece(first + i)) h.setPieceDeadline(first + i, i * 500)
    }

    fun endMissing() = !h.isValid || !h.havePiece(piece(size - 1))

    companion object {
        /** Null for every other file, and for films that are complete. */
        fun of(uri: Uri): TorrentPart? {
            val path = uri.path?.takeIf { uri.scheme == "file" && "/torrent-payloads/" in it } ?: return null
            return runCatching {
                val h = TorrentEngine.find(path.substringAfter("/torrent-payloads/").substringBefore('/')) ?: return null
                if (TorrentEngine.isReady(h, h.status())) return null
                val fs = h.torrentFile()?.files() ?: return null
                val file = File(path)
                val index = (0 until fs.numFiles()).firstOrNull { File(h.savePath(), fs.filePath(it)) == file } ?: return null
                TorrentPart(h, file, index, fs.fileSize(index)).takeIf { it.size > 0 }
            }.getOrNull()
        }
    }
}

/** Reads a film that is still downloading: where a piece is missing it asks for it and waits, instead of reading zeros. */
@OptIn(UnstableApi::class)
class TorrentDataSource(private val part: TorrentPart) : BaseDataSource(false) {
    private var input: RandomAccessFile? = null
    private var uri: Uri? = null
    private var pos = 0L
    private var end = 0L
    private var ready = 0L
    private var got = false
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        pos = dataSpec.position
        if (pos > part.size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) min(part.size, pos + dataSpec.length) else part.size
        ready = pos
        got = false
        input = try { RandomAccessFile(part.file, "r") } catch (e: java.io.IOException) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        }
        opened = true
        transferStarted(dataSpec)
        return end - pos
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (pos >= end) return C.RESULT_END_OF_INPUT
        val f = input ?: return C.RESULT_END_OF_INPUT
        if (pos >= ready && !await()) return C.RESULT_END_OF_INPUT
        val n = try {
            f.seek(pos)
            f.read(buffer, offset, min(length.toLong(), min(ready, end) - pos).toInt())
        } catch (e: java.io.IOException) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        if (n <= 0) throw DataSourceException(PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        pos += n
        got = true
        bytesTransferred(n)
        return n
    }

    /** False when the download is paused and what was ready has been played. */
    private fun await(): Boolean {
        var asked = false
        var waited = 0L
        while (true) {
            ready = part.readyUntil(pos)
            if (ready > pos) return true
            if (part.paused()) {
                if (got) return false
                throw DataSourceException(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
            }
            if (!asked) { asked = true; part.hurry(pos) }
            if (waited >= WAIT_MS) throw DataSourceException(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
            try { Thread.sleep(STEP_MS) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException()
            }
            waited += STEP_MS
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        runCatching { input?.close() }
        input = null
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private companion object {
        const val STEP_MS = 150L
        const val WAIT_MS = 60_000L
    }
}

/** An MKV keeps its seek table at the end. While that end is missing and the download is paused, play without it. */
@OptIn(UnstableApi::class)
class FilmExtractors : ExtractorsFactory {
    private val base = DefaultExtractorsFactory()

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory = apply { base.setSubtitleParserFactory(subtitleParserFactory) }

    @Deprecated("Passed on as is")
    @Suppress("DEPRECATION")
    override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory =
        apply { base.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled) }

    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies: Int): ExtractorsFactory =
        apply { base.experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies) }

    override fun createExtractors(): Array<Extractor> = base.createExtractors()

    @Synchronized
    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> {
        val noEnd = runCatching { TorrentPart.of(uri)?.let { it.paused() && it.endMissing() } }.getOrNull() == true
        base.setMatroskaExtractorFlags(if (noEnd) MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES else 0)
        return base.createExtractors(uri, responseHeaders)
    }
}
