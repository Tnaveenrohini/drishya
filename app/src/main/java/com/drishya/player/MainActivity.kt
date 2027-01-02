package com.drishya.player

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private enum class Section { LOCAL, MUSIC, NETWORK, ME }

    private lateinit var header: View
    private lateinit var headerAppIcon: View
    private lateinit var selHeader: View
    private lateinit var selCount: TextView
    private lateinit var btnBack: ImageButton
    private lateinit var btnSearch: ImageButton
    private lateinit var btnSelect: ImageButton
    private lateinit var btnMenu: ImageButton
    private lateinit var searchBox: EditText
    private var searchActive = false
    private var foldersOpen = false
    private var videoFilters = VideoSearchFilters()
    private lateinit var bigTitle: TextView
    private lateinit var subTitle: TextView
    private lateinit var tabs: TabLayout
    private lateinit var recycler: RecyclerView
    private lateinit var emptyBox: View
    private lateinit var emptyText: TextView
    private lateinit var allowBtn: Button
    private lateinit var miniBar: LinearLayout
    private lateinit var miniThumb: ImageView
    private lateinit var miniTitle: TextView
    private lateinit var miniSub: TextView
    private lateinit var selectBar: View
    private lateinit var bottomNav: BottomNavigationView
    private var typing = false // the keyboard is open: the tabs step aside
    private var kidsShown = false

    private var rawVideos: List<Video> = emptyList()   // anni (private tho kalipi)
    private var allVideos: List<Video> = emptyList()   // private kakunda
    private var allTracks: List<Track> = emptyList()
    private var loaded = false
    private var mediaRefreshId = 0
    private var section = Section.LOCAL
    private var tab = 0
    private var openFolder: String? = null
    private var openPlaylist: String? = null
    /** The open "How much time do you have?" page, or -1. */
    private var timePick = -1
    private var query = ""

    // music sub-tabs: 0 Songs, 1 Albums, 2 Artists
    private var musicTab = 0
    private var openAlbum: String? = null
    private var openArtist: String? = null
    private var tabsMusic: Boolean? = null
    private var tabsRebuilding = false

    // private folder
    private var privateOpen = false
    private var launching = false

    // selection mode
    private var selecting = false
    // Full screen home: hero poster status bar venaka. statusTop = status bar height (px)
    private var statusTop = 0
    private var heroTop = false
    private lateinit var rootView: View
    private var wallpaperBitmap: android.graphics.Bitmap? = null
    private var wallpaperBusy = false
    private var retainAppearanceMenu = false
    private val selected = LinkedHashSet<String>()
    private var shownVideos: List<Video> = emptyList()

    // network
    private var openServer: SmbServer? = null
    private var smbPath = ""
    private var smbEntries: List<SmbEntry>? = null
    private var smbToken = 0

    private val io = Executors.newSingleThreadExecutor()
    private val netIo = Executors.newSingleThreadExecutor()
    private val resumePrefs by lazy { getSharedPreferences(Prefs.RESUME, MODE_PRIVATE) }
    private val searchRender = Runnable { if (!isDestroyed) render() }
    companion object {
        private const val STATE_PAGE = "page"
        private const val HOME_LIST_LIMIT = 40
        /** Set by the Downloader when Back leaves it as the only screen. */
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
    }
    private val settings by lazy { getSharedPreferences(Prefs.SETTINGS, MODE_PRIVATE) }

    private val wallpaperLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) importWallpaper(uri)
        }

    private val backupLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) Thread {
                val ok = Backup.save(applicationContext, uri)
                runOnUiThread { if (!isDestroyed) toast(getString(if (ok) R.string.backup_saved else R.string.backup_failed)) }
            }.start()
        }

    private val restoreLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) Thread {
                val r = Backup.restore(applicationContext, uri)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    if (r == null) { toast(getString(R.string.restore_failed)); return@runOnUiThread }
                    android.widget.Toast.makeText(this, getString(R.string.restore_done, r.found, r.missing), android.widget.Toast.LENGTH_LONG).show()
                    recreate()
                }
            }.start()
        }

    private fun backupMenu() = Afterlight.menu(this, getString(R.string.backup_title), listOf(
        Afterlight.Option(getString(R.string.backup_save), getString(R.string.backup_save_sub), icon = R.drawable.ic_file_add),
        Afterlight.Option(getString(R.string.backup_restore), getString(R.string.backup_restore_sub), icon = R.drawable.ic_refresh),
    )) { which ->
        runCatching {
            if (which == 0) backupLauncher.launch("filmi-play-backup-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".json")
            else restoreLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
        }.onFailure { toast(getString(if (which == 0) R.string.backup_failed else R.string.restore_failed)) }
    }

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            PermissionIntro.dismiss(this)
            refresh()
        }

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = goBack()
    }

    // ---- delete (Android 10 kinda permission, 11+ system confirm dialog)
    private var pendingDelete: List<Video> = emptyList()
    private var retryDeleteAfterGrant = false

    private val deleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
            val list = pendingDelete
            if (res.resultCode == RESULT_OK && list.isNotEmpty()) {
                if (retryDeleteAfterGrant) deleteNow(list) else onDeleted(list)
            }
            retryDeleteAfterGrant = false
        }

    private val binLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { refresh() }

    /** Recycle bin: deleted videos (system trash, kept 30 days) — restore or delete forever. */
    private fun openRecycleBin() {
        if (Build.VERSION.SDK_INT < 30) {
            toast(getString(R.string.bin_needs_11))
            return
        }
        val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val items = ArrayList<Triple<Uri, String, Long>>()
        try {
            val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
            contentResolver.query(
                base,
                arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.MediaColumns.DATE_EXPIRES),
                args, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    items += Triple(android.content.ContentUris.withAppendedId(base, c.getLong(0)), c.getString(1) ?: "Video", c.getLong(2))
                }
            }
        } catch (_: Exception) {
        }
        if (items.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.bin_title)
                .setMessage(R.string.bin_empty)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val now = System.currentTimeMillis() / 1000
        val labels = items.map { (_, name, exp) ->
            name + "\n" + getString(R.string.bin_days_left, ((exp - now) / 86400).coerceAtLeast(0L).toInt())
        }.toTypedArray<CharSequence>()
        val checked = BooleanArray(items.size)
        fun chosen() = items.filterIndexed { i, _ -> checked[i] }.map { it.first }.ifEmpty { items.map { it.first } }
        fun launch(pi: android.app.PendingIntent) {
            try {
                binLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } catch (_: Exception) {
                toast(getString(R.string.delete_failed))
            }
        }
        Afterlight.many(this, getString(R.string.bin_title) + " · " + items.size,
            labels.map { Afterlight.Option(it.toString()) }, checked) {
            Afterlight.menu(this, getString(R.string.bin_title), listOf(
                Afterlight.Option(getString(R.string.bin_restore), icon = R.drawable.ic_check),
                Afterlight.Option(getString(R.string.bin_delete_forever), icon = R.drawable.ic_delete, danger = true),
            )) { which ->
                launch(if (which == 0) MediaStore.createTrashRequest(contentResolver, chosen(), false)
                else MediaStore.createDeleteRequest(contentResolver, chosen()))
            }
        }
        toast(getString(R.string.bin_hint))
    }

    /** WhatsApp cleaner: old forwarded videos (30+ days); watched ones come ticked. */
    private fun openCleaner() {
        val list = oldWhatsApp()
        if (list.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.cleaner_title)
                .setMessage(R.string.cleaner_none)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val watched = list.map { Library.lastPlayed(this, it.uri.toString()) > 0 }
        val checked = watched.toBooleanArray()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        // Ring: share of the phone's WhatsApp videos that can go
        val allWa = allVideos.filter { it.folder.contains("whatsapp", true) }.sumOf { it.sizeBytes }.coerceAtLeast(1L)
        val ringBox = FrameLayout(this)
        val ring = com.google.android.material.progressindicator.CircularProgressIndicator(this).apply {
            isIndeterminate = false
            max = 100
            indicatorSize = dp(132)
            trackThickness = dp(14)
            setIndicatorColor(UiColors.accent(this@MainActivity))
            trackColor = UiColors.surface2(this@MainActivity)
            trackCornerRadius = dp(7)
        }
        ringBox.addView(ring, FrameLayout.LayoutParams(dp(132), dp(132), android.view.Gravity.CENTER))
        val ringText = TextView(this).apply {
            gravity = android.view.Gravity.CENTER
            setTextColor(UiColors.text(this@MainActivity))
            textSize = 13f
        }
        ringBox.addView(ringText, FrameLayout.LayoutParams(dp(110), FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        col.addView(ringBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(144)))
        col.addView(TextView(this).apply {
            text = getString(R.string.cleaner_found, list.size)
            gravity = android.view.Gravity.CENTER
            textSize = 12f
            setTextColor(UiColors.muted(this@MainActivity))
            setPadding(0, dp(4), 0, dp(10))
        })
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var dialog: androidx.appcompat.app.AlertDialog? = null
        fun refreshTotals() {
            val sel = list.filterIndexed { i, _ -> checked[i] }
            val bytes = sel.sumOf { it.sizeBytes }
            val size = android.text.format.Formatter.formatShortFileSize(this, bytes)
            ring.setProgressCompat(((bytes * 100) / allWa).toInt().coerceIn(0, 100), true)
            ringText.text = android.text.SpannableStringBuilder().apply {
                append(size, android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0)
                setSpan(android.text.style.RelativeSizeSpan(1.5f), 0, length, 0)
                append("\n" + getString(R.string.cleaner_freed))
            }
            dialog?.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.let { b ->
                b.text = if (Build.VERSION.SDK_INT >= 30) getString(R.string.cleaner_move, sel.size, size) else getString(R.string.delete)
                b.isEnabled = sel.isNotEmpty()
            }
        }
        list.forEachIndexed { i, v ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val box = android.widget.CheckBox(this).apply {
                isChecked = checked[i]
                buttonTintList = android.content.res.ColorStateList.valueOf(UiColors.accent(this@MainActivity))
                setOnCheckedChangeListener { _, on -> checked[i] = on; refreshTotals() }
            }
            row.addView(box)
            val th = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_thumb)
                clipToOutline = true
            }
            Glide.with(th).load(v.uri).centerCrop().into(th)
            row.addView(th, LinearLayout.LayoutParams(dp(80), dp(48)))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, 0, 0)
            }
            texts.addView(TextView(this).apply {
                text = v.name
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                textSize = 13f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(UiColors.text(this@MainActivity))
            })
            val size = android.text.format.Formatter.formatShortFileSize(this, v.sizeBytes)
            texts.addView(TextView(this).apply {
                text = getString(if (watched[i]) R.string.cleaner_watched else R.string.cleaner_unwatched, size)
                textSize = 11f
                setTextColor(UiColors.muted(this@MainActivity))
            })
            row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.setOnClickListener { box.toggle() }
            rows.addView(row)
        }
        col.addView(rows)
        val scroll = ScrollView(this).apply { addView(col) }
        dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cleaner_title)
            .setView(scroll)
            .setPositiveButton(if (Build.VERSION.SDK_INT >= 30) R.string.cleaner_move_short else R.string.delete) { _, _ ->
                val sel = list.filterIndexed { i, _ -> checked[i] }
                if (sel.isNotEmpty()) askDelete(sel)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
        refreshTotals()
    }

    private val writePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok && pendingDelete.isNotEmpty()) deleteNow(pendingDelete)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppAppearance.applyPalette(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        rootView = findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
        refreshWallpaper()
        if (currentBackdrop() == AppBackdrop.PHOTO) restoreWallpaper()
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
            // Home hero unnappudu top padding ledu — poster screen paiki velthundi
            typing = ime.bottom > bars.bottom
            findViewById<View>(R.id.nav_dock).visibility = if (kidsShown || typing) View.GONE else View.VISIBLE
            v.setPadding(bars.left, if (heroTop) 0 else bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            if (bars.top != statusTop) {
                statusTop = bars.top
                if (heroTop) v.post { render() }
            }
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(rootView)
        header = findViewById(R.id.header)
        headerAppIcon = findViewById(R.id.header_app_icon)
        selHeader = findViewById(R.id.sel_header)
        selCount = findViewById(R.id.sel_count)
        btnBack = findViewById(R.id.btn_back)
        btnSearch = findViewById(R.id.btn_search)
        btnSelect = findViewById(R.id.btn_select)
        btnMenu = findViewById(R.id.btn_menu)
        searchBox = findViewById(R.id.search_box)
        bigTitle = findViewById(R.id.big_title)
        paintWordmark() // the page opens with the name in place while the videos load
        headerAppIcon.visibility = View.VISIBLE
        if (savedInstanceState == null && intent.getBooleanExtra("afterlight_intro", false)) {
            bigTitle.alpha = .32f
            bigTitle.translationY = dockDp(13).toFloat()
            bigTitle.animate().alpha(1f).translationY(0f).setDuration(320L).start()
            intent.removeExtra("afterlight_intro")
        }
        subTitle = findViewById(R.id.sub_title)
        tabs = findViewById(R.id.tabs)
        recycler = findViewById(R.id.recycler)
        emptyBox = findViewById(R.id.empty_box)
        emptyText = findViewById(R.id.empty_text)
        allowBtn = findViewById(R.id.allow_btn)
        miniBar = findViewById(R.id.mini_bar)
        miniThumb = findViewById(R.id.mini_thumb)
        miniTitle = findViewById(R.id.mini_title)
        miniSub = findViewById(R.id.mini_sub)
        selectBar = findViewById(R.id.select_bar)
        bottomNav = findViewById(R.id.bottom_nav)
        SwipeRows(recycler, enabled = { !selecting && !KidsMode.on(this) }) { video, action ->
            when (action) {
                SwipeRows.PLAYLIST -> choosePlaylist(listOf(video.uri.toString()))
                SwipeRows.SHARE -> shareVideos(listOf(video))
                else -> askDelete(listOf(video))
            }
        }
        miniThumb.clipToOutline = true
        searchBox.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                searchActive = true
                backCallback.isEnabled = true
            }
        }
        searchBox.setOnEditorActionListener { _, action, _ ->
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) false
            else {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(searchBox.windowToken, 0)
                true
            }
        }

        recycler.layoutManager = LinearLayoutManager(this)
        // Remember which card a finger went down on, so the player can grow out of it.
        recycler.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: android.view.MotionEvent): Boolean {
                if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) lastTouched = rv.findChildViewUnder(e.x, e.y)
                return false
            }
        })
        // Smoother scrolling: keep a few more rows ready and skip change animations on full rebuilds.
        recycler.setItemViewCacheSize(12)
        recycler.itemAnimator = null
        allowBtn.setOnClickListener { requestPermission(audio = section == Section.MUSIC) }
        onBackPressedDispatcher.addCallback(this, backCallback)
        btnBack.setOnClickListener { goBack() }
        btnMenu.setOnClickListener {
            when {
                KidsMode.on(this) -> exitKids()
                section == Section.MUSIC -> showMusicMenu(it)
                else -> showHomeMenu(it)
            }
        }
        btnSelect.setOnClickListener { startSelecting(null) }
        NeonIcons.onTouch(btnSearch, btnSelect, btnMenu, findViewById(R.id.sel_delete))
        btnSearch.setOnClickListener { toggleSearch() }
        findViewById<View>(R.id.search_back).setOnClickListener { goBack() }
        findViewById<View>(R.id.sel_cancel).setOnClickListener { stopSelecting() }
        findViewById<View>(R.id.sel_all).setOnClickListener { selectAll() }
        findViewById<View>(R.id.sel_share).setOnClickListener { shareSelected() }
        findViewById<View>(R.id.sel_add).setOnClickListener { addSelectedToPlaylist() }
        findViewById<View>(R.id.sel_delete).setOnClickListener { askDelete(selectedVideos()) }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val next = s?.toString().orEmpty()
                if (next == query) return
                query = next
                // Wait for a short pause in typing so big libraries don't rebuild on every key.
                searchBox.removeCallbacks(searchRender)
                if (next.isEmpty()) render() else searchBox.postDelayed(searchRender, 180)
            }
        })

        setupTabs(music = false)
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                if (tabsRebuilding) return
                foldersOpen = false
                timePick = -1
                closeSearch()
                if (tabsMusic == true) {
                    musicTab = t.position
                    openAlbum = null
                    openArtist = null
                } else {
                    // Chips: Videos, Folders, Music, Playlists (the design's order)
                    when (t.position) {
                        1 -> { tab = 0; foldersOpen = true; openFolder = null }
                        2 -> { bottomNav.selectedItemId = R.id.nav_music; return }
                        3 -> tab = 2
                        else -> tab = 0
                    }
                }
                stopSelecting(render = false)
                render()
            }

            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {
                if (!tabsRebuilding && !selecting && searchActive) {
                    closeSearch()
                    render()
                }
            }
        })

        bottomNav.isItemActiveIndicatorEnabled = false
        bottomNav.setOnItemSelectedListener { item ->
            bottomNav.findViewById<View>(item.itemId)?.let { tabView ->
                val icon = tabView.findViewById<View>(com.google.android.material.R.id.navigation_bar_item_icon_view) ?: tabView
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    icon.scaleX = .7f; icon.scaleY = .7f
                    icon.animate().scaleX(1f).scaleY(1f).setDuration(420L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
                }
            }
            section = when (item.itemId) {
                R.id.nav_music -> Section.MUSIC
                R.id.nav_network -> Section.NETWORK
                R.id.nav_me -> Section.ME
                else -> Section.LOCAL
            }
            closeSearch()
            shownPage = null // a tap on a tab always starts at its top
            foldersOpen = false
            openFolder = null
            openPlaylist = null
            timePick = -1
            openServer = null
            smbEntries = null
            nasOpen = false
            openAlbum = null
            openArtist = null
            privateOpen = false
            stopSelecting(render = false)
            render()
            // Start the glide after the new page has a chance to complete layout.
            val selected = item.itemId
            val dock = findViewById<View>(R.id.nav_dock)
            dock.post {
                if (bottomNav.selectedItemId == selected) updateDock(selected)
            }
            true
        }

        buildDock()
        if (savedInstanceState?.getBoolean("nexplay_restore_appearance_menu") == true) {
            bottomNav.selectedItemId = R.id.nav_me
        }
        savedInstanceState?.getBundle(STATE_PAGE)?.let(::restorePage)

        window.decorView.postDelayed({ if (!isFinishing) RemoteSwitches.checkOnHome(this) }, 4000)
        if (!hasPermission()) PermissionIntro.show(this,
            allow = { requestPermission(withAudio = true) },
            choose = { requestPermission() })
        // Allowed in an older version, which asked only for reading: Android adds the other half without a question.
        else if (Build.VERSION.SDK_INT <= 28 && !granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)) requestPermission()
        openDebugScreen()
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) {
            recycler.post { if (!isDestroyed) bottomNav.selectedItemId = R.id.nav_network }
        }
    }

    /**
     * Debug builds only: `--es debug_screen folders|playlists|music|downloads|me|search:<text>|colour|theme`
     * opens a page directly so CI can screenshot it. Release builds ignore the extra.
     */
    /** Debug only: every home-screen widget drawn in a sheet, so CI screenshots can show them. */
    private fun previewWidgets() {
        Thread {
            val c = applicationContext
            val list = listOf(Widgets.buildContinue(c), NexWidget.build(c), Widgets.buildDownloads(c),
                Widgets.buildPaste(c), Widgets.buildReady(c))
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val d = resources.displayMetrics.density
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding((16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
                    setBackgroundColor(0xFF2A2236.toInt())
                }
                val sizes = listOf(2 to 4, 1 to 4, 2 to 2, 1 to 4, 2 to 4)
                (list + Widgets.buildRemote(c)).forEachIndexed { i, rv ->
                    val (rows, cols) = sizes.getOrElse(i) { 2 to 2 }
                    val v = rv.apply(c, box)
                    box.addView(v, LinearLayout.LayoutParams((cols * 84 * d).toInt() - (8 * d).toInt(), (rows * 84 * d).toInt() - (8 * d).toInt())
                        .apply { topMargin = (8 * d).toInt() })
                }
                val scroll = android.widget.ScrollView(this).apply { addView(box) }
                android.app.Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen).apply {
                    setContentView(scroll)
                    show()
                }
            }
        }.start()
    }

    /** "Filmi" in the app colour, "Play" in the text colour. */
    private fun paintWordmark() {
        val appName = getString(R.string.app_name)
        bigTitle.textSize = 28f
        bigTitle.typeface = Fonts.heading(this)
        bigTitle.letterSpacing = -.03f
        bigTitle.text = if (!appName.contains(' ')) appName else android.text.SpannableString(appName).apply {
            setSpan(android.text.style.ForegroundColorSpan(UiColors.accent(this@MainActivity)), 0, appName.indexOf(' '), 0)
        }
    }

    private fun openDebugScreen() {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val screen = intent.getStringExtra("debug_screen") ?: return
        recycler.postDelayed({
            if (isDestroyed) return@postDelayed
            when {
                screen == "folders" -> { foldersOpen = true; render() }
                screen == "playlists" -> openLocalTab(2)
                screen == "allvideos" -> openLocalTab(1)
                screen == "music" -> bottomNav.selectedItemId = R.id.nav_music
                screen == "downloads" -> bottomNav.selectedItemId = R.id.nav_network
                screen == "me" -> bottomNav.selectedItemId = R.id.nav_me
                screen == "colour" -> { bottomNav.selectedItemId = R.id.nav_me; recycler.postDelayed({ chooseAppColour() }, 600) }
                screen == "theme" -> { bottomNav.selectedItemId = R.id.nav_me; recycler.postDelayed({ chooseTheme() }, 600) }
                screen == "song" && allTracks.isNotEmpty() -> launchPlayer(
                    allTracks.map { it.uri.toString() }, allTracks.map { it.title }, 0, audio = true,
                    artists = allTracks.map { it.artist },
                )
                screen == "pin" -> unlockPrivate()
                screen == "kids" -> { KidsMode.enable(this, allVideos.map { it.folder }.toSet(), 0); enterKidsUi() }
                screen == "kidsoff" -> { KidsMode.disable(this); render() }
                screen == "nas" -> openNas()
                screen == "playback" -> PlaybackSettingsActivity.open(this)
                screen == "newpl" -> askPlaylistName(allVideos.take(2).map { it.uri.toString() }) {}
                screen == "clip" -> allVideos.firstOrNull()?.let { ClipMaker.open(this, it) }
                screen == "shrink" -> allVideos.firstOrNull()?.let { WhatsAppShrink.start(this, it) }
                screen == "audio" -> allVideos.firstOrNull()?.let { SaveAudio.start(this, it) }
                screen == "recap" -> {
                    if (WatchStats.months(this).isEmpty()) for (d in 1..9) allVideos.forEach { v ->
                        WatchStats.add(this, v.uri.toString(), 38 * 60_000L, java.util.Calendar.getInstance().apply { set(java.util.Calendar.DAY_OF_MONTH, d); set(java.util.Calendar.HOUR_OF_DAY, 21) })
                    }
                    Recap.open(this)
                }
                screen == "backup" -> Thread {
                    val f = java.io.File(filesDir, "debug-backup.json")
                    val ok = Backup.save(this, Uri.fromFile(f))
                    val r = Backup.restore(this, Uri.fromFile(f))
                    android.util.Log.i("NexBackup", "saved=$ok found=${r?.found} missing=${r?.missing} bytes=${f.length()}")
                }.start()
                screen == "vmenu" -> allVideos.firstOrNull()?.let { videoMenu(it) }
                screen == "hmenu" -> showHomeMenu(btnMenu)
                screen == "widgets" -> previewWidgets()
                screen == "playlist" -> {
                    if (Library.userPlaylistNames(this).isEmpty()) {
                        Library.create(this, "Family")
                        allVideos.take(5).forEach { Library.add(this, "Family", it.uri.toString()) }
                    }
                    openPlaylist = Library.userPlaylistNames(this).first(); tab = 2; render()
                }
                screen == "compare" -> startActivity(Intent(this, CompareVideoActivity::class.java))
                screen.startsWith("folder:") -> { foldersOpen = true; openFolder = screen.substringAfter(':'); render() }
                screen.startsWith("search:") -> { toggleSearch(); searchBox.setText(screen.substringAfter(':')) }
            }
        }, 1200)
    }

    // ------------------------------------------------------------ Bottom bar: floating glass pill

    private class DockItem(val id: Int, val icon: Int, val label: Int, val color: Int)

    private val dockCells = ArrayList<LinearLayout>()
    private val dockColors = HashMap<Int, Int>()
    private val dockIndicator = DockIndicator()
    private var lastDockSelection = View.NO_ID

    private fun dockDp(v: Int) = (v * resources.displayMetrics.density + .5f).toInt()

    private fun dockPill(fill: Int, radius: Int, stroke: Int? = null) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dockDp(radius).toFloat()
            stroke?.let { setStroke(dockDp(1), it) }
        }

    private fun buildDock() {
        val dock = findViewById<LinearLayout>(R.id.nav_dock)
        val context = dock.context
        val surface = UiColors.surface(context)
        val stroke = androidx.core.graphics.ColorUtils.setAlphaComponent(UiColors.line(context), 228)
        // Floating bar: the list scrolls under it, and it is solid so the names on it stay readable.
        val glass = android.graphics.drawable.GradientDrawable().apply {
            setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(surface, 255))
            cornerRadius = dockDp(26).toFloat()
            setStroke(dockDp(1).coerceAtLeast(1), androidx.core.graphics.ColorUtils.setAlphaComponent(UiColors.line(context), 150))
        }
        val bar = android.graphics.drawable.LayerDrawable(arrayOf(glass, dockIndicator))
        dock.background = bar
        dock.clipToOutline = true
        dock.elevation = dockDp(6).toFloat()
        (dock.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.setMargins(dockDp(12), dockDp(2), dockDp(12), dockDp(10))
            dock.layoutParams = it
        }
        val tintRipple = android.content.res.ColorStateList.valueOf(
            androidx.core.graphics.ColorUtils.setAlphaComponent(UiColors.text(context), 36)
        )
        val items = listOf(
            DockItem(R.id.nav_local, R.drawable.neon_videos, R.string.title_videos, R.color.neon_pink),
            DockItem(R.id.nav_music, R.drawable.neon_music, R.string.tab_music, R.color.neon_violet),
            DockItem(R.id.nav_network, R.drawable.neon_downloads, R.string.chip_downloads, R.color.neon_cyan),
            DockItem(R.id.nav_me, R.drawable.neon_tune, R.string.nav_me, R.color.neon_yellow),
        )
        items.forEach { item ->
            dockColors[item.id] = androidx.core.content.ContextCompat.getColor(context, item.color)
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                tag = item.id
                contentDescription = getString(item.label)
                isFocusable = true
                foreground = android.graphics.drawable.RippleDrawable(
                    tintRipple, null, dockPill(android.graphics.Color.WHITE, 30)
                )
                setOnClickListener {
                    if (bottomNav.selectedItemId != item.id) bottomNav.selectedItemId = item.id
                    else NeonIcons.play(getChildAt(0))
                }
            }
            val icon = ImageView(context).apply {
                setImageResource(item.icon)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            cell.addView(icon, LinearLayout.LayoutParams(dockDp(24), dockDp(24)))
            val label = TextView(context).apply {
                text = getString(item.label)
                gravity = android.view.Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setPadding(dockDp(2), 0, dockDp(2), 0)
            }
            label.textSize = 11f
            cell.addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dockDp(8) })
            dock.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = dockDp(2)
                marginEnd = dockDp(2)
            })
            dockCells += cell
        }
        findViewById<View>(R.id.nav_play).setOnClickListener { resumeLast() }
        // Scroll the final row above whatever floating controls are currently visible.
        findViewById<View>(R.id.floating_controls).addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val bottom = v.height + dockDp(10)
            if (recycler.paddingBottom != bottom) {
                recycler.setPadding(recycler.paddingLeft, recycler.paddingTop, recycler.paddingRight, bottom)
            }
        }
        dock.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) {
                updateDock(bottomNav.selectedItemId, animate = false)
            }
        }
        updateDock(bottomNav.selectedItemId, animate = false)
    }

    private fun nVideos(n: Int) = resources.getQuantityString(R.plurals.pl_videos, n, n)
    private fun nSongs(n: Int) = resources.getQuantityString(R.plurals.pl_songs, n, n)

    private fun dockAccent() = DockAccent.read(settings.getString(DockAccent.PREF, null))

    private fun updateDock(selected: Int, animate: Boolean = true) {
        val context = findViewById<View>(R.id.nav_dock).context
        val chosen = dockAccent() // a colour picked in Settings wins; otherwise each tab has its own
        val muted = UiColors.muted(context)
        dockCells.forEach { cell ->
            val accent = dockColors[cell.tag as Int]?.takeIf { chosen == DockAccent.THEME } ?: chosen.color(this)
            val highlighted = androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 0x29)
            val active = cell.tag == selected
            cell.isSelected = active
            if (active && cell.width > 0 && cell.height > 0) {
                val moved = lastDockSelection != View.NO_ID && selected != lastDockSelection
                val iconView = cell.getChildAt(0)
                val cx = cell.left + cell.width / 2f
                val top = cell.top + iconView.top - dockDp(4).toFloat()
                dockIndicator.move(
                    android.graphics.RectF(cx - dockDp(28), top, cx + dockDp(28), top + dockDp(30)),
                    highlighted, dockDp(15).toFloat(),
                    animate && moved,
                )
                if (animate && moved) NeonIcons.play(cell.getChildAt(0))
            }
            (cell.getChildAt(0) as ImageView).imageTintList =
                android.content.res.ColorStateList.valueOf(if (active) accent else muted)
            (cell.getChildAt(1) as TextView).apply {
                setTextColor(if (active) accent else muted)
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
        }
        lastDockSelection = selected
    }

    /** Lotus "Play" button: continue the last unfinished video, else the newest one. */
    private fun resumeLast() {
        val last = Library.recent(this, allVideos)
            .firstOrNull { resumePrefs.getLong(it.uri.toString(), 0L) > 5000 }
            ?: allVideos.maxByOrNull { it.dateAdded }
        if (last != null) openPlayer(listOf(last), 0) else toast(getString(R.string.resume_none))
    }

    override fun onResume() {
        super.onResume()
        Widgets.refreshAll(this)
        // A header button can come back from a menu or another screen still lit; settle it.
        listOf<View>(btnSearch, btnSelect, btnMenu).forEach { it.isPressed = false; it.jumpDrawablesToCurrentState() }
        CrashLog.take(this)?.let { report ->
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.crash_title)
                .setMessage(report.take(900))
                .setPositiveButton(R.string.share) { _, _ ->
                    startActivity(Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), null))
                }
                .setNegativeButton(android.R.string.ok, null)
                .show()
        }
        launching = false
        refresh()
        refreshMiniVideo()
        // A download finishing while the app is open (a torrent moved into Movies/Filmi Play, a link saved)
        // shows up in Videos and Folders without leaving the screen.
        if (hasPermission()) runCatching {
            contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaWatcher)
            contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaWatcher)
        }
    }

    private val mediaRefresh = Runnable { if (!isDestroyed) refresh() }
    private val mediaWatcher = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            recycler.removeCallbacks(mediaRefresh)
            recycler.postDelayed(mediaRefresh, 1500L)
        }
    }

    override fun onPause() {
        super.onPause()
        runCatching { contentResolver.unregisterContentObserver(mediaWatcher) }
        recycler.removeCallbacks(mediaRefresh)
    }

    override fun onStop() {
        super.onStop()
        // Mini player: let go of the picture; pause unless background play is on
        val mp = PlayerHolder.peek()
        if (mp != null) {
            mp.removeListener(miniListener)
            if (PlayerHolder.miniVideo && !settings.getBoolean(Prefs.BG_PLAY, false)) mp.pause()
        }
        findViewById<androidx.media3.ui.PlayerView>(R.id.mv_view).player = null
        // App nunchi bayataki vellithe private folder malli lock
        if (!launching && privateOpen) {
            privateOpen = false
            stopSelecting(render = false)
        }
    }

    // ------------------------------------------------------------ Mini player (video keeps playing while browsing)

    private val miniListener = object : androidx.media3.common.Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = updateMiniPlayIcon()
        override fun onPlaybackStateChanged(playbackState: Int) = updateMiniPlayIcon()
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = updateMiniPlayIcon()
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            findViewById<TextView>(R.id.mv_title).text = shortTitle(mediaItem?.mediaMetadata?.title)
        }
    }

    /** The button and the line under the title always agree: Playing, Loading or Paused. */
    private fun updateMiniPlayIcon() {
        val p = PlayerHolder.peek()
        val playing = p?.isPlaying == true
        val loading = !playing && p?.playWhenReady == true && p.playbackState == androidx.media3.common.Player.STATE_BUFFERING
        findViewById<ImageButton>(R.id.mv_play).apply {
            setImageResource(if (playing || loading) R.drawable.ic_pause else R.drawable.ic_play)
            contentDescription = getString(if (playing || loading) R.string.pause else R.string.play)
        }
        findViewById<TextView>(R.id.mv_status)?.setText(when {
            playing -> R.string.mini_hint
            loading -> R.string.mini_hint_loading
            else -> R.string.mini_hint_paused
        })
    }

    private fun shortTitle(t: CharSequence?): CharSequence? {
        val str = t?.toString() ?: return t
        val ext = str.substringAfterLast('.', "").lowercase()
        return if (ext in setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "3gp", "ts", "flv", "wmv")) str.substringBeforeLast('.') else t
    }

    private fun refreshMiniVideo() {
        val card = findViewById<View>(R.id.mini_video)
        val view = findViewById<androidx.media3.ui.PlayerView>(R.id.mv_view)
        val p = PlayerHolder.peek()
        val on = PlayerHolder.miniVideo && p != null && p.mediaItemCount > 0 &&
            p.currentMediaItem?.mediaMetadata?.mediaType != androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC
        if (!on) {
            if (PlayerHolder.miniVideo) PlayerHolder.miniVideo = false
            view.player = null
            card.visibility = View.GONE
            return
        }
        p!!
        miniBar.visibility = View.GONE
        card.visibility = View.VISIBLE
        findViewById<View>(R.id.mv_box).clipToOutline = true
        view.player = p
        p.removeListener(miniListener)
        p.addListener(miniListener)
        findViewById<TextView>(R.id.mv_title).text = shortTitle(p.currentMediaItem?.mediaMetadata?.title)
        updateMiniPlayIcon()
        findViewById<View>(R.id.mv_play).setOnClickListener {
            val pl = PlayerHolder.peek() ?: return@setOnClickListener
            if (pl.isPlaying) pl.pause() else pl.playAgain()
        }
        findViewById<View>(R.id.mv_close).setOnClickListener { closeMiniVideo() }
        val open = { startActivity(Intent(this, PlayerActivity::class.java)) }
        card.setOnClickListener { open() }
        // Swipe up on the card opens the full player
        var downY = 0f
        card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> downY = e.rawY
                android.view.MotionEvent.ACTION_MOVE -> v.translationY = (e.rawY - downY).coerceAtMost(0f) / 3f
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    val dy = e.rawY - downY
                    v.animate().translationY(0f).setDuration(150).start()
                    if (dy < -dockDp(48)) {
                        open()
                        return@setOnTouchListener true
                    }
                    if (e.actionMasked == android.view.MotionEvent.ACTION_UP && kotlin.math.abs(dy) < dockDp(8)) v.performClick()
                }
            }
            true
        }
    }

    private fun closeMiniVideo() {
        val p = PlayerHolder.peek()
        if (p != null) {
            val item = p.currentMediaItem
            if (item != null && p.currentPosition > 5000 && p.duration > 0 && p.currentPosition < p.duration - 5000) {
                resumePrefs.edit().putLong(item.mediaId, p.currentPosition).apply()
            }
            p.removeListener(miniListener)
            p.stop()
            p.clearMediaItems()
        }
        findViewById<androidx.media3.ui.PlayerView>(R.id.mv_view).player = null
        stopService(Intent(this, PlaybackService::class.java))
        PlayerHolder.release()
        PlayerHolder.miniVideo = false
        refreshMiniVideo()
        render()
    }

    /** Videos tabs leda Music tabs — okate TabLayout. */
    private fun setupTabs(music: Boolean) {
        if (tabsMusic == music) return
        tabsMusic = music
        tabsRebuilding = true
        tabs.removeAllTabs()
        val labels = if (music) listOf(R.string.tab_songs, R.string.tab_albums, R.string.tab_artists)
        else listOf(R.string.title_videos, R.string.tab_folders, R.string.tab_music, R.string.tab_playlists)
        labels.forEach { res ->
            // Each tab is its own chip, sized to its label (no clipped text)
            val chip = TextView(this)
            chip.setText(res)
            chip.textSize = 13f
            chip.setTypeface(null, android.graphics.Typeface.BOLD)
            chip.gravity = android.view.Gravity.CENTER
            chip.maxLines = 1
            chip.setTextColor(ContextCompat.getColorStateList(this, R.color.tab_chip_text))
            chip.background = ContextCompat.getDrawable(this, R.drawable.bg_tab_chip)
            chip.setPadding(dockDp(16), 0, dockDp(16), 0)
            chip.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dockDp(44))
            tabs.addTab(tabs.newTab().setCustomView(chip))
        }
        val sel = if (music) musicTab else localChip()
        tabs.getTabAt(sel)?.select()
        tabsRebuilding = false
    }

    private fun applyPrivacy() {
        val hidden = Privacy.all(this)
        allVideos = if (hidden.isEmpty()) rawVideos else rawVideos.filter { it.uri.toString() !in hidden }
        // Kids mode: only the folders the parent picked
        if (KidsMode.on(this)) {
            val ok = KidsMode.folders(this)
            allVideos = allVideos.filter { it.folder in ok }
        }
    }

    // ------------------------------------------------------------ Kids mode

    private fun setupKids() {
        if (!Privacy.hasPin(this)) {
            toast(getString(R.string.kids_need_pin))
            PinScreen(this, setMode = true) { setupKids() }.show()
            return
        }
        val hidden = Privacy.all(this)
        val folders = rawVideos.filter { it.uri.toString() !in hidden }.groupBy { it.folder }
            .toList().sortedBy { it.first.lowercase() }
        if (folders.isEmpty()) {
            toast(getString(R.string.no_videos))
            return
        }
        val before = KidsMode.folders(this)
        val checked = BooleanArray(folders.size) { folders[it].first in before }
        val labels = folders.map { "${it.first}  ·  ${it.second.size}" }.toTypedArray<CharSequence>()
        Afterlight.many(this, getString(R.string.kids_pick_folders), labels.map { Afterlight.Option(it.toString()) }, checked) {
            val chosen = folders.filterIndexed { i, _ -> checked[i] }.map { it.first }.toSet()
            if (chosen.isEmpty()) {
                toast(getString(R.string.kids_pick_one))
                return@many
            }
            val mins = intArrayOf(30, 60, 120, 0)
            val names = listOf(R.string.kids_30, R.string.kids_60, R.string.kids_120, R.string.kids_nolimit)
                .map { Afterlight.Option(getString(it)) }
            Afterlight.choose(this, getString(R.string.kids_daily), names, 1, commit = true) { pick ->
                KidsMode.enable(this, chosen, mins[pick.coerceIn(0, 3)])
                enterKidsUi()
            }
        }
    }

    private fun enterKidsUi() {
        applyPrivacy()
        stopSelecting(render = false)
        openFolder = null
        openPlaylist = null
        privateOpen = false
        tab = 0
        if (bottomNav.selectedItemId != R.id.nav_local) bottomNav.selectedItemId = R.id.nav_local else render()
        toast(getString(R.string.kids_on_toast))
    }

    private fun exitKids() {
        PinScreen(this, setMode = false) {
            KidsMode.disable(this)
            applyPrivacy()
            render()
            toast(getString(R.string.kids_off_toast))
        }.show()
    }

    // ------------------------------------------------------------ permission + data

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun hasPermission(): Boolean = when {
        Build.VERSION.SDK_INT >= 34 ->
            granted(Manifest.permission.READ_MEDIA_VIDEO) ||
                granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> granted(Manifest.permission.READ_MEDIA_VIDEO)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun hasAudioPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.READ_MEDIA_AUDIO)
        else granted(Manifest.permission.READ_EXTERNAL_STORAGE)

    private fun requestPermission(audio: Boolean = false, withAudio: Boolean = false) {
        val perms = when {
            // Up to Android 9 saving a download or a clip needs its own half of the same permission.
            Build.VERSION.SDK_INT <= 28 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            Build.VERSION.SDK_INT < 33 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            audio -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
            withAudio && Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            withAudio -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            else -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        }
        permLauncher.launch(perms)
    }

    private fun refresh() {
        val refreshId = ++mediaRefreshId
        val canReadVideos = hasPermission()
        val canReadAudio = hasAudioPermission()
        if (!canReadVideos) {
            rawVideos = emptyList()
            applyPrivacy()
        }
        if (!canReadAudio) allTracks = emptyList()
        if (!canReadVideos && !canReadAudio) {
            loaded = false
            render()
            return
        }
        io.execute {
            val list = if (canReadVideos) {
                try { VideoRepository.load(this) } catch (e: Exception) { emptyList() }
            } else emptyList()
            val tracks = if (canReadAudio) {
                try { AudioRepository.load(this) } catch (e: Exception) { emptyList() }
            } else emptyList()
            runOnUiThread {
                if (isDestroyed || refreshId != mediaRefreshId) return@runOnUiThread
                rawVideos = if (hasPermission()) list else emptyList()
                applyPrivacy()
                allTracks = if (hasAudioPermission()) tracks else emptyList()
                loaded = true
                render()
            }
        }
    }

    // ------------------------------------------------------------ header / navigation

    private fun goBack() {
        if (selecting) {
            stopSelecting()
            return
        }
        val server = openServer
        if (server != null) {
            if (smbPath.isNotEmpty()) openSmb(server, smbPath.substringBeforeLast('/', ""))
            else {
                openServer = null
                smbEntries = null
                render()
            }
            return
        }
        if (nasOpen && section == Section.NETWORK) {
            nasOpen = false
            render()
            return
        }
        if (searchActive || query.isNotBlank()) {
            closeSearch()
            render()
            return
        }
        if (timePick >= 0) {
            timePick = -1
            render()
            return
        }
        if (openFolder != null && foldersOpen) {
            openFolder = null
            render()
            return
        }
        // From a top-level page (Folders, Playlists, All videos) back goes to Videos home.
        val topLevel = openPlaylist == null && openAlbum == null && openArtist == null && !privateOpen
        foldersOpen = false
        openFolder = null
        openPlaylist = null
        openAlbum = null
        openArtist = null
        privateOpen = false
        if (topLevel) tab = 0
        render()
    }

    private fun closeSearch() {
        searchActive = false
        if (searchBox.hasFocus()) {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(searchBox.windowToken, 0)
            searchBox.clearFocus()
            rootView.requestFocus()
        }
        if (searchBox.text.isNotEmpty()) {
            searchBox.text.clear()
        }
    }

    private fun toggleSearch() {
        if (searchActive) {
            closeSearch()
            render()
            return
        }
        searchActive = true
        render()
        searchBox.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun showHomeMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            setOnDismissListener { anchor.isPressed = false; anchor.jumpDrawablesToCurrentState() }
            menuInflater.inflate(R.menu.home_more, menu)
            setForceShowIcon(true)
            menu.findItem(R.id.m_compare_videos).isVisible = !KidsMode.on(this@MainActivity)
            val sortId = when (settings.getString("sort", "date")) {
                "name" -> R.id.m_sort_name
                "length" -> R.id.m_sort_length
                "size" -> R.id.m_sort_size
                else -> R.id.m_sort_date
            }
            menu.findItem(sortId)?.isChecked = true
            val onItem: (android.view.MenuItem) -> Boolean = {
                when (it.itemId) {
                    R.id.m_scan -> scanForVideos()
                    R.id.m_sort_date -> setSort("date")
                    R.id.m_sort_name -> setSort("name")
                    R.id.m_sort_length -> setSort("length")
                    R.id.m_sort_size -> setSort("size")
                    R.id.m_compare_videos -> startActivity(Intent(this@MainActivity, CompareVideoActivity::class.java))
                }
                true
            }
            Afterlight.popup(this@MainActivity, getString(R.string.more), menu, onItem)
        }
    }

    private fun setSort(key: String) {
        settings.edit().putString("sort", key).apply()
        render()
    }

    private fun sorted(list: List<Video>): List<Video> = when (settings.getString("sort", "date")) {
        "name" -> list.sortedBy { it.name.lowercase() }
        "length" -> list.sortedByDescending { it.durationMs }
        "size" -> list.sortedByDescending { it.sizeBytes }
        else -> list.sortedByDescending { it.dateAdded }
    }

    private fun scanForVideos() {
        // MediaStore ki kotha files chupinchamani adigi, malli load chestham
        try {
            val dirs = listOf(
                android.os.Environment.DIRECTORY_MOVIES,
                android.os.Environment.DIRECTORY_DOWNLOADS,
                android.os.Environment.DIRECTORY_DCIM,
            ).map { android.os.Environment.getExternalStoragePublicDirectory(it).absolutePath }
            android.media.MediaScannerConnection.scanFile(this, dirs.toTypedArray(), null) { _, _ -> }
        } catch (_: Exception) {
        }
        toast(getString(R.string.scan_videos) + "…")
        refresh()
    }

    // ------------------------------------------------------------ rendering

    private fun showEmpty(text: String, showButton: Boolean) {
        recycler.visibility = View.GONE
        emptyBox.visibility = View.VISIBLE
        emptyText.text = text
        findViewById<ImageView>(R.id.empty_art)?.setImageResource(when (section) {
            Section.MUSIC -> R.drawable.art_empty_music
            Section.NETWORK -> R.drawable.art_empty_downloads
            else -> R.drawable.art_empty_videos
        })
        allowBtn.visibility = if (showButton) View.VISIBLE else View.GONE
    }

    private fun hideEmpty() {
        emptyBox.visibility = View.GONE
        recycler.visibility = View.VISIBLE
    }

    private fun playlistLabel(key: String) =
        if (key == Library.FAVOURITES) getString(R.string.favourites) else key

    private fun render() {
        val old = shownPage
        val list = recycler.layoutManager
        val at = if (recycler.adapter == null || recycler.adapter is ShimmerAdapter) null else list?.onSaveInstanceState()
        if (old != null && at != null) pageScroll[old] = at
        val seen = if (at != null) videosOnScreen() else emptyList()
        renderNow()
        val now = pageKey()
        shownPage = now
        // Drawing the same page again (coming back from a video, ticking a row, a new download) keeps your
        // place in the list; so does coming back out of a folder, album or playlist.
        val cameBack = old != null && now != old && now.substringBefore('|').toInt() < old.substringBefore('|').toInt() &&
            now.split('|')[1] == old.split('|')[1]
        if (now == old || cameBack) pageScroll[now]?.let { list?.onRestoreInstanceState(it) }
        if (now == old) holdPlace(seen)
        slideIfPageChanged()
    }

    private var shownPage: String? = null
    private val pageScroll = HashMap<String, android.os.Parcelable>()

    private class Seen(val uri: String, val position: Int, val top: Int)

    private fun videosOnScreen(): List<Seen> {
        if ((recycler.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() == 0) return emptyList() // the top stays the top
        return (0 until recycler.childCount).mapNotNull { i ->
            val child = recycler.getChildAt(i)
            val holder = recycler.getChildViewHolder(child)
            val rows = holder.bindingAdapter as? VideoRowAdapter ?: return@mapNotNull null
            rows.uriAt(holder.bindingAdapterPosition)?.let { Seen(it, holder.absoluteAdapterPosition, child.top) }
        }
    }

    /**
     * A watched video leaves "New" for "Earlier", and ticking rows takes the filters off the top, so the same
     * row number is another video. Go by the videos that were on screen, and by the one that moved least.
     */
    private fun holdPlace(seen: List<Seen>) {
        if (seen.isEmpty()) return
        val parts = (recycler.adapter as? androidx.recyclerview.widget.ConcatAdapter)?.adapters ?: listOfNotNull(recycler.adapter)
        fun place(uri: String): Int {
            var before = 0
            parts.forEach { part ->
                val i = (part as? VideoRowAdapter)?.indexOf(uri) ?: -1
                if (i >= 0) return before + i
                before += part.itemCount
            }
            return -1
        }
        val best = seen.map { it to place(it.uri) }.filter { it.second >= 0 }
            .minByOrNull { (was, now) -> kotlin.math.abs(now - was.position) } ?: return
        (recycler.layoutManager as? LinearLayoutManager)
            ?.scrollToPositionWithOffset(best.second, best.first.top - recycler.paddingTop)
    }

    /** How deep | which section | everything that decides what the list shows. */
    private fun pageKey(): String {
        val depth = listOf(openFolder, openPlaylist, openAlbum, openArtist, openServer).count { it != null } +
            (if (foldersOpen) 1 else 0) + (if (nasOpen) 1 else 0) + (if (privateOpen) 1 else 0) + (if (timePick >= 0) 1 else 0)
        return listOf(depth, section, tab, foldersOpen, openFolder, openPlaylist, musicTab, openAlbum, openArtist, privateOpen,
            nasOpen, openServer?.id, smbPath, timePick, query, videoFilters, settings.getString("sort", "date")).joinToString("|")
    }

    /** Turning the phone keeps this screen and everything open on it; only the sizes are worked out again. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        render()
        val dock = findViewById<View>(R.id.nav_dock)
        dock.post { if (!isDestroyed) updateDock(bottomNav.selectedItemId, animate = false) }
    }

    // ------------------------------------------------------------ motion (design: Idea 2)

    private var lastPageKey: String? = null
    private var lastPageRank = 0
    private var lastTouched: View? = null
    private var launchFrom: View? = null

    /** Pages slide in from the side they sit on: tabs left to right, opened folders from the right. */
    private fun slideIfPageChanged() {
        val depth = listOf(openFolder, openPlaylist, openAlbum, openArtist, openServer).count { it != null } +
            (if (nasOpen) 1 else 0) + (if (privateOpen) 1 else 0)
        val rank = section.ordinal * 100 + localChip() * 10 + depth
        val key = "$rank|$openFolder|$openPlaylist|$openAlbum|$openArtist|${openServer?.id}|${searchBox.visibility}"
        val before = lastPageKey
        lastPageKey = key
        val dir = if (rank >= lastPageRank) 1 else -1
        lastPageRank = rank
        if (before == null || before == key || !android.animation.ValueAnimator.areAnimatorsEnabled()) return
        recycler.animate().cancel()
        recycler.translationX = dir * resources.displayMetrics.density * 48f
        recycler.alpha = 0f
        recycler.animate().translationX(0f).alpha(1f).setDuration(260L)
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
    }

    private fun renderNow() {
        val server = openServer
        val inside = openFolder != null || openPlaylist != null || server != null ||
            timePick >= 0 || openAlbum != null || openArtist != null || privateOpen || (nasOpen && section == Section.NETWORK)
        backCallback.isEnabled = inside || foldersOpen || tab != 0 || selecting || searchActive || query.isNotBlank()

        setHeroTop(false)
        header.visibility = if (selecting) View.GONE else View.VISIBLE
        subTitle.visibility = View.VISIBLE
        selHeader.visibility = if (selecting) View.VISIBLE else View.GONE
        selectBar.visibility = if (selecting) View.VISIBLE else View.GONE
        val local = section == Section.LOCAL
        // All videos and Recently watched are pages of their own: back arrow, name, no chips.
        val listPage = local && !inside && !foldersOpen && !KidsMode.on(this) && (tab == 1 || tab == 3)
        btnBack.visibility = if (inside || listPage) View.VISIBLE else View.GONE
        btnSelect.visibility = if ((local && timePick < 0 && (tab == 1 || tab == 3 || inside)) || privateOpen) View.VISIBLE else View.GONE
        btnMenu.visibility = if (local || section == Section.MUSIC) View.VISIBLE else View.GONE
        val music = section == Section.MUSIC
        val localVideoHeader = local && !inside && !selecting
        val commandHome = localVideoHeader && tab == 0
        val canSearch = (local || music) && !selecting && timePick < 0
        val showSearch = canSearch && searchActive
        searchBox.visibility = if (showSearch) View.VISIBLE else View.GONE
        findViewById<View>(R.id.search_row).visibility = searchBox.visibility
        // A search started from the header takes the header's place: back arrow + field (design)
        if (searchActive && showSearch) header.visibility = View.GONE
        findViewById<View>(R.id.search_back).visibility = if (searchActive) View.VISIBLE else View.GONE
        btnSearch.visibility = if (canSearch) View.VISIBLE else View.GONE
        // Playlist page (design): just back and ⋮ — no search or pencil over the cover
        if (openPlaylist != null && !selecting && !searchActive) {
            btnSearch.visibility = View.GONE
            btnSelect.visibility = View.GONE
        }
        if (local || music) setupTabs(music)
        if (local && tabsMusic == false) {
            val want = localChip()
            if (tabs.selectedTabPosition != want) {
                tabsRebuilding = true
                tabs.getTabAt(want)?.select()
                tabsRebuilding = false
            }
        }
        val searching = searchActive || query.isNotBlank()
        tabs.visibility = if ((local || music) && !inside && !listPage && !selecting && !searching) View.VISIBLE else View.GONE
        if (selecting) selCount.text = getString(R.string.selected_count, selected.size)

        bigTitle.text = when {
            server != null || (nasOpen && section == Section.NETWORK) -> getString(R.string.nas_title)
            openFolder != null -> openFolder
            openPlaylist != null -> playlistLabel(openPlaylist!!)
            openAlbum != null -> openAlbum
            openArtist != null -> openArtist
            privateOpen -> getString(R.string.private_folder)
            timePick >= 0 -> TimePick.label(this, timePick)
            listPage -> getString(if (tab == 1) R.string.all_videos else R.string.tab_recent)
            section == Section.MUSIC -> getString(R.string.tab_music)
            section == Section.NETWORK && inside -> getString(R.string.tab_network)
            section == Section.NETWORK -> getString(R.string.app_name)
            section == Section.ME -> getString(R.string.app_name)
            else -> getString(R.string.app_name)
        }
        val wordmark = !inside && !listPage && !selecting && !music
        bigTitle.textSize = if (wordmark) 28f else 24f
        bigTitle.typeface = Fonts.heading(this)
        bigTitle.letterSpacing = if (wordmark) -.03f else -.02f
        if (wordmark && bigTitle.text.toString() == getString(R.string.app_name)) paintWordmark()
        // The Filmi Play icon sits beside the wordmark on every top-level page.
        headerAppIcon.visibility = if (wordmark) View.VISIBLE else View.GONE
        // Kids mode: no bottom bar, no select / delete; the menu button becomes "exit" (PIN)
        val kids = KidsMode.on(this)
        kidsShown = kids
        findViewById<View>(R.id.nav_dock).visibility = if (kids || typing) View.GONE else View.VISIBLE
        if (kids) {
            btnSelect.visibility = View.GONE
            btnMenu.visibility = View.GONE
            btnSearch.visibility = View.GONE
            tabs.visibility = View.GONE
            searchBox.visibility = View.GONE
            findViewById<View>(R.id.search_row).visibility = View.GONE
            if (local && !inside) {
                bigTitle.text = getString(R.string.kids_short)
                headerAppIcon.visibility = View.VISIBLE
            }
        }
        // Downloads and Settings carry their own big title, so the bar above them goes.
        val ownTitle = !kids && ((section == Section.NETWORK && !inside) || (section == Section.ME && !privateOpen))
        if (ownTitle) header.visibility = View.GONE
        // On a page with a back arrow the count sits right under the page's name.
        (subTitle.layoutParams as LinearLayout.LayoutParams).let {
            val under = listPage || timePick >= 0
            it.marginStart = dockDp(if (under) 66 else 20); it.topMargin = dockDp(if (under) -10 else 6)
            subTitle.layoutParams = it
        }
        kidsExitPill().visibility = if (kids) View.VISIBLE else View.GONE

        when (section) {
            Section.NETWORK -> {
                miniBar.visibility = View.GONE
                renderNetwork()
                return
            }
            Section.ME -> {
                miniBar.visibility = View.GONE
                if (privateOpen) renderPrivate() else renderMe()
                return
            }
            else -> Unit
        }

        if (section == Section.MUSIC) {
            updateMusicBar()
            if (!hasAudioPermission() || loaded) renderMusic(query.trim().lowercase())
            return
        }

        if (!hasPermission()) {
            subTitle.text = ""
            miniBar.visibility = View.GONE
            showEmpty(getString(R.string.need_permission), showButton = true)
            return
        }
        if (!loaded) {
            hideEmpty()
            if (section == Section.LOCAL && recycler.adapter !is ShimmerAdapter) recycler.adapter = ShimmerAdapter()
            return
        }

        updateMiniBar(commandHome || inside || selecting || searchActive || query.isNotBlank())
        if (allVideos.isEmpty()) {
            subTitle.text = ""
            showEmpty(getString(R.string.no_videos), showButton = false)
            return
        }

        val q = query.trim().lowercase()
        val folder = openFolder
        val playlist = openPlaylist
        when {
            timePick >= 0 -> showTimePage()
            folder != null -> {
                val inFolder = allVideos.filter { it.folder == folder }
                if (inFolder.isEmpty()) {
                    // Its last video was deleted or moved: there is no such folder any more.
                    openFolder = null
                    selecting = false
                    selected.clear()
                    renderNow()
                } else showVideos(sorted(inFolder), q)
            }
            playlist != null -> {
                val vids = Library.videosOf(this, playlist, allVideos)
                if (vids.isEmpty()) {
                    subTitle.text = ""
                    showEmpty(getString(R.string.empty_playlist), false)
                } else {
                    showVideos(vids, q)
                    if (q.isEmpty() && !selecting) {
                        // Design: cover, big name and Play all / Shuffle above the list
                        val label = playlistLabel(playlist)
                        bigTitle.text = ""
                        subTitle.visibility = View.GONE
                        recycler.adapter?.let { list ->
                            @Suppress("UNCHECKED_CAST")
                            recycler.adapter = androidx.recyclerview.widget.ConcatAdapter(
                                PlaylistHeaderAdapter(label, vids,
                                    playAll = { openPlayer(vids, 0) },
                                    shuffle = { val mixed = vids.shuffled(); openPlayer(mixed, 0) }),
                                list as RecyclerView.Adapter<RecyclerView.ViewHolder>)
                        }
                    }
                }
            }
            foldersOpen && q.isEmpty() -> showFolders()
            !inside && (tab == 1 || (tab == 0 && q.isNotEmpty())) ->
                showVideos(sorted(allVideos), q, applyFilters = true)
            q.isNotEmpty() -> showVideos(sorted(allVideos), q)
            tab == 2 -> showPlaylists()
            tab == 3 -> {
                val r = Library.recent(this, allVideos)
                if (r.isEmpty()) {
                    subTitle.text = ""
                    showEmpty(getString(R.string.no_recent), false)
                } else {
                    showVideos(r, q)
                }
            }
            KidsMode.on(this) -> showKids()
            else -> showHome()
        }
    }

    // ------------------------------------------------------------ Kids mode (design: Kids artboard)

    private var kidsExit: TextView? = null

    /** PC / NAS page open (with or without a server connected). */
    private var nasOpen = false

    private fun openNas() {
        if (bottomNav.selectedItemId != R.id.nav_network) bottomNav.selectedItemId = R.id.nav_network
        nasOpen = true
        render()
    }

    /** The "Exit" pill that replaces the header buttons while Kids mode is on. */
    private fun kidsExitPill(): TextView = kidsExit ?: TextView(this).apply {
        setText(R.string.kids_exit); textSize = 13f; typeface = Fonts.body(context, 600)
        setTextColor(UiColors.text(context)); gravity = android.view.Gravity.CENTER
        val d = resources.displayMetrics.density
        setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
        background = Afterlight.shape(context, android.graphics.Color.TRANSPARENT, 20, UiColors.line(context))
        setCompoundDrawablesRelative(getDrawable(R.drawable.ic_lock)?.mutate()?.apply {
            setBounds(0, 0, (16 * d).toInt(), (16 * d).toInt()); setTint(UiColors.text(context))
        }, null, null, null)
        compoundDrawablePadding = (6 * d).toInt()
        isFocusable = true
        setOnClickListener { exitKids() }
        val parent = btnMenu.parent as ViewGroup
        parent.addView(this, parent.indexOfChild(btnMenu), ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (40 * d).toInt()).let {
            if (parent is LinearLayout) LinearLayout.LayoutParams(it).apply { gravity = android.view.Gravity.CENTER_VERTICAL; marginEnd = (6 * d).toInt() } else it
        })
        kidsExit = this
    }

    private fun showKids() {
        hideEmpty()
        subTitle.visibility = View.GONE
        val vids = sorted(allVideos)
        recycler.adapter = KidsGridAdapter(getString(R.string.kids_note), vids) { i -> openPlayer(vids, i) }
    }

    // ------------------------------------------------------------ Home: hero + chips + shelves

    /** Home: Continue watching, Continue playing, Recently added and the full video list. */
    private fun showHome() {
        hideEmpty()
        val parts = ArrayList<RecyclerView.Adapter<out RecyclerView.ViewHolder>>()
        if (videoFilters.isDefault) parts += GreetingAdapter(Festival.today(this))
        if (videoFilters.isDefault && allVideos.any { it.durationMs > 0 }) {
            parts += TimePick.home(allVideos, settings.getInt("time_pick", 1).coerceIn(TimePick.CHOICES.indices)) { openTimePage(it) }
        }
        val ongoingVideo = PlayerHolder.miniVideo && (PlayerHolder.peek()?.mediaItemCount ?: 0) > 0
        val resumes = if (ongoingVideo || !videoFilters.isDefault) emptyList() else homeResumes()
        if (resumes.isNotEmpty()) {
            parts += ContinueCarouselAdapter(resumes,
                sub = { video, position ->
                    val left = if (video.durationMs > 0L) getString(R.string.time_left, formatTime(video.durationMs - position))
                    else getString(R.string.paused_at, formatTime(position))
                    "$left · ${video.folder}"
                },
                open = { video, from -> openPlayerFrom(listOf(video), 0, from) },
                remove = { video ->
                    resumePrefs.edit().remove(video.uri.toString()).apply()
                    toast(getString(R.string.cw_removed))
                    render()
                })
        }
        // Continue playing: a song loaded in the shared player (playing or paused).
        val music = PlayerHolder.peek()?.takeIf {
            it.currentMediaItem?.mediaMetadata?.mediaType == androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC
        }
        if (music != null && videoFilters.isDefault) {
            parts += SongRecordAdapter(music) { startActivity(Intent(this, MusicActivity::class.java)) }
        }
        if (videoFilters.isDefault) {
            parts += LiveDownloadAdapter({ bottomNav.selectedItemId = R.id.nav_network }) { watchTorrent(it) }
            parts += quickButtons(listOf(
                Triple(R.drawable.neon_shuffle, R.string.hq_surprise, R.color.neon_orange),
                Triple(R.drawable.ic_status, R.string.hq_status, R.color.neon_green),
                Triple(R.drawable.ic_lock, R.string.hq_private, R.color.neon_pink),
                Triple(R.drawable.ic_computer, R.string.hq_pc, R.color.neon_violet),
            )) { i ->
                when (i) {
                    0 -> surprise(allVideos)
                    1 -> pickStatusVideo()
                    2 -> unlockPrivate()
                    else -> openNas()
                }
            }
        }
        // Filters live on the All videos page.
        if (!videoFilters.isDefault) parts += videoFilterBar()
        val newest = allVideos.sortedByDescending { it.dateAdded }
        if (videoFilters.isDefault) {
            parts += ShelfAdapter(
                getString(R.string.recently_added), newest.take(12), resumePrefs, portrait = false,
                isNew = { isFresh(it) }, onSeeAll = { openLocalTab(1) },
                onClick = { i -> openPlayer(newest.take(12), i) },
                onLongClick = { i -> videoMenu(newest[i]) },
            )
            val week = WatchStats.week(this)
            if (week.sumOf { it.second } >= 60_000L) parts += weekCard(week) { Recap.open(this) }
            val old = oldWhatsApp()
            if (old.isNotEmpty()) parts += cleanCard(old.size, old.sumOf { it.sizeBytes }) { openCleaner() }
        }
        val listed = if (videoFilters.isDefault) sorted(allVideos) else filterVideos(newest, "", videoFilters)
        val shown = listed.take(HOME_LIST_LIMIT)
        val more = listed.size > shown.size
        parts += SectionAdapter(
            getString(if (videoFilters.isDefault) R.string.all_videos else R.string.command_suggestions),
            if (more) getString(R.string.see_all) else nVideos(listed.size),
            mutedAction = !more,
        ) { openLocalTab(1) }
        if (shown.isEmpty()) {
            parts += SectionTitleAdapter(getString(R.string.command_no_matches))
        } else {
            parts += VideoRowAdapter(
                shown, resumePrefs,
                isNew = { isFresh(it) },
                selected = selected,
                selecting = { false },
                onClick = { i -> openPlayer(listed, i) },
                onLongClick = { i -> videoMenu(shown[i]) },
                onMore = { i -> videoMenu(shown[i]) },
            )
        }
        shownVideos = shown
        recycler.adapter = androidx.recyclerview.widget.ConcatAdapter(parts)
        subTitle.visibility = View.GONE
    }

    private fun openTimePage(i: Int) {
        settings.edit().putInt("time_pick", i).apply()
        timePick = i
        render()
    }

    /** Videos that fit the time picked on Home: the longest first, big, then the rest. */
    private fun showTimePage() {
        hideEmpty()
        val at = timePick
        val fit = TimePick.fits(allVideos, at)
        shownVideos = fit
        subTitle.text = resources.getQuantityString(R.plurals.ht_fit, fit.size, fit.size)
        val parts = ArrayList<RecyclerView.Adapter<out RecyclerView.ViewHolder>>()
        parts += TimePick.chips(at) { openTimePage(it) }
        if (fit.isEmpty()) {
            parts += SectionTitleAdapter(getString(R.string.ht_none))
        } else {
            val best = fit.firstOrNull { isNew(it) } ?: fit.first()
            val rest = fit - best
            parts += TimePick.best(best) { from -> openPlayerFrom(listOf(best), 0, from) }
            val minutes = TimePick.CHOICES[at]
            parts += TimePick.buttons(
                if (minutes == 0) null else Triple(R.drawable.ic_play, getString(R.string.ht_fill, minutes)) {
                    openPlayer(TimePick.fill(fit, at) { !isNew(it) }, 0)
                },
                Triple(R.drawable.neon_shuffle, getString(R.string.hq_surprise)) { surprise(fit) })
            if (rest.isNotEmpty()) {
                parts += SectionAdapter(getString(R.string.ht_too), rest.size.toString(), mutedAction = true) {}
                parts += VideoRowAdapter(rest, resumePrefs, isNew = { isFresh(it) }, selected = selected, selecting = { false },
                    onClick = { i -> openPlayer(rest, i) }, onLongClick = { i -> videoMenu(rest[i]) }, onMore = { i -> videoMenu(rest[i]) })
            }
        }
        recycler.adapter = androidx.recyclerview.widget.ConcatAdapter(parts)
    }

    /** Any video, one not watched yet if there is one. */
    private fun surprise(from: List<Video>) {
        val v = from.filter { isNew(it) }.randomOrNull() ?: from.randomOrNull() ?: return
        openPlayer(listOf(v), 0)
    }

    private fun pickStatusVideo() {
        val list = allVideos.sortedByDescending { it.dateAdded }.take(40)
        Afterlight.menu(this, getString(R.string.hq_status), list.map {
            Afterlight.Option(it.title, listOf(formatTime(it.durationMs), it.folder).joinToString(" · "), icon = R.drawable.ic_film)
        }, subtitle = getString(R.string.hq_pick)) { i -> ClipMaker.open(this, list[i]) }
    }

    private fun watchTorrent(hash: String) {
        startActivity(Intent(this, DownloaderActivity::class.java)
            .putExtra(DownloaderActivity.EXTRA_TAB, DownloaderActivity.TAB_TORRENT)
            .putExtra(TorrentEngine.EXTRA_PLAY_HASH, hash).setAction("play_$hash"))
    }

    /** WhatsApp videos that came more than 30 days ago, biggest first. */
    private fun oldWhatsApp(): List<Video> {
        val cutoff = System.currentTimeMillis() / 1000 - 30L * 86400
        return allVideos.filter { it.folder.contains("whatsapp", true) && it.dateAdded in 1 until cutoff }.sortedByDescending { it.sizeBytes }
    }

    /** Home hero full screen on/off: root top padding + list top gap. */
    private fun setHeroTop(on: Boolean) {
        val d = resources.displayMetrics.density
        recycler.setPadding(recycler.paddingLeft, if (on) 0 else (6 * d).toInt(), recycler.paddingRight, recycler.paddingBottom)
        if (heroTop == on) return
        heroTop = on
        androidx.core.view.ViewCompat.requestApplyInsets(rootView)
    }

    private fun videoInfo(v: Video) {
        val view = UiKit.infoView(
            this, v.name,
            listOf(
                getString(R.string.info_size) to android.text.format.Formatter.formatFileSize(this, v.sizeBytes),
                getString(R.string.info_resolution) to v.quality.orEmpty(),
                getString(R.string.info_duration) to formatTime(v.durationMs),
                getString(R.string.info_location) to v.folder,
                getString(R.string.info_added) to java.text.DateFormat.getDateInstance()
                    .format(java.util.Date(v.dateAdded * 1000)),
            ),
            thumb = v.uri, badge = formatTime(v.durationMs),
        )
        MaterialAlertDialogBuilder(this)
            .setView(view)
            .setPositiveButton(R.string.play) { _, _ -> openPlayer(listOf(v), 0) }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    /** Only suggest saved progress from the visible library, never private files. */
    private fun homeResumes(): List<Pair<Video, Long>> = allVideos.asSequence()
        .mapNotNull { video ->
            val position = resumePrefs.getLong(video.uri.toString(), 0L)
            val hasTimeLeft = video.durationMs <= 0L || position <= video.durationMs - PlayerActivity.RESUME_MIN_MS
            if (position > PlayerActivity.RESUME_MIN_MS && hasTimeLeft) video to position else null
        }
        .sortedByDescending { (video, _) -> Library.lastPlayed(this, video.uri.toString()) }
        .take(5).toList()

    private fun homeResume(): Pair<Video, Long>? = allVideos.asSequence()
        .mapNotNull { video ->
            val position = resumePrefs.getLong(video.uri.toString(), 0L)
            val hasTimeLeft = video.durationMs <= 0L || position <= video.durationMs - PlayerActivity.RESUME_MIN_MS
            if (position > PlayerActivity.RESUME_MIN_MS && hasTimeLeft) video to position else null
        }
        .maxByOrNull { (video, _) -> Library.lastPlayed(this, video.uri.toString()) }

    private fun lastUnfinished(): Video? = Library.recent(this, allVideos)
        .firstOrNull { resumePrefs.getLong(it.uri.toString(), 0L) > 5000 }

    private fun isNew(v: Video): Boolean {
        val key = v.uri.toString()
        return Library.lastPlayed(this, key) == 0L && resumePrefs.getLong(key, 0L) == 0L
    }

    /** Marked NEW in lists: not opened yet and added in the last 30 days. */
    private fun isFresh(v: Video) = isNew(v) && v.dateAdded > System.currentTimeMillis() / 1000 - 30L * 86400

    private fun videoFilterBar() = VideoFilterBarAdapter(videoFilters) { chip ->
        videoFilters = videoFilters.toggle(chip)
        render()
    }

    private fun filterVideos(
        source: List<Video>, q: String, filters: VideoSearchFilters,
    ): List<Video> {
        val terms = VideoSearchFilters.terms(q)
        if (terms.isEmpty() && filters.isDefault) return source
        return source.filter { video ->
            filters.matches(terms, video.name, video.folder, video.quality) { isNew(video) }
        }
    }

    private fun showVideos(source: List<Video>, q: String, applyFilters: Boolean = false) {
        // Selection mode hides controls, not the current result set.
        val exposeFilters = applyFilters && !selecting
        val list = filterVideos(source, q, if (applyFilters) videoFilters else VideoSearchFilters())
        shownVideos = list
        if (list.isEmpty() && !exposeFilters && q.isNotEmpty()) {
            subTitle.text = nVideos(0)
            showEmpty(getString(R.string.command_no_matches), showButton = false)
            return
        }
        hideEmpty()
        subTitle.text = nVideos(list.size)
        fun sectionRows(some: List<Video>) = VideoRowAdapter(
            some, resumePrefs,
            isNew = { isFresh(it) },
            selected = selected,
            selecting = { selecting },
            onClick = { i -> if (selecting) toggleSelected(some[i]) else openPlayer(some, i) },
            onLongClick = { i -> if (selecting) toggleSelected(some[i]) else startSelecting(some[i]) },
            onMore = { i -> videoMenu(some[i]) },
        )
        val rows = sectionRows(list)
        val allPage = applyFilters && q.isEmpty() && tab == 1
        if (allPage) subTitle.text = nVideos(list.size) + " · " + formatSize(list.sumOf { it.sizeBytes })
        if (q.isNotEmpty()) subTitle.visibility = View.GONE
        val folderHits = if (q.isNotEmpty() && !selecting && openFolder == null && openPlaylist == null) {
            folderRows(allVideos.filter { it.folder.contains(q, ignoreCase = true) })
        } else emptyList()
        val folderName = openFolder
        if (folderName != null && q.isEmpty() && !exposeFilters && list.isNotEmpty()) {
            recycler.adapter = androidx.recyclerview.widget.ConcatAdapter(
                FolderPosterAdapter(folderName, list, playAll = { openPlayer(list, 0) }, shuffle = { openPlayer(list.shuffled(), 0) }),
                rows)
            return
        }
        recycler.adapter = if (exposeFilters || folderHits.isNotEmpty() || q.isNotEmpty()) {
            val parts = ArrayList<RecyclerView.Adapter<out RecyclerView.ViewHolder>>()
            if (exposeFilters) parts += videoFilterBar()
            if (q.isNotEmpty()) parts += SectionTitleAdapter(getString(R.string.search_videos, list.size).uppercase(), small = true)
            // Newest first: the ones not opened yet stand on their own (design: New / Earlier).
            val fresh = if (allPage && settings.getString("sort", "date") == "date") list.count { isFresh(it) } else 0
            if (fresh in 1 until list.size) {
                val (new, earlier) = list.partition { isFresh(it) }
                parts += SectionAdapter(getString(R.string.vs_new), new.size.toString(), mutedAction = true) {}
                parts += sectionRows(new)
                parts += SectionAdapter(getString(R.string.vs_earlier), earlier.size.toString(), mutedAction = true) {}
                parts += sectionRows(earlier)
            } else parts += if (list.isEmpty()) SectionTitleAdapter(getString(R.string.command_no_matches)) else rows
            if (folderHits.isNotEmpty()) {
                parts += SectionTitleAdapter(getString(R.string.search_folders, folderHits.size).uppercase(), small = true)
                parts += FolderRowAdapter(folderHits)
            }
            androidx.recyclerview.widget.ConcatAdapter(parts)
        } else rows
    }

    private fun showFolders() {
        hideEmpty()
        subTitle.visibility = View.GONE
        val sizes = allVideos.groupBy { it.folder }.map { (name, vids) -> name to vids.sumOf { it.sizeBytes } }.sortedByDescending { it.second }
        val colours = folderColours(sizes.map { it.first })
        recycler.adapter = androidx.recyclerview.widget.ConcatAdapter(
            FolderSummaryAdapter(allVideos.size, sizes.size, sizes.sumOf { it.second }, sizes.take(3), colours),
            SectionAdapter(getString(R.string.tab_folders), getString(R.string.fd_biggest), mutedAction = true) {},
            FolderRowAdapter(folderRows(allVideos, colours)),
        )
    }

    /** Each folder's colour by its kind; folders of one kind still get different colours near the top. */
    private fun folderColours(names: List<String>): Map<String, Int> {
        val free = Neo.CYCLE.toMutableList()
        return names.associateWith { name ->
            val kind = when (folderIcon(name)) {
                R.drawable.ic_film -> R.color.neon_cyan
                R.drawable.ic_download -> R.color.neon_violet
                R.drawable.ic_camera -> R.color.neon_yellow
                R.drawable.ic_chat -> R.color.neon_green
                R.drawable.ic_screen_rec -> R.color.neon_pink
                else -> R.color.neon_orange
            }
            if (free.isEmpty()) free += Neo.CYCLE.toList()
            val res = if (kind in free) kind else free.first()
            free -= res
            ContextCompat.getColor(this, res)
        }
    }

    /** One row per folder, biggest first: an icon for its kind, "24 videos · 3.2 GB" and how many are new. */
    private fun folderRows(videos: List<Video>, colours: Map<String, Int> = emptyMap()): List<Row> {
        val groups = videos.groupBy { it.folder }.toList().sortedByDescending { (_, vids) -> vids.sumOf { it.sizeBytes } }
        val paint = colours.ifEmpty { folderColours(groups.map { it.first }) }
        return groups.map { (name, vids) ->
            val fresh = vids.count { isFresh(it) }
            Row(
                name,
                nVideos(vids.size) + " · " + formatSize(vids.sumOf { it.sizeBytes }),
                folderIcon(name),
                onClick = {
                    closeSearch()
                    foldersOpen = true
                    openFolder = name
                    render()
                },
                badge = if (fresh > 0) getString(R.string.folder_new, fresh) else null,
                colour = paint[name] ?: 0,
                thumbs = vids.sortedByDescending { it.dateAdded }.take(2).map { it.uri },
            )
        }
    }

    private fun folderIcon(name: String): Int {
        val n = name.lowercase()
        return when {
            "camera" in n || n == "dcim" -> R.drawable.ic_camera
            "whatsapp" in n -> R.drawable.ic_chat
            "telegram" in n -> R.drawable.ic_send
            "download" in n -> R.drawable.ic_download
            "screen" in n -> R.drawable.ic_screen_rec
            "movie" in n || "film" in n || "cinema" in n -> R.drawable.ic_film
            else -> R.drawable.ic_folder
        }
    }

    private fun showPlaylists() {
        hideEmpty()
        subTitle.visibility = View.GONE
        val lists = Library.playlists(this)
        val byUri = allVideos.associateBy { it.uri.toString() }
        val fav = lists.firstOrNull { it.isFavourites }
        val favCount = fav?.uris?.count { it in byUri } ?: 0
        val cards = lists.filter { !it.isFavourites }.map { pl ->
            val vids = pl.uris.mapNotNull { byUri[it] }
            PlaylistsPageAdapter.PlaylistCard(
                name = pl.key,
                sub = nVideos(vids.size) +
                    if (vids.isNotEmpty()) " · " + formatTime(vids.sumOf { it.durationMs }) else "",
                thumbs = vids.take(4).map { it.uri },
                onClick = { openPlaylist = pl.key; render() },
                onLongClick = { confirmDelete(pl.key) },
                onPlay = if (vids.isEmpty()) null else ({ openPlayer(vids, 0) }),
            )
        }
        recycler.adapter = PlaylistsPageAdapter(
            if (favCount == 0) getString(R.string.fav_hint) else nVideos(favCount), cards,
            onFavourites = { openPlaylist = Library.FAVOURITES; render() },
            onNew = { askPlaylistName { name -> if (Library.create(this, name)) render() } },
        )
    }

    private fun updateMiniBar(hide: Boolean) {
        if (PlayerHolder.miniVideo && (PlayerHolder.peek()?.mediaItemCount ?: 0) > 0) {
            miniBar.visibility = View.GONE
            return
        }
        val last = if (hide) null else lastUnfinished()
        if (last == null) {
            miniBar.visibility = View.GONE
            return
        }
        miniBar.visibility = View.VISIBLE
        miniTitle.text = last.title
        miniSub.text = getString(
            R.string.paused_at,
            formatTime(resumePrefs.getLong(last.uri.toString(), 0L))
        )
        thumbMode(true)
        Glide.with(miniThumb).load(last.uri).centerCrop().into(miniThumb)
        val open = View.OnClickListener { openPlayer(listOf(last), 0) }
        miniBar.setOnClickListener(open)
        findViewById<ImageButton>(R.id.mini_play).setOnClickListener(open)
    }

    // ------------------------------------------------------------ selection mode

    private fun startSelecting(first: Video?) {
        if (KidsMode.on(this)) return
        selecting = true
        selected.clear()
        if (first != null) selected.add(first.uri.toString())
        render()
    }

    private fun stopSelecting(render: Boolean = true) {
        if (!selecting) return
        selecting = false
        selected.clear()
        if (render) render()
    }

    private fun toggleSelected(v: Video) {
        val k = v.uri.toString()
        if (!selected.add(k)) selected.remove(k)
        selCount.text = getString(R.string.selected_count, selected.size)
        recycler.adapter?.notifyDataSetChanged()
    }

    private fun selectAll() {
        val all = shownVideos.map { it.uri.toString() }
        if (selected.containsAll(all)) selected.clear() else selected.addAll(all)
        selCount.text = getString(R.string.selected_count, selected.size)
        recycler.adapter?.notifyDataSetChanged()
    }

    private fun selectedVideos(): List<Video> {
        val byUri = rawVideos.associateBy { it.uri.toString() }
        return selected.mapNotNull { byUri[it] }
    }

    private fun shareSelected() = shareVideos(selectedVideos())

    private fun shareVideos(list: List<Video>) {
        if (list.isEmpty()) return
        val intent = if (list.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, list[0].uri)
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(list.map { it.uri }))
        }
        intent.type = "video/*"
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.share)))
        } catch (_: Exception) {
        }
    }

    private fun addSelectedToPlaylist() {
        val uris = selectedVideos().map { it.uri.toString() }
        if (uris.isEmpty()) return
        if (privateOpen) {
            uris.forEach { Privacy.remove(this, it) }
            afterPrivacyChange()
            return
        }
        choosePlaylist(uris, allowPrivate = true)
    }

    // ------------------------------------------------------------ per-video menu

    private fun videoMenu(v: Video) {
        if (KidsMode.on(this)) return
        val uri = v.uri.toString()
        val fav = Library.isFavourite(this, uri)
        val inPlaylist = openPlaylist?.takeIf { it != Library.FAVOURITES }
        val isPriv = Privacy.isPrivate(this, uri)
        val meta = listOfNotNull(v.name.substringAfterLast('.', "").takeIf { it.length in 2..4 }?.uppercase(),
            v.quality?.takeIf { it.isNotBlank() }, formatSize(v.sizeBytes).takeIf { v.sizeBytes > 0 }).joinToString(" · ")
        val quick = mutableListOf(
            VideoSheet.Quick(R.drawable.ic_favorite, getString(if (fav) R.string.sheet_favourited else R.string.sheet_favourite), on = fav) {
                Library.toggleFavourite(this, uri)
                toast(getString(if (fav) R.string.sheet_unfav_done else R.string.added_to, getString(R.string.favourites)))
                render()
            },
            VideoSheet.Quick(R.drawable.ic_share, getString(R.string.share)) { shareVideos(listOf(v)) },
        )
        val playlists = Library.userPlaylistNames(this).take(3).joinToString(", ") { playlistLabel(it) }
        val rows = mutableListOf(
            VideoSheet.Row(R.drawable.ic_playlist_add, getString(R.string.add_to_playlist), playlists) { choosePlaylist(listOf(uri)) },
        )
        if (inPlaylist != null) rows += VideoSheet.Row(R.drawable.ic_remove_circle, getString(R.string.remove_from_playlist), playlistLabel(inPlaylist)) {
            Library.remove(this, inPlaylist, uri); render()
        }
        rows += VideoSheet.Row(R.drawable.ic_compress, getString(R.string.shrink_whatsapp), getString(R.string.menu_shrink_sub)) { WhatsAppShrink.start(this, v) }
        rows += VideoSheet.Row(R.drawable.ic_status, getString(R.string.clip_title), getString(R.string.clip_sub)) { ClipMaker.open(this, v) }
        rows += VideoSheet.Row(R.drawable.ic_music, getString(R.string.audio_menu), getString(R.string.audio_menu_sub)) { SaveAudio.start(this, v) }
        rows += VideoSheet.Row(R.drawable.ic_lock, getString(if (isPriv) R.string.remove_private else R.string.move_private),
            if (isPriv) "" else getString(R.string.menu_private_sub)) {
            if (isPriv) Privacy.remove(this, uri) else movePrivate(listOf(uri))
            afterPrivacyChange()
        }
        rows += VideoSheet.Row(R.drawable.ic_delete, getString(R.string.delete_video), getString(R.string.sheet_delete_sub), danger = true) { askDelete(listOf(v)) }
        VideoSheet.show(this, v, meta, quick, rows)
    }

    private fun choosePlaylist(uris: List<String>, allowPrivate: Boolean = false) {
        val names = listOf(Library.FAVOURITES) + Library.userPlaylistNames(this)
        val labels = names.map { playlistLabel(it) } + getString(R.string.new_playlist) +
            (if (allowPrivate) listOf(getString(R.string.move_private)) else emptyList())
        Afterlight.menu(this, getString(R.string.add_to_playlist), labels.mapIndexed { i, l ->
            Afterlight.Option(l, icon = when {
                i == 0 -> R.drawable.ic_favorite
                i < names.size -> R.drawable.ic_playlist_play
                i == names.size -> R.drawable.ic_add
                else -> R.drawable.ic_lock
            })
        }) { which ->
                if (allowPrivate && which == labels.size - 1) {
                    movePrivate(uris)
                    afterPrivacyChange()
                } else if (which < names.size) {
                    uris.forEach { Library.add(this, names[which], it) }
                    toast(getString(R.string.added_to, labels[which]))
                    stopSelecting()
                } else {
                    askPlaylistName(uris) { name ->
                        if (Library.create(this, name)) {
                            uris.forEach { Library.add(this, name.trim(), it) }
                            toast(getString(R.string.added_to, name.trim()))
                            stopSelecting()
                            render()
                        }
                    }
                }
            }
    }

    private fun askPlaylistName(uris: List<String> = emptyList(), onDone: (String) -> Unit) =
        NewPlaylistDialog.show(this, uris, onDone)

    private fun confirmDelete(key: String) {
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.delete_playlist, key))
            .setPositiveButton(R.string.delete) { _, _ ->
                Library.delete(this, key)
                render()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------ delete (one or many)

    private fun askDelete(list: List<Video>) {
        if (list.isEmpty()) return
        pendingDelete = list
        if (Build.VERSION.SDK_INT >= 30) {
            // Android 11+: system ye "Allow Flikk to delete?" ani adugutundi
            try {
                // Recycle bin: videos go to the system trash for 30 days instead of vanishing
                val pi = MediaStore.createTrashRequest(contentResolver, list.map { it.uri }, true)
                retryDeleteAfterGrant = false
                deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } catch (_: Exception) {
                toast(getString(R.string.delete_failed))
            }
            return
        }
        val label = if (list.size == 1) list[0].name else getString(R.string.selected_count, list.size)
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.delete_confirm, label))
            .setPositiveButton(R.string.delete) { _, _ ->
                if (Build.VERSION.SDK_INT <= 28 &&
                    !granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                ) {
                    writePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    deleteNow(list)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deleteNow(list: List<Video>) {
        val done = ArrayList<Video>()
        for (v in list) {
            try {
                if (contentResolver.delete(v.uri, null, null) > 0) done += v
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT == 29 && e is RecoverableSecurityException) {
                    pendingDelete = list - done.toSet()
                    retryDeleteAfterGrant = true
                    deleteLauncher.launch(
                        IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build()
                    )
                    if (done.isNotEmpty()) onDeleted(done, keepPending = true)
                    return
                }
            } catch (_: Exception) {
            }
        }
        if (done.isEmpty()) toast(getString(R.string.delete_failed)) else onDeleted(done)
    }

    private fun onDeleted(list: List<Video>, keepPending: Boolean = false) {
        if (!keepPending) pendingDelete = emptyList()
        val gone = list.map { it.uri }.toSet()
        list.forEach { Library.forget(this, it.uri.toString()) }
        rawVideos = rawVideos.filter { it.uri !in gone }
        list.forEach { Privacy.remove(this, it.uri.toString()) }
        applyPrivacy()
        toast(getString(if (Build.VERSION.SDK_INT >= 30) R.string.moved_to_bin else R.string.deleted))
        selecting = false
        selected.clear()
        render()
    }

    // ------------------------------------------------------------ music

    private fun renderMusic(q: String) {
        if (!hasAudioPermission()) {
            subTitle.text = ""
            showEmpty(getString(R.string.need_audio_permission), showButton = true)
            return
        }
        if (allTracks.isEmpty()) {
            subTitle.text = ""
            showEmpty(getString(R.string.no_music), showButton = false)
            return
        }
        val album = openAlbum
        val artist = openArtist
        val tracks = musicTracks()
        when {
            album != null -> showSongs(tracks.filter { albumOf(it) == album }, q)
            artist != null -> showSongs(tracks.filter { artistOf(it) == artist }, q)
            q.isNotEmpty() || musicTab == 0 -> showSongs(tracks, q)
            musicTab == 1 -> showGroups(tracks.groupBy { albumOf(it) }, R.drawable.ic_library) { name ->
                openAlbum = name
                render()
            }
            else -> showGroups(tracks.groupBy { artistOf(it) }, R.drawable.ic_person) { name ->
                openArtist = name
                render()
            }
        }
    }

    private fun showAllAudio() = settings.getBoolean("all_audio", false)

    private val recordingFolders = listOf("call recording", "callrecord", "call_rec", "/call/", "/calls/", "recordings/", "/recorder/",
        "voice recorder", "voicerecorder", "sound recorder", "whatsapp voice notes", "whatsapp audio")
    private val recordingNames = listOf(
        Regex("^(ptt|aud)-\\d"),                       // WhatsApp voice notes
        Regex("^(call|phone)[ _-]?rec"), Regex("^call@"),  // call recorders
        Regex("^voice[ _-]*\\d{3,}"),                 // Voice 001
        Regex("\\brecord(ing|er)?[ _-]*\\(?\\d"),     // Recording 12, Recording_2024
        Regex("^\\+?\\d{7,}"), Regex("^\\+?[\\d -]{0,5}\\d{5}[ -]\\d{5}\\b"), // a phone number
    )

    /** Only where a file is kept and how recorders name files: a song may well have "call" or "voice" in its name. */
    private fun looksRecorded(t: Track): Boolean {
        val title = t.title.trim().lowercase()
        val place = "/" + t.folder.lowercase() + "/"
        return recordingNames.any { it.containsMatchIn(title) } || recordingFolders.any { it in place }
    }

    /** Call recordings, voice notes, 30 sec kanna chinna clips ni songs list nunchi dachu. */
    private fun musicTracks(): List<Track> {
        if (showAllAudio()) return allTracks
        return allTracks.filter { it.durationMs >= 30_000L && !looksRecorded(it) }
    }

    private fun letterOf(s: String): String =
        s.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "♪"

    private fun showMusicMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            setOnDismissListener { anchor.isPressed = false; anchor.jumpDrawablesToCurrentState() }
            setForceShowIcon(true)
            menu.add(0, 1, 0, R.string.show_all_audio).setIcon(R.drawable.ic_music).isCheckable = true
            menu.findItem(1).isChecked = showAllAudio()
            val onItem: (android.view.MenuItem) -> Boolean = {
                settings.edit().putBoolean("all_audio", !showAllAudio()).apply()
                render()
                true
            }
            Afterlight.popup(this@MainActivity, getString(R.string.more), menu, onItem)
        }
    }

    private fun albumOf(t: Track) =
        t.album.takeIf { it.isNotBlank() && it != "<unknown>" } ?: getString(R.string.unknown_album)

    private fun artistOf(t: Track) =
        t.artist.takeIf { it.isNotBlank() && it != "<unknown>" } ?: getString(R.string.unknown_artist)

    private fun showSongs(source: List<Track>, q: String) {
        val list = if (q.isEmpty()) source
        else source.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q) }
        if (list.isEmpty()) {
            subTitle.text = ""
            showEmpty(getString(R.string.no_music), showButton = false)
            return
        }
        hideEmpty()
        subTitle.text = nSongs(list.size)
        val nowId = PlayerHolder.peek()?.currentMediaItem?.mediaId
        fun play(l: List<Track>, i: Int) = launchPlayer(
            l.map { it.uri.toString() }, l.map { it.title }, i,
            audio = true, artists = l.map { it.artist }, durations = l.map { it.durationMs },
        )
        val songsPage = q.isEmpty() && openAlbum == null && openArtist == null && musicTab == 0
        if (songsPage) {
            // The turntable shows the song itself, so the small bar would say it twice.
            miniBar.visibility = View.GONE
            subTitle.visibility = View.GONE
            recycler.adapter = TurntablePage(list, { artistOf(it) }, { l, i -> play(l, i) },
                { startActivity(Intent(this, MusicActivity::class.java)) }, { songMenu(it) },
                getString(R.string.all_songs), nSongs(list.size)).adapter()
            return
        }
        val rows = SongRows(list, { artistOf(it) }, { play(list, it) }) { songMenu(it) }
        recycler.adapter = if (list.size > 1) {
            androidx.recyclerview.widget.ConcatAdapter(
                TimePick.buttons(Triple(R.drawable.ic_play, getString(R.string.pl_play_all)) { play(list, 0) },
                    Triple(R.drawable.neon_shuffle, getString(R.string.pl_shuffle)) { play(list.shuffled(), 0) }),
                rows,
            )
        } else rows
    }

    private fun songMenu(t: Track) {
        val id = t.uri.toString()
        val p = loadedSong()
        val loved = Library.isFavourite(this, id)
        val acts = ArrayList<Pair<Afterlight.Option, () -> Unit>>()
        if (p != null && p.currentMediaItem?.mediaId != id) acts += Afterlight.Option(getString(R.string.sg_play_next), icon = R.drawable.ic_queue) to {
            val meta = androidx.media3.common.MediaMetadata.Builder().setTitle(t.title).setArtist(artistOf(t))
                .setMediaType(androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC)
                .setExtras(Bundle().apply { putLong(MusicActivity.KEY_DUR, t.durationMs) }).build()
            p.addMediaItem(p.currentMediaItemIndex + 1, androidx.media3.common.MediaItem.Builder().setUri(t.uri).setMediaId(id).setMediaMetadata(meta).build())
            toast(getString(R.string.sg_added))
            render()
        }
        acts += Afterlight.Option(getString(if (loved) R.string.sg_unlove else R.string.sg_love), icon = if (loved) R.drawable.ic_favorite else R.drawable.ic_favorite_border) to {
            Library.toggleFavourite(this, id)
            render()
        }
        acts += Afterlight.Option(getString(R.string.share), icon = R.drawable.ic_share) to {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM, t.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
        }
        Afterlight.menu(this, t.title, acts.map { it.first }, subtitle = artistOf(t)) { acts[it].second() }
    }

    private fun showGroups(groups: Map<String, List<Track>>, icon: Int, open: (String) -> Unit) {
        hideEmpty()
        val sortedGroups = groups.toList().sortedBy { it.first.lowercase() }
        subTitle.text = nSongs(allTracks.size)
        recycler.adapter = RowAdapter(sortedGroups.mapIndexed { i, (name, songs) ->
            Row(name, nSongs(songs.size), icon, onClick = { open(name) }, colour = Neo.cycle(this, i))
        })
    }

    // ------------------------------------------------------------ private folder

    private fun movePrivate(uris: List<String>) {
        if (!Privacy.hasPin(this)) {
            // Mundu PIN set cheyyali, lekapothe tirigi teyalemu
            PinScreen(this, setMode = true) {
                movePrivate(uris)
                afterPrivacyChange()
            }.show()
            return
        }
        Privacy.add(this, uris)
        toast(getString(R.string.moved_private, uris.size))
    }

    private fun afterPrivacyChange() {
        applyPrivacy()
        stopSelecting(render = false)
        render()
    }

    private fun renderPrivate() {
        val hidden = Privacy.all(this)
        val list = sorted(rawVideos.filter { it.uri.toString() in hidden })
        if (list.isEmpty()) {
            subTitle.text = getString(R.string.private_note)
            showEmpty(getString(R.string.private_empty), showButton = false)
            shownVideos = emptyList()
            return
        }
        showVideos(list, query.trim().lowercase())
        subTitle.text = nVideos(list.size) + " · " + getString(R.string.private_note)
    }

    private fun openPrivateNow() {
        // Opened from Home: the private folder lives under Settings.
        if (section != Section.ME) bottomNav.selectedItemId = R.id.nav_me
        privateOpen = true
        render()
    }

    private fun unlockPrivate() {
        if (!Privacy.hasPin(this)) {
            PinScreen(this, setMode = true) { openPrivateNow() }.show()
            return
        }
        PinScreen(this, setMode = false) { openPrivateNow() }.show()
    }


    private fun thumbMode(real: Boolean) {
        val pad = if (real) 0 else (12 * resources.displayMetrics.density).toInt()
        miniThumb.setPadding(pad, pad, pad, pad)
        miniThumb.scaleType = if (real) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        miniThumb.imageTintList = if (real) null else android.content.res.ColorStateList.valueOf(0xFFBDBDBD.toInt())
    }

    /** Music tab lo "ippudu play avuthunna paata" bar — tap chesthe music screen. */
    private fun updateMusicBar() {
        val p = PlayerHolder.peek()
        val item = p?.currentMediaItem
        if (p == null || item == null || item.mediaMetadata.mediaType != androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC) {
            miniBar.visibility = View.GONE
            return
        }
        miniBar.visibility = View.VISIBLE
        miniTitle.text = item.mediaMetadata.title
        miniSub.text = item.mediaMetadata.artist ?: getString(R.string.now_playing)
        val art = p.mediaMetadata.artworkData
        if (art != null) {
            thumbMode(true)
            miniThumb.setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(art, 0, art.size))
        } else {
            // Art lekapothe: box lo pattetattu chinna music icon
            thumbMode(false)
            miniThumb.setImageResource(R.drawable.ic_music)
        }
        miniBar.setOnClickListener { startActivity(Intent(this, MusicActivity::class.java)) }
        val playBtn = findViewById<ImageButton>(R.id.mini_play)
        playBtn.setImageResource(if (p.playWhenReady) R.drawable.ic_pause else R.drawable.ic_play)
        playBtn.setOnClickListener {
            p.togglePlayback()
            playBtn.setImageResource(if (p.playWhenReady) R.drawable.ic_pause else R.drawable.ic_play)
        }
    }

    // ------------------------------------------------------------ Settings

    private fun renderMe() {
        hideEmpty()
        subTitle.visibility = View.GONE
        val bg = settings.getBoolean(Prefs.BG_PLAY, false)
        val langTag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val langLabel = when {
            langTag.startsWith("te") -> getString(R.string.language_telugu)
            langTag.startsWith("ta") -> getString(R.string.language_tamil)
            langTag.startsWith("hi") -> getString(R.string.language_hindi)
            langTag.startsWith("en") -> getString(R.string.language_english)
            else -> getString(R.string.language_system)
        }
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (_: Exception) {
            ""
        }
        // The look card on top, then the groups.
        recycler.adapter = MeAdapter(
            name = getString(R.string.nav_me),
            sub = getString(R.string.me_sub),
            look = MeLook(
                names = listOf(getString(R.string.theme_dark_short), getString(R.string.theme_black_short), getString(R.string.theme_light_short), getString(R.string.theme_system_short)),
                selected = when (AppAppearance.current(this)) {
                    AppAppearance.PURE_BLACK -> 1
                    AppAppearance.PEARL_GLASS -> 2
                    AppAppearance.FOLLOW_PHONE -> 3
                    else -> 0
                },
                onTheme = { k -> setAppearance(listOf(AppAppearance.MIDNIGHT_VIOLET, AppAppearance.PURE_BLACK, AppAppearance.PEARL_GLASS, AppAppearance.FOLLOW_PHONE)[k]) },
                colourName = appColourLabel(),
                colours = AccentColour.presets.mapIndexed { k, a -> a.swatch to getString(presetNames[k]) },
                colour = AccentColour.presets.indexOf(AccentColour.current),
                onColour = { k -> useAppColour(AccentColour.presets[k]) },
                onMoreColours = { chooseAppColour() },
            ),
            groups = listOf(
                MeGroup("", listOfNotNull(
                    MeRow(getString(R.string.app_backdrop), R.drawable.ic_wallpaper, tint = R.color.neon_cyan, value = getString(currentBackdrop().label)) {
                        chooseWallpaper()
                    },
                    MeRow(getString(R.string.app_icon_colour), R.drawable.ic_icon_colour, tint = R.color.neon_green, value = getString(currentIconColour().label)) {
                        chooseIconColour()
                    },
                    MeRow(getString(R.string.launcher_icon), R.drawable.ic_apps, tint = R.color.neon_violet, value = getString(IconPack.current(this).label)) {
                        chooseIconPack()
                    },
                    MeRow(getString(R.string.festival_looks), R.drawable.ic_celebrate, tint = R.color.neon_pink, toggle = Festival.enabled(this)) {
                        settings.edit().putBoolean(Festival.PREF, !Festival.enabled(this)).apply()
                        render()
                    },
                    MeRow(getString(R.string.dock_colour_title), R.drawable.ic_dock, tint = R.color.neon_yellow, value = getString(dockAccent().label)) {
                        chooseDockAccent()
                    },
                    TorrentLook.current(this).takeIf { RemoteSwitches.torrent() }?.let { l -> MeRow(getString(R.string.tl_title), l.icon, tint = R.color.neon_orange, value = getString(l.label)) { TorrentLook.choose(this) { render() } } },
                    MeRow(getString(R.string.language), R.drawable.ic_language, tint = R.color.neon_cyan, value = langLabel) { chooseLanguage() },
                )),
                MeGroup(getString(R.string.playback_settings), listOf(
                    MeRow(getString(R.string.pb_title), R.drawable.ic_play, tint = R.color.neon_yellow, value = getString(R.string.pb_me_sub)) { PlaybackSettingsActivity.open(this) },
                    MeRow(getString(R.string.background_play), R.drawable.ic_headphones, tint = R.color.neon_violet, toggle = bg) {
                        settings.edit().putBoolean(Prefs.BG_PLAY, !bg).apply()
                        render()
                    },
                )),
                MeGroup(getString(R.string.title_videos), listOf(
                    MeRow(getString(R.string.private_folder), R.drawable.ic_lock, tint = R.color.neon_pink, value = nVideos(Privacy.all(this).size)) { unlockPrivate() },
                    MeRow(getString(R.string.tab_recent), R.drawable.ic_timer, tint = R.color.neon_cyan) { openLocalTab(3) },
                    MeRow(getString(R.string.scan_videos), R.drawable.ic_refresh, tint = R.color.neon_violet) { scanForVideos() },
                    MeRow(getString(R.string.dup_title), R.drawable.ic_copies, tint = R.color.neon_orange, value = getString(R.string.dup_row_sub)) { findDuplicates() },
                    MeRow(getString(R.string.bin_title), R.drawable.ic_delete, tint = R.color.neon_green, value = getString(R.string.bin_sub)) { openRecycleBin() },
                )),
                MeGroup(getString(R.string.me_tools), listOf(
                    MeRow(getString(R.string.recap_title), R.drawable.ic_popcorn, tint = R.color.neon_yellow, value = getString(R.string.recap_sub)) { Recap.open(this) },
                    MeRow(getString(R.string.dl_wifi_only), R.drawable.ic_wifi_arcs, tint = R.color.neon_cyan, toggle = WifiOnly.on(this)) {
                        WifiOnly.set(this, !WifiOnly.on(this))
                        render()
                    },
                    MeRow(getString(R.string.backup_title), R.drawable.ic_backup, tint = R.color.neon_green, value = getString(R.string.backup_sub)) { backupMenu() },
                    MeRow(getString(R.string.nas_title), R.drawable.ic_computer, tint = R.color.neon_violet, value = getString(R.string.nas_sub)) { openNas() },
                )),
                MeGroup(getString(R.string.st_about), listOf(
                    MeRow(getString(R.string.about), R.drawable.ic_info, tint = R.color.neon_cyan, value = getString(R.string.version, version)),
                    MeRow(getString(R.string.privacy_policy_title), R.drawable.ic_lock, tint = R.color.neon_green) { showPrivacyPolicy() },
                    MeRow(getString(R.string.crash_report_title), R.drawable.ic_bug, tint = R.color.neon_pink) { showCrashReport() },
                    MeRow(getString(R.string.licences_title), R.drawable.ic_document, tint = R.color.neon_orange) { Legal.showLicences(this) },
                )),
            ),
        )
    }

    private fun showCrashReport() {
        Thread {
            val report = CrashDiagnostics.report(applicationContext)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val dialog = MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.crash_report_title)
                    .setMessage(report ?: getString(R.string.crash_report_empty))
                    .setPositiveButton(android.R.string.ok, null)
                if (report != null) dialog.setNeutralButton(R.string.share) { _, _ ->
                    val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, report)
                    startActivity(Intent.createChooser(share, null))
                }
                dialog.show()
            }
        }.start()
    }

    private fun showPrivacyPolicy() {
        val policy = try {
            assets.open("nexplay_privacy_policy.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: java.io.IOException) {
            toast(getString(R.string.privacy_policy_unavailable))
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.privacy_policy_title)
            .setMessage(policy.trim())
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /** Jump to a Videos page (1 = all videos, 2 = Playlists, 3 = Recent); the chip row follows. */
    private fun openLocalTab(i: Int) {
        closeSearch()
        foldersOpen = false
        timePick = -1
        tab = i
        bottomNav.selectedItemId = R.id.nav_local
        render()
    }

    /** Which chip is lit: Folders while browsing folders, Playlists on that page, else Videos. */
    private fun localChip() = when {
        foldersOpen -> 1
        tab == 2 -> 3
        else -> 0
    }

    private fun currentBackdrop() = AppBackdrop.read(settings.getString(AppBackdrop.PREF, null))

    private fun currentIconColour() = AppIconColour.read(settings.getString(AppIconColour.PREF, null))

    private fun refreshWallpaper() {
        val backdrop = currentBackdrop()
        val fill = UiColors.background(this)
        rootView.background = if (backdrop == AppBackdrop.PLAIN ||
            backdrop == AppBackdrop.PHOTO && wallpaperBitmap == null) {
            android.graphics.drawable.ColorDrawable(fill)
        } else {
            WallpaperDrawable(fill, backdrop, resources.displayMetrics.density, wallpaperBitmap)
        }
    }

    private fun restoreWallpaper() {
        wallpaperBusy = true
        io.execute {
            val image = WallpaperPhoto.read(applicationContext)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                wallpaperBusy = false
                wallpaperBitmap = image
                if (image == null) settings.edit().putString(AppBackdrop.PREF, AppBackdrop.PLAIN.key).apply()
                refreshWallpaper()
                if (section == Section.ME) render()
            }
        }
    }

    private fun refreshAppearanceRows() {
        val scroll = recycler.layoutManager?.onSaveInstanceState()
        render()
        if (scroll != null) recycler.layoutManager?.onRestoreInstanceState(scroll)
    }

    private fun importWallpaper(uri: Uri) {
        if (wallpaperBusy) return
        wallpaperBusy = true
        io.execute {
            val image = WallpaperPhoto.importPhoto(applicationContext, uri)
            if (image != null) settings.edit().putString(AppBackdrop.PREF, AppBackdrop.PHOTO.key).apply()
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                wallpaperBusy = false
                if (image == null) {
                    toast(getString(R.string.backdrop_photo_error))
                } else {
                    wallpaperBitmap = image
                    refreshWallpaper()
                    refreshAppearanceRows()
                }
            }
        }
    }

    private fun chooseWallpaper() {
        if (wallpaperBusy) return
        val current = currentBackdrop()
        val savedPhoto = WallpaperPhoto.exists(this)
        val presets = AppBackdrop.entries.filter { it != AppBackdrop.PHOTO || savedPhoto }
        val labels = presets.map { getString(it.label) } + getString(R.string.backdrop_choose_photo) +
            if (savedPhoto) listOf(getString(R.string.backdrop_remove_photo)) else emptyList()
        Afterlight.labels(this, R.string.app_backdrop, labels.toTypedArray(), presets.indexOf(current)) { index ->
            when (index) {
                presets.size -> try {
                    wallpaperLauncher.launch("image/*")
                } catch (_: android.content.ActivityNotFoundException) {
                    toast(getString(R.string.backdrop_photo_error))
                }
                presets.size + 1 -> {
                    WallpaperPhoto.remove(this)
                    wallpaperBitmap = null
                    if (current == AppBackdrop.PHOTO) {
                        settings.edit().putString(AppBackdrop.PREF, AppBackdrop.PLAIN.key).apply()
                    }
                    refreshWallpaper()
                    refreshAppearanceRows()
                }
                else -> {
                    val choice = presets[index]
                    settings.edit().putString(AppBackdrop.PREF, choice.key).apply()
                    if (choice == AppBackdrop.PHOTO && wallpaperBitmap == null) restoreWallpaper()
                    refreshWallpaper()
                    refreshAppearanceRows()
                }
            }
        }
    }

    private fun chooseIconColour() {
        val choices = AppIconColour.entries
        val current = currentIconColour()
        Afterlight.labels(this, R.string.app_icon_colour, choices.map { getString(it.label) }.toTypedArray(), current.ordinal) { index ->
            val choice = choices[index]
            if (choice != current) {
                settings.edit().putString(AppIconColour.PREF, choice.key).apply()
                retainAppearanceMenu = true
                recreate()
            }
        }
    }

    private fun themeLabel() = getString(AppAppearance.current(this).label)

    private val presetNames = intArrayOf(
        R.string.accent_gold, R.string.accent_saffron, R.string.accent_blue, R.string.accent_green,
        R.string.accent_rose, R.string.accent_teal, R.string.accent_violet, R.string.accent_red,
    )

    private fun appColourLabel(): String {
        if (AccentColour.current.key == AccentColour.WALLPAPER) return getString(R.string.accent_wallpaper)
        val i = AccentColour.presets.indexOf(AccentColour.current)
        return if (i >= 0) getString(presetNames[i]) else getString(R.string.accent_custom)
    }

    /** App colour: eight presets plus a custom shade; the whole app follows it. */
    private fun chooseAppColour() {
        val presets = AccentColour.presets
        val wall = AccentColour.wallpaper(this)
        val onWall = AccentColour.current.key == AccentColour.WALLPAPER
        val custom = AccentColour.current.takeIf { it !in presets && !onWall }
        val head = if (wall != null) listOf(Afterlight.Option(getString(R.string.accent_wallpaper), getString(R.string.accent_wallpaper_detail), wall.swatch)) else emptyList()
        val options = head + presets.mapIndexed { i, c -> Afterlight.Option(getString(presetNames[i]), "", c.swatch) } +
            Afterlight.Option(getString(R.string.accent_custom), getString(R.string.accent_custom_detail), custom?.swatch)
        val shift = head.size
        val selected = when {
            onWall && wall != null -> 0
            custom != null -> shift + presets.size
            else -> shift + presets.indexOf(AccentColour.current)
        }
        Afterlight.choose(this, getString(R.string.app_colour), options, selected,
            subtitle = getString(R.string.app_colour_detail)) { index ->
            when {
                index < shift -> wall?.let { useAppColour(it) }
                index - shift < presets.size -> useAppColour(presets[index - shift])
                else -> chooseCustomShade()
            }
        }
    }

    private fun chooseIconPack() {
        val packs = IconPack.entries
        val options = packs.map { Afterlight.Option(getString(it.label), "", it.swatch) }
        Afterlight.choose(this, getString(R.string.launcher_icon), options, packs.indexOf(IconPack.current(this)),
            subtitle = getString(R.string.launcher_icon_detail)) { index ->
            if (packs[index] != IconPack.current(this)) {
                IconPack.use(this, packs[index])
                toast(getString(R.string.launcher_icon_done))
                render()
            }
        }
    }

    /** Same video in two places: same size and length (to the second). Keeps the newest copy, offers the rest for deleting. */
    private fun findDuplicates() {
        val groups = allVideos.filter { it.sizeBytes > 0 }
            .groupBy { it.sizeBytes to it.durationMs / 1000 }
            .values.filter { it.size > 1 }
            .sortedByDescending { g -> g.drop(1).sumOf { it.sizeBytes } }
        if (groups.isEmpty()) {
            toast(getString(R.string.dup_none))
            return
        }
        val spare = groups.sumOf { g -> g.drop(1).sumOf { it.sizeBytes } }
        val options = groups.map { g ->
            Afterlight.Option(g.first().title,
                getString(R.string.dup_group, g.size, formatSize(g.first().sizeBytes)) + "\n" + g.joinToString(" · ") { it.folder }, null)
        }
        Afterlight.choose(this, getString(R.string.dup_found, groups.size, formatSize(spare)), options, -1,
            subtitle = getString(R.string.dup_pick)) { index ->
            val keep = groups[index].maxBy { it.dateAdded }
            askDelete(groups[index].filter { it != keep })
        }
    }

    private fun chooseCustomShade() {
        val hues = AccentColour.hues
        val options = hues.mapIndexed { i, c -> Afterlight.Option(getString(R.string.accent_shade, i + 1), "", c.swatch) }
        Afterlight.choose(this, getString(R.string.accent_custom), options,
            hues.indexOf(AccentColour.current).coerceAtLeast(0), subtitle = getString(R.string.accent_custom_detail)) { index ->
            useAppColour(hues[index])
        }
    }

    private fun useAppColour(choice: AccentColour.Choice) {
        if (choice == AccentColour.current) return
        AccentColour.save(this, choice)
        retainAppearanceMenu = true
        recreate()
    }

    private fun chooseDockAccent() {
        val choices = DockAccent.entries
        Afterlight.labels(this, R.string.dock_colour_title, choices.map { getString(it.label) }.toTypedArray(), dockAccent().ordinal) { index ->
            settings.edit().putString(DockAccent.PREF, choices[index].key).apply()
            updateDock(bottomNav.selectedItemId, animate = false)
            // Rebind the selected value without sending the reader back to the top.
            val scroll = recycler.layoutManager?.onSaveInstanceState()
            render()
            if (scroll != null) recycler.layoutManager?.onRestoreInstanceState(scroll)
        }
    }




    private fun setAppearance(choice: AppAppearance) {
        val previous = AppAppearance.current(this)
        if (choice == previous) return
        retainAppearanceMenu = true
        settings.edit().putInt(Prefs.THEME, choice.id).apply()
        if (previous.nightMode != choice.nightMode) AppCompatDelegate.setDefaultNightMode(choice.nightMode) else recreate()
    }

    /** Save a manual palette independently of the floating dock colour. */
    private fun chooseTheme() {
        val choices = listOf(AppAppearance.MIDNIGHT_VIOLET, AppAppearance.PURE_BLACK, AppAppearance.PEARL_GLASS, AppAppearance.OCEAN_BLUE)
        val previous = AppAppearance.current(this)
        val detail = listOf(R.string.afterlight_dark_detail, R.string.theme_black_detail, R.string.afterlight_white_detail, R.string.afterlight_clear_detail)
        val swatches = listOf(0xFF201E2B.toInt(), 0xFF000000.toInt(), 0xFFEDEAF0.toInt(), 0xFF35334C.toInt())
        val options = choices.mapIndexed { i, choice ->
            Afterlight.Option(getString(choice.label), getString(detail[i]), swatches[i])
        }
        Afterlight.choose(this, getString(R.string.afterlight_theme), options,
            choices.indexOf(previous).coerceAtLeast(0), commit = true) { index ->
            val choice = choices[index]
            if (choice != previous) {
                retainAppearanceMenu = true
                settings.edit().putInt(Prefs.THEME, choice.id).apply()
                if (previous.nightMode != choice.nightMode) AppCompatDelegate.setDefaultNightMode(choice.nightMode)
                else recreate()
            }
        }
    }

    private fun chooseLanguage() {
        val tags = arrayOf("", "en", "te", "ta", "hi")
        val labels = arrayOf(
            getString(R.string.language_system),
            getString(R.string.language_english),
            getString(R.string.language_telugu),
            getString(R.string.language_tamil),
            getString(R.string.language_hindi),
        )
        val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val checked = tags.indexOfFirst { it.isNotEmpty() && current.startsWith(it) }.let { if (it < 0) 0 else it }
        Afterlight.labels(this, R.string.language, labels, checked) { which ->
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags[which]))
        }
    }

    private fun openUrlDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.url_hint)
            isSingleLine = true
            inputType = InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.open_url)
            .setView(box)
            .setPositiveButton(R.string.play) { _, _ ->
                val url = input.text.toString().trim()
                if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                    startActivity(Intent(this, PlayerActivity::class.java).setData(Uri.parse(url)))
                } else {
                    toast(getString(R.string.bad_url))
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------ network (PC / NAS)

    private fun openDownloader(tab: Int) {
        startActivity(Intent(this, DownloaderActivity::class.java).putExtra(DownloaderActivity.EXTRA_TAB, tab))
    }

    private fun renderNetwork() {
        val server = openServer
        if (server == null && nasOpen) { renderNas(null); return }
        if (server == null) {
            hideEmpty()
            subTitle.visibility = View.GONE
            val servers = SmbStore.list(this).map { s ->
                Row(
                    s.label, s.user.ifBlank { "guest" }, R.drawable.ic_computer,
                    onClick = { openSmb(s, "") },
                    onLongClick = { confirmRemoveServer(s) },
                )
            }
            val tools = listOf(
                Row(getString(R.string.add_server), getString(R.string.add_server_sub), R.drawable.ic_computer,
                    onClick = { addServerDialog() }),
            )
            recycler.adapter = AfterlightDownloads(
                openQueue = { openDownloader(DownloaderActivity.TAB_TORRENT) },
                openLinks = { openDownloader(DownloaderActivity.TAB_LINK) },
                play = { uri ->
                    launchPlayer(listOf(uri.toString()), listOf(uri.lastPathSegment.orEmpty()), 0,
                        audio = isAudioName(uri.lastPathSegment.orEmpty()))
                },
                network = tools, servers = servers,
                submit = { text ->
                    startActivity(Intent(this, DownloaderActivity::class.java)
                        .setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text))
                },
                watch = { hash -> watchTorrent(hash) },
            ).adapters(this)
            return
        }
        renderNas(server)
    }

    private fun renderNas(server: SmbServer?) {
        hideEmpty()
        subTitle.visibility = View.VISIBLE
        subTitle.text = getString(R.string.nas_sub)
        val raw = smbEntries
        val media = raw?.filter { !it.isDir }.orEmpty()
        val entries = if (server == null) null else raw?.map { e ->
            if (e.isDir) NasAdapter.NasEntry(e.name, getString(R.string.folder), true, false) {
                openSmb(server, if (smbPath.isEmpty()) e.name else "$smbPath/${e.name}")
            } else NasAdapter.NasEntry(e.name,
                listOfNotNull(qualityLabel(e.name), formatSize(e.size)).joinToString(" · "), false, isAudioName(e.name)) {
                launchPlayer(
                    media.map { Smb.uriFor(server, smbPath, it.name).toString() },
                    media.map { it.name },
                    media.indexOf(e),
                    audio = isAudioName(e.name),
                    sizes = media.map { it.size },
                )
            }
        }
        recycler.adapter = NasAdapter(SmbStore.list(this), server, smbPath, entries,
            openServer = { openSmb(it, "") },
            removeServer = { confirmRemoveServer(it) },
            openCrumb = { p -> server?.let { openSmb(it, p) } },
            add = { addServerDialog() })
    }

    private fun qualityLabel(name: String): String? {
        val n = name.lowercase()
        return when {
            "2160p" in n || "4k" in n -> "4K"
            "1080p" in n -> "1080p"
            "720p" in n -> "720p"
            else -> null
        }
    }

    private fun openSmb(server: SmbServer, path: String, saveOnSuccess: Boolean = false) {
        openServer = server
        smbPath = path
        smbEntries = null
        render()
        val token = ++smbToken
        netIo.execute {
            try {
                val list = Smb.list(server, path)
                runOnUiThread {
                    if (token != smbToken || isDestroyed) return@runOnUiThread
                    if (saveOnSuccess) SmbStore.save(this, server)
                    smbEntries = list
                    render()
                }
            } catch (e: Exception) {
                Smb.forget(server)
                runOnUiThread {
                    if (token != smbToken || isDestroyed) return@runOnUiThread
                    toast(getString(R.string.connect_failed, e.message ?: e.javaClass.simpleName))
                    openServer = null
                    smbPath = ""
                    smbEntries = null
                    render()
                }
            }
        }
    }

    private fun addServerDialog() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        fun field(hintRes: Int, password: Boolean = false) = EditText(this).apply {
            hint = getString(hintRes)
            isSingleLine = true
            inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            if (password) imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE // the last box
        }
        val help = TextView(this).apply {
            text = getString(R.string.server_help)
            setTextColor(UiColors.muted(this@MainActivity))
            textSize = 13f
            setPadding(0, 0, 0, pad / 2)
        }
        val host = field(R.string.server_host)
        val share = field(R.string.server_share)
        val user = field(R.string.server_user)
        val pass = field(R.string.server_pass, password = true)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            listOf(help, host, share, user, pass).forEach { addView(it) }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.add_server)
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(R.string.connect) { _, _ ->
                // "\\192.168.1.5\Movies" / "smb://192.168.1.5/Movies" kuda ardham chesukuntam
                var h = host.text.toString().trim().removePrefix("smb://").trim('\\', '/')
                var sh = share.text.toString().trim().trim('\\', '/')
                val parts = h.split('/', '\\').filter { it.isNotEmpty() }
                if (parts.size > 1) {
                    h = parts[0]
                    if (sh.isEmpty()) sh = parts[1]
                }
                if (h.isEmpty() || sh.isEmpty()) return@setPositiveButton
                val server = SmbServer(h, sh, user.text.toString().trim(), pass.text.toString())
                openSmb(server, "", saveOnSuccess = true)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmRemoveServer(s: SmbServer) {
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.remove_server, s.label))
            .setPositiveButton(R.string.remove) { _, _ ->
                SmbStore.delete(this, s.id)
                Smb.forget(s)
                render()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------ player

    private fun openPlayer(list: List<Video>, index: Int) =
        launchPlayer(
            list.map { it.uri.toString() }, list.map { it.name }, index,
            audio = false, sizes = list.map { it.sizeBytes },
        )

    private fun launchPlayer(
        uris: List<String>,
        titles: List<String>,
        index: Int,
        audio: Boolean,
        artists: List<String>? = null,
        sizes: List<Long>? = null,
        durations: List<Long>? = null,
    ) {
        if (index !in uris.indices) return
        launching = true
        // Intent size limit dhaatakunda, chuttupakkala items matrame playlist lo pampistham
        val from = (index - 100).coerceAtLeast(0)
        val to = (index + 200).coerceAtMost(uris.size)
        // Songs ki music screen, videos ki video player
        val target = if (audio) MusicActivity::class.java else PlayerActivity::class.java
        val intent = Intent(this, target)
            .putStringArrayListExtra(PlayerActivity.EXTRA_URIS, ArrayList(uris.subList(from, to)))
            .putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, ArrayList(titles.subList(from, to)))
            .putExtra(PlayerActivity.EXTRA_INDEX, index - from)
            .putExtra(PlayerActivity.EXTRA_AUDIO, audio)
        if (artists != null) {
            intent.putStringArrayListExtra(PlayerActivity.EXTRA_ARTISTS, ArrayList(artists.subList(from, to)))
        }
        if (durations != null) {
            intent.putExtra(EXTRA_DURATIONS_KEY, durations.subList(from, to).toLongArray())
        }
        if (sizes != null) {
            intent.putExtra(PlayerActivity.EXTRA_SIZES, sizes.subList(from, to).toLongArray())
        }
        // The tapped card grows into the player (design: Idea 2).
        val src = (launchFrom ?: lastTouched)?.takeIf { it.isAttachedToWindow && it.width > 0 }
        launchFrom = null
        val opts = if (src != null && android.animation.ValueAnimator.areAnimatorsEnabled())
            android.app.ActivityOptions.makeScaleUpAnimation(src, 0, 0, src.width, src.height).toBundle() else null
        startActivity(intent, opts)
    }

    private fun openPlayerFrom(list: List<Video>, index: Int, from: View) {
        launchFrom = from
        openPlayer(list, index)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (retainAppearanceMenu) outState.putBoolean("nexplay_restore_appearance_menu", true)
        outState.putBundle(STATE_PAGE, Bundle().apply {
            putString("section", section.name)
            putInt("tab", tab)
            putBoolean("folders", foldersOpen)
            putString("folder", openFolder)
            putString("playlist", openPlaylist)
            putInt("music", musicTab)
            putString("album", openAlbum)
            putString("artist", openArtist)
            putInt("time", timePick)
        })
        super.onSaveInstanceState(outState)
    }

    /** Android closed the app in the background, or the language changed: open the same page again. Never Private. */
    private fun restorePage(b: Bundle) {
        val was = Section.entries.firstOrNull { it.name == b.getString("section") } ?: return
        musicTab = b.getInt("music")
        val item = when (was) {
            Section.MUSIC -> R.id.nav_music
            Section.NETWORK -> R.id.nav_network
            Section.ME -> R.id.nav_me
            Section.LOCAL -> null
        }
        if (item != null && bottomNav.selectedItemId != item) bottomNav.selectedItemId = item
        tab = b.getInt("tab")
        foldersOpen = b.getBoolean("folders")
        openFolder = b.getString("folder")
        openPlaylist = b.getString("playlist")
        openAlbum = b.getString("album")
        openArtist = b.getString("artist")
        timePick = b.getInt("time", -1)
        render()
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdown()
        netIo.shutdown()
    }
}
