package com.drishya.player

import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import java.util.Locale
import java.util.concurrent.Executors

/** Link and torrent downloader. */
class DownloaderActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TAB = "tab"
        /** From the Paste-a-link widget: read the clipboard once the window has focus (Android allows it only then). */
        const val EXTRA_PASTE = "paste"
        private const val STATE_POPCORN = "popcorn"
        const val TAB_LINK = 0
        // Keep the legacy ID used by existing torrent notifications.
        const val TAB_TORRENT = 2
        private val URL_RE = Regex("https?://\\S+")
        /** Width of a ticket's tear-off part, in dp. */
        private const val STUB = 102
    }

    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var urlBox: EditText
    private lateinit var probeBar: View
    private lateinit var result: View
    private lateinit var list: LinearLayout
    private lateinit var none: View
    private lateinit var pageLink: View
    private lateinit var pageTorrent: View
    private lateinit var trList: LinearLayout
    private lateinit var trMagnet: EditText
    private var info: LinkInfo? = null
    private var probeSerial = 0
    private var quality = 0
    private var downloaderResumed = false
    private var torrentServicePending = false
    private val prefs by lazy { getSharedPreferences("downloads", MODE_PRIVATE) }

    private val refresher = object : Runnable {
        override fun run() {
            if (pageLink.visibility == View.VISIBLE) renderDownloads()
            if (pageTorrent.visibility == View.VISIBLE) renderTorrents()
            refreshPopcorn()
            handler.postDelayed(this, 1000)
        }
    }

    private val pickTorrent = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) addTorrentUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppAppearance.applyPalette(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_downloader)
        UiKit.fitSystemBars(findViewById<ViewGroup>(android.R.id.content).getChildAt(0))
        findViewById<View>(R.id.dl_back).setOnClickListener { leave() }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        urlBox = findViewById(R.id.dl_url)
        probeBar = findViewById(R.id.dl_probe)
        result = findViewById(R.id.dl_result)
        list = findViewById(R.id.dl_list)
        none = findViewById(R.id.dl_none)
        pageLink = findViewById(R.id.page_link)
        pageTorrent = findViewById(R.id.page_torrent)
        trList = findViewById(R.id.tr_list)
        trMagnet = findViewById(R.id.tr_magnet)
        findViewById<View>(R.id.tr_paste).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            trMagnet.setText(Regex("magnet:\\?\\S+").find(text)?.value ?: text.trim())
        }
        findViewById<View>(R.id.tr_add).setOnClickListener { addMagnet(trMagnet.text.toString().trim()) }
        trMagnet.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_GO) {
                addMagnet(trMagnet.text.toString().trim())
                true
            } else false
        }
        findViewById<View>(R.id.tr_open).setOnClickListener {
            try {
                pickTorrent.launch(arrayOf("application/x-bittorrent", "application/octet-stream"))
            } catch (_: Exception) {
            }
        }
        setupTorrentFun()
        findViewById<View>(R.id.dl_thumb_box).clipToOutline = true

        val tabs = findViewById<TabLayout>(R.id.dl_tabs)
        // Remote Config can switch either kind off without an app update.
        val linkOn = RemoteSwitches.linkDownloader()
        val torrentOn = RemoteSwitches.torrent()
        if (!linkOn && !torrentOn) {
            android.widget.Toast.makeText(this, R.string.rc_dl_off, android.widget.Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (linkOn) tabs.addTab(tabs.newTab().setText(R.string.dl_tab_link).setTag(TAB_LINK))
        if (torrentOn) tabs.addTab(tabs.newTab().setText(R.string.dl_tab_torrent).setTag(TAB_TORRENT))
        if (tabs.tabCount < 2) tabs.visibility = View.GONE
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) = showTab(t.tag as? Int ?: TAB_LINK)
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })

        findViewById<View>(R.id.dl_paste).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            val url = URL_RE.find(text)?.value ?: text
            urlBox.setText(url.trim())
            urlBox.setSelection(urlBox.text.length)
            probe()
        }
        urlBox.doAfterTextChanged {
            probeSerial++
            info = null
            probeBar.visibility = View.GONE
            result.visibility = View.GONE
        }
        findViewById<View>(R.id.dl_check).setOnClickListener { probe() }
        urlBox.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_GO) {
                probe()
                true
            } else false
        }
        findViewById<View>(R.id.dl_go).setOnClickListener { startDownload() }
        findViewById<View>(R.id.dl_play).setOnClickListener { playResult() }
        findViewById<View>(R.id.dl_thumb_box).setOnClickListener { playResult() }

        selectTab(intent.getIntExtra(EXTRA_TAB, TAB_LINK))
        popcornKey = savedInstanceState?.getString(STATE_POPCORN)
        wifiButton()
        if (savedInstanceState == null) handleShare(intent)
    }

    /** Opened from a notification or a share, the Downloader is alone in its task: go to the app, not out of it. */
    private fun leave() {
        if (isTaskRoot) {
            startActivity(Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        downloaderResumed = true
        startPendingTorrentService()
        handler.post(refresher)
    }

    override fun onPause() {
        downloaderResumed = false
        handler.removeCallbacks(refresher)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_POPCORN, popcornKey)
    }

    override fun onDestroy() {
        leaving = true
        popcorn?.close()
        io.shutdownNow()
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    /** Vere app nunchi "Share → Lotus Play" chesina link, magnet, .torrent file. */
    private var pastePending = false

    /** Copied magnet → Torrent tab with it filled in; copied link → Link tab, checked straight away. */
    private fun pasteFromClipboard() {
        val text = try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        } catch (_: Throwable) {
            ""
        }
        val magnet = Regex("magnet:\\?\\S+").find(text)?.value
        val url = URL_RE.find(text)?.value
        when {
            magnet != null && RemoteSwitches.torrent() -> {
                selectTab(TAB_TORRENT)
                trMagnet.setText(magnet)
            }
            url != null && RemoteSwitches.linkDownloader() -> {
                selectTab(TAB_LINK)
                urlBox.setText(url)
                urlBox.setSelection(urlBox.text.length)
                probe()
            }
            else -> android.widget.Toast.makeText(this, R.string.wg_paste_empty, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun handleShare(i: Intent?) {
        if (i == null) return
        if (i.hasExtra(EXTRA_TAB)) selectTab(i.getIntExtra(EXTRA_TAB, TAB_LINK))
        if (i.getBooleanExtra(EXTRA_PASTE, false)) {
            i.removeExtra(EXTRA_PASTE)
            pastePending = true
            if (hasWindowFocus()) { pastePending = false; pasteFromClipboard() }
            return
        }
        i.getStringExtra(TorrentEngine.EXTRA_PLAY_HASH)?.let {
            i.removeExtra(TorrentEngine.EXTRA_PLAY_HASH)
            selectTab(TAB_TORRENT)
            playFromNotif(it)
            return
        }
        if (i.action == Intent.ACTION_VIEW) {
            val data = i.data ?: return
            selectTab(TAB_TORRENT)
            if (data.scheme == "magnet") addMagnet(data.toString()) else addTorrentUri(data)
            return
        }
        if (i.action != Intent.ACTION_SEND) return
        if (i.type == "application/x-bittorrent") {
            @Suppress("DEPRECATION")
            val file = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
            selectTab(TAB_TORRENT)
            addTorrentUri(file)
            return
        }
        val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        Regex("magnet:\\?\\S+").find(text)?.value?.let {
            selectTab(TAB_TORRENT)
            addMagnet(it)
            return
        }
        val url = URL_RE.find(text)?.value ?: return
        selectTab(TAB_LINK)
        urlBox.setText(url)
        probe()
    }

    private fun selectTab(t: Int) {
        val tabs = findViewById<TabLayout>(R.id.dl_tabs)
        val tab = (0 until tabs.tabCount).asSequence()
            .mapNotNull { tabs.getTabAt(it) }
            .firstOrNull { it.tag == t } ?: tabs.getTabAt(0) ?: return
        if (tabs.selectedTabPosition == tab.position) showTab(tab.tag as? Int ?: TAB_LINK)
        else tab.select()
    }

    private fun showTab(t: Int) {
        pageLink.visibility = if (t == TAB_LINK) View.VISIBLE else View.GONE
        pageTorrent.visibility = if (t == TAB_TORRENT) View.VISIBLE else View.GONE
        tintTabs()
        if (t == TAB_TORRENT) {
            if (TorrentEngine.hasSaved(this)) {
                io.execute {
                    try {
                        TorrentEngine.ensure(applicationContext)
                    } catch (e: Throwable) {
                        handler.post { showError(e) }
                    }
                }
            }
            renderTorrents()
            handler.post { if (hasWindowFocus()) checkClip() }
        }
    }

    // ================================================================ Torrents

    private fun askNotif() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
    }

    private fun onTorrentQueued() {
        CrashDiagnostics.torrentStage(this, CrashDiagnostics.TORRENT_QUEUED)
        torrentServicePending = true
        startPendingTorrentService()
    }

    private fun startPendingTorrentService() {
        // A document picker or a permission prompt can pause this activity.
        // Start the service from the visible downloader, not the engine thread.
        if (!torrentServicePending || !downloaderResumed || isFinishing || isDestroyed) return
        torrentServicePending = false
        TorrentService.start(this)
        askNotif()
    }

    private fun addMagnet(m: String) {
        if (!Legal.agreed(this, Legal.TORRENT)) { Legal.agree(this, Legal.TORRENT) { addMagnet(m) }; return }
        if (!m.startsWith("magnet:?")) {
            toast(getString(R.string.tr_bad))
            return
        }
        io.execute {
            val ok = try {
                TorrentEngine.addMagnet(applicationContext, m)
            } catch (e: Throwable) {
                handler.post { showError(e) }
                return@execute
            }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (ok == TorrentEngine.AddResult.ADDED) onTorrentQueued()
                toast(getString(when (ok) {
                    TorrentEngine.AddResult.ADDED -> R.string.tr_added
                    TorrentEngine.AddResult.EXISTS -> R.string.tr_exists
                    TorrentEngine.AddResult.INVALID -> R.string.tr_bad
                }))
                if (ok != TorrentEngine.AddResult.INVALID) {
                    trMagnet.setText("")
                    markClipSeen(m)
                    hideClip()
                }
                renderTorrents()
            }
        }
    }

    private fun addTorrentUri(uri: Uri) {
        if (!Legal.agreed(this, Legal.TORRENT)) { Legal.agree(this, Legal.TORRENT) { addTorrentUri(uri) }; return }
        io.execute {
            val ok = try {
                TorrentEngine.addTorrentFile(applicationContext, uri)
            } catch (e: Throwable) {
                handler.post { showError(e) }
                return@execute
            }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (ok == TorrentEngine.AddResult.ADDED) onTorrentQueued()
                toast(getString(when (ok) {
                    TorrentEngine.AddResult.ADDED -> R.string.tr_added
                    TorrentEngine.AddResult.EXISTS -> R.string.tr_exists
                    TorrentEngine.AddResult.INVALID -> R.string.tr_bad
                }))
                renderTorrents()
            }
        }
    }

    /** Error ni screen meeda chupinchi, copy / share cheyyochu. */
    private fun showError(e: Throwable) {
        if (isFinishing || isDestroyed) return
        val text = CrashLog.text(e)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tr_error)
            .setMessage(text.take(900))
            .setPositiveButton(R.string.share) { _, _ ->
                startActivity(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    // ---------------------------------------------------------------- fun torrent UI

    private var trFilter = 0
    private val trRows = HashMap<String, TrRow>()
    private var trKeys = listOf<String>()
    private var swiping = false
    private val wasUnfinished = HashSet<String>()
    private val celebrated = HashSet<String>()
    private val chips = ArrayList<TextView>()
    private var statsBuilt = false
    private lateinit var spValue: TextView
    private lateinit var spLine: TextView
    private lateinit var spGraph: TorrentArt
    private val speeds = ArrayDeque<Long>()
    private var sampledAt = 0L
    private lateinit var spCard: View
    private lateinit var tdCard: View
    private lateinit var tdValue: TextView
    private lateinit var tdLine: TextView
    private lateinit var tdWeek: TextView
    private val tdBars = ArrayList<View>()
    private var mascotAnim: android.animation.ObjectAnimator? = null
    private var clipAnim: android.animation.ObjectAnimator? = null
    private var clipMagnet: String? = null

    private fun setupTorrentFun() {
        findViewById<View>(R.id.tr_clip_go).setOnClickListener {
            clipMagnet?.let { m ->
                markClipSeen(m)
                addMagnet(m)
            }
            hideClip()
        }
        trMagnet.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                val yum = e?.toString()?.trim()?.startsWith("magnet:?") == true
                val t = findViewById<TextView>(R.id.tr_none_title)
                val want = getString(if (yum) R.string.tf_empty_yum else R.string.tf_empty_title)
                if (t.text.toString() != want) {
                    t.text = want
                    if (yum) dance(findViewById(R.id.tr_mascot))
                }
            }
        })
        val chipBox = findViewById<LinearLayout>(R.id.tr_filters)
        repeat(3) { i ->
            val c = TextView(this).apply {
                textSize = 13f
                gravity = Gravity.CENTER
                isFocusable = true
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener {
                    trFilter = i
                    renderTorrents()
                }
            }
            chips += c
            chipBox.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply {
                marginEnd = dp(8)
            })
        }
        look = TorrentLook.current(this)
        buildStats()
        applyLook()
        findViewById<View>(R.id.dl_look).setOnClickListener { chooseLook() }
        val mascot = findViewById<View>(R.id.tr_mascot)
        mascotAnim = android.animation.ObjectAnimator.ofFloat(mascot, View.ROTATION, -10f, 10f).apply {
            duration = 1400
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }
    }

    private fun dance(v: View) {
        v.animate().cancel()
        v.scaleX = 1f
        v.scaleY = 1f
        v.animate().scaleX(1.3f).scaleY(1.3f).setDuration(160).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setInterpolator(android.view.animation.OvershootInterpolator(4f))
                .setDuration(420).start()
        }.start()
    }

    // ---- clipboard magnet card

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pastePending) { pastePending = false; pasteFromClipboard() }
        if (hasFocus && pageTorrent.visibility == View.VISIBLE) checkClip()
    }

    private fun markClipSeen(m: String) = prefs.edit().putString("clip_seen", m.hashCode().toString()).apply()

    private fun checkClip() {
        val text = try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        } catch (_: Throwable) {
            ""
        }
        val m = Regex("magnet:\\?\\S+").find(text)?.value
        if (m == null || prefs.getString("clip_seen", "") == m.hashCode().toString()) {
            hideClip()
            return
        }
        clipMagnet = m
        val card = findViewById<View>(R.id.tr_clip)
        if (card.visibility == View.VISIBLE) return
        card.visibility = View.VISIBLE
        card.alpha = 0f
        card.translationY = -dp(16).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(260).start()
        clipAnim = android.animation.ObjectAnimator.ofFloat(findViewById(R.id.tr_clip_icon), View.ROTATION, -14f, 14f).apply {
            duration = 900
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }
    }

    private fun hideClip() {
        clipAnim?.cancel()
        findViewById<View>(R.id.tr_clip).visibility = View.GONE
    }

    // ---- speed meter + daily stats

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun buildStats() {
        if (statsBuilt) return
        statsBuilt = true
        // Speed graph (only in that look)
        val sp = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        spValue = label("0 B/s", 42f, look.accent(this)).apply { typeface = Fonts.heading(this@DownloaderActivity); maxLines = 1 }
        spLine = label("", 13f, UiColors.muted(this))
        spGraph = TorrentArt(this, TorrentArt.Kind.GRAPH, look.accent(this))
        sp.addView(spValue)
        sp.addView(spLine)
        sp.addView(spGraph, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(118)).apply { topMargin = dp(6) })
        spCard = sp
        findViewById<LinearLayout>(R.id.tr_stats).addView(sp)
        // Today and this week, under the list
        val td = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tcol.addView(label(getString(R.string.tf_today), 12f, UiColors.muted(this@DownloaderActivity)))
        tdValue = label("0 MB", 20f, UiColors.text(this@DownloaderActivity), true)
        tcol.addView(tdValue)
        tdLine = label("", 12f, UiColors.muted(this@DownloaderActivity))
        tcol.addView(tdLine)
        tdWeek = label("", 12f, UiColors.muted(this@DownloaderActivity))
        tcol.addView(tdWeek)
        td.addView(tcol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val week = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        repeat(7) {
            val v = View(this)
            tdBars += v
            week.addView(v, LinearLayout.LayoutParams(dp(7), dp(4)).apply { marginStart = dp(4) })
        }
        td.addView(week, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        tdCard = td
        findViewById<LinearLayout>(R.id.tr_foot).addView(td)
    }

    private fun bindStats(any: Boolean, rate: Long) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - sampledAt >= 900) {
            sampledAt = now
            speeds.addLast(rate)
            while (speeds.size > 60) speeds.removeFirst()
        }
        spCard.visibility = if (any && look == TorrentLook.GRAPH) View.VISIBLE else View.GONE
        spGraph.graph(LongArray(60 - speeds.size) + speeds.toLongArray(), moving = rate > 0)
        spValue.text = formatSize(rate) + "/s"
        val lvl = TorrentText.speedLevel(rate)
        spLine.text = getString(
            when (lvl) {
                0 -> R.string.tf_sp0
                1 -> R.string.tf_sp1
                2 -> R.string.tf_sp2
                3 -> R.string.tf_sp3
                else -> R.string.tf_sp4
            }
        )

        val today = TorrentStats.today(this)
        val week = TorrentStats.week(this)
        val sum = week.sum()
        tdCard.visibility = if (sum > 0) View.VISIBLE else View.GONE
        if (sum <= 0) return
        tdValue.text = formatSize(today)
        tdLine.text = when {
            today >= 1_500_000_000L -> getString(R.string.tf_today_movies,
                String.format(Locale.US, "%.1f", today / 1_500_000_000.0).removeSuffix(".0"))
            today >= 300_000_000L -> getString(R.string.tf_today_eps, (today / 300_000_000L).toInt())
            else -> getString(R.string.tf_today_warm)
        }
        tdWeek.text = getString(R.string.tf_week, formatSize(sum))
        val max = week.maxOrNull()?.coerceAtLeast(1) ?: 1
        tdBars.forEachIndexed { i, v ->
            v.layoutParams = v.layoutParams.apply { height = dp(4) + (dp(40) * week[i] / max).toInt() }
        }
    }

    // ---- list

    private inner class TrRow(val hex: String, val hero: Boolean) {
        private val ctx = this@DownloaderActivity
        val root = FrameLayout(ctx)
        val back = LinearLayout(ctx)
        val backL = label(getString(R.string.tf_swipe_nap), 13f, UiColors.text(ctx), true)
        val backR = label(getString(R.string.tf_swipe_bye), 13f, UiColors.text(ctx), true)
        val card = LinearLayout(ctx)
        private val title = label("", if (hero) 20f else 15f, UiColors.text(ctx)).apply {
            typeface = if (hero) Fonts.heading(ctx) else Fonts.body(ctx, 600)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        private val meta = label("", 13f, UiColors.muted(ctx))
        private val note = label("", 13f, UiColors.muted(ctx))
        private val big = label("", if (hero) 46f else 19f, look.accent(ctx)).apply { typeface = Fonts.heading(ctx); maxLines = 1 }
        private val speed = value(19f)
        private val time = value(19f)
        private val extra = value(19f)
        private val action = iconButton(R.drawable.neon_pause)
        private val more = iconButton(R.drawable.neon_more).apply {
            contentDescription = getString(R.string.tl_options)
            imageTintList = android.content.res.ColorStateList.valueOf(UiColors.muted(ctx))
            setOnClickListener { options(this@TrRow) }
        }
        private val mainText = label("", 15f, look.accent(ctx))
        private val art: TorrentArt
        private var ticket: TicketShape? = null
        var handle: org.libtorrent4j.TorrentHandle? = null
        var ext: String? = null
        var name = ""
        var pct = 0
        private var shownIcon = 0

        /** Rows without a card of their own get the page colour while they slide over the swipe hints. */
        val flat get() = ticket == null

        init {
            back.apply {
                background = ContextCompat.getDrawable(ctx, R.drawable.bg_swipe)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), 0, dp(20), 0)
                addView(backL, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(backR)
                visibility = View.INVISIBLE
            }
            root.addView(back, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            card.orientation = LinearLayout.VERTICAL
            art = if (hero) buildHero() else buildSmall()
            root.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            action.setOnClickListener { act() }
            attachSwipe(this)
            // Touches are handled in attachSwipe; this one is for TalkBack and keyboards.
            card.setOnClickListener { openRow(this) }
        }

        private fun act() {
            val h = handle ?: return
            if (isDone(h)) playTorrent(h) else napToggle(h)
        }

        private fun value(size: Float) = label("", size, UiColors.text(ctx)).apply { typeface = Fonts.heading(ctx); maxLines = 1 }

        private fun iconButton(res: Int) = android.widget.ImageButton(ctx).apply {
            setBackgroundResource(R.drawable.bg_icon_ripple)
            setImageResource(res)
            setPadding(dp(11), dp(11), dp(11), dp(11))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        private fun column() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        private fun stat(v: TextView, name: Int) = column().apply {
            addView(v)
            addView(label(getString(name), 12f, UiColors.muted(ctx)))
        }

        private fun pill(accent: Boolean, inside: View) = FrameLayout(ctx).apply {
            background = outline(if (accent) look.accent(ctx) else UiColors.line(ctx), accent)
            isFocusable = true
            addView(inside, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }

        private fun titles(right: View? = null) = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(column().apply { addView(title); addView(meta) }, LinearLayout.LayoutParams(0, -2, 1f))
            right?.let { addView(it, LinearLayout.LayoutParams(dp(44), dp(44))) }
        }

        private fun buildHero(): TorrentArt {
            if (look == TorrentLook.TICKET) return heroTicket()
            val kind = when (look) {
                TorrentLook.RING -> TorrentArt.Kind.RING
                TorrentLook.RACE -> TorrentArt.Kind.RACE
                else -> TorrentArt.Kind.TUB
            }
            val a = TorrentArt(ctx, kind, look.accent(ctx))
            card.addView(titles())
            if (look == TorrentLook.RACE) {
                val wide = minOf(resources.configuration.screenWidthDp - 32, 420)
                card.addView(a, LinearLayout.LayoutParams(dp(wide), -2).apply { topMargin = dp(8); gravity = Gravity.CENTER_HORIZONTAL })
                big.textSize = 19f
                card.addView(LinearLayout(ctx).apply {
                    listOf(stat(big, R.string.tl_done), stat(speed, R.string.tl_speed), stat(time, R.string.tl_flag)).forEach {
                        addView(it, LinearLayout.LayoutParams(0, -2, 1f))
                    }
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            } else {
                val side = minOf(184, (resources.configuration.screenWidthDp - 32) / 2)
                val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
                val stats = column()
                fun add(v: View, gap: Int = 10) = stats.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) })
                if (look == TorrentLook.RING) {
                    row.addView(FrameLayout(ctx).apply {
                        addView(a, FrameLayout.LayoutParams(-1, -1))
                        addView(column().apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                            big.gravity = Gravity.CENTER
                            addView(big)
                            addView(label(getString(R.string.tl_done), 12f, UiColors.muted(ctx)).apply { gravity = Gravity.CENTER })
                        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                    }, LinearLayout.LayoutParams(dp(side), dp(side)))
                    big.setTextColor(UiColors.text(ctx))
                    speed.setTextColor(look.accent(ctx))
                    add(stat(speed, R.string.tl_speed), 0)
                    add(stat(time, R.string.tl_left))
                    add(stat(extra, R.string.tl_peers))
                } else {
                    row.addView(a, LinearLayout.LayoutParams(dp(side), -2))
                    add(stat(big, R.string.tl_tub_full), 0)
                    add(stat(speed, R.string.tl_pop_speed))
                    add(stat(time, R.string.tl_movie_time))
                }
                row.addView(stats, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(20) })
                card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            }
            card.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

            mainText.typeface = Fonts.body(ctx, 700)
            mainText.gravity = Gravity.CENTER_VERTICAL
            mainText.compoundDrawablePadding = dp(8)
            val watch = label(getString(R.string.tl_watch), 15f, UiColors.text(ctx)).apply {
                typeface = Fonts.body(ctx, 600)
                gravity = Gravity.CENTER_VERTICAL
                compoundDrawablePadding = dp(8)
                setCompoundDrawablesRelative(small(R.drawable.neon_play, UiColors.text(ctx)), null, null, null)
            }
            card.addView(LinearLayout(ctx).apply {
                addView(pill(true, mainText).apply { setOnClickListener { act() } }, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(pill(false, watch).apply {
                    NeonIcons.onTouch(this)
                    setOnClickListener { handle?.let { playPartial(it) } }
                }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(10) })
                more.setImageResource(R.drawable.neon_tune)
                more.imageTintList = android.content.res.ColorStateList.valueOf(UiColors.text(ctx))
                more.background = outline(UiColors.line(ctx), false)
                addView(more, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(10) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            return a
        }

        private fun ticketCard(main: View, stub: View) {
            ticket = TicketShape(ctx, dp(STUB), look.accent(ctx))
            card.background = ticket
            card.orientation = LinearLayout.HORIZONTAL
            main.setPadding(dp(16), dp(14), dp(16), dp(14))
            card.addView(main, LinearLayout.LayoutParams(0, -2, 1f).apply { gravity = Gravity.CENTER_VERTICAL })
            card.addView(stub, LinearLayout.LayoutParams(dp(STUB), -2).apply { gravity = Gravity.CENTER_VERTICAL })
        }

        private fun heroTicket(): TorrentArt {
            val a = TorrentArt(ctx, TorrentArt.Kind.BARCODE, look.accent(ctx))
            val main = column()
            main.addView(titles(more))
            main.addView(LinearLayout(ctx).apply {
                listOf(speed to R.string.tl_speed, time to R.string.tl_show, extra to R.string.tl_peers).forEachIndexed { i, (v, name) ->
                    v.textSize = 14f
                    v.typeface = Fonts.body(ctx, 600)
                    addView(column().apply {
                        addView(label(getString(name), 12f, UiColors.muted(ctx)).apply { Neo.fit(this, 12f) })
                        addView(v)
                    }, LinearLayout.LayoutParams(0, -2, if (i == 2) .7f else 1.1f))
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            main.addView(a, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
            main.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            big.textSize = 28f
            big.gravity = Gravity.CENTER
            action.background = outline(look.accent(ctx), false)
            val watch = label(getString(R.string.tl_watch), 15f, UiColors.text(ctx)).apply {
                typeface = Fonts.body(ctx, 600)
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_icon_ripple)
                isFocusable = true
                setOnClickListener { handle?.let { playPartial(it) } }
            }
            ticketCard(main, column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(big)
                addView(action, LinearLayout.LayoutParams(dp(46), dp(46)).apply { topMargin = dp(8) })
                addView(watch, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(4) })
            })
            return a
        }

        private fun buildSmall(): TorrentArt {
            val kind = when (look) {
                TorrentLook.POPCORN -> TorrentArt.Kind.TUB_SMALL
                TorrentLook.RING -> TorrentArt.Kind.RING_SMALL
                TorrentLook.GRAPH -> TorrentArt.Kind.LINE
                TorrentLook.TICKET -> TorrentArt.Kind.BARCODE
                TorrentLook.RACE -> TorrentArt.Kind.LANE
            }
            val a = TorrentArt(ctx, kind, look.accent(ctx))
            val words = column().apply { addView(title); addView(meta) }
            if (look == TorrentLook.TICKET) {
                words.addView(a, LinearLayout.LayoutParams(-1, dp(14)).apply { topMargin = dp(8) })
                ticketCard(words, LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER
                    addView(action, LinearLayout.LayoutParams(dp(44), dp(44)))
                    addView(more, LinearLayout.LayoutParams(dp(44), dp(44)))
                })
                return a
            }
            val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
            if (kind == TorrentArt.Kind.TUB_SMALL || kind == TorrentArt.Kind.RING_SMALL) {
                row.addView(a, LinearLayout.LayoutParams(dp(44), -2).apply { marginEnd = dp(14) })
            }
            if (kind == TorrentArt.Kind.LANE) words.addView(a, LinearLayout.LayoutParams(-1, dp(12)).apply { topMargin = dp(8) })
            row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            if (kind == TorrentArt.Kind.LINE) row.addView(big, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            row.addView(action, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(4) })
            row.addView(more, LinearLayout.LayoutParams(dp(44), dp(44)))
            card.addView(row)
            if (kind == TorrentArt.Kind.LINE) card.addView(a, LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(4) })
            card.setPadding(0, dp(6), 0, dp(6))
            return a
        }

        private fun small(res: Int, tint: Int) = ContextCompat.getDrawable(ctx, res)?.mutate()?.apply { setBounds(0, 0, dp(20), dp(20)); setTint(tint) }

        fun bind(h: org.libtorrent4j.TorrentHandle, st: org.libtorrent4j.TorrentStatus?) {
            handle = h
            if (st != null) {
                if (st.downloadPayloadRate() > 0) {
                    CrashDiagnostics.torrentStage(ctx, CrashDiagnostics.TRANSFER_STARTED)
                } else if (st.numPeers() > 0) {
                    CrashDiagnostics.torrentStage(ctx, CrashDiagnostics.PEER_CONNECTED)
                }
            }
            val raw = (try { h.name } catch (_: Throwable) { null }) ?: st?.name() ?: "Torrent"
            name = TorrentText.clean(raw)
            title.text = name
            val done = TorrentEngine.isReady(h, st)
            val paused = !done && st != null && st.flags().and_(org.libtorrent4j.TorrentFlags.PAUSED).to_int() != 0
            pct = if (done) 100 else ((st?.progress() ?: 0f) * 100).toInt().coerceIn(0, 100)
            val total = st?.totalWanted() ?: 0L
            if (ext == null && total > 0) ext = TorrentEngine.mainMedia(h)?.extension?.uppercase() ?: ""
            val size = if (total > 0) formatSize(total) else null
            val rate = if (paused) 0L else st?.downloadPayloadRate()?.toLong() ?: 0L
            val left = timeLeft(total - (st?.totalWantedDone() ?: 0L), rate)
            val state = st?.state()
            // What stops it from moving, if anything does.
            val stopped = when {
                done -> null
                paused -> getString(R.string.fp_dl_paused)
                WifiOnly.blocked(ctx) -> getString(R.string.dl_wait_wifi)
                state == org.libtorrent4j.TorrentStatus.State.DOWNLOADING_METADATA -> getString(R.string.tf_meta_line)
                state == org.libtorrent4j.TorrentStatus.State.CHECKING_FILES -> getString(R.string.tf_st_check)
                else -> null
            }
            val art = this.art
            val shade = when {
                hero -> look.accent(ctx)
                done -> getColor(R.color.neon_green)
                paused -> getColor(R.color.neon_violet)
                else -> look.accent(ctx)
            }
            art.bind(pct, when { done -> TorrentArt.State.DONE; paused -> TorrentArt.State.PAUSED; else -> TorrentArt.State.RUNNING },
                moving = hero && look != TorrentLook.TICKET && stopped == null && !done, color = shade)
            ticket?.color = shade
            big.text = if (done && !hero) getString(R.string.tl_done) else "$pct%"
            if (hero) {
                meta.text = listOfNotNull(TorrentText.resolution(raw), ext?.ifBlank { null }, size).joinToString(" · ")
                speed.text = getString(R.string.fp_dl_speed, formatSize(rate))
                time.text = left ?: "–"
                extra.text = (st?.numPeers() ?: 0).toString()
                note.text = stopped ?: listOfNotNull(
                    TorrentText.eta(ctx, total - (st?.totalWantedDone() ?: 0L), rate),
                    if (look == TorrentLook.POPCORN || look == TorrentLook.RACE) (st?.numPeers() ?: 0).let { resources.getQuantityString(R.plurals.tf_peers, it, it) } else null,
                ).joinToString(" · ")
            } else {
                if (look == TorrentLook.GRAPH) big.setTextColor(shade)
                val part = if (look == TorrentLook.GRAPH) null else "$pct%"
                meta.text = when {
                    done -> listOfNotNull(getString(R.string.tf_ready_line), size)
                    stopped != null -> listOfNotNull(part, stopped, size)
                    rate <= 0 -> listOfNotNull(part, getString(R.string.tf_eta_unknown))
                    else -> listOfNotNull(part, getString(R.string.fp_dl_speed, formatSize(rate)), left)
                }.joinToString(" · ")
            }
            val icon = if (done || paused) R.drawable.neon_play else R.drawable.neon_pause
            val word = getString(when { done -> R.string.tf_watch; paused -> R.string.resume; else -> R.string.pause })
            action.contentDescription = "$word, $name"
            action.imageTintList = android.content.res.ColorStateList.valueOf(shade)
            mainText.text = word
            if (icon != shownIcon) {
                shownIcon = icon
                action.setImageResource(icon)
                mainText.setCompoundDrawablesRelative(small(icon, shade), null, null, null)
            }
        }
    }

    private fun outline(color: Int, tinted: Boolean) = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = dp(999).toFloat()
        setStroke(maxOf(1, dp(3) / 2), color)
        setColor(if (tinted) androidx.core.graphics.ColorUtils.setAlphaComponent(color, 0x1F) else 0)
    }

    private fun timeLeft(bytes: Long, rate: Long): String? {
        if (rate <= 0) return null
        val min = bytes.coerceAtLeast(0L) / rate / 60 + 1
        return if (min >= 60) getString(R.string.pl_len_hm, (min / 60).toInt(), (min % 60).toInt()) else getString(R.string.pl_len_m, min.toInt())
    }

    /** Everything one download can do, for the looks whose rows have room for a single button. */
    private fun options(r: TrRow) {
        val h = r.handle ?: return
        val done = isDone(h)
        val items = ArrayList<Pair<Afterlight.Option, () -> Unit>>()
        items += Afterlight.Option(getString(R.string.tl_watch), icon = R.drawable.ic_play) to { if (done) playTorrent(h) else playPartial(h) }
        if (!done && !isPaused(h)) items += Afterlight.Option(getString(R.string.tr_extra_trackers), icon = R.drawable.ic_tune) to { askExtraTrackers(h) }
        items += Afterlight.Option(getString(R.string.tl_title), icon = look.icon) to { chooseLook() }
        items += Afterlight.Option(getString(R.string.remove), icon = R.drawable.ic_delete, danger = true) to { askBye(r) }
        Afterlight.menu(this, r.name, items.map { it.first }) { items[it].second() }
    }

    // ---- the five looks

    private var look = TorrentLook.POPCORN
    private var heroHex: String? = null

    private fun chooseLook() = TorrentLook.choose(this) { applyLook(); renderTorrents() }

    private fun applyLook() {
        look = TorrentLook.current(this)
        val accent = look.accent(this)
        trRows.clear()
        trKeys = emptyList()
        findViewById<ImageView>(R.id.tr_mascot).imageTintList = android.content.res.ColorStateList.valueOf(accent)
        findViewById<android.widget.ImageButton>(R.id.tr_add).apply {
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(accent) }
            imageTintList = android.content.res.ColorStateList.valueOf(
                if (androidx.core.graphics.ColorUtils.calculateLuminance(accent) > .3) 0xFF08090D.toInt() else android.graphics.Color.WHITE)
        }
        spValue.setTextColor(accent)
        spGraph.color = accent
        tdBars.forEachIndexed { i, v ->
            v.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(if (i == 6) accent else UiColors.line(this@DownloaderActivity)) }
        }
        tintTabs()
    }

    /** The tab line takes the look's colour on the Torrents page and the app's colour on the Link page. */
    private fun tintTabs() {
        val on = pageTorrent.visibility == View.VISIBLE
        findViewById<TabLayout>(R.id.dl_tabs).setSelectedTabIndicatorColor(if (on) look.accent(this) else UiColors.accent(this))
        findViewById<View>(R.id.dl_look).visibility = if (on) View.VISIBLE else View.GONE
    }

    // ---- popcorn: one download, full screen

    private var popcorn: PopcornScreen? = null
    private var popcornKey: String? = null
    private var leaving = false

    private fun openRow(r: TrRow) {
        val h = r.handle ?: return
        if (isDone(h)) playTorrent(h) else openPopcorn("t" + r.hex)
    }

    private fun openPopcorn(key: String) {
        popcornKey = key
        refreshPopcorn()
    }

    private fun refreshPopcorn() {
        val key = popcornKey ?: return
        val state = if (key.startsWith("t")) torrentState(key.drop(1)) else linkState(key)
        if (state == null) {
            popcornKey = null
            popcorn?.close()
            return
        }
        val screen = popcorn ?: PopcornScreen(this, key) {
            popcorn = null
            if (!leaving) popcornKey = null
        }.also { popcorn = it }
        screen.bind(state)
    }

    private fun torrentState(hex: String): PopcornScreen.State? {
        val h = TorrentEngine.handles.firstOrNull { TorrentEngine.hex(it) == hex && runCatching { it.isValid }.getOrDefault(false) }
        val saved = if (h == null) TorrentEngine.published(this).lastOrNull { it.hex == hex } else null
        val st = runCatching { h?.status() }.getOrNull()
        if (saved != null || (h != null && TorrentEngine.isReady(h, st))) {
            // Finished: the torrent soon turns into a normal file in Movies, so both forms count as done.
            return readyState(TorrentText.clean(saved?.name ?: h?.let { runCatching { it.name }.getOrNull() } ?: st?.name().orEmpty())) {
                popcorn?.close()
                if (saved != null) play(saved.uri) else if (h != null) playTorrent(h)
            }
        }
        if (h == null) return null
        val name = TorrentText.clean(runCatching { h.name }.getOrNull() ?: st?.name() ?: "Torrent")
        val pct = ((st?.progress() ?: 0f) * 100).toInt().coerceIn(0, 100)
        val paused = isPaused(h)
        val wait = !paused && WifiOnly.blocked(this)
        val state = st?.state()
        val rate = st?.downloadPayloadRate()?.toLong() ?: 0L
        val side = when {
            paused -> getString(R.string.fp_dl_paused)
            wait -> getString(R.string.dl_wait_wifi)
            state == org.libtorrent4j.TorrentStatus.State.DOWNLOADING_METADATA -> getString(R.string.tf_st_meta)
            state == org.libtorrent4j.TorrentStatus.State.CHECKING_FILES -> getString(R.string.tf_st_check)
            rate <= 0 -> getString(R.string.tf_eta_unknown)
            else -> {
                val min = ((st?.totalWanted() ?: 0L) - (st?.totalWantedDone() ?: 0L)).coerceAtLeast(0L) / rate / 60 + 1
                val left = if (min >= 60) getString(R.string.pl_len_hm, (min / 60).toInt(), (min % 60).toInt()) else getString(R.string.pl_len_m, min.toInt())
                getString(R.string.fp_dl_time_left, left) + "\n" + getString(R.string.fp_dl_speed, formatSize(rate))
            }
        }
        return PopcornScreen.State(name, pct, side, getString(if (paused || wait) R.string.pc_paused else R.string.pc_line),
            moving = !paused && !wait, done = false, button = getString(if (paused) R.string.resume else R.string.pause)) {
            napToggle(h)
            refreshPopcorn()
        }
    }

    private fun linkState(key: String): PopcornScreen.State? {
        val item = collect().firstOrNull { it.key == key } ?: return null
        val uri = item.uri
        if (uri != null) return readyState(item.name) { popcorn?.close(); play(uri) }
        if (!item.running) return null
        // "42% · 80 MB / 190 MB": the big number already says the first part.
        val side = item.status.removePrefix("${item.progress}%").removePrefix(" · ")
        val waiting = side == getString(R.string.dl_waiting) || side == getString(R.string.dl_wait_wifi)
        return PopcornScreen.State(item.name, item.progress, side, getString(if (waiting) R.string.pc_paused else R.string.pc_line),
            moving = !waiting, done = false, button = getString(R.string.pc_background)) { popcorn?.close() }
    }

    private fun readyState(name: String, watch: () -> Unit) = PopcornScreen.State(name, 100, getString(R.string.dl_done),
        getString(R.string.pc_ready), moving = false, done = true, button = getString(R.string.tf_watch), onButton = watch)

    /** Header switch: downloads wait for Wi-Fi. */
    private fun wifiButton() {
        val b = findViewById<android.widget.ImageButton>(R.id.dl_wifi)
        fun paint() {
            val on = WifiOnly.on(this)
            b.imageTintList = android.content.res.ColorStateList.valueOf(if (on) getColor(R.color.neon_yellow) else UiColors.muted(this))
            b.isSelected = on
            androidx.core.view.ViewCompat.setStateDescription(b, getString(if (on) R.string.state_on else R.string.state_off))
        }
        paint()
        NeonIcons.onTouch(b)
        b.setOnClickListener {
            val on = !WifiOnly.on(this)
            WifiOnly.set(this, on)
            paint()
            Toast.makeText(this, if (on) R.string.dl_wifi_on else R.string.dl_wifi_off, Toast.LENGTH_LONG).show()
        }
    }

    private fun isDone(h: org.libtorrent4j.TorrentHandle) = try { TorrentEngine.isReady(h, h.status()) } catch (_: Throwable) { false }

    private fun isPaused(h: org.libtorrent4j.TorrentHandle) = try {
        h.status().flags().and_(org.libtorrent4j.TorrentFlags.PAUSED).to_int() != 0
    } catch (_: Throwable) {
        false
    }

    private fun napToggle(h: org.libtorrent4j.TorrentHandle) {
        if (isDone(h)) return
        try {
            if (isPaused(h)) {
                h.resume()
                TorrentService.start(this)
                toast(getString(R.string.tf_awake))
            } else {
                h.unsetFlags(org.libtorrent4j.TorrentFlags.AUTO_MANAGED)
                h.pause()
                toast(getString(R.string.tf_napping))
            }
        } catch (_: Throwable) {
        }
        renderTorrents()
    }

    private fun playPartial(h: org.libtorrent4j.TorrentHandle) {
        TorrentEngine.sequential(h)
        val f = TorrentEngine.mainMedia(h)
        if (f == null || !f.exists()) {
            toast(getString(R.string.tr_no_media))
            return
        }
        toast(getString(R.string.tf_play_partial))
        play(Uri.fromFile(f))
    }

    private fun askBye(r: TrRow) {
        val h = r.handle ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tf_bye_title)
            .setMessage(getString(R.string.tf_bye_msg, "${r.pct}%"))
            .setPositiveButton(R.string.tf_bye_all) { _, _ ->
                removeTorrent(h, deleteFiles = true)
            }
            .setNeutralButton(R.string.tf_bye_keep) { _, _ ->
                removeTorrent(h, deleteFiles = false)
            }
            .setNegativeButton(R.string.tf_bye_no, null)
            .show()
    }

    private fun removeTorrent(h: org.libtorrent4j.TorrentHandle, deleteFiles: Boolean) {
        io.execute {
            val failure = runCatching { TorrentEngine.remove(applicationContext, h, deleteFiles) }.exceptionOrNull()
            handler.post {
                if (!isDestroyed) {
                    if (failure != null) showError(failure) else renderTorrents()
                }
            }
        }
    }

    /** Right swipe = nap / wake, left swipe = remove. Tap = play (ready aithe), long press = remove. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun attachSwipe(r: TrRow) {
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var dragging = false
        var longDone = false
        val longPress = Runnable {
            longDone = true
            r.card.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            askBye(r)
        }
        r.card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; dragging = false; longDone = false
                    v.isPressed = true
                    handler.postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                        dragging = true
                        swiping = true
                        handler.removeCallbacks(longPress)
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        r.back.visibility = View.VISIBLE
                        if (r.flat) v.setBackgroundColor(UiColors.background(this))
                    } else if (!dragging && kotlin.math.abs(dy) > slop) {
                        handler.removeCallbacks(longPress)
                    }
                    if (dragging) {
                        v.translationX = dx
                        r.backL.alpha = if (dx > 0) 1f else 0f
                        r.backR.alpha = if (dx < 0) 1f else 0f
                        r.backL.text = getString(if (r.handle?.let { isPaused(it) } == true) R.string.tf_wake else R.string.tf_swipe_nap)
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    v.isPressed = false
                    if (dragging) {
                        val dx = v.translationX
                        val th = v.width * 0.3f
                        v.animate().translationX(0f).setDuration(200).withEndAction {
                            r.back.visibility = View.INVISIBLE
                            if (r.flat) v.background = null
                            swiping = false
                            when {
                                dx > th -> r.handle?.let { if (!isDone(it)) napToggle(it) }
                                dx < -th -> askBye(r)
                            }
                        }.start()
                    } else if (!longDone && e.actionMasked == android.view.MotionEvent.ACTION_UP) {
                        openRow(r)
                    }
                    dragging = false
                }
            }
            true
        }
    }

    private fun celebrate() {
        val root = findViewById<ViewGroup>(android.R.id.content)
        val c = ConfettiView(this)
        root.addView(c, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        c.burst { root.removeView(c) }
        root.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM
            else android.view.HapticFeedbackConstants.LONG_PRESS
        )
    }

    private fun renderTorrents() {
        if (swiping) return
        val all = TorrentEngine.handles.filter { try { it.isValid } catch (_: Throwable) { false } }
        val withSt = all.map { h -> Triple(TorrentEngine.hex(h), h, try { h.status() } catch (_: Throwable) { null }) }
        val ready = withSt.count { TorrentEngine.isReady(it.second, it.third) }
        val way = withSt.size - ready
        // celebration: ee screen lo unnappude complete ayithe
        withSt.forEach { (hex, h, st) ->
            if (TorrentEngine.isReady(h, st)) {
                if (hex in wasUnfinished && celebrated.add(hex)) celebrate()
            } else if (st != null) wasUnfinished += hex
        }
        val labels = listOf(getString(R.string.tf_all, withSt.size), getString(R.string.tf_way, way), getString(R.string.tf_ready, ready))
        chips.forEachIndexed { i, c ->
            c.text = labels[i]
            val on = i == trFilter
            c.isSelected = on
            c.setTextColor(if (on) look.accent(this) else UiColors.text(this))
            c.typeface = Fonts.body(this, if (on) 700 else 500)
            c.background = outline(if (on) look.accent(this) else UiColors.line(this), false)
        }
        findViewById<View>(R.id.tr_filters).visibility = if (withSt.isEmpty()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.tr_none).visibility = if (withSt.isEmpty()) View.VISIBLE else View.GONE
        if (withSt.isEmpty()) mascotAnim?.resume() else mascotAnim?.pause()
        val rate = withSt.sumOf { (it.third?.downloadPayloadRate() ?: 0).toLong() }
        bindStats(withSt.isNotEmpty(), rate)

        val shown = withSt.filter { (_, h, st) ->
            when (trFilter) {
                1 -> !TorrentEngine.isReady(h, st)
                2 -> TorrentEngine.isReady(h, st)
                else -> true
            }
        }
        // The download shown large: it stays the same one until it finishes or goes away.
        val open = withSt.filter { !TorrentEngine.isReady(it.second, it.third) }.map { it.first }
        heroHex = if (look == TorrentLook.GRAPH) null else heroHex?.takeIf { it in open }
            ?: withSt.firstOrNull { it.first in open && !isPaused(it.second) }?.first ?: open.firstOrNull()
        val keys = shown.map { if (it.first == heroHex) "hero " + it.first else it.first }
        if (keys != trKeys) {
            val heroBox = findViewById<LinearLayout>(R.id.tr_hero)
            heroBox.removeAllViews()
            trList.removeAllViews()
            trRows.keys.retainAll(withSt.map { it.first }.toSet())
            shown.sortedByDescending { it.first == heroHex }.forEach { (hex, _, _) ->
                val hero = hex == heroHex
                val r = trRows[hex]?.takeIf { it.hero == hero } ?: TrRow(hex, hero).also { trRows[hex] = it }
                (r.root.parent as? ViewGroup)?.removeView(r.root)
                // Tickets lie in one pile; the other looks put the big one above the filters.
                (if (hero && look != TorrentLook.TICKET) heroBox else trList).addView(r.root,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (look == TorrentLook.TICKET && trList.childCount == 0) topMargin = dp(12)
                        bottomMargin = dp(if (look == TorrentLook.TICKET) 12 else 6)
                    })
            }
            trKeys = keys
            if (keys.isNotEmpty() && !prefs.getBoolean("swipe_hint", false)) {
                prefs.edit().putBoolean("swipe_hint", true).apply()
                toast(getString(R.string.tf_swipe_hint))
            }
        }
        shown.forEach { (hex, h, st) -> trRows[hex]?.bind(h, st) }
    }

    private fun askExtraTrackers(h: org.libtorrent4j.TorrentHandle) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tr_extra_trackers)
            .setMessage(R.string.tr_extra_trackers_disclosure)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tr_extra_trackers_add) { _, _ ->
                io.execute {
                    val result = runCatching { TorrentEngine.addExtraTrackers(h) }
                    handler.post {
                        if (isFinishing || isDestroyed) return@post
                        result.fold(onSuccess = { added ->
                            val message = when (added) {
                                TorrentEngine.ExtraTrackersResult.ADDED -> R.string.tr_extra_trackers_added
                                TorrentEngine.ExtraTrackersResult.ALREADY_PRESENT -> R.string.tr_extra_trackers_present
                                TorrentEngine.ExtraTrackersResult.WAIT_FOR_METADATA -> R.string.tr_extra_trackers_wait
                                TorrentEngine.ExtraTrackersResult.PRIVATE -> R.string.tr_extra_trackers_private
                                TorrentEngine.ExtraTrackersResult.INACTIVE -> R.string.tr_extra_trackers_inactive
                            }
                            toast(getString(message))
                        }, onFailure = { showError(it) })
                    }
                }
            }
            .show()
    }

    private fun playTorrent(h: org.libtorrent4j.TorrentHandle) {
        val f = TorrentEngine.mainMedia(h)
        if (f == null || !f.exists()) {
            toast(getString(R.string.tr_no_media))
            return
        }
        play(Uri.fromFile(f))
    }

    /** Notification "Watch" button nunchi. */
    private fun playFromNotif(hex: String) {
        io.execute {
            try {
                TorrentEngine.ensure(applicationContext)
            } catch (_: Throwable) {
            }
            var h: org.libtorrent4j.TorrentHandle? = null
            var saved: Uri? = null
            for (attempt in 0 until 20) {
                // A finished torrent soon becomes an ordinary video in Movies and leaves the torrent list.
                saved = TorrentEngine.published(applicationContext).lastOrNull { it.hex == hex }?.uri
                h = TorrentEngine.find(hex)
                if (saved != null || h?.let { TorrentEngine.mainMedia(it)?.exists() } == true) break
                Thread.sleep(250)
            }
            val video = saved
            val torrent = h
            handler.post {
                if (isDestroyed) return@post
                if (video != null) play(video) else if (torrent != null) playTorrent(torrent)
                else toast(getString(R.string.tr_no_media))
            }
        }
    }

    // ================================================================ Link downloader

    private fun probe() {
        val url = urlBox.text.toString().trim()
        if (url.isEmpty()) return
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(urlBox.windowToken, 0)
        val waveRise = WaveRiseLinks.supports(url)
        if (waveRise) {
            // Social-media links: off unless switched on remotely, and only after the user agrees to the terms.
            if (!RemoteSwitches.socialDownloads()) {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.social_off_title)
                    .setMessage(R.string.social_off_text)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                return
            }
            if (!Legal.agreed(this, Legal.SOCIAL)) { Legal.agree(this, Legal.SOCIAL) { probe() }; return }
        }
        val serial = ++probeSerial
        info = null
        result.visibility = View.GONE
        probeBar.visibility = View.VISIBLE
        io.execute {
            val found = runCatching {
                if (waveRise) WaveRiseLinks.probe(url) else LinkProbe.probe(url)
            }.getOrNull()
            handler.post {
                if (isDestroyed || serial != probeSerial) return@post
                probeBar.visibility = View.GONE
                if (found == null) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.dl_not_video)
                        .setMessage(if (waveRise) R.string.dl_waverise_unavailable else R.string.dl_not_video_msg)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                } else {
                    info = found
                    showResult(found)
                }
            }
            if (found != null && !found.hls && !waveRise) loadThumb(found.url, serial)
        }
    }

    private fun loadThumb(url: String, serial: Int) {
        val bmp = try {
            MediaMetadataRetriever().run {
                setDataSource(url, HashMap())
                val b = getFrameAtTime(2_000_000)
                release()
                b
            }
        } catch (_: Exception) {
            null
        }
        handler.post {
            if (!isDestroyed && serial == probeSerial && bmp != null && info?.url == url) findViewById<ImageView>(R.id.dl_thumb).setImageBitmap(bmp)
        }
    }

    private fun showResult(i: LinkInfo) {
        result.visibility = View.VISIBLE
        val thumbnail = findViewById<ImageView>(R.id.dl_thumb)
        Glide.with(this).clear(thumbnail)
        thumbnail.setImageDrawable(null)
        i.thumbnailUrl?.let { Glide.with(this).load(it).centerCrop().into(thumbnail) }
        findViewById<TextView>(R.id.dl_name).text = i.name
        val site = DownloadTags.site(urlBox.text.toString().trim().ifBlank { i.url })
        showSiteBadge(site)
        findViewById<TextView>(R.id.dl_meta).text = listOfNotNull(
            getString(R.string.dlq_from, site),
            if (i.hls) getString(R.string.dl_stream) else null,
            if (i.size > 0) formatSize(i.size) else null,
        ).joinToString(" · ")
        quality = defaultQuality(i.qualities)
        renderQualities()
    }

    private fun qualityName(label: String): String {
        val p = Regex("(\\d{3,4})[pP]").find(label)?.groupValues?.get(1)?.toIntOrNull()
        return getString(when {
            p == null -> R.string.dlq_original
            p >= 2160 -> R.string.dlq_4k
            p >= 1080 -> R.string.dlq_full_hd
            p >= 720 -> R.string.dlq_hd
            p >= 480 -> R.string.dlq_sd
            else -> R.string.dlq_saver
        })
    }

    private fun qualityValue(label: String) = Regex("(\\d{3,4})[pP]").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 100_000

    /** Highest quality first; a quality you chose before is picked again when the link has it. */
    private fun defaultQuality(q: List<Pair<String, String>>): Int {
        val remembered = settings().getString("dl_quality_pref", null)
        q.indexOfFirst { it.first == remembered }.takeIf { it >= 0 }?.let { return it }
        return q.indices.maxByOrNull { qualityValue(q[it].first) } ?: 0
    }

    private fun settings() = getSharedPreferences(Prefs.SETTINGS, MODE_PRIVATE)

    private fun renderQualities() {
        val box = findViewById<LinearLayout>(R.id.dl_quality)
        box.removeAllViews()
        val q = info?.qualities ?: return
        val go = findViewById<TextView>(R.id.dl_go)
        val chosen = q.getOrNull(quality)?.first
        go.text = if (chosen != null && q.size > 1 || chosen?.matches(Regex("\\d{3,4}[pP]")) == true)
            getString(R.string.dlq_download, chosen) else getString(R.string.dl_download)
        if (q.size <= 1) { box.visibility = View.GONE; return }
        box.visibility = View.VISIBLE
        val accent = UiColors.accent(this)
        val best = q.indices.maxByOrNull { qualityValue(q[it].first) }
        box.addView(TextView(this).apply {
            setText(R.string.dlq_title); textSize = 12f
            setTypeface(typeface, Typeface.BOLD); setTextColor(UiColors.muted(this@DownloaderActivity))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        q.take(5).forEachIndexed { idx, (label, _) ->
            val on = idx == quality
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                background = Afterlight.shape(this@DownloaderActivity,
                    if (on) androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 36) else android.graphics.Color.TRANSPARENT, 14,
                    if (on) accent else UiColors.line(this@DownloaderActivity))
                isFocusable = true
                setOnClickListener {
                    quality = idx
                    settings().edit().putString("dl_quality_pref", label).apply()
                    renderQualities()
                }
            }
            row.addView(android.widget.FrameLayout(this).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setStroke(dp(2), if (on) accent else androidx.core.graphics.ColorUtils.setAlphaComponent(UiColors.text(this@DownloaderActivity), 90))
                }
                if (on) addView(View(this@DownloaderActivity).apply {
                    background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(accent) }
                }, android.widget.FrameLayout.LayoutParams(dp(10), dp(10), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            row.addView(TextView(this).apply {
                text = android.text.SpannableStringBuilder(label.replace(Regex("^(\\d+)P$"), "$1p")).apply {
                    setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
                    setSpan(android.text.style.AbsoluteSizeSpan(15, true), 0, length, 0)
                    val start = length
                    append("  " + qualityName(label))
                    setSpan(android.text.style.ForegroundColorSpan(UiColors.muted(this@DownloaderActivity)), start, length, 0)
                    setSpan(android.text.style.AbsoluteSizeSpan(12, true), start, length, 0)
                }
                setTextColor(UiColors.text(this@DownloaderActivity))
                setPadding(dp(12), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (idx == best && q.size > 1 && label != "Original") row.addView(TextView(this).apply {
                setText(R.string.dlq_best); textSize = 11f; setTypeface(typeface, Typeface.BOLD)
                setTextColor(0xFF4ADE80.toInt())
                setPadding(dp(7), dp(2), dp(7), dp(2))
                background = Afterlight.shape(this@DownloaderActivity, 0x294ADE80, 7)
            })
            box.addView(row, LinearLayout.LayoutParams(-1, dp(50)).apply { if (idx > 0) topMargin = dp(6) })
        }
        box.addView(TextView(this).apply {
            setText(R.string.dlq_note); textSize = 12f; gravity = Gravity.CENTER
            setTextColor(UiColors.muted(this@DownloaderActivity))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    /** "● Instagram" on the thumbnail: where this video comes from. */
    private fun showSiteBadge(site: String) {
        val boxView = findViewById<android.widget.FrameLayout>(R.id.dl_thumb_box)
        boxView.findViewWithTag<View>("site_badge")?.let { boxView.removeView(it) }
        val badge = LinearLayout(this).apply {
            tag = "site_badge"
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = Afterlight.shape(this@DownloaderActivity, 0xB30E0D12.toInt(), 12, 0x33FFFFFF)
        }
        badge.addView(View(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(DownloadTags.colour(site))
            }
        }, LinearLayout.LayoutParams(dp(8), dp(8)))
        badge.addView(TextView(this).apply {
            text = site; textSize = 12f; setTypeface(typeface, Typeface.BOLD); setTextColor(0xFFF6F1E7.toInt())
            setPadding(dp(6), 0, 0, 0)
        })
        boxView.addView(badge, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(12), dp(12), 0, 0) })
    }

    private fun playResult() {
        val i = info ?: return
        val url = i.playUrl ?: i.qualities.getOrNull(quality)?.second ?: return
        startActivity(Intent(this, PlayerActivity::class.java)
            .putStringArrayListExtra(PlayerActivity.EXTRA_URIS, arrayListOf(url))
            .putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, arrayListOf(i.name)))
    }

    private fun startDownload() {
        val i = info ?: return
        val (label, url) = i.qualities.getOrNull(quality) ?: return
        if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            // Up to Android 9 a download cannot be put into Movies without this.
            requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 8)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        val button = findViewById<View>(R.id.dl_go)
        if (!button.isEnabled) return
        button.isEnabled = false
        val site = DownloadTags.site(urlBox.text.toString().trim().ifBlank { i.url })
        val tagQuality = if (label.matches(Regex("\\d{3,4}[pP]"))) label.lowercase() else getString(R.string.dlq_original)
        io.execute {
            val resultStatus = runCatching {
                if (i.hls) {
                    val name = i.name.substringBeforeLast('.') + (if (label.endsWith("P")) "_$label" else "") + ".mp4"
                    DownloadTags.put(applicationContext, name, site, tagQuality)
                    FetchService.existing(applicationContext, url) ?: run {
                        ContextCompat.startForegroundService(applicationContext, Intent(this, FetchService::class.java)
                            .putExtra(FetchService.EXTRA_URL, url)
                            .putExtra(FetchService.EXTRA_NAME, name))
                        DownloadStart.STARTED
                    }
                } else {
                    val name = WaveRiseLinks.downloadName(i, label)
                    DownloadTags.put(applicationContext, name, site, tagQuality)
                    DownloadStore.startDirect(applicationContext, i.copy(url = url, name = name))
                }
            }.getOrNull()
            handler.post {
                if (isDestroyed) return@post
                button.isEnabled = true
                toast(getString(when (resultStatus) {
                    DownloadStart.STARTED -> R.string.dl_started
                    DownloadStart.SAVED -> R.string.dl_already_saved
                    DownloadStart.QUEUED -> R.string.dl_already_queued
                    null -> R.string.dl_failed
                }))
                if (resultStatus != null) {
                    if (info === i) {
                        result.visibility = View.GONE
                        urlBox.setText("")
                    }
                    renderDownloads()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 8 || grantResults.isEmpty()) return
        if (grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) startDownload()
        else toast(getString(R.string.need_permission))
    }

    private data class Item(
        val key: String,
        val name: String,
        val status: String,
        val progress: Int,
        val running: Boolean,
        val uri: Uri?,
        val dmId: Long?,
    )

    private fun collect(): List<Item> {
        val out = ArrayList<Item>()
        FetchService.listJobs(this).forEach { j ->
            val st = when (j.state) {
                FetchService.DONE -> getString(R.string.dl_done)
                FetchService.FAILED -> getString(R.string.dl_failed)
                else -> if (WifiOnly.blocked(this)) getString(R.string.dl_wait_wifi) else "${j.progress}%"
            }
            out += Item("j" + j.id, j.name, st, j.progress, j.state == FetchService.RUNNING, j.uri, null)
        }
        val ids = DownloadStore.ids(this)
        if (ids.isNotEmpty()) {
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            try {
                dm.query(DownloadManager.Query().setFilterById(*ids.toLongArray()))?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                        val title = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: ""
                        val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        val text = when (status) {
                            DownloadManager.STATUS_SUCCESSFUL -> getString(R.string.dl_done) + " · " + formatSize(total)
                            DownloadManager.STATUS_FAILED -> getString(R.string.dl_failed)
                            DownloadManager.STATUS_PAUSED -> getString(R.string.dl_waiting)
                            DownloadManager.STATUS_PENDING -> getString(R.string.dl_waiting)
                            else -> "$pct% · ${formatSize(done)}" + (if (total > 0) " / ${formatSize(total)}" else "")
                        }
                        val uri = if (status == DownloadManager.STATUS_SUCCESSFUL) dm.getUriForDownloadedFile(id) else null
                        out += Item("d$id", title, text, pct,
                            status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PENDING ||
                                status == DownloadManager.STATUS_PAUSED, uri, id)
                    }
                }
            } catch (_: Exception) {
            }
        }
        return out
    }

    private var listLook = ""

    private fun renderDownloads() {
        val items = collect()
        none.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        // Only the numbers moved: change them where they stand. New rows every second took the one
        // under your finger away, so holding it to remove the download never worked.
        val look = items.joinToString("\n") { "${it.key}|${it.name}|${it.running}|${it.uri}" }
        if (look == listLook && list.childCount > 0) {
            items.forEach { item ->
                list.findViewWithTag<TextView>("status" + item.key)?.let { if (it.text.toString() != item.status) it.text = item.status }
                list.findViewWithTag<ProgressBar>("bar" + item.key)?.progress = item.progress
            }
            return
        }
        listLook = look
        list.removeAllViews()
        fun section(title: Int, entries: List<Item>) {
            if (entries.isEmpty()) return
            list.addView(TextView(this).apply {
                text = getString(title)
                setTextColor(UiColors.text(this@DownloaderActivity))
                textSize = 19f
                typeface = Fonts.heading(this@DownloaderActivity)
                setPadding(dp(4), dp(20), dp(4), dp(6))
                androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
            })
            entries.forEach { list.addView(row(it)) }
        }
        section(R.string.command_download_active, items.filter { it.running })
        section(R.string.command_download_completed, items.filter { !it.running && it.uri != null })
        section(R.string.command_download_other, items.filter { !it.running && it.uri == null })
    }

    private fun row(it: Item): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = ContextCompat.getDrawable(this@DownloaderActivity, R.drawable.bg_command_tile)
            isClickable = true
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ContextCompat.getDrawable(this@DownloaderActivity, R.drawable.bg_thumb)
            clipToOutline = true
        }
        if (it.uri != null) Glide.with(this).load(it.uri).centerCrop().into(thumb)
        else {
            thumb.setImageResource(if (it.running) R.drawable.ic_popcorn else R.drawable.ic_download)
            thumb.scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        row.addView(thumb, LinearLayout.LayoutParams(dp(72), dp(44)))
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        col.addView(TextView(this).apply {
            text = it.name
            setTextColor(UiColors.text(this@DownloaderActivity))
            textSize = 15f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })
        col.addView(TextView(this).apply {
            tag = "status" + it.key
            text = it.status
            setTextColor(UiColors.muted(this@DownloaderActivity))
            textSize = 13f
        })
        if (it.running) {
            col.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                tag = "bar" + it.key
                max = 100
                progress = it.progress
                progressTintList = android.content.res.ColorStateList.valueOf(UiColors.accent(this@DownloaderActivity))
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(UiColors.line(this@DownloaderActivity))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply { topMargin = dp(6) })
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.setOnClickListener { _ ->
            if (it.uri != null) play(it.uri) else if (it.running) openPopcorn(it.key)
        }
        row.setOnLongClickListener { _ ->
            Afterlight.menu(this, it.name, listOf(Afterlight.Option(getString(R.string.dl_remove), icon = R.drawable.ic_delete, danger = true))) { _ ->
                    if (it.dmId != null) {
                        if (it.running) (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).remove(it.dmId)
                        DownloadStore.remove(this, it.dmId)
                    } else FetchService.removeJob(this, it.key.removePrefix("j"))
                    renderDownloads()
                }
            true
        }
        return LinearLayout(this).apply {
            setPadding(0, dp(4), 0, dp(4))
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun play(uri: Uri) {
        try {
            startActivity(Intent(this, PlayerActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setDataAndType(uri, "video/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) {
        }
    }
}
