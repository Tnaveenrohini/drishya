package com.drishya.player

import android.app.Dialog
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
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.LayoutInflater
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
import androidx.documentfile.provider.DocumentFile
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import java.util.Locale
import java.util.concurrent.Executors

/** Link downloader + WhatsApp Status saver (+ Torrents). */
class DownloaderActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_LINK = 0
        const val TAB_STATUS = 1
        const val TAB_TORRENT = 2
        private val URL_RE = Regex("https?://\\S+")
    }

    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var urlBox: EditText
    private lateinit var probeBar: View
    private lateinit var result: View
    private lateinit var list: LinearLayout
    private lateinit var none: View
    private lateinit var pageLink: View
    private lateinit var pageStatus: View
    private lateinit var grid: RecyclerView
    private lateinit var stEmpty: View
    private lateinit var pageTorrent: View
    private lateinit var trList: LinearLayout
    private lateinit var trMagnet: EditText
    private var info: LinkInfo? = null
    private var quality = 0
    private val prefs by lazy { getSharedPreferences("downloads", MODE_PRIVATE) }

    private val refresher = object : Runnable {
        override fun run() {
            if (pageLink.visibility == View.VISIBLE) renderDownloads()
            if (pageTorrent.visibility == View.VISIBLE) renderTorrents()
            handler.postDelayed(this, 1000)
        }
    }

    private var pickingBusiness = false
    private val pickTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            prefs.edit().putString(if (pickingBusiness) "tree_wb" else "tree_wa", uri.toString()).apply()
            loadStatuses()
        }
    }

    private val pickTorrent = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) addTorrentUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_downloader)
        ClassicMusicMini.attachToDownloads(this)
        UiKit.fitSystemBars(findViewById<ViewGroup>(android.R.id.content).getChildAt(0))
        findViewById<View>(R.id.dl_back).setOnClickListener { finish() }
        urlBox = findViewById(R.id.dl_url)
        probeBar = findViewById(R.id.dl_probe)
        result = findViewById(R.id.dl_result)
        list = findViewById(R.id.dl_list)
        none = findViewById(R.id.dl_none)
        pageLink = findViewById(R.id.page_link)
        pageStatus = findViewById(R.id.page_status)
        grid = findViewById(R.id.st_grid)
        stEmpty = findViewById(R.id.st_empty)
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
        grid.layoutManager = GridLayoutManager(this, 3)
        findViewById<View>(R.id.dl_thumb_box).clipToOutline = true

        val tabs = findViewById<TabLayout>(R.id.dl_tabs)
        tabs.addTab(tabs.newTab().setText(R.string.dl_tab_link))
        tabs.addTab(tabs.newTab().setText(R.string.dl_tab_status))
        tabs.addTab(tabs.newTab().setText(R.string.dl_tab_torrent))
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) = showTab(t.position)
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })

        findViewById<View>(R.id.dl_paste).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            val url = URL_RE.find(text)?.value ?: text
            urlBox.setText(url.trim())
            urlBox.setSelection(urlBox.text.length)
        }
        findViewById<View>(R.id.dl_check).setOnClickListener { probe() }
        urlBox.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_GO) {
                probe()
                true
            } else false
        }
        findViewById<View>(R.id.dl_go).setOnClickListener { startDownload() }
        findViewById<View>(R.id.st_allow_wa).setOnClickListener { askStatusAccess(business = false) }
        findViewById<View>(R.id.st_allow_wb).setOnClickListener { askStatusAccess(business = true) }

        val tab = intent.getIntExtra(EXTRA_TAB, TAB_LINK)
        tabs.getTabAt(tab)?.select()
        showTab(tab)
        if (savedInstanceState == null) handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresher)
        if (pageStatus.visibility == View.VISIBLE) loadStatuses()
    }

    override fun onPause() {
        handler.removeCallbacks(refresher)
        super.onPause()
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    /** Vere app nunchi "Share → Lotus Play" chesina link, magnet, .torrent file. */
    private fun handleShare(i: Intent?) {
        if (i == null) return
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
        urlBox.setText(url)
        probe()
    }

    private fun selectTab(t: Int) {
        findViewById<TabLayout>(R.id.dl_tabs).getTabAt(t)?.select()
        showTab(t)
    }

    private fun showTab(t: Int) {
        pageLink.visibility = if (t == TAB_LINK) View.VISIBLE else View.GONE
        pageStatus.visibility = if (t == TAB_STATUS) View.VISIBLE else View.GONE
        pageTorrent.visibility = if (t == TAB_TORRENT) View.VISIBLE else View.GONE
        if (t == TAB_STATUS) loadStatuses()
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

    private fun addMagnet(m: String) {
        if (!m.startsWith("magnet:?")) {
            toast(getString(R.string.tr_bad))
            return
        }
        askNotif()
        io.execute {
            val ok = try {
                TorrentEngine.addMagnet(applicationContext, m)
            } catch (e: Throwable) {
                handler.post { showError(e) }
                return@execute
            }
            handler.post {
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
        askNotif()
        io.execute {
            val ok = try {
                TorrentEngine.addTorrentFile(applicationContext, uri)
            } catch (e: Throwable) {
                handler.post { showError(e) }
                return@execute
            }
            handler.post {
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
    private val spBars = ArrayList<View>()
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
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener {
                    trFilter = i
                    renderTorrents()
                }
            }
            chips += c
            chipBox.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                marginEnd = dp(8)
            })
        }
        buildStats()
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

    private fun statCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ContextCompat.getDrawable(this@DownloaderActivity, R.drawable.bg_stat)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun buildStats() {
        if (statsBuilt) return
        statsBuilt = true
        val box = findViewById<LinearLayout>(R.id.tr_stats)
        // Speed meter
        val sp = statCard()
        sp.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_rocket)
        }, LinearLayout.LayoutParams(dp(32), dp(32)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(label(getString(R.string.tf_speed), 11f, UiColors.muted(this@DownloaderActivity)))
        spValue = label("0 B/s", 20f, UiColors.text(this@DownloaderActivity), true)
        col.addView(spValue)
        spLine = label("", 11.5f, UiColors.muted(this@DownloaderActivity))
        col.addView(spLine)
        sp.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        val bars = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        listOf(8, 14, 20, 26).forEach { hgt ->
            val v = View(this).apply { background = ContextCompat.getDrawable(this@DownloaderActivity, R.drawable.bg_fill_white) }
            spBars += v
            bars.addView(v, LinearLayout.LayoutParams(dp(5), dp(hgt)).apply { marginStart = dp(3) })
        }
        sp.addView(bars, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)))
        spCard = sp
        box.addView(sp)
        // Today card
        val td = statCard()
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tcol.addView(label(getString(R.string.tf_today), 11f, UiColors.muted(this@DownloaderActivity)))
        tdValue = label("0 MB", 20f, UiColors.text(this@DownloaderActivity), true)
        tcol.addView(tdValue)
        tdLine = label("", 11.5f, UiColors.muted(this@DownloaderActivity))
        tcol.addView(tdLine)
        tdWeek = label("", 11f, UiColors.muted(this@DownloaderActivity))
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
        box.addView(td, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
    }

    private fun bindStats(any: Boolean, rate: Long) {
        spCard.visibility = if (any) View.VISIBLE else View.GONE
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
        spBars.forEachIndexed { i, v -> v.alpha = if (i < lvl) 1f else 0.25f }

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
            v.background = ContextCompat.getDrawable(this,
                if (i == 6) R.drawable.bg_fill_white else R.drawable.bg_fill_grey)
            v.layoutParams = v.layoutParams.apply { height = dp(4) + (dp(40) * week[i] / max).toInt() }
        }
    }

    // ---- list

    private inner class TrRow(val hex: String) {
        val root = FrameLayout(this@DownloaderActivity)
        val back = LinearLayout(this@DownloaderActivity)
        val backL = label(getString(R.string.tf_swipe_nap), 13f, UiColors.text(this@DownloaderActivity), true)
        val backR = label(getString(R.string.tf_swipe_bye), 13f, UiColors.text(this@DownloaderActivity), true)
        val card = LinearLayout(this@DownloaderActivity)
        val iconBox = FrameLayout(this@DownloaderActivity)
        val icon = ImageView(this@DownloaderActivity)
        val title = label("", 14.5f, UiColors.text(this@DownloaderActivity), true)
        val meta = label("", 11.5f, UiColors.muted(this@DownloaderActivity))
        val chip = label("", 11f, UiColors.text(this@DownloaderActivity))
        val seedingBadge = label(getString(R.string.nex_dl_seeding), 10f, UiColors.text(this@DownloaderActivity), true)
        val action = TextView(this@DownloaderActivity)
        val barBox = FrameLayout(this@DownloaderActivity)
        val fill = View(this@DownloaderActivity)
        val runner = ImageView(this@DownloaderActivity)
        val bottom = LinearLayout(this@DownloaderActivity)
        val line = label("", 11.5f, UiColors.muted(this@DownloaderActivity))
        val playNow = android.widget.ImageButton(this@DownloaderActivity)
        val pause = TextView(this@DownloaderActivity)
        val peers = label("", 11f, UiColors.muted(this@DownloaderActivity))
        var handle: org.libtorrent4j.TorrentHandle? = null
        var ext: String? = null
        var name = ""
        var pct = 0
        val bob = android.animation.ObjectAnimator.ofFloat(runner, View.TRANSLATION_Y, 0f, -dp(3).toFloat()).apply {
            duration = 260
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
        }

        init {
            val ctx = this@DownloaderActivity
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
            card.setPadding(dp(14), dp(12), dp(12), dp(12))
            val top = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
            icon.setPadding(dp(9), dp(9), dp(9), dp(9))
            iconBox.addView(icon, FrameLayout.LayoutParams(dp(42), dp(42)))
            top.addView(iconBox, LinearLayout.LayoutParams(dp(42), dp(42)))
            val tcol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            title.maxLines = 1
            title.ellipsize = android.text.TextUtils.TruncateAt.END
            tcol.addView(title)
            tcol.addView(meta)
            seedingBadge.apply {
                background = ContextCompat.getDrawable(ctx, R.drawable.bg_chip_outline)
                setPadding(dp(8), dp(2), dp(8), dp(2))
                visibility = View.GONE
            }
            tcol.addView(seedingBadge, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) })
            top.addView(tcol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12); marginEnd = dp(8)
            })
            chip.setPadding(dp(9), dp(3), dp(9), dp(3))
            top.addView(chip)
            action.apply {
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(16), 0, dp(16), 0)
                compoundDrawablePadding = dp(4)
            }
            top.addView(action, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
            card.addView(top)

            val track = View(ctx).apply { background = ContextCompat.getDrawable(ctx, R.drawable.bg_track) }
            barBox.addView(track, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8), Gravity.BOTTOM))
            fill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_fill_white)
            fill.pivotX = 0f
            barBox.addView(fill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8), Gravity.BOTTOM))
            barBox.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_flag)
                imageTintList = android.content.res.ColorStateList.valueOf(UiColors.muted(this@DownloaderActivity))
            }, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.END or Gravity.TOP))
            runner.setImageResource(R.drawable.ic_run)
            barBox.addView(runner, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.START or Gravity.TOP))
            card.addView(barBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)).apply {
                topMargin = dp(6)
            })

            bottom.gravity = Gravity.CENTER_VERTICAL
            bottom.addView(line, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            fun iconBtn(b: android.widget.ImageButton, res: Int) {
                b.background = null
                b.setImageResource(res)
                b.imageTintList = android.content.res.ColorStateList.valueOf(UiColors.icon(this@DownloaderActivity))
                bottom.addView(b, LinearLayout.LayoutParams(dp(38), dp(38)))
            }
            iconBtn(playNow, R.drawable.ic_play)
            playNow.contentDescription = getString(R.string.play)
            pause.apply {
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(UiColors.text(ctx))
                background = ContextCompat.getDrawable(ctx, R.drawable.bg_chip_outline)
                minWidth = dp(68)
                setPadding(dp(12), 0, dp(12), 0)
            }
            bottom.addView(pause, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
            card.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
            })
            card.addView(peers)
            root.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            playNow.setOnClickListener { handle?.let { playPartial(it) } }
            pause.setOnClickListener { handle?.let { napToggle(it) } }
            action.setOnClickListener {
                val h = handle ?: return@setOnClickListener
                if (isDone(h)) playTorrent(h)
            }
            attachSwipe(this)
        }

        fun bind(h: org.libtorrent4j.TorrentHandle, st: org.libtorrent4j.TorrentStatus?) {
            handle = h
            val raw = (try { h.name } catch (_: Throwable) { null }) ?: st?.name() ?: "Torrent"
            name = TorrentText.clean(raw)
            title.text = name
            val paused = st != null && st.flags().and_(org.libtorrent4j.TorrentFlags.PAUSED).to_int() != 0
            val done = TorrentEngine.isReady(h, st)
            pct = if (done) 100 else ((st?.progress() ?: 0f) * 100).toInt()
            val total = st?.totalWanted() ?: 0L
            if (ext == null && total > 0) {
                ext = TorrentEngine.mainMedia(h)?.extension?.uppercase() ?: ""
            }
            val tags = listOfNotNull(TorrentText.resolution(raw), ext?.ifBlank { null },
                if (total > 0) formatSize(total) else null).joinToString(" · ")
            val ctx = this@DownloaderActivity
            val audio = ext in listOf("MP3", "FLAC", "M4A")
            val state = st?.state()
            seedingBadge.visibility = if (done && !paused &&
                state == org.libtorrent4j.TorrentStatus.State.SEEDING) View.VISIBLE else View.GONE
            when {
                done -> {
                    card.background = ContextCompat.getDrawable(ctx, R.drawable.bg_white_card)
                    title.setTextColor(UiColors.text(this@DownloaderActivity))
                    meta.setTextColor(UiColors.muted(this@DownloaderActivity))
                    meta.text = getString(R.string.nex_dl_completed) + if (tags.isNotEmpty()) " · $tags" else ""
                    iconBox.background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(UiColors.accent(this@DownloaderActivity)); cornerRadius = dp(12).toFloat()
                    }
                    icon.setImageResource(R.drawable.ic_check)
                    icon.imageTintList = android.content.res.ColorStateList.valueOf(UiColors.onAccent(this@DownloaderActivity))
                    chip.visibility = View.GONE
                    action.visibility = if (TorrentEngine.mainMedia(h)?.isFile == true) View.VISIBLE else View.GONE
                    action.text = getString(R.string.play)
                    action.setTextColor(UiColors.onAccent(this@DownloaderActivity))
                    action.background = ContextCompat.getDrawable(ctx, R.drawable.bg_black_pill)
                    action.setCompoundDrawablesRelative(
                        ContextCompat.getDrawable(ctx, R.drawable.ic_play)?.mutate()?.apply {
                            setBounds(0, 0, dp(16), dp(16)); setTint(UiColors.onAccent(this@DownloaderActivity))
                        }, null, null, null)
                    barBox.visibility = View.GONE
                    bottom.visibility = View.GONE
                    peers.visibility = View.GONE
                    bob.cancel()
                }
                paused -> {
                    darkCard(ctx)
                    meta.text = getString(R.string.tf_nap_line, pct)
                    icon.setImageResource(R.drawable.ic_moon)
                    icon.imageTintList = android.content.res.ColorStateList.valueOf(UiColors.muted(this@DownloaderActivity))
                    chip.visibility = View.GONE
                    action.visibility = View.GONE
                    barBox.visibility = View.GONE
                    bottom.visibility = View.VISIBLE
                    peers.visibility = View.GONE
                    playNow.visibility = View.GONE
                    pause.setText(R.string.resume)
                    line.text = getString(R.string.nex_dl_transfer_metrics, pct, "—", "—")
                    bob.cancel()
                }
                else -> {
                    darkCard(ctx)
                    meta.text = tags
                    icon.setImageResource(if (audio) R.drawable.ic_music else R.drawable.ic_tv)
                    icon.imageTintList = android.content.res.ColorStateList.valueOf(UiColors.accent(this@DownloaderActivity))
                    action.visibility = View.GONE
                    chip.visibility = View.VISIBLE
                    chip.text = getString(
                        when (state) {
                            org.libtorrent4j.TorrentStatus.State.DOWNLOADING_METADATA -> R.string.tf_st_meta
                            org.libtorrent4j.TorrentStatus.State.CHECKING_FILES -> R.string.tf_st_check
                            else -> R.string.tf_st_run
                        }
                    )
                    chip.background = ContextCompat.getDrawable(ctx, R.drawable.bg_chip_outline)
                    barBox.visibility = View.VISIBLE
                    bottom.visibility = View.VISIBLE
                    peers.visibility = View.VISIBLE
                    val rate = st?.downloadPayloadRate()?.toLong() ?: 0L
                    val remaining = total - (st?.totalWantedDone() ?: 0L)
                    val hasRate = state == org.libtorrent4j.TorrentStatus.State.DOWNLOADING && rate > 0
                    val speed = if (hasRate) "${formatSize(rate)}/s" else "—"
                    val eta = if (hasRate && remaining > 0) {
                        formatTime((remaining.toDouble() / rate * 1000).coerceAtLeast(1000.0).toLong())
                    } else "—"
                    line.text = getString(R.string.nex_dl_transfer_metrics, pct, speed, eta)
                    peers.text = getString(R.string.tf_peers, st?.numPeers() ?: 0)
                    playNow.visibility = View.VISIBLE
                    pause.setText(R.string.nex_dl_pause)
                    fill.scaleX = pct / 100f
                    placeRunner()
                    if (!bob.isStarted) bob.start()
                }
            }
        }

        private fun darkCard(ctx: Context) {
            card.background = ContextCompat.getDrawable(ctx, R.drawable.bg_card)
            title.setTextColor(UiColors.text(this@DownloaderActivity))
            meta.setTextColor(UiColors.muted(this@DownloaderActivity))
            iconBox.background = ContextCompat.getDrawable(ctx, R.drawable.bg_icon_box)
        }

        fun placeRunner() {
            val w = barBox.width
            if (w == 0) {
                barBox.post { if (barBox.width > 0) placeRunner() }
                return
            }
            val max = w - dp(18) - dp(16)
            runner.translationX = (max * pct / 100f).coerceAtLeast(0f)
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
                            swiping = false
                            when {
                                dx > th -> r.handle?.let { if (!isDone(it)) napToggle(it) }
                                dx < -th -> askBye(r)
                            }
                        }.start()
                    } else if (!longDone && e.actionMasked == android.view.MotionEvent.ACTION_UP) {
                        r.handle?.let { if (isDone(it)) playTorrent(it) }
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
            c.setTextColor(if (on) UiColors.onAccent(this@DownloaderActivity) else UiColors.text(this@DownloaderActivity))
            c.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            c.background = ContextCompat.getDrawable(this, if (on) R.drawable.bg_chip_white else R.drawable.bg_chip_outline)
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
        val keys = shown.map { it.first }
        if (keys != trKeys) {
            trList.removeAllViews()
            trRows.keys.retainAll(withSt.map { it.first }.toSet())
            shown.forEach { (hex, _, _) ->
                val r = trRows.getOrPut(hex) { TrRow(hex) }
                (r.root.parent as? ViewGroup)?.removeView(r.root)
                trList.addView(r.root, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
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
            repeat(20) {
                h = TorrentEngine.find(hex)
                if (h != null && TorrentEngine.mainMedia(h!!) != null) return@repeat
                Thread.sleep(250)
            }
            handler.post { h?.let { playTorrent(it) } ?: toast(getString(R.string.tr_no_media)) }
        }
    }

    // ================================================================ Link downloader

    private fun probe() {
        val url = urlBox.text.toString().trim()
        if (url.isEmpty()) return
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(urlBox.windowToken, 0)
        result.visibility = View.GONE
        probeBar.visibility = View.VISIBLE
        io.execute {
            val found = LinkProbe.probe(url)
            handler.post {
                if (isDestroyed) return@post
                probeBar.visibility = View.GONE
                if (found == null) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.dl_not_video)
                        .setMessage(R.string.dl_not_video_msg)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                } else {
                    info = found
                    quality = 0
                    showResult(found)
                }
            }
            if (found != null && !found.hls) loadThumb(found.url)
        }
    }

    private fun loadThumb(url: String) {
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
            if (!isDestroyed && bmp != null && info?.url == url) findViewById<ImageView>(R.id.dl_thumb).setImageBitmap(bmp)
        }
    }

    private fun showResult(i: LinkInfo) {
        result.visibility = View.VISIBLE
        findViewById<ImageView>(R.id.dl_thumb).setImageDrawable(null)
        findViewById<TextView>(R.id.dl_name).text = i.name
        findViewById<TextView>(R.id.dl_meta).text = listOfNotNull(
            if (i.hls) getString(R.string.dl_stream) else null,
            if (i.size > 0) formatSize(i.size) else null,
        ).joinToString(" · ").ifBlank { getString(R.string.dl_ready) }
        renderQualities()
    }

    private fun renderQualities() {
        val box = findViewById<LinearLayout>(R.id.dl_quality)
        box.removeAllViews()
        val q = info?.qualities ?: return
        box.visibility = if (q.size > 1 || info?.hls == true) View.VISIBLE else View.GONE
        q.take(4).forEachIndexed { idx, (label, _) ->
            val on = idx == quality
            box.addView(TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 16f
                setTypeface(typeface, if (on) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (on) UiColors.onAccent(this@DownloaderActivity) else UiColors.text(this@DownloaderActivity))
                background = ContextCompat.getDrawable(this@DownloaderActivity,
                    if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
                setOnClickListener {
                    quality = idx
                    renderQualities()
                }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { if (idx > 0) marginStart = dp(8) })
        }
    }

    private fun startDownload() {
        val i = info ?: return
        val (_, url) = i.qualities.getOrNull(quality) ?: return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        val button = findViewById<View>(R.id.dl_go)
        if (!button.isEnabled) return
        button.isEnabled = false
        io.execute {
            val resultStatus = runCatching {
                if (i.hls) {
                    val label = i.qualities.first { it.second == url }.first
                    val name = i.name.substringBeforeLast('.') + (if (label.endsWith("P")) "_$label" else "") + ".mp4"
                    FetchService.existing(applicationContext, url) ?: run {
                        ContextCompat.startForegroundService(applicationContext, Intent(this, FetchService::class.java)
                            .putExtra(FetchService.EXTRA_URL, url)
                            .putExtra(FetchService.EXTRA_NAME, name))
                        DownloadStart.STARTED
                    }
                } else {
                    DownloadStore.startDirect(applicationContext, i.copy(url = url))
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
                    result.visibility = View.GONE
                    urlBox.setText("")
                    renderDownloads()
                }
            }
        }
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
                else -> "${j.progress}%"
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

    private fun renderDownloads() {
        val items = collect()
        none.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        list.removeAllViews()
        fun section(title: Int, entries: List<Item>) {
            if (entries.isEmpty()) return
            list.addView(TextView(this).apply {
                text = getString(title)
                setTextColor(UiColors.text(this@DownloaderActivity))
                textSize = 17f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(dp(4), dp(14), dp(4), dp(4))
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
            thumb.setImageResource(R.drawable.ic_download)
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
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })
        col.addView(TextView(this).apply {
            text = it.status
            setTextColor(UiColors.muted(this@DownloaderActivity))
            textSize = 12f
        })
        if (it.running) {
            col.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = it.progress
                progressTintList = android.content.res.ColorStateList.valueOf(UiColors.accent(this@DownloaderActivity))
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(UiColors.line(this@DownloaderActivity))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply { topMargin = dp(6) })
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val uri = it.uri
        val mime = uri?.let { runCatching { contentResolver.getType(it) }.getOrNull() }
        val media = mime?.startsWith("video/") == true || mime?.startsWith("audio/") == true ||
            it.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in
            setOf("mp4", "mkv", "webm", "mov", "m4v", "mp3", "m4a", "flac", "wav")
        if (!it.running && uri != null && media) {
            row.addView(TextView(this).apply {
                setText(R.string.play)
                setTextColor(UiColors.onAccent(this@DownloaderActivity))
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minWidth = dp(60)
                setPadding(dp(10), 0, dp(10), 0)
                background = ContextCompat.getDrawable(this@DownloaderActivity, R.drawable.bg_black_pill)
                setOnClickListener { play(uri) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply {
                marginStart = dp(6)
            })
        }
        row.setOnClickListener { _ -> it.uri?.let { u -> play(u) } }
        row.setOnLongClickListener { _ ->
            MaterialAlertDialogBuilder(this)
                .setTitle(it.name)
                .setItems(arrayOf(getString(R.string.dl_remove))) { _, _ ->
                    if (it.dmId != null) {
                        if (it.running) (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).remove(it.dmId)
                        DownloadStore.remove(this, it.dmId)
                    } else FetchService.removeJob(this, it.key.removePrefix("j"))
                    renderDownloads()
                }
                .show()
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

    // ================================================================ WhatsApp Status

    private fun statusDocUri(business: Boolean): Uri {
        val pkg = if (business) "com.whatsapp.w4b" else "com.whatsapp"
        val app = if (business) "WhatsApp Business" else "WhatsApp"
        val path = if (Build.VERSION.SDK_INT >= 30) "Android/media/$pkg/$app/Media/.Statuses"
        else "$app/Media/.Statuses"
        return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")
    }

    private fun askStatusAccess(business: Boolean) {
        pickingBusiness = business
        try {
            pickTree.launch(statusDocUri(business))
        } catch (_: Exception) {
            pickTree.launch(null)
        }
    }

    private data class StatusFile(val uri: Uri, val name: String, val video: Boolean, val time: Long)

    private fun loadStatuses() {
        val trees = listOfNotNull(prefs.getString("tree_wa", null), prefs.getString("tree_wb", null))
            .map { Uri.parse(it) }
            .filter { t -> contentResolver.persistedUriPermissions.any { it.uri == t && it.isReadPermission } }
        if (trees.isEmpty()) {
            stEmpty.visibility = View.VISIBLE
            grid.adapter = null
            return
        }
        io.execute {
            val files = trees.flatMap { t ->
                try {
                    DocumentFile.fromTreeUri(this, t)?.listFiles()?.toList().orEmpty()
                } catch (_: Exception) {
                    emptyList()
                }
            }.mapNotNull { f ->
                val n = f.name ?: return@mapNotNull null
                val lower = n.lowercase()
                val video = lower.endsWith(".mp4") || lower.endsWith(".3gp") || lower.endsWith(".mkv")
                val image = lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")
                if (!video && !image) null else StatusFile(f.uri, n, video, f.lastModified())
            }.sortedByDescending { it.time }
            handler.post {
                if (isDestroyed) return@post
                stEmpty.visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
                findViewById<TextView>(R.id.st_msg).setText(
                    if (files.isEmpty()) R.string.st_empty else R.string.st_allow_msg
                )
                grid.adapter = StatusAdapter(files)
            }
        }
    }

    private fun saveStatus(f: StatusFile) {
        io.execute {
            val mime = if (f.video) "video/mp4" else (if (f.name.lowercase().endsWith(".png")) "image/png" else "image/jpeg")
            val uri = Saver.save(this, "Status_" + f.name, mime, "LotusPlay Status") {
                contentResolver.openInputStream(f.uri)!!
            }
            handler.post { toast(getString(if (uri != null) R.string.st_saved else R.string.dl_failed)) }
        }
    }

    private fun openStatus(f: StatusFile) {
        if (f.video) {
            play(f.uri)
            return
        }
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(0xFF000000.toInt())
            setOnClickListener { d.dismiss() }
        }
        Glide.with(this).load(f.uri).into(img)
        d.setContentView(img)
        d.show()
    }

    private inner class StatusAdapter(val files: List<StatusFile>) : RecyclerView.Adapter<StatusAdapter.VH>() {
        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val box: View = v.findViewById(R.id.st_box)
            val thumb: ImageView = v.findViewById(R.id.st_thumb)
            val play: View = v.findViewById(R.id.st_play)
            val save: View = v.findViewById(R.id.st_save)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_status, parent, false))
            vh.box.clipToOutline = true
            return vh
        }

        override fun getItemCount() = files.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val f = files[position]
            Glide.with(h.thumb).load(f.uri).centerCrop().into(h.thumb)
            h.play.visibility = if (f.video) View.VISIBLE else View.GONE
            h.itemView.setOnClickListener { openStatus(f) }
            h.save.setOnClickListener { saveStatus(f) }
        }
    }
}
