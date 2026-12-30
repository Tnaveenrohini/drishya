package com.drishya.player

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentStatus
import java.util.Calendar
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * The one Downloads page: links and torrents in a single list. The Downloads tab and [DownloaderActivity]
 * (shares, notifications, magnet links) both show it.
 */
internal class DownloadsPage(
    private val a: AppCompatActivity,
    private val pickFile: () -> Unit,
    private val play: (Uri, String) -> Unit,
    private val back: (() -> Unit)? = null,
) : DefaultLifecycleObserver {

    companion object {
        private val URL_RE = Regex("https?://\\S+")
        private val MAGNET_RE = Regex("magnet:\\?\\S+")
        /** Width of a ticket's tear-off part, in dp. */
        private const val STUB = 102
        private const val FEW = 5
    }

    private enum class St { RUN, PAUSED, READY, FAILED }

    /** One download, whatever brought it here. The key's first letter says what it is: t torrent, j stream, d file link. */
    private class Job(
        val key: String, val raw: String, val name: String, val pct: Int, val state: St,
        val size: Long = 0, val left: Long = 0, val rate: Long = 0, val peers: Int = 0,
        /** What stops it from moving, if anything does. */
        val stopped: String? = null, val handle: TorrentHandle? = null, val uri: Uri? = null,
        val saved: Boolean = false, val at: Long = 0, val ext: String? = null,
    ) {
        val torrent get() = key.startsWith("t")
        val open get() = state == St.RUN || state == St.PAUSED
    }

    private val io = Executors.newSingleThreadExecutor()
    private val reader = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = a.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    val view = ScrollView(a).apply {
        isFillViewport = true
        clipToPadding = false
        visibility = View.GONE
        isVerticalScrollBarEnabled = false
    }
    private val body = Neo.column(a).apply { setPadding(dp(20), dp(if (back == null) 8 else 0), dp(20), dp(16)) }
    private val field = EditText(a)
    private val fieldBox = Neo.row(a)
    private val found = Neo.column(a)
    private val probeBar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal)
    private val graphBox = Neo.column(a)
    private val heroBox = Neo.column(a)
    private val chipBox = Neo.row(a)
    private val list = Neo.column(a)
    private val seeAll = Neo.text(a, "", 15f, UiColors.accent(a), 600)
    private val emptyBox = Neo.column(a)
    private val today = Neo.text(a, "", 14f, UiColors.muted(a))
    private val free = Neo.text(a, "", 14f, UiColors.muted(a))
    private val chips = ArrayList<TextView>()
    private lateinit var fileButton: View
    private lateinit var pasteButton: View
    private lateinit var goButton: View
    private lateinit var clearButton: View

    private val linkOn = RemoteSwitches.linkDownloader()
    private val torrentOn = RemoteSwitches.torrent()

    private var shown = false
    private var resumed = false
    private var reading = false
    private var jobs = emptyList<Job>()
    private var loaded = false

    private fun dp(n: Int) = Neo.dp(a, n)
    private fun str(id: Int, vararg args: Any): String = a.getString(id, *args)
    private fun toast(s: String) = Toast.makeText(a, s, Toast.LENGTH_SHORT).show()
    private val gone get() = a.isFinishing || a.isDestroyed

    // ---------------------------------------------------------------- when it runs

    private val tick = object : Runnable {
        override fun run() {
            read()
            handler.postDelayed(this, 1000)
        }
    }

    fun show() {
        view.visibility = View.VISIBLE
        if (shown) return
        shown = true
        if (torrentOn && TorrentEngine.hasSaved(a)) io.execute {
            try {
                TorrentEngine.ensure(a.applicationContext)
            } catch (e: Throwable) {
                handler.post { showError(e) }
            }
        }
        if (resumed) start()
    }

    fun hide() {
        view.visibility = View.GONE
        if (!shown) return
        shown = false
        handler.removeCallbacks(tick)
        (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
    }

    private fun start() {
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
        startPendingService()
        if (shown) start()
    }

    override fun onPause(owner: LifecycleOwner) {
        resumed = false
        handler.removeCallbacks(tick)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        leaving = true
        popcorn?.close()
        handler.removeCallbacksAndMessages(null)
        io.shutdownNow()
        reader.shutdownNow()
    }

    // ---------------------------------------------------------------- the fixed parts

    private fun gap(v: View, top: Int, h: Int = -2) = body.addView(v, LinearLayout.LayoutParams(-1, if (h > 0) dp(h) else h).apply { topMargin = dp(top) })

    private fun build() {
        // Title
        body.addView(Neo.row(a).apply {
            back?.let { addView(Neo.iconButton(a, R.drawable.pi_back, str(R.string.back), UiColors.text(a)) { _ -> it() }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = -dp(10); marginEnd = dp(4) }) }
            addView(Neo.head(a, str(R.string.chip_downloads), if (back == null) 30f else 23f).apply { letterSpacing = -.02f }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Neo.iconButton(a, R.drawable.pi_palette, str(R.string.tl_title), UiColors.text(a)) { chooseLook() }, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(wifiButton(), LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = -dp(10) })
        }, LinearLayout.LayoutParams(-1, dp(52)))

        buildField()
        if (linkOn || torrentOn) gap(fieldBox, 10, 56)
        gap(probeBar.apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(UiColors.accent(a))
            visibility = View.GONE
            contentDescription = str(R.string.dl_preparing)
        }, 8, 6)
        gap(found.apply {
            visibility = View.GONE
            background = Neo.box(a, UiColors.line(a), 24, UiColors.surface(a))
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }, 16)

        buildGraph()
        gap(graphBox, 16)
        gap(heroBox, 14)
        repeat(3) { i ->
            chips += Neo.text(a, "", 15f, weight = 600).apply {
                gravity = Gravity.CENTER
                isFocusable = true
                setPadding(dp(16), 0, dp(16), 0)
                Neo.asButton(this)
                setOnClickListener { filter = i; all = false; render() }
            }
            chipBox.addView(chips[i], LinearLayout.LayoutParams(-2, dp(44)).apply { marginEnd = dp(8) })
        }
        gap(chipBox, 16)
        gap(list, 8)
        gap(seeAll.apply {
            gravity = Gravity.CENTER
            isFocusable = true
            background = Neo.press(a, null, 22)
            Neo.asButton(this)
            setOnClickListener { all = !all; render() }
        }, 4, 44)

        emptyBox.apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            addView(tub(a, 0), LinearLayout.LayoutParams(dp(178), dp(205)))
            addView(Neo.head(a, str(R.string.pg_dl_empty), 24f).apply { gravity = Gravity.CENTER; maxLines = 2 }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(22) })
            addView(Neo.text(a, str(R.string.pg_dl_empty_sub), 16f, UiColors.muted(a), lines = 0).apply {
                gravity = Gravity.CENTER
                maxWidth = dp(300)
                setLineSpacing(dp(4).toFloat(), 1f)
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        }
        gap(emptyBox, 36)

        gap(Neo.row(a).apply {
            addView(today, LinearLayout.LayoutParams(0, -2, 1f))
            addView(free)
        }, 20)
        // Says who receives a pasted post link, and what is fine to download.
        gap(Neo.text(a, listOfNotNull(if (linkOn) str(R.string.dl_note) else null, if (torrentOn) str(R.string.tf_note) else null).joinToString(" "),
            12.5f, UiColors.muted(a), lines = 0), 12)
        paintLook()
    }

    private fun buildField() {
        field.apply {
            id = View.generateViewId()
            background = null
            hint = str(R.string.pg_dl_paste_any)
            setHintTextColor(UiColors.muted(a))
            setTextColor(UiColors.text(a))
            textSize = 16f
            typeface = Fonts.body(a, 400)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(0, 0, 0, 0)
            setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_GO) { submit(); true } else false }
            setOnFocusChangeListener { _, _ -> paintField() }
            doAfterTextChanged {
                probeSerial++
                info = null
                probeBar.visibility = View.GONE
                found.visibility = View.GONE
                paintField()
                render()
            }
        }
        fun side(res: Int, label: Int, tint: Int, act: () -> Unit) = Neo.iconButton(a, res, str(label), tint) { act() }
        fileButton = side(R.drawable.pi_file, R.string.fp_dl_hint_file, UiColors.muted(a)) { pickFile() }
        clearButton = side(R.drawable.pi_close, R.string.pg_dl_clear, UiColors.muted(a)) { field.setText("") }
        goButton = side(R.drawable.pi_next, R.string.dl_get, UiColors.accent(a)) { submit() }
        pasteButton = Neo.text(a, str(R.string.dl_paste), 16f, UiColors.onAccent(a), 600).apply {
            gravity = Gravity.CENTER
            background = Neo.press(a, null, 22, UiColors.accent(a))
            setPadding(dp(18), 0, dp(18), 0)
            isFocusable = true
            Neo.asButton(this)
            setOnClickListener { pasteFromClipboard() }
        }
        fieldBox.apply {
            setPadding(dp(18), 0, dp(5), 0)
            addView(field, LinearLayout.LayoutParams(0, -1, 1f))
            addView(fileButton, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(pasteButton, LinearLayout.LayoutParams(-2, dp(44)).apply { marginStart = dp(4) })
            addView(goButton, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(clearButton, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        paintField()
    }

    private fun paintField() {
        val filled = field.text.isNotEmpty()
        fieldBox.background = Neo.box(a, if (filled || field.hasFocus()) UiColors.accent(a) else UiColors.line(a), 28, UiColors.surface(a))
        fileButton.visibility = if (!filled && torrentOn) View.VISIBLE else View.GONE
        pasteButton.visibility = if (filled) View.GONE else View.VISIBLE
        clearButton.visibility = if (filled) View.VISIBLE else View.GONE
        goButton.visibility = if (filled && info == null) View.VISIBLE else View.GONE
    }

    /** Header switch: downloads wait for Wi-Fi. */
    private fun wifiButton() = Neo.iconButton(a, R.drawable.neon_wifi, str(R.string.dl_wifi_only), UiColors.text(a)) {
        val on = !WifiOnly.on(a)
        WifiOnly.set(a, on)
        paintWifi(it as ImageButton)
        Toast.makeText(a, if (on) R.string.dl_wifi_on else R.string.dl_wifi_off, Toast.LENGTH_LONG).show()
    }.also { paintWifi(it); NeonIcons.onTouch(it) }

    private fun paintWifi(b: ImageButton) {
        val on = WifiOnly.on(a)
        b.imageTintList = ColorStateList.valueOf(if (on) Neo.yellow(a) else UiColors.text(a))
        b.isSelected = on
        ViewCompat.setStateDescription(b, str(if (on) R.string.state_on else R.string.state_off))
    }

    // ---------------------------------------------------------------- what comes in

    private fun clipboard() = try {
        val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.primaryClip?.getItemAt(0)?.coerceToText(a)?.toString().orEmpty()
    } catch (_: Throwable) {
        ""
    }

    /** The copied magnet or link goes into the box and is worked on at once. */
    fun pasteFromClipboard() {
        val text = clipboard()
        if (!take(text)) toast(str(R.string.wg_paste_empty))
    }

    /** True when [text] holds a magnet or a link. */
    fun take(text: String): Boolean {
        val got = MAGNET_RE.find(text)?.value ?: URL_RE.find(text)?.value ?: return false
        field.setText(got)
        field.setSelection(field.text.length)
        submit()
        return true
    }

    private fun submit() {
        val text = field.text.toString().trim()
        when {
            text.isEmpty() -> return
            text.startsWith("magnet:", true) -> if (torrentOn) addMagnet(text) else toast(str(R.string.rc_dl_off))
            !linkOn -> toast(str(R.string.rc_dl_off))
            else -> probe()
        }
    }

    // ---------------------------------------------------------------- torrents: adding

    private var servicePending = false

    private fun askNotif() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(a, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
    }

    private fun startPendingService() {
        // A document picker or a permission prompt can pause this activity.
        // Start the service from the visible page, not the engine thread.
        if (!servicePending || !resumed || gone) return
        servicePending = false
        TorrentService.start(a)
        askNotif()
    }

    fun addMagnet(m: String) {
        if (!m.startsWith("magnet:?")) { toast(str(R.string.tr_bad)); return }
        add { TorrentEngine.addMagnet(a.applicationContext, m) }
    }

    fun addTorrentUri(uri: Uri) = add { TorrentEngine.addTorrentFile(a.applicationContext, uri) }

    private fun add(work: () -> TorrentEngine.AddResult) {
        if (!Legal.agreed(a, Legal.TORRENT)) { Legal.agree(a, Legal.TORRENT) { add(work) }; return }
        io.execute {
            val ok = try {
                work()
            } catch (e: Throwable) {
                handler.post { showError(e) }
                return@execute
            }
            handler.post {
                if (gone) return@post
                if (ok == TorrentEngine.AddResult.ADDED) {
                    CrashDiagnostics.torrentStage(a, CrashDiagnostics.TORRENT_QUEUED)
                    servicePending = true
                    startPendingService()
                }
                toast(str(when (ok) {
                    TorrentEngine.AddResult.ADDED -> R.string.tr_added
                    TorrentEngine.AddResult.EXISTS -> R.string.tr_exists
                    TorrentEngine.AddResult.INVALID -> R.string.tr_bad
                }))
                if (ok != TorrentEngine.AddResult.INVALID && field.text.startsWith("magnet:")) field.setText("")
                read()
            }
        }
    }

    /** Shows the error on screen so it can be copied or shared. */
    private fun showError(e: Throwable) {
        if (gone) return
        val text = CrashLog.text(e)
        MaterialAlertDialogBuilder(a)
            .setTitle(R.string.tr_error)
            .setMessage(text.take(900))
            .setPositiveButton(R.string.share) { _, _ ->
                a.startActivity(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    // ---------------------------------------------------------------- links: looking up and starting

    private var info: LinkInfo? = null
    private var probeSerial = 0
    private var quality = 0
    private var starting = false

    private fun settings() = a.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE)

    private fun probe() {
        val url = field.text.toString().trim()
        if (url.isEmpty()) return
        (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
        val waveRise = WaveRiseLinks.supports(url)
        if (waveRise) {
            // Social-media links: off unless switched on remotely, and only after the user agrees to the terms.
            if (!RemoteSwitches.socialDownloads()) {
                MaterialAlertDialogBuilder(a)
                    .setTitle("Not available")
                    .setMessage("Downloading from Instagram, Facebook, X and Threads is turned off in this version. Direct video links (for example .mp4) still work.")
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                return
            }
            if (!Legal.agreed(a, Legal.SOCIAL)) { Legal.agree(a, Legal.SOCIAL) { probe() }; return }
        }
        val serial = ++probeSerial
        info = null
        found.visibility = View.GONE
        probeBar.visibility = View.VISIBLE
        io.execute {
            val got = runCatching { if (waveRise) WaveRiseLinks.probe(url) else LinkProbe.probe(url) }.getOrNull()
            handler.post {
                if (gone || serial != probeSerial) return@post
                probeBar.visibility = View.GONE
                if (got == null) {
                    MaterialAlertDialogBuilder(a)
                        .setTitle(R.string.dl_not_video)
                        .setMessage(if (waveRise) R.string.dl_waverise_unavailable else R.string.dl_not_video_msg)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                } else {
                    info = got
                    quality = defaultQuality(got.qualities)
                    showFound(got)
                    paintField()
                    render()
                }
            }
            if (got != null && !got.hls && !waveRise) loadThumb(got.url, serial)
        }
    }

    private var foundThumb: ImageView? = null

    private fun loadThumb(url: String, serial: Int) {
        val r = MediaMetadataRetriever()
        val bmp = try {
            r.setDataSource(url, HashMap())
            r.getFrameAtTime(2_000_000)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
        handler.post { if (!gone && serial == probeSerial && bmp != null && info?.url == url) foundThumb?.setImageBitmap(bmp) }
    }

    private fun showFound(i: LinkInfo) {
        found.removeAllViews()
        found.visibility = View.VISIBLE
        val site = DownloadTags.site(field.text.toString().trim().ifBlank { i.url })
        val picture = Neo.picture(a, i.thumbnailUrl, 10)
        foundThumb = picture
        found.addView(Neo.row(a).apply {
            addView(picture, LinearLayout.LayoutParams(dp(84), dp(48)))
            addView(Neo.column(a).apply {
                addView(Neo.text(a, i.name, 17f, weight = 700, lines = 2))
                addView(Neo.text(a, listOfNotNull(
                    str(R.string.dlq_from, site),
                    if (i.hls) str(R.string.dl_stream) else null,
                    if (i.size > 0) formatSize(i.size) else null,
                ).joinToString(" · "), 14f, UiColors.muted(a)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14); marginEnd = dp(8) })
            addView(Neo.disc(a, 44, UiColors.accent(a), str(R.string.play) + ", " + i.name, outlined = true) { playFound() }, LinearLayout.LayoutParams(dp(44), dp(44)))
        })
        val choices = Neo.column(a)
        found.addView(choices, LinearLayout.LayoutParams(-1, -2))
        val go = Neo.filled(a, "", UiColors.accent(a)) { startDownload() }
        found.addView(go, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(16) })

        fun paint() {
            choices.removeAllViews()
            val label = i.qualities.getOrNull(quality)?.first
            go.text = if (label != null && (i.qualities.size > 1 || label.matches(Regex("\\d{3,4}[pP]")))) str(R.string.dlq_download, label) else str(R.string.dl_download)
            if (i.qualities.size <= 1) return
            i.qualities.take(6).withIndex().chunked(3).forEachIndexed { n, line ->
                val row = Neo.row(a)
                line.forEachIndexed { at, (idx, q) ->
                    val on = idx == quality
                    row.addView(Neo.column(a).apply {
                        gravity = Gravity.CENTER
                        isFocusable = true
                        isSelected = on
                        background = Neo.press(a, if (on) UiColors.accent(a) else UiColors.line(a), 16)
                        Neo.asButton(this)
                        addView(Neo.text(a, q.first, 16f, if (on) UiColors.accent(a) else UiColors.text(a), 700), LinearLayout.LayoutParams(-2, -2))
                        addView(Neo.text(a, qualityName(q.first), 13f, UiColors.muted(a)), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
                        setOnClickListener {
                            quality = idx
                            settings().edit().putString("dl_quality_pref", q.first).apply()
                            paint()
                        }
                    }, LinearLayout.LayoutParams(0, dp(62), 1f).apply { if (at > 0) marginStart = dp(8) })
                }
                // Keep the boxes the same width on a short second line.
                if (n > 0) repeat(3 - line.size) { row.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(8) }) }
                choices.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (n == 0) 16 else 8) })
            }
        }
        paint()
    }

    private fun qualityValue(label: String) = Regex("(\\d{3,4})[pP]").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 100_000

    private fun qualityName(label: String): String {
        val p = qualityValue(label)
        return str(when {
            p == 100_000 -> R.string.dlq_original
            p >= 2160 -> R.string.dlq_4k
            p >= 1080 -> R.string.dlq_full_hd
            p >= 720 -> R.string.dlq_hd
            p >= 480 -> R.string.dlq_sd
            else -> R.string.dlq_saver
        })
    }

    /** Highest quality first; a quality you chose before is picked again when the link has it. */
    private fun defaultQuality(q: List<Pair<String, String>>): Int {
        val remembered = settings().getString("dl_quality_pref", null)
        q.indexOfFirst { it.first == remembered }.takeIf { it >= 0 }?.let { return it }
        return q.indices.maxByOrNull { qualityValue(q[it].first) } ?: 0
    }

    private fun playFound() {
        val i = info ?: return
        val url = i.playUrl ?: i.qualities.getOrNull(quality)?.second ?: return
        a.startActivity(Intent(a, PlayerActivity::class.java)
            .putStringArrayListExtra(PlayerActivity.EXTRA_URIS, arrayListOf(url))
            .putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, arrayListOf(i.name)))
    }

    private fun startDownload() {
        val i = info ?: return
        val (label, url) = i.qualities.getOrNull(quality) ?: return
        if (starting) return
        starting = true
        askNotif()
        val app = a.applicationContext
        val site = DownloadTags.site(field.text.toString().trim().ifBlank { i.url })
        val tagQuality = if (label.matches(Regex("\\d{3,4}[pP]"))) label.lowercase() else str(R.string.dlq_original)
        io.execute {
            val result = runCatching {
                if (i.hls) {
                    val name = i.name.substringBeforeLast('.') + (if (label.endsWith("P")) "_$label" else "") + ".mp4"
                    DownloadTags.put(app, name, site, tagQuality)
                    FetchService.existing(app, url) ?: run {
                        ContextCompat.startForegroundService(app, Intent(app, FetchService::class.java)
                            .putExtra(FetchService.EXTRA_URL, url)
                            .putExtra(FetchService.EXTRA_NAME, name))
                        DownloadStart.STARTED
                    }
                } else {
                    val name = WaveRiseLinks.downloadName(i, label)
                    DownloadTags.put(app, name, site, tagQuality)
                    DownloadStore.startDirect(app, i.copy(url = url, name = name))
                }
            }.getOrNull()
            handler.post {
                if (gone) return@post
                starting = false
                toast(str(when (result) {
                    DownloadStart.STARTED -> R.string.dl_started
                    DownloadStart.SAVED -> R.string.dl_already_saved
                    DownloadStart.QUEUED -> R.string.dl_already_queued
                    null -> R.string.dl_failed
                }))
                if (result != null) {
                    if (info === i) field.setText("")
                    read()
                }
            }
        }
    }

    // ---------------------------------------------------------------- everything there is, read off the main thread

    /** Bytes and time at the last look, for the speed of file links. */
    private val lastBytes = HashMap<String, Triple<Long, Long, Long>>()

    /** When a finished file was last seen on the phone; looking again every second would be a waste. */
    private val seenAt = HashMap<String, Long>()

    private fun read() {
        if (reading || reader.isShutdown) return
        reading = true
        reader.execute {
            val got = runCatching { collect() }.getOrNull()
            handler.post {
                reading = false
                if (gone || got == null) return@post
                jobs = got
                loaded = true
                if (!swiping) render()
                refreshPopcorn()
            }
        }
    }

    private fun collect(): List<Job> {
        val out = ArrayList<Job>()
        val blocked = WifiOnly.blocked(a)
        val pctSaved = prefs
        TorrentEngine.handles.forEach { h ->
            runCatching {
                if (!h.isValid) return@runCatching
                val hex = TorrentEngine.hex(h)
                val st = runCatching { h.status() }.getOrNull()
                val raw = runCatching { h.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: st?.name()?.takeIf { it.isNotBlank() } ?: "Torrent"
                val name = TorrentText.clean(raw)
                if (TorrentEngine.isReady(h, st)) {
                    // Moves it into Movies/Filmi Play; does nothing when that is already going on.
                    TorrentEngine.publish(h)
                    val f = TorrentEngine.mainMedia(h)?.takeIf { it.exists() }
                    out += Job("t$hex", raw, name, 100, St.READY, size = f?.length() ?: st?.totalWanted() ?: 0L, handle = h,
                        uri = f?.let { Uri.fromFile(it) }, at = f?.lastModified() ?: Long.MAX_VALUE)
                    return@runCatching
                }
                val paused = st != null && st.flags().and_(TorrentFlags.PAUSED).to_int() != 0
                val state = st?.state()
                val stopped = when {
                    paused -> str(R.string.fp_dl_paused)
                    blocked -> str(R.string.dl_wait_wifi)
                    state == TorrentStatus.State.DOWNLOADING_METADATA -> str(R.string.tf_meta_line)
                    state == TorrentStatus.State.CHECKING_FILES || state == TorrentStatus.State.CHECKING_RESUME_DATA -> str(R.string.tf_st_check)
                    else -> null
                }
                var pct = ((st?.progress() ?: 0f) * 100).toInt().coerceIn(0, 99)
                // After a restart the engine says 0 until it has looked at the files; show the last known part.
                val known = pctSaved.getInt("pct_$hex", 0)
                if (pct == 0 && stopped != null) pct = known
                else if (pct != known && pct > 0) pctSaved.edit().putInt("pct_$hex", pct).apply()
                val total = st?.totalWanted() ?: 0L
                if (st != null) {
                    if (st.downloadPayloadRate() > 0) CrashDiagnostics.torrentStage(a, CrashDiagnostics.TRANSFER_STARTED)
                    else if (st.numPeers() > 0) CrashDiagnostics.torrentStage(a, CrashDiagnostics.PEER_CONNECTED)
                }
                out += Job("t$hex", raw, name, pct, if (paused) St.PAUSED else St.RUN, size = total,
                    left = (total - (st?.totalWantedDone() ?: 0L)).coerceAtLeast(0L),
                    rate = if (paused) 0L else st?.downloadPayloadRate()?.toLong() ?: 0L, peers = st?.numPeers() ?: 0,
                    stopped = stopped, handle = h,
                    ext = if (total > 0) TorrentEngine.mainMedia(h)?.extension?.uppercase()?.ifBlank { null } else null)
            }
        }
        // Finished torrents that were moved into Movies/Filmi Play; ones deleted elsewhere drop out.
        TorrentEngine.published(a).forEach { p ->
            val now = SystemClock.elapsedRealtime()
            val alive = now - (seenAt[p.hex] ?: -60_000L) < 15_000L ||
                runCatching { a.contentResolver.openAssetFileDescriptor(p.uri, "r")?.use { true } }.getOrNull() == true
            if (alive && now - (seenAt[p.hex] ?: -60_000L) >= 15_000L) seenAt[p.hex] = now
            if (!alive) TorrentEngine.forgetPublished(a, p.hex)
            else out += Job("t${p.hex}", p.name, TorrentText.clean(p.name), 100, St.READY, size = p.size, uri = p.uri, saved = true, at = p.at)
        }
        FetchService.listJobs(a).forEach { j ->
            val state = when (j.state) { FetchService.DONE -> St.READY; FetchService.FAILED -> St.FAILED; else -> St.RUN }
            out += Job("j${j.id}", j.name, j.name, if (state == St.READY) 100 else j.progress.coerceIn(0, 99), state,
                stopped = if (state == St.RUN && blocked) str(R.string.dl_wait_wifi) else null,
                uri = j.uri, at = j.id.substringBefore('_').toLongOrNull() ?: 0L)
        }
        val ids = DownloadStore.ids(a)
        val dm = a.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        if (ids.isNotEmpty() && dm != null) runCatching {
            dm.query(DownloadManager.Query().setFilterById(*ids.toLongArray()))?.use { c ->
                while (c.moveToNext()) {
                    fun num(column: String) = c.getLong(c.getColumnIndexOrThrow(column))
                    val id = num(DownloadManager.COLUMN_ID)
                    val key = "d$id"
                    val title = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)).orEmpty()
                    val status = num(DownloadManager.COLUMN_STATUS).toInt()
                    val done = num(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val total = num(DownloadManager.COLUMN_TOTAL_SIZE_BYTES).coerceAtLeast(0L)
                    val at = num(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
                    val state = when (status) { DownloadManager.STATUS_SUCCESSFUL -> St.READY; DownloadManager.STATUS_FAILED -> St.FAILED; else -> St.RUN }
                    val waiting = status == DownloadManager.STATUS_PAUSED || status == DownloadManager.STATUS_PENDING
                    out += Job(key, title, title, if (state == St.READY) 100 else if (total > 0) (done * 100 / total).toInt().coerceIn(0, 99) else 0, state,
                        size = total, left = (total - done).coerceAtLeast(0L), rate = if (state == St.RUN && !waiting) speed(key, done) else 0L,
                        stopped = if (state == St.RUN && waiting) str(if (blocked) R.string.dl_wait_wifi else R.string.dl_waiting) else null,
                        uri = if (state == St.READY) dm.getUriForDownloadedFile(id) else null, at = at)
                }
            }
        }
        return out.distinctBy { it.key }.sortedWith(compareBy<Job> { it.state == St.READY }.thenByDescending { if (it.state == St.READY) it.at else 0L })
    }

    /** The system downloader reports bytes about once a second, so the last known speed holds between two reports. */
    private fun speed(key: String, bytes: Long): Long {
        val now = SystemClock.elapsedRealtime()
        val (b, t, r) = lastBytes[key] ?: Triple(bytes, now, 0L).also { lastBytes[key] = it }
        val ms = now - t
        if (bytes > b && ms > 0) {
            val fresh = (bytes - b) * 1000 / ms
            val rate = if (r == 0L) fresh else (r + fresh) / 2
            lastBytes[key] = Triple(bytes, now, rate)
            return rate
        }
        return if (ms > 8000) 0L else r
    }

    // ---------------------------------------------------------------- drawing the list

    private var look = TorrentLook.POPCORN
    /** The popcorn look is written in the app's own colour. */
    private val ink get() = if (look == TorrentLook.POPCORN) UiColors.accent(a) else look.accent(a)
    private val artInk get() = if (look == TorrentLook.POPCORN) Neo.pink(a) else look.accent(a)

    private var filter = 0
    private var all = false
    private val rows = HashMap<String, Line>()
    private var keys = listOf<String>()
    private var heroKey: String? = null
    private var swiping = false
    private val wasOpen = HashSet<String>()
    private val celebrated = HashSet<String>()

    private lateinit var spValue: TextView
    private lateinit var spLine: TextView
    private lateinit var spGraph: TorrentArt
    private val speeds = ArrayDeque<Long>()
    private var sampledAt = 0L

    fun chooseLook() = TorrentLook.choose(a) { paintLook(); render() }

    private fun paintLook() {
        look = TorrentLook.current(a)
        rows.clear()
        keys = emptyList()
        spValue.setTextColor(ink)
        spGraph.color = ink
    }

    private fun buildGraph() {
        spValue = Neo.text(a, "", 42f).apply { typeface = Fonts.heading(a) }
        spLine = Neo.text(a, "", 13.5f, UiColors.muted(a))
        spGraph = TorrentArt(a, TorrentArt.Kind.GRAPH, UiColors.accent(a))
        graphBox.visibility = View.GONE
        graphBox.addView(spValue)
        graphBox.addView(spLine)
        graphBox.addView(spGraph, LinearLayout.LayoutParams(-1, dp(118)).apply { topMargin = dp(6) })
    }

    private fun bindGraph(on: Boolean, rate: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - sampledAt >= 900) {
            sampledAt = now
            speeds.addLast(rate)
            while (speeds.size > 60) speeds.removeFirst()
        }
        graphBox.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) return
        spGraph.graph(LongArray(60 - speeds.size) + speeds.toLongArray(), moving = rate > 0)
        spValue.line = str(R.string.fp_dl_speed, formatSize(rate))
        spLine.line = str(when (TorrentText.speedLevel(rate)) {
            0 -> R.string.tf_sp0
            1 -> R.string.tf_sp1
            2 -> R.string.tf_sp2
            3 -> R.string.tf_sp3
            else -> R.string.tf_sp4
        })
    }

    /** Sets the words only when they differ: the page is refreshed each second, and TalkBack hears every set. */
    private var TextView.line: CharSequence
        get() = text
        set(v) { if (!android.text.TextUtils.equals(text, v)) text = v }

    private fun View.shownIf(on: Boolean) { visibility = if (on) View.VISIBLE else View.GONE }

    private fun render() {
        if (!::spValue.isInitialized || swiping || !loaded) return
        val now = jobs
        val ready = now.count { it.state == St.READY }
        val way = now.count { it.open }
        now.forEach { j ->
            if (j.open) wasOpen += j.key
            else if (j.state == St.READY && j.key in wasOpen && celebrated.add(j.key) && shown && resumed) celebrate()
        }
        listOf(str(R.string.tf_all, now.size), str(R.string.tf_way, way), str(R.string.tf_ready, ready)).forEachIndexed { i, label ->
            val on = i == filter
            chips[i].apply {
                line = label
                isSelected = on
                setTextColor(if (on) UiColors.accent(a) else UiColors.text(a))
                background = Neo.press(a, if (on) UiColors.accent(a) else UiColors.line(a), 22)
            }
        }
        val picking = found.visibility == View.VISIBLE
        chipBox.shownIf(now.isNotEmpty())
        emptyBox.shownIf(now.isEmpty() && !picking)
        bindGraph(look == TorrentLook.GRAPH && way > 0 && filter != 2 && !picking, now.sumOf { it.rate })

        // The download shown large: it stays the same one until it finishes or goes away.
        val open = now.filter { it.open }
        heroKey = heroKey?.takeIf { k -> open.any { it.key == k } } ?: (open.firstOrNull { it.stopped == null } ?: open.firstOrNull())?.key
        val hero = heroKey.takeIf { look != TorrentLook.GRAPH && filter != 2 && !picking }

        val wanted = when (filter) { 1 -> open; 2 -> now.filter { it.state == St.READY }; else -> now }
        var left = if (all) Int.MAX_VALUE else FEW
        val visible = wanted.filter { it.state != St.READY || left-- > 0 }
        seeAll.shownIf(wanted.count { it.state == St.READY } > FEW)
        seeAll.line = str(if (all) R.string.fp_dl_show_less else R.string.fp_dl_see_all)

        fun shape(j: Job) = when { j.key == hero -> "hero "; j.state == St.READY -> "ready "; j.state == St.FAILED -> "failed "; else -> "" } + j.key
        val order = visible.sortedByDescending { it.key == hero }
        val want = order.map { shape(it) }
        if (want != keys) {
            heroBox.removeAllViews()
            list.removeAllViews()
            rows.keys.retainAll(want.toSet())
            order.forEach { j ->
                val big = j.key == hero
                val r = rows.getOrPut(shape(j)) { Line(j.key, big, j.state) }
                (r.root.parent as? ViewGroup)?.removeView(r.root)
                (if (big) heroBox else list).addView(r.root, LinearLayout.LayoutParams(-1, -2).apply {
                    if (look == TorrentLook.TICKET && !big && j.open) bottomMargin = dp(8)
                })
            }
            keys = want
            if (open.isNotEmpty() && !prefs.getBoolean("swipe_hint", false)) {
                prefs.edit().putBoolean("swipe_hint", true).apply()
                toast(str(R.string.tf_swipe_hint))
            }
        }
        heroBox.shownIf(heroBox.childCount > 0)
        order.forEach { rows[shape(it)]?.bind(it) }

        val midnight = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val got = TorrentStats.today(a) + now.filter { it.key.startsWith("d") && it.state == St.READY && it.at >= midnight }.sumOf { it.size }
        today.line = if (got > 0) str(R.string.pg_dl_today, formatSize(got)) else ""
        free.line = runCatching { str(R.string.pg_dl_free, formatSize(StatFs(Environment.getExternalStorageDirectory().path).availableBytes)) }.getOrDefault("")
    }

    private fun celebrate() {
        val root = a.findViewById<ViewGroup>(android.R.id.content)
        val c = ConfettiView(a)
        root.addView(c, ViewGroup.LayoutParams(-1, -1))
        c.burst { root.removeView(c) }
        root.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
    }

    private fun timeLeft(j: Job): String? {
        if (j.rate <= 0 || j.left <= 0) return null
        val min = j.left / j.rate / 60 + 1
        return if (min >= 60) str(R.string.pl_len_hm, min / 60, min % 60) else str(R.string.pl_len_m, min)
    }

    /** One download in the list, or the large one on top. */
    private inner class Line(val key: String, val hero: Boolean, state: St) {
        val root = FrameLayout(a)
        val under = Neo.row(a)
        val underL = Neo.text(a, str(R.string.tf_swipe_nap), 13f, weight = 700)
        val underR = Neo.text(a, str(R.string.tf_swipe_bye), 13f, weight = 700)
        val card = Neo.column(a)
        private val title = Neo.text(a, "", 16f, weight = 600)
        private val meta = Neo.text(a, "", 14f, UiColors.muted(a))
        private val note = Neo.text(a, "", 13f, UiColors.muted(a))
        private val big = value(46f).apply { setTextColor(ink) }
        private val speed = value(20f)
        private val time = value(20f)
        private val extra = value(20f)
        private val action = Neo.iconButton(a, R.drawable.neon_pause, "", UiColors.text(a)) { act() }.also { NeonIcons.onTouch(it) }
        private val mainText = Neo.text(a, "", 16f, ink, 600).apply { gravity = Gravity.CENTER; compoundDrawablePadding = dp(8) }
        private var watch: View? = null
        private var picture: ImageView? = null
        private var pictured: Uri? = null
        private var art: TorrentArt? = null
        private var ticket: TicketShape? = null
        private var shownIcon = 0
        lateinit var job: Job

        /** Rows without a card of their own get the page colour while they slide over the swipe hints. */
        val flat get() = ticket == null

        init {
            under.apply {
                background = ContextCompat.getDrawable(a, R.drawable.bg_swipe)
                setPadding(dp(20), 0, dp(20), 0)
                addView(underL, LinearLayout.LayoutParams(0, -2, 1f))
                addView(underR)
                visibility = View.INVISIBLE
            }
            root.addView(under, FrameLayout.LayoutParams(-1, -1))
            when {
                hero -> art = buildHero()
                state == St.READY -> readyRow()
                state == St.FAILED -> failedRow()
                else -> art = openRow()
            }
            root.addView(card, FrameLayout.LayoutParams(-1, -2))
            attachSwipe(this)
            // Touches are handled in attachSwipe; these are for screen readers and keyboards.
            card.isFocusable = true
            card.setOnClickListener { open(job) }
            card.setOnLongClickListener { options(job); true }
        }

        private fun act() {
            val j = job
            when {
                j.state == St.READY -> watch(j)
                j.torrent -> pauseOrResume(j)
                else -> remove(j)
            }
        }

        private fun value(size: Float) = Neo.text(a, "", size).apply { typeface = Fonts.heading(a) }

        private fun stat(v: TextView, name: Int) = Neo.column(a).apply {
            addView(v, LinearLayout.LayoutParams(-2, -2)) // wraps, so a longer number makes its own room
            addView(Neo.text(a, str(name), 13f, UiColors.muted(a)))
        }

        private fun words() = Neo.column(a).apply {
            addView(title)
            addView(meta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        }

        private fun rowOf(lead: View?, middle: View, act: View?) = Neo.row(a).apply {
            minimumHeight = dp(64)
            lead?.let { addView(it) }
            addView(middle, LinearLayout.LayoutParams(0, -2, 1f).apply { if (lead != null) marginStart = dp(14); marginEnd = dp(4) })
            act?.let { addView(it, LinearLayout.LayoutParams(dp(44), dp(44))) }
        }

        private fun readyRow() {
            val p = Neo.picture(a, null, 10).apply { layoutParams = LinearLayout.LayoutParams(dp(84), dp(48)) }
            picture = p
            card.addView(rowOf(p, words(), action.apply {
                background = Neo.press(a, null, 22, Neo.yellow(a))
                imageTintList = ColorStateList.valueOf(Neo.inkOn(Neo.yellow(a)))
            }))
        }

        private fun failedRow() {
            val lead = FrameLayout(a).apply {
                layoutParams = LinearLayout.LayoutParams(dp(84), dp(48))
                addView(Neo.icon(a, R.drawable.pi_info, Neo.orange(a)), FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            }
            card.addView(rowOf(lead, words(), action))
        }

        private fun pills(torrent: Boolean) = Neo.row(a).apply {
            fun pill(accent: Boolean, inside: View) = FrameLayout(a).apply {
                background = Neo.press(a, if (accent) ink else UiColors.line(a), 26, if (accent) Neo.soft(ink, 0x1F) else 0)
                isFocusable = true
                Neo.asButton(this)
                NeonIcons.onTouch(this)
                addView(inside, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            }
            addView(pill(true, mainText).apply { setOnClickListener { act() } }, LinearLayout.LayoutParams(0, dp(50), 1f))
            // Only a torrent can be played before it is complete.
            if (torrent) addView(pill(false, Neo.text(a, str(R.string.tl_watch), 16f, weight = 600).apply {
                gravity = Gravity.CENTER
                compoundDrawablePadding = dp(8)
                setCompoundDrawablesRelative(Neo.inlineIcon(a, R.drawable.neon_play, UiColors.text(a), 22), null, null, null)
            }).apply { setOnClickListener { watch(job) } }.also { watch = it }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(10) })
            addView(Neo.iconButton(a, R.drawable.pi_dots, str(R.string.tl_options), UiColors.muted(a), 11) { options(job) },
                LinearLayout.LayoutParams(dp(44), dp(50)).apply { marginStart = dp(4); marginEnd = -dp(12) })
        }

        private fun buildHero(): TorrentArt {
            if (look == TorrentLook.TICKET) return heroTicket()
            val kind = when (look) {
                TorrentLook.RING -> TorrentArt.Kind.RING
                TorrentLook.RACE -> TorrentArt.Kind.RACE
                else -> TorrentArt.Kind.TUB
            }
            val pic = TorrentArt(a, kind, artInk)
            title.textSize = if (look == TorrentLook.POPCORN) 17f else 20f
            title.typeface = Fonts.body(a, 700)
            val wideAs = resources().screenWidthDp - 40
            when (look) {
                TorrentLook.POPCORN -> {
                    title.maxLines = 2
                    val side = minOf(160, wideAs * 46 / 100)
                    card.addView(Neo.row(a).apply {
                        addView(pic, LinearLayout.LayoutParams(dp(side), -2))
                        addView(Neo.column(a).apply {
                            addView(title)
                            addView(big, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
                            addView(Neo.row(a).apply {
                                addView(stat(speed, R.string.tl_speed))
                                addView(stat(time, R.string.pg_dl_left), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(18) })
                            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(20) })
                    })
                }
                TorrentLook.RACE -> {
                    card.addView(words())
                    card.addView(pic, LinearLayout.LayoutParams(dp(minOf(wideAs, 420)), -2).apply { topMargin = dp(8); gravity = Gravity.CENTER_HORIZONTAL })
                    big.textSize = 20f
                    card.addView(Neo.row(a).apply {
                        listOf(stat(big, R.string.tl_done), stat(speed, R.string.tl_speed), stat(time, R.string.tl_flag)).forEach {
                            addView(it, LinearLayout.LayoutParams(0, -2, 1f))
                        }
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                }
                else -> {
                    card.addView(words())
                    val side = minOf(184, wideAs / 2)
                    big.setTextColor(UiColors.text(a))
                    speed.setTextColor(ink)
                    card.addView(Neo.row(a).apply {
                        addView(FrameLayout(a).apply {
                            addView(pic, FrameLayout.LayoutParams(-1, -1))
                            addView(Neo.column(a).apply {
                                gravity = Gravity.CENTER_HORIZONTAL
                                addView(big, LinearLayout.LayoutParams(-2, -2))
                                addView(Neo.text(a, str(R.string.tl_done), 13f, UiColors.muted(a)), LinearLayout.LayoutParams(-2, -2))
                            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                        }, LinearLayout.LayoutParams(dp(side), dp(side)))
                        addView(Neo.column(a).apply {
                            addView(stat(speed, R.string.tl_speed))
                            addView(stat(time, R.string.tl_left), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                            if (key.startsWith("t")) addView(stat(extra, R.string.tl_peers), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(20) })
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
                }
            }
            card.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            card.addView(pills(key.startsWith("t")), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            return pic
        }

        private fun ticketCard(main: View, stub: View) {
            ticket = TicketShape(a, dp(STUB), ink)
            card.background = ticket
            card.orientation = LinearLayout.HORIZONTAL
            main.setPadding(dp(16), dp(14), dp(16), dp(14))
            card.addView(main, LinearLayout.LayoutParams(0, -2, 1f).apply { gravity = Gravity.CENTER_VERTICAL })
            card.addView(stub, LinearLayout.LayoutParams(dp(STUB), -2).apply { gravity = Gravity.CENTER_VERTICAL })
        }

        private fun heroTicket(): TorrentArt {
            val pic = TorrentArt(a, TorrentArt.Kind.BARCODE, artInk)
            title.textSize = 18f
            title.typeface = Fonts.body(a, 700)
            val main = Neo.column(a)
            main.addView(words())
            main.addView(Neo.row(a).apply {
                listOfNotNull(speed to R.string.tl_speed, time to R.string.tl_show, (extra to R.string.tl_peers).takeIf { key.startsWith("t") }).forEachIndexed { i, (v, name) ->
                    v.textSize = 14f
                    v.typeface = Fonts.body(a, 600)
                    addView(Neo.column(a).apply {
                        addView(Neo.text(a, str(name), 12f, UiColors.muted(a)))
                        addView(v)
                    }, LinearLayout.LayoutParams(0, -2, if (i == 2) .7f else 1.1f))
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            main.addView(pic, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
            main.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            big.textSize = 28f
            action.background = Neo.press(a, ink, 23)
            ticketCard(main, Neo.column(a).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(big, LinearLayout.LayoutParams(-2, -2))
                addView(action, LinearLayout.LayoutParams(dp(46), dp(46)).apply { topMargin = dp(8) })
                if (key.startsWith("t")) addView(Neo.text(a, str(R.string.tl_watch), 14f, weight = 600).apply {
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.bg_icon_ripple)
                    isFocusable = true
                    Neo.asButton(this)
                    setOnClickListener { watch(job) }
                }.also { watch = it }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(4) })
            })
            return pic
        }

        private fun openRow(): TorrentArt {
            val kind = when (look) {
                TorrentLook.POPCORN -> TorrentArt.Kind.TUB_SMALL
                TorrentLook.RING -> TorrentArt.Kind.RING_SMALL
                TorrentLook.GRAPH -> TorrentArt.Kind.LINE
                TorrentLook.TICKET -> TorrentArt.Kind.BARCODE
                TorrentLook.RACE -> TorrentArt.Kind.LANE
            }
            val pic = TorrentArt(a, kind, artInk)
            val words = words()
            when (kind) {
                TorrentArt.Kind.BARCODE -> {
                    words.addView(pic, LinearLayout.LayoutParams(-1, dp(14)).apply { topMargin = dp(8) })
                    ticketCard(words, Neo.row(a).apply { gravity = Gravity.CENTER; addView(action, LinearLayout.LayoutParams(dp(44), dp(44))) })
                }
                TorrentArt.Kind.LANE -> {
                    words.addView(pic, LinearLayout.LayoutParams(-1, dp(12)).apply { topMargin = dp(8) })
                    card.addView(rowOf(null, words, action))
                }
                TorrentArt.Kind.LINE -> {
                    big.textSize = 19f
                    card.addView(rowOf(null, words, action).apply { addView(big, 1, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }) })
                    card.addView(pic, LinearLayout.LayoutParams(-1, dp(5)).apply { bottomMargin = dp(8) })
                }
                // As wide as the pictures under it, so all names start on one line.
                else -> card.addView(rowOf(FrameLayout(a).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(84), -2)
                    addView(pic, FrameLayout.LayoutParams(dp(44), -2, Gravity.CENTER))
                }, words, action))
            }
            return pic
        }

        private fun resources() = a.resources.configuration

        fun bind(j: Job) {
            job = j
            title.line = j.name
            val size = if (j.size > 0) formatSize(j.size) else null
            val paused = j.state == St.PAUSED
            val left = timeLeft(j)
            when {
                j.state == St.READY -> {
                    meta.line = listOfNotNull(str(R.string.pg_dl_ready), size, DownloadTags.line(a, j.raw)).joinToString(" · ")
                    if (j.uri != null && j.uri != pictured) {
                        pictured = j.uri
                        picture?.let { p -> runCatching { Glide.with(p).load(j.uri).centerCrop().into(p) } }
                    }
                }
                j.state == St.FAILED -> meta.line = str(R.string.dl_failed)
                hero -> {
                    meta.line = listOfNotNull(TorrentText.resolution(j.raw), j.ext, size, if (j.torrent) null else DownloadTags.line(a, j.raw)).joinToString(" · ")
                    speed.line = if (j.rate > 0 || j.torrent) str(R.string.fp_dl_speed, formatSize(j.rate)) else "–"
                    time.line = left ?: "–"
                    extra.line = j.peers.toString()
                    note.line = j.stopped ?: listOfNotNull(
                        if (look != TorrentLook.POPCORN && j.torrent) TorrentText.eta(a, j.left, j.rate) else null,
                        if (j.torrent && (look == TorrentLook.POPCORN || look == TorrentLook.RACE)) str(R.string.tf_peers, j.peers) else null,
                        if (look == TorrentLook.POPCORN) size else null,
                    ).joinToString(" · ")
                    note.shownIf(note.text.isNotEmpty())
                }
                else -> {
                    val part = if (look == TorrentLook.GRAPH) null else "${j.pct}%"
                    meta.line = when {
                        j.stopped != null -> listOfNotNull(part, j.stopped, size)
                        j.rate > 0 -> listOfNotNull(part, str(R.string.fp_dl_speed, formatSize(j.rate)), left)
                        j.torrent -> listOfNotNull(part, str(R.string.tf_eta_unknown))
                        else -> listOfNotNull(part, size)
                    }.joinToString(" · ")
                }
            }
            val shade = if (paused && !hero && look != TorrentLook.POPCORN) Neo.violet(a) else artInk
            art?.bind(j.pct, if (paused) TorrentArt.State.PAUSED else TorrentArt.State.RUNNING,
                moving = hero && look != TorrentLook.TICKET && j.stopped == null, color = shade)
            ticket?.color = shade
            big.line = "${j.pct}%"
            val (icon, word) = when {
                j.state == St.READY -> R.drawable.neon_play to R.string.tf_watch
                j.state == St.FAILED -> R.drawable.pi_close to R.string.dl_remove
                !j.torrent -> R.drawable.pi_close to R.string.cancel
                paused -> R.drawable.neon_play to R.string.resume
                else -> R.drawable.neon_pause to R.string.pause
            }
            action.contentDescription = "${str(word)}, ${j.name}"
            mainText.line = str(word)
            card.contentDescription = listOf(title.text, if (hero) "${j.pct}%, ${note.text}" else meta.text).joinToString(", ")
            if (icon != shownIcon) {
                shownIcon = icon
                action.setImageResource(icon)
                mainText.setCompoundDrawablesRelative(Neo.inlineIcon(a, icon, ink, 22), null, null, null)
            }
        }
    }

    // ---------------------------------------------------------------- what can be done with one download

    private fun open(j: Job) {
        when (j.state) {
            St.READY -> watch(j)
            St.FAILED -> options(j)
            else -> openPopcorn(j.key)
        }
    }

    /** Plays a finished download, or the part of a torrent that is already here. */
    private fun watch(j: Job) {
        val h = j.handle
        val uri = j.uri
        when {
            uri != null -> play(uri, j.name)
            h != null -> {
                if (j.state != St.READY) TorrentEngine.sequential(h)
                val f = TorrentEngine.mainMedia(h)
                if (f == null || !f.exists()) { toast(str(R.string.tr_no_media)); return }
                if (j.state != St.READY) toast(str(R.string.tf_play_partial))
                play(Uri.fromFile(f), f.name)
            }
        }
    }

    private fun pauseOrResume(j: Job) {
        val h = j.handle ?: return
        if (!j.open) return
        runCatching {
            if (h.status().flags().and_(TorrentFlags.PAUSED).to_int() != 0) {
                h.setFlags(TorrentFlags.AUTO_MANAGED)
                h.resume()
                TorrentService.start(a)
                toast(str(R.string.tf_awake))
            } else {
                h.unsetFlags(TorrentFlags.AUTO_MANAGED)
                h.pause()
                toast(str(R.string.tf_napping))
            }
        }
        // The engine needs a moment before it reports the new state.
        handler.postDelayed({ read() }, 150)
    }

    private fun options(j: Job) {
        val items = ArrayList<Pair<Afterlight.Option, () -> Unit>>()
        if (j.state == St.READY || j.torrent) items += Afterlight.Option(str(R.string.tl_watch), icon = R.drawable.ic_play) to { watch(j) }
        if (j.torrent && j.open) items += Afterlight.Option(str(if (j.state == St.PAUSED) R.string.resume else R.string.pause),
            icon = if (j.state == St.PAUSED) R.drawable.ic_play else R.drawable.ic_pause) to { pauseOrResume(j) }
        if (j.torrent && j.state == St.RUN) items += Afterlight.Option(str(R.string.tr_extra_trackers), icon = R.drawable.ic_tune) to { j.handle?.let { askExtraTrackers(it) } }
        val word = when { !j.open && j.handle == null -> R.string.dl_remove; !j.torrent -> R.string.cancel; else -> R.string.remove }
        items += Afterlight.Option(str(word), icon = R.drawable.ic_delete, danger = true) to { remove(j) }
        Afterlight.menu(a, j.name, items.map { it.first }) { items[it].second() }
    }

    /** Finished files stay on the phone; they only leave this list. Work that would be lost asks first. */
    private fun remove(j: Job) {
        val h = j.handle
        if (h != null) {
            MaterialAlertDialogBuilder(a)
                .setTitle(R.string.tf_bye_title)
                .setMessage(str(R.string.tf_bye_msg, "${j.pct}%"))
                .setPositiveButton(R.string.tf_bye_all) { _, _ -> removeTorrent(h, true) }
                .setNeutralButton(R.string.tf_bye_keep) { _, _ -> removeTorrent(h, false) }
                .setNegativeButton(R.string.tf_bye_no, null)
                .show()
            return
        }
        fun go() {
            val id = j.key.drop(1)
            when (j.key[0]) {
                't' -> TorrentEngine.forgetPublished(a, id)
                'j' -> FetchService.removeJob(a, id)
                else -> {
                    if (j.state != St.READY) runCatching { (a.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(id.toLong()) }
                    DownloadStore.remove(a, id.toLong())
                }
            }
            read()
        }
        if (!j.open) { go(); return }
        MaterialAlertDialogBuilder(a)
            .setTitle(R.string.tf_bye_title)
            .setMessage(str(R.string.tf_bye_msg, "${j.pct}%"))
            .setPositiveButton(R.string.pg_dl_stop) { _, _ -> go() }
            .setNegativeButton(R.string.tf_bye_no, null)
            .show()
    }

    private fun removeTorrent(h: TorrentHandle, deleteFiles: Boolean) {
        io.execute {
            val hex = TorrentEngine.hex(h)
            val failure = runCatching { TorrentEngine.remove(a.applicationContext, h, deleteFiles) }.exceptionOrNull()
            prefs.edit().remove("pct_$hex").apply()
            handler.post { if (!gone) { if (failure != null) showError(failure) else read() } }
        }
    }

    private fun askExtraTrackers(h: TorrentHandle) {
        MaterialAlertDialogBuilder(a)
            .setTitle(R.string.tr_extra_trackers)
            .setMessage(R.string.tr_extra_trackers_disclosure)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tr_extra_trackers_add) { _, _ ->
                io.execute {
                    val result = runCatching { TorrentEngine.addExtraTrackers(h) }
                    handler.post {
                        if (gone) return@post
                        result.fold(onSuccess = { added ->
                            toast(str(when (added) {
                                TorrentEngine.ExtraTrackersResult.ADDED -> R.string.tr_extra_trackers_added
                                TorrentEngine.ExtraTrackersResult.ALREADY_PRESENT -> R.string.tr_extra_trackers_present
                                TorrentEngine.ExtraTrackersResult.WAIT_FOR_METADATA -> R.string.tr_extra_trackers_wait
                                TorrentEngine.ExtraTrackersResult.PRIVATE -> R.string.tr_extra_trackers_private
                                TorrentEngine.ExtraTrackersResult.INACTIVE -> R.string.tr_extra_trackers_inactive
                            }))
                        }, onFailure = { showError(it) })
                    }
                }
            }
            .show()
    }

    /** From the notification's "Watch" button. */
    fun playFromNotif(hex: String) {
        io.execute {
            runCatching { TorrentEngine.ensure(a.applicationContext) }
            var uri: Uri? = null
            var name = ""
            for (n in 0 until 20) {
                val h = TorrentEngine.find(hex)
                val f = h?.let { TorrentEngine.mainMedia(it) }?.takeIf { it.exists() }
                val saved = TorrentEngine.published(a).lastOrNull { it.hex == hex }
                if (saved != null) { uri = saved.uri; name = saved.name } else if (f != null) { uri = Uri.fromFile(f); name = f.name }
                if (uri != null) break
                try { Thread.sleep(250) } catch (_: InterruptedException) { return@execute }
            }
            handler.post { if (!gone) uri?.let { play(it, name) } ?: toast(str(R.string.tr_no_media)) }
        }
    }

    /** Right swipe pauses or resumes, left swipe removes; tap opens, long press shows everything it can do. */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachSwipe(r: Line) {
        val slop = ViewConfiguration.get(a).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var dragging = false
        var longDone = false
        val longPress = Runnable {
            longDone = true
            r.card.isPressed = false
            r.card.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            options(r.job)
        }
        r.card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; dragging = false; longDone = false
                    v.isPressed = true
                    handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && !longDone && abs(dx) > slop && abs(dx) > abs(dy)) {
                        dragging = true
                        swiping = true
                        handler.removeCallbacks(longPress)
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        r.under.visibility = View.VISIBLE
                        if (r.flat) v.setBackgroundColor(UiColors.background(a))
                    } else if (!dragging && abs(dy) > slop) {
                        handler.removeCallbacks(longPress)
                    }
                    if (dragging) {
                        val canNap = r.job.torrent && r.job.open
                        v.translationX = if (dx > 0 && !canNap) 0f else dx
                        r.underL.alpha = if (dx > 0 && canNap) 1f else 0f
                        r.underR.alpha = if (dx < 0) 1f else 0f
                        r.underL.text = str(if (r.job.state == St.PAUSED) R.string.tf_wake else R.string.tf_swipe_nap)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    v.isPressed = false
                    if (dragging) {
                        val dx = if (e.actionMasked == MotionEvent.ACTION_UP) v.translationX else 0f
                        val far = v.width * 0.3f
                        v.animate().translationX(0f).setDuration(200).withEndAction {
                            r.under.visibility = View.INVISIBLE
                            if (r.flat) v.background = null
                            swiping = false
                            if (dx > far) pauseOrResume(r.job) else if (dx < -far) remove(r.job)
                        }.start()
                    } else if (!longDone && e.actionMasked == MotionEvent.ACTION_UP) {
                        open(r.job)
                    }
                    dragging = false
                }
            }
            true
        }
    }

    // ---------------------------------------------------------------- popcorn: one download, full screen

    private var popcorn: PopcornScreen? = null
    /** Kept over a rotation by whoever shows this page. */
    var popcornKey: String? = null
    private var leaving = false

    private fun openPopcorn(key: String) {
        popcornKey = key
        refreshPopcorn()
    }

    private fun refreshPopcorn() {
        val key = popcornKey ?: return
        val state = jobs.firstOrNull { it.key == key }?.takeIf { it.state != St.FAILED }?.let { popcornState(it) }
        if (state == null) {
            popcornKey = null
            popcorn?.close()
            return
        }
        val screen = popcorn ?: PopcornScreen(a, key) {
            popcorn = null
            if (!leaving) popcornKey = null
        }.also { popcorn = it }
        screen.bind(state)
    }

    private fun popcornState(j: Job): PopcornScreen.State {
        if (j.state == St.READY) return PopcornScreen.State(j.name, 100, str(R.string.dl_done), str(R.string.pc_ready),
            moving = false, done = true, button = str(R.string.tf_watch)) { popcorn?.close(); watch(j) }
        val still = j.stopped != null
        val side = j.stopped ?: timeLeft(j)?.let { str(R.string.fp_dl_time_left, it) + "\n" + str(R.string.fp_dl_speed, formatSize(j.rate)) }
            ?: if (j.torrent) str(R.string.tf_eta_unknown) else if (j.size > 0) "${formatSize(j.size - j.left)} / ${formatSize(j.size)}" else ""
        val line = str(if (still) R.string.pc_paused else R.string.pc_line)
        return if (j.torrent) PopcornScreen.State(j.name, j.pct, side, line, moving = !still, done = false,
            button = str(if (j.state == St.PAUSED) R.string.resume else R.string.pause)) { pauseOrResume(j) }
        else PopcornScreen.State(j.name, j.pct, side, line, moving = !still, done = false, button = str(R.string.pc_background)) { popcorn?.close() }
    }

    // Last, so that everything above exists when the page is built.
    init {
        view.addView(body, ViewGroup.LayoutParams(-1, -2))
        build()
        a.lifecycle.addObserver(this)
    }
}
