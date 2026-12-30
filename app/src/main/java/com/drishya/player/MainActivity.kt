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
    private lateinit var allowBtn: TextView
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

    private val voiceLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
                searchBox.setText(it); searchBox.setSelection(searchBox.text.length)
            }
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
        val cutoff = System.currentTimeMillis() / 1000 - 30L * 86400
        val list = allVideos.filter { it.folder.contains("whatsapp", true) && it.dateAdded in 1 until cutoff }
            .sortedByDescending { it.sizeBytes }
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
                b.text = getString(R.string.cleaner_move, sel.size, size)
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
            .setPositiveButton(R.string.cleaner_move_short) { _, _ ->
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
        findViewById<View>(R.id.search_clear).setOnClickListener { searchBox.text.clear() }
        findViewById<View>(R.id.search_mic).setOnClickListener {
            runCatching {
                voiceLauncher.launch(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
            }.onFailure { findViewById<View>(R.id.search_mic).visibility = View.GONE }
        }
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
                findViewById<View>(R.id.search_clear).visibility = if (next.isEmpty()) View.GONE else View.VISIBLE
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
                closeSearch()
                if (tabsMusic == true) {
                    musicTab = t.position
                    openAlbum = null
                    openArtist = null
                } else {
                    // Chips: Home, Folders, Playlists, All
                    when (t.position) {
                        1 -> { tab = 0; foldersOpen = true; openFolder = null }
                        2 -> tab = 2
                        3 -> tab = 1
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
            foldersOpen = false
            openFolder = null
            openPlaylist = null
            openServer = null
            smbEntries = null
            nasOpen = false
            nasFromSettings = false
            recentFromSettings = false
            looksOpen = false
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
        keptPopcorn = savedInstanceState?.getString(DownloaderActivity.STATE_POPCORN)
        if (savedInstanceState?.getBoolean("nexplay_restore_appearance_menu") == true) {
            bottomNav.selectedItemId = R.id.nav_me
            looksOpen = savedInstanceState.getBoolean("looks_open")
            if (looksOpen) render()
        }

        window.decorView.postDelayed({ if (!isFinishing) RemoteSwitches.checkOnHome(this) }, 4000)
        if (!hasPermission()) PermissionIntro.show(this,
            allow = { requestPermission(withAudio = true) },
            choose = { requestPermission() })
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
                screen == "looks" -> { bottomNav.selectedItemId = R.id.nav_me; looksOpen = true; render() }
                screen == "recent" -> openLocalTab(3)
                screen == "albums" -> { bottomNav.selectedItemId = R.id.nav_music; musicTab = 1; tabsMusic = null; render() }
                screen == "empty" -> { rawVideos = emptyList(); applyPrivacy(); render() }
                screen == "welcome" -> PermissionIntro.show(this, allow = {}, choose = {})
                screen == "song" && allTracks.isNotEmpty() -> launchPlayer(
                    allTracks.map { it.uri.toString() }, allTracks.map { it.title }, 0, audio = true,
                    artists = allTracks.map { it.artist },
                )
                screen == "player" -> openPlayer(allVideos.take(5), 0)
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
                    if (WatchStats.months(this).isEmpty()) for (d in 0..6) allVideos.take(5).forEachIndexed { n, v ->
                        WatchStats.add(this, v.uri.toString(), (d * 7 + n * 13) % 29 * 60_000L, java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -d) })
                    }
                    openMonth()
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
        // Floating bar: the list scrolls under it; the active tab is only coloured.
        val glass = android.graphics.drawable.GradientDrawable().apply {
            setColor(surface)
            cornerRadius = dockDp(34).toFloat()
            setStroke((1.5f * resources.displayMetrics.density + .5f).toInt(), UiColors.line(context))
        }
        dock.background = glass
        dock.clipToOutline = true
        dock.elevation = dockDp(6).toFloat()
        (dock.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.setMargins(dockDp(20), dockDp(2), dockDp(20), dockDp(12))
            dock.layoutParams = it
        }
        val tintRipple = android.content.res.ColorStateList.valueOf(
            androidx.core.graphics.ColorUtils.setAlphaComponent(UiColors.text(context), 36)
        )
        val items = listOf(
            DockItem(R.id.nav_local, R.drawable.neon_videos, R.string.title_videos, R.color.neon_pink),
            DockItem(R.id.nav_music, R.drawable.neon_music, R.string.tab_music, R.color.neon_violet),
            DockItem(R.id.nav_network, R.drawable.neon_downloads, R.string.chip_downloads, R.color.neon_cyan),
            DockItem(R.id.nav_me, R.drawable.neon_settings, R.string.nav_me, R.color.neon_yellow),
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
            label.textSize = 13f
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(label, 9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            cell.addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dockDp(20)
            ).apply { topMargin = dockDp(3) })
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
                downloadsPage?.view?.setPadding(0, 0, 0, bottom)
            }
        }
        updateDock(bottomNav.selectedItemId, animate = false)
    }

    private fun dockAccent() = DockAccent.read(settings.getString(DockAccent.PREF, null))

    private fun updateDock(selected: Int, animate: Boolean = true) {
        val context = findViewById<View>(R.id.nav_dock).context
        val chosen = dockAccent() // a colour picked in Me wins; otherwise each tab has its own
        val muted = UiColors.muted(context)
        dockCells.forEach { cell ->
            val accent = dockColors[cell.tag as Int]?.takeIf { chosen == DockAccent.THEME } ?: chosen.color(this)
            val active = cell.tag == selected
            cell.isSelected = active
            if (active && animate && lastDockSelection != View.NO_ID && selected != lastDockSelection) NeonIcons.play(cell.getChildAt(0))
            (cell.getChildAt(0) as ImageView).imageTintList =
                android.content.res.ColorStateList.valueOf(if (active) accent else muted)
            (cell.getChildAt(1) as TextView).apply {
                setTextColor(if (active) accent else muted)
                typeface = Fonts.body(context, if (active) 700 else 500)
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
        recycler.removeCallbacks(musicTick)
        recycler.postDelayed(musicTick, 1000L)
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
        recycler.removeCallbacks(musicTick)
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
            if (pl.isPlaying) pl.pause() else {
                if (pl.playbackState == androidx.media3.common.Player.STATE_ENDED) pl.seekTo(0L)
                pl.play()
            }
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

    /** Outlined chips above the Videos and Music pages: one row, two sets of labels. */
    private fun setupTabs(music: Boolean) {
        if (tabsMusic == music) return
        tabsMusic = music
        tabsRebuilding = true
        tabs.removeAllTabs()
        val labels = if (music) listOf(R.string.tab_songs, R.string.tab_albums, R.string.tab_artists)
        else listOf(R.string.tab_home, R.string.tab_folders, R.string.tab_playlists, R.string.tab_all)
        val color = if (music) Neo.violet(this) else Neo.pink(this)
        labels.forEach { res ->
            val chip = VideoPages.chip(this, getString(res), false, color).apply {
                isFocusable = false
                setTextColor(android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
                    intArrayOf(color, UiColors.text(context))))
                background = android.graphics.drawable.StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_selected), Neo.box(context, color, 22))
                    addState(intArrayOf(), Neo.box(context, UiColors.line(context), 22))
                }
            }
            val holder = FrameLayout(this).apply {
                setPadding(0, 0, dockDp(8), 0)
                addView(chip, FrameLayout.LayoutParams(-2, dockDp(44)))
                layoutParams = LinearLayout.LayoutParams(-2, dockDp(44))
            }
            tabs.addTab(tabs.newTab().setCustomView(holder))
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
            if (nasFromSettings) bottomNav.selectedItemId = R.id.nav_me else render()
            return
        }
        if (searchActive || query.isNotBlank()) {
            closeSearch()
            render()
            return
        }
        if (openFolder != null && foldersOpen) {
            openFolder = null
            render()
            return
        }
        if (looksOpen && section == Section.ME) {
            looksOpen = false
            render()
            return
        }
        if (tab == 3 && recentFromSettings) {
            tab = 0
            bottomNav.selectedItemId = R.id.nav_me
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
        searchAll = false
        videoFilters = VideoSearchFilters()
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

    private fun showEmpty(text: String, showButton: Boolean, sub: String? = null, button: String? = null, act: (() -> Unit)? = null) {
        recycler.visibility = View.GONE
        emptyBox.visibility = View.VISIBLE
        val lines = if (sub == null && text.contains('\n')) text.substringBefore('\n') to text.substringAfter('\n') else text to sub
        emptyText.text = lines.first
        findViewById<TextView>(R.id.empty_sub).apply {
            this.text = lines.second.orEmpty()
            visibility = if (lines.second.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        findViewById<FrameLayout>(R.id.empty_art).apply {
            if (childCount == 0) addView(tub(this@MainActivity, 0), FrameLayout.LayoutParams(-1, -1))
        }
        allowBtn.background = Neo.press(this, null, 28, UiColors.accent(this))
        allowBtn.setTextColor(UiColors.onAccent(this))
        allowBtn.text = button ?: getString(R.string.allow)
        allowBtn.setOnClickListener { if (act != null) act() else requestPermission(audio = section == Section.MUSIC) }
        allowBtn.visibility = if (showButton || act != null) View.VISIBLE else View.GONE
    }

    private fun hideEmpty() {
        emptyBox.visibility = View.GONE
        recycler.visibility = View.VISIBLE
    }

    private fun playlistLabel(key: String) =
        if (key == Library.FAVOURITES) getString(R.string.favourites) else key

    private fun render() {
        renderNow()
        slideIfPageChanged()
    }

    // ------------------------------------------------------------ motion (design: Idea 2)

    private var lastPageKey: String? = null
    private var lastPageRank = 0
    private var lastTouched: View? = null
    private var launchFrom: View? = null

    /** Pages slide in from the side they sit on: tabs left to right, opened folders from the right. */
    private fun slideIfPageChanged() {
        val depth = listOf(openFolder, openPlaylist, openAlbum, openArtist, openServer).count { it != null } +
            (if (nasOpen) 1 else 0) + (if (privateOpen) 1 else 0) + (if (looksOpen) 1 else 0) + (if (tab == 3) 1 else 0)
        val rank = section.ordinal * 100 + localChip() * 10 + depth
        val key = "$rank|$looksOpen|$tab|$openFolder|$openPlaylist|$openAlbum|$openArtist|${openServer?.id}|${searchBox.visibility}"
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
            openAlbum != null || openArtist != null || privateOpen || (nasOpen && section == Section.NETWORK) ||
            (section == Section.LOCAL && tab == 3 && !foldersOpen) || (looksOpen && section == Section.ME)
        backCallback.isEnabled = inside || foldersOpen || tab != 0 || selecting || searchActive || query.isNotBlank()

        setHeroTop(false)
        header.visibility = if (selecting) View.GONE else View.VISIBLE
        subTitle.visibility = View.VISIBLE
        selHeader.visibility = if (selecting) View.VISIBLE else View.GONE
        selectBar.visibility = if (selecting) View.VISIBLE else View.GONE
        btnBack.visibility = if (inside) View.VISIBLE else View.GONE
        val local = section == Section.LOCAL
        btnSelect.visibility = if ((local && (tab == 1 || inside)) || privateOpen) View.VISIBLE else View.GONE
        btnMenu.visibility = if (local || section == Section.MUSIC) View.VISIBLE else View.GONE
        val music = section == Section.MUSIC
        val canSearch = (local || music) && !selecting
        val showSearch = canSearch && searchActive
        searchBox.visibility = if (showSearch) View.VISIBLE else View.GONE
        findViewById<View>(R.id.search_row).visibility = searchBox.visibility
        findViewById<View>(R.id.search_field).background = Neo.box(this, if (music) Neo.violet(this) else Neo.pink(this), 27)
        // A search started from the header takes the header's place: back arrow + field (design)
        if (searchActive && showSearch) header.visibility = View.GONE
        findViewById<View>(R.id.search_back).visibility = if (searchActive) View.VISIBLE else View.GONE
        btnSearch.visibility = if (canSearch) View.VISIBLE else View.GONE
        // Playlist page: back, pencil and ⋮; its search is the Videos one
        if (openPlaylist != null && !selecting && !searchActive) btnSearch.visibility = View.GONE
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
        tabs.visibility = if ((local || music) && !inside && !selecting && !searching) View.VISIBLE else View.GONE
        if (selecting) selCount.text = getString(R.string.selected_count, selected.size)

        bigTitle.text = when {
            server != null || (nasOpen && section == Section.NETWORK) -> getString(R.string.nas_title)
            openFolder != null -> openFolder
            openPlaylist != null -> playlistLabel(openPlaylist!!)
            openAlbum != null -> openAlbum
            openArtist != null -> openArtist
            privateOpen -> getString(R.string.private_folder)
            looksOpen && section == Section.ME -> getString(R.string.pg_looks)
            section == Section.MUSIC -> getString(R.string.tab_music)
            section == Section.NETWORK -> getString(R.string.chip_downloads)
            section == Section.ME -> getString(R.string.nav_me)
            tab == 3 && !foldersOpen -> getString(R.string.tab_recent)
            else -> getString(R.string.title_videos)
        }
        bigTitle.textSize = if (inside) 24f else 30f
        bigTitle.typeface = Fonts.heading(this)
        bigTitle.letterSpacing = -.02f
        (bigTitle.layoutParams as LinearLayout.LayoutParams).marginStart = dockDp(if (inside) 4 else 12)
        headerAppIcon.visibility = View.GONE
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
        kidsExitPill().visibility = if (kids) View.VISIBLE else View.GONE

        if (section != Section.NETWORK || nasOpen || openServer != null) {
            downloadsPage?.hide()
            recycler.visibility = View.VISIBLE
        }

        when (section) {
            Section.NETWORK -> {
                miniBar.visibility = View.GONE
                renderNetwork()
                return
            }
            Section.ME -> {
                miniBar.visibility = View.GONE
                if (privateOpen) renderPrivate() else if (looksOpen) renderLooks() else renderMe()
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

        if (selecting || searchActive) miniBar.visibility = View.GONE else updateMusicBar()
        if (allVideos.isEmpty()) {
            subTitle.text = ""
            if (KidsMode.on(this)) showEmpty(getString(R.string.no_videos), showButton = false)
            else showEmpty(getString(R.string.pg_no_videos), false, getString(R.string.pg_no_videos_sub), getString(R.string.pg_open_downloads)) {
                bottomNav.selectedItemId = R.id.nav_network
            }
            return
        }

        val q = query.trim().lowercase()
        val folder = openFolder
        val playlist = openPlaylist
        when {
            folder != null -> showVideos(sorted(allVideos.filter { it.folder == folder }), q, header = true)
            playlist != null -> {
                val vids = Library.videosOf(this, playlist, allVideos)
                if (vids.isEmpty()) {
                    subTitle.text = ""
                    showEmpty(getString(R.string.pg_empty_list), false, getString(R.string.empty_playlist).substringAfter('\n'))
                } else {
                    showVideos(vids, q, header = true)
                }
            }
            searchActive || q.isNotEmpty() -> showVideos(sorted(allVideos), q, applyFilters = true)
            foldersOpen -> showFolders()
            tab == 1 -> showVideos(sorted(allVideos), q, sortButton = true)
            tab == 2 -> showPlaylists()
            tab == 3 -> {
                val r = Library.recent(this, allVideos)
                if (r.isEmpty()) {
                    subTitle.text = ""
                    showEmpty(getString(R.string.pg_empty_list), false, getString(R.string.no_recent))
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

    /** Home: what to go on with, then the newest videos. Everything else is one chip away. */
    private fun showHome() {
        hideEmpty()
        subTitle.visibility = View.GONE
        val parts = ArrayList<RecyclerView.Adapter<out RecyclerView.ViewHolder>>()
        Festival.today(this)?.let { parts += GreetingAdapter(it) }
        val ongoing = PlayerHolder.miniVideo && (PlayerHolder.peek()?.mediaItemCount ?: 0) > 0
        val resumes = if (ongoing) emptyList() else homeResumes()
        val newest = allVideos.sortedByDescending { it.dateAdded }
        val first = resumes.firstOrNull()
        val top = first?.first ?: newest.first()
        parts += VideoPages.hero(top, first?.second, play = { openPlayerFrom(listOf(top), 0, it) }, hold = { videoMenu(top) })
        resumes.drop(1).take(2).forEach { (v, at) ->
            parts += VideoPages.unfinished(v, at, play = { openPlayerFrom(listOf(v), 0, it) }, more = { videoMenu(v) })
        }
        val above = (resumes.take(3).map { it.first } + top).toSet()
        val shelf = newest.filter { it !in above }.take(12)
        if (shelf.isNotEmpty()) {
            parts += VideoPages.section(getString(R.string.pg_new_here), getString(R.string.see_all)) { openLocalTab(1) }
            parts += VideoPages.shelf(shelf, open = { i, from -> openPlayerFrom(shelf, i, from) }, hold = { i -> videoMenu(shelf[i]) })
        }
        shownVideos = newest
        recycler.adapter = androidx.recyclerview.widget.ConcatAdapter(parts)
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

    private fun isNew(v: Video): Boolean {
        val key = v.uri.toString()
        return Library.lastPlayed(this, key) == 0L && resumePrefs.getLong(key, 0L) == 0L
    }

    private fun videoFilterBar(): RecyclerView.Adapter<out RecyclerView.ViewHolder> {
        val chips = VideoFilterChip.entries
        return VideoPages.chips(chips.map { chip ->
            when (chip) {
                VideoFilterChip.ALL -> getString(R.string.chip_all)
                VideoFilterChip.UNWATCHED -> getString(R.string.command_unwatched)
                VideoFilterChip.LONG -> getString(R.string.pg_long)
                else -> chip.quality.orEmpty()
            } to videoFilters.selected(chip)
        }, { Neo.pink(it) }) { i -> videoFilters = videoFilters.toggle(chips[i]); render() }
    }

    private fun filterVideos(
        source: List<Video>, q: String, filters: VideoSearchFilters,
    ): List<Video> {
        val terms = VideoSearchFilters.terms(q)
        if (terms.isEmpty() && filters.isDefault) return source
        return source.filter { video ->
            filters.matches(terms, video.name, video.folder, video.quality, video.durationMs) { isNew(video) }
        }
    }

    private fun showVideos(source: List<Video>, q: String, applyFilters: Boolean = false, header: Boolean = false, sortButton: Boolean = false) {
        // Selection mode hides controls, not the current result set.
        val exposeFilters = applyFilters && !selecting
        val list = filterVideos(source, q, if (applyFilters) videoFilters else VideoSearchFilters())
        shownVideos = list
        if (list.isEmpty() && !exposeFilters && q.isNotEmpty()) {
            subTitle.text = ""
            showEmpty(getString(R.string.command_no_matches), showButton = false)
            return
        }
        hideEmpty()
        subTitle.visibility = View.GONE
        val wide = exposeFilters && q.isNotEmpty()
        val lists = if (wide) Library.playlists(this).filter { playlistLabel(it.key).contains(q, true) } else emptyList()
        val folders = if (wide) folderRows(allVideos.filter { it.folder.contains(q, ignoreCase = true) }) else emptyList()
        val songs = if (wide && hasAudioPermission()) musicTracks().filter { songMatches(it, q) } else emptyList()
        // Other kinds of results stay within reach: a long video list is cut until "See all".
        val cut = wide && !searchAll && list.size > 6 && (lists.isNotEmpty() || folders.isNotEmpty() || songs.isNotEmpty())
        val shown = if (cut) list.take(5) else list
        val rows = VideoRowAdapter(
            shown, resumePrefs,
            isNew = { isNew(it) },
            selected = selected,
            selecting = { selecting },
            onClick = { i ->
                if (selecting) toggleSelected(shown[i]) else openPlayer(list, i)
            },
            onLongClick = { i -> if (selecting) toggleSelected(shown[i]) else startSelecting(shown[i]) },
            onMore = { i -> videoMenu(shown[i]) },
            words = VideoSearchFilters.terms(q),
        )
        val parts = ArrayList<RecyclerView.Adapter<out RecyclerView.ViewHolder>>()
        val bytes = list.sumOf { it.sizeBytes }
        when {
            exposeFilters -> {
                parts += videoFilterBar()
                if (list.isEmpty()) {
                    if (lists.isEmpty() && folders.isEmpty() && songs.isEmpty()) parts += VideoPages.count(getString(R.string.command_no_matches))
                } else parts += VideoPages.section(getString(R.string.title_videos), if (cut) getString(R.string.see_all) + " (" + list.size + ")" else null) { searchAll = true; render() }
            }
            selecting -> Unit
            header -> parts += VideoPages.playAll(nVideos(list.size) + " · " + formatSize(bytes), { Neo.pink(it) },
                play = { openPlayer(list, 0) }, shuffle = { openPlayer(list.shuffled(), 0) })
            else -> parts += VideoPages.count(nVideos(list.size) + if (privateOpen) " · " + getString(R.string.private_note) else "",
                if (sortButton) getString(sortLabel()) else null) { chooseSort() }
        }
        if (shown.isNotEmpty()) parts += rows
        val hits = folders + lists.map { pl ->
            Row(playlistLabel(pl.key), nVideos(Library.videosOf(this, pl.key, allVideos).size),
                if (pl.isFavourites) R.drawable.pi_heart else R.drawable.pi_star, onClick = { closeSearch(); tab = 2; openPlaylist = pl.key; render() })
        }
        if (folders.isNotEmpty()) parts += VideoPages.section(getString(R.string.tab_folders))
        if (folders.isNotEmpty()) parts += VideoPages.Tiles(hits.take(folders.size))
        if (lists.isNotEmpty()) parts += VideoPages.section(getString(R.string.tab_playlists))
        if (lists.isNotEmpty()) parts += VideoPages.Tiles(hits.drop(folders.size)) { c, _ -> Neo.cyan(c) }
        if (songs.isNotEmpty()) {
            parts += VideoPages.section(getString(R.string.tab_music))
            parts += songRows(songs, VideoSearchFilters.terms(q))
        }
        recycler.adapter = androidx.recyclerview.widget.ConcatAdapter(parts)
    }

    /** "See all" was pressed in the search results. */
    private var searchAll = false

    private fun sortLabel() = when (settings.getString("sort", "date")) {
        "name" -> R.string.pg_by_name
        "length" -> R.string.pg_longest
        "size" -> R.string.pg_biggest
        else -> R.string.pg_newest
    }

    private fun chooseSort() {
        val keys = listOf("date", "name", "length", "size")
        Afterlight.labels(this, R.string.pg_sort, listOf(R.string.pg_newest, R.string.pg_by_name, R.string.pg_longest, R.string.pg_biggest)
            .map { getString(it) }.toTypedArray(), keys.indexOf(settings.getString("sort", "date")).coerceAtLeast(0)) { setSort(keys[it]) }
    }

    private fun songMatches(t: Track, q: String) = listOf(t.title, t.artist, t.album).any { it.contains(q, ignoreCase = true) }

    private fun showFolders() {
        hideEmpty()
        subTitle.visibility = View.GONE
        val sizes = allVideos.groupBy { it.folder }.map { (_, vids) -> vids.sumOf { it.sizeBytes } }.sortedDescending()
        recycler.adapter = androidx.recyclerview.widget.ConcatAdapter(
            VideoPages.folderTotals(allVideos.size, sizes.size, sizes.sum(), sizes),
            VideoPages.Tiles(folderRows(allVideos)),
        )
    }

    /** One row per folder: an icon for its kind, "24 videos · 3.2 GB" and how many are new. */
    private fun folderRows(videos: List<Video>): List<Row> =
        videos.groupBy { it.folder }.toList().sortedBy { it.first.lowercase() }.map { (name, vids) ->
            val fresh = vids.count { isNew(it) }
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
            )
        }

    private fun folderIcon(name: String): Int {
        val n = name.lowercase()
        return when {
            "camera" in n || n == "dcim" -> R.drawable.pi_cam
            "whatsapp" in n -> R.drawable.pi_chat
            "telegram" in n -> R.drawable.ic_send
            "download" in n -> R.drawable.pi_down
            "screen" in n -> R.drawable.pi_phone
            "movie" in n || "film" in n || "cinema" in n -> R.drawable.pi_film
            else -> R.drawable.pi_folder
        }
    }

    private fun showPlaylists() {
        hideEmpty()
        subTitle.visibility = View.GONE
        val byUri = allVideos.associateBy { it.uri.toString() }
        val lists = Library.playlists(this).sortedByDescending { it.isFavourites }.map { pl ->
            val vids = pl.uris.mapNotNull { byUri[it] }
            VideoPages.Shelf(playlistLabel(pl.key), vids,
                open = { openPlaylist = pl.key; render() },
                play = { openPlayer(vids, 0) },
                hold = if (pl.isFavourites) null else ({ confirmDelete(pl.key) }))
        }
        recycler.adapter = VideoPages.Playlists(lists) { askPlaylistName { name -> if (Library.create(this, name)) render() } }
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
        if (resumePrefs.getLong(uri, 0L) > PlayerActivity.RESUME_MIN_MS) rows += VideoSheet.Row(R.drawable.pi_clock, getString(R.string.cw_remove), "") {
            resumePrefs.edit().remove(uri).apply()
            toast(getString(R.string.cw_removed))
            render()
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

    private fun nVideos(n: Int) = resources.getQuantityString(R.plurals.pl_videos, n, n)
    private fun nSongs(n: Int) = resources.getQuantityString(R.plurals.pg_songs, n, n)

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
            showEmpty(getString(R.string.pg_no_songs), false, getString(R.string.pg_no_songs_sub))
            return
        }
        val album = openAlbum
        val artist = openArtist
        val tracks = musicTracks()
        when {
            album != null -> showSongs(tracks.filter { albumOf(it) == album }, q)
            artist != null -> showSongs(tracks.filter { artistOf(it) == artist }, q)
            q.isNotEmpty() || musicTab == 0 -> showSongs(tracks, q)
            musicTab == 1 -> showGroups(tracks.groupBy { albumOf(it) }) { name ->
                openAlbum = name
                render()
            }
            else -> showGroups(tracks.groupBy { artistOf(it) }) { name ->
                openArtist = name
                render()
            }
        }
    }

    private fun showAllAudio() = settings.getBoolean("all_audio", false)

    private val junkWords = listOf("call", "record", "voice", "whatsapp audio", "ptt-", "aud-", "opus")

    /** Call recordings, voice notes, 30 sec kanna chinna clips ni songs list nunchi dachu. */
    private fun musicTracks(): List<Track> {
        if (showAllAudio()) return allTracks
        return allTracks.filter { t ->
            val title = t.title.lowercase()
            val album = t.album.lowercase()
            val phoneLike = title.trimStart('+').take(6).all { it.isDigit() }
            t.durationMs >= 30_000L && !phoneLike &&
                junkWords.none { w -> title.contains(w) || album.contains(w) }
        }
    }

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
        val list = if (q.isEmpty()) source else source.filter { songMatches(it, q) }
        if (list.isEmpty()) {
            subTitle.text = ""
            if (q.isNotEmpty()) showEmpty(getString(R.string.command_no_matches), false)
            else showEmpty(getString(R.string.pg_no_songs), false, getString(R.string.pg_no_songs_sub))
            return
        }
        hideEmpty()
        subTitle.visibility = View.GONE
        val parts = ArrayList<RecyclerView.Adapter<out RecyclerView.ViewHolder>>()
        if (q.isEmpty()) parts += VideoPages.playAll(
            nSongs(list.size) + " · " + Neo.length(this, list.sumOf { it.durationMs }), { Neo.violet(it) },
            play = { playSongs(list, 0) }, shuffle = { playSongs(list.shuffled(), 0) })
        else parts += VideoPages.count(nSongs(list.size))
        parts += songRows(list, VideoSearchFilters.terms(q))
        recycler.adapter = androidx.recyclerview.widget.ConcatAdapter(parts)
    }

    private fun playSongs(l: List<Track>, i: Int) = launchPlayer(
        l.map { it.uri.toString() }, l.map { it.title }, i,
        audio = true, artists = l.map { it.artist }, durations = l.map { it.durationMs },
    )

    private fun songRows(list: List<Track>, words: List<String>): MusicPages.Songs {
        val now = PlayerHolder.peek()?.currentMediaItem?.mediaId
        return MusicPages.Songs(list.map { MusicPages.Song(it, "${artistOf(it)} · ${formatTime(it.durationMs)}", it.uri.toString() == now) }, words,
            open = { playSongs(list, it) }, more = { songMenu(list[it]) })
    }

    private fun songMenu(t: Track) {
        val items = listOf(
            Triple(R.drawable.pi_album, albumOf(t)) { closeSearch(); section(R.id.nav_music); openAlbum = albumOf(t); render() },
            Triple(R.drawable.ic_person, artistOf(t)) { closeSearch(); section(R.id.nav_music); openAlbum = null; openArtist = artistOf(t); render() },
            Triple(R.drawable.pi_share, getString(R.string.share)) {
                runCatching {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM, t.uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
                }
                Unit
            },
        )
        Afterlight.menu(this, t.title, items.map { Afterlight.Option(it.second, icon = it.first) }, artistOf(t)) { items[it].third() }
    }

    private fun section(id: Int) { if (bottomNav.selectedItemId != id) bottomNav.selectedItemId = id }

    private fun showGroups(groups: Map<String, List<Track>>, open: (String) -> Unit) {
        hideEmpty()
        subTitle.visibility = View.GONE
        recycler.adapter = MusicPages.Groups(groups.toList().sortedBy { it.first.lowercase() }.map { (name, songs) ->
            MusicPages.Group(name, nSongs(songs.size), songs.first().uri) { open(name) }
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
            subTitle.text = ""
            showEmpty(getString(R.string.pg_empty_list), false, getString(R.string.private_empty).substringAfter(". "))
            shownVideos = emptyList()
            return
        }
        showVideos(list, query.trim().lowercase())
    }

    private fun openPrivateNow() {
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

    /** The song that is loaded, as a pill above the tab bar; tap it for the song page. */
    private fun updateMusicBar() {
        val p = PlayerHolder.peek()
        val item = p?.currentMediaItem
        if (p == null || item == null || KidsMode.on(this) || PlayerHolder.miniVideo ||
            item.mediaMetadata.mediaType != androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC) {
            miniBar.visibility = View.GONE
            return
        }
        miniBar.visibility = View.VISIBLE
        val violet = Neo.violet(this)
        if (miniBar.tag != item.mediaId) {
            miniBar.tag = item.mediaId
            miniBar.background = Neo.press(this, violet, 32, UiColors.surface(this))
            miniTitle.text = item.mediaMetadata.title
            CoverArt.into(miniThumb, Uri.parse(item.mediaId), item.mediaMetadata.title?.toString().orEmpty())
            miniBar.setOnClickListener { startActivity(Intent(this, MusicActivity::class.java)) }
        }
        val length = p.duration.takeIf { it > 0 }
        miniSub.text = if (length != null) getString(R.string.pg_of, formatTime(p.currentPosition), formatTime(length))
            else item.mediaMetadata.artist ?: getString(R.string.now_playing)
        findViewById<ImageButton>(R.id.mini_play).apply {
            imageTintList = android.content.res.ColorStateList.valueOf(violet)
            setImageResource(if (p.playWhenReady) R.drawable.ic_pause else R.drawable.ic_play)
            contentDescription = getString(if (p.playWhenReady) R.string.pause else R.string.play)
            setOnClickListener { if (p.playWhenReady) p.pause() else { if (p.playbackState == androidx.media3.common.Player.STATE_ENDED) p.seekTo(0L); p.play() }; updateMusicBar() }
        }
        findViewById<ImageButton>(R.id.mini_next).apply {
            isEnabled = p.hasNextMediaItem()
            alpha = if (isEnabled) 1f else .35f
            setOnClickListener { p.seekToNextMediaItem(); updateMusicBar() }
        }
    }

    /** Keeps the song pill's time and the lit row right while a song plays. */
    private val musicTick = object : Runnable {
        override fun run() {
            if (isDestroyed) return
            if (miniBar.visibility == View.VISIBLE) {
                val before = miniBar.tag
                updateMusicBar()
                if (before != miniBar.tag && section == Section.MUSIC && !selecting) {
                    val at = recycler.layoutManager?.onSaveInstanceState()
                    render()
                    at?.let { recycler.layoutManager?.onRestoreInstanceState(it) }
                }
            }
            recycler.postDelayed(this, 1000L)
        }
    }

    // ------------------------------------------------------------ Me (settings)

    private fun renderMe() {
        hideEmpty()
        subTitle.visibility = View.GONE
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
        val themes = listOf(AppAppearance.MIDNIGHT_VIOLET, AppAppearance.PURE_BLACK, AppAppearance.PEARL_GLASS, AppAppearance.FOLLOW_PHONE)
        val month = WatchStats.months(this).firstOrNull { it == WatchStats.thisMonth() }?.let { WatchStats.month(this, it).ms } ?: 0L
        val recent = Library.recent(this, allVideos).size
        val wifi = WifiOnly.on(this)
        recycler.adapter = SettingsPage.page(
            listOf(R.string.theme_dark_short, R.string.theme_black_short, R.string.theme_light_short, R.string.theme_system_short).map { getString(it) },
            themes.indexOf(AppAppearance.current(this)).coerceAtLeast(0), { setAppearance(themes[it]) },
            listOf(
                SettingsPage.Tile(R.drawable.pi_lock, Neo.pink(this), getString(R.string.pg_private), nVideos(Privacy.all(this).size)) { unlockPrivate() },
                SettingsPage.Tile(R.drawable.pi_clock, Neo.cyan(this), getString(R.string.tab_recent), nVideos(recent)) { openLocalTab(3); recentFromSettings = true },
                SettingsPage.Tile(R.drawable.ic_popcorn, Neo.violet(this), getString(R.string.pg_month),
                    getString(R.string.pg_watched, if (month < 60_000L) Neo.length(this, 0) else Neo.length(this, month))) { openMonth() },
            ),
            listOf(
                SettingsPage.Line(R.drawable.pi_palette, Neo.yellow(this), getString(R.string.pg_looks), getString(R.string.pg_looks_sub)) { looksOpen = true; render() },
                SettingsPage.Line(R.drawable.pi_film, Neo.pink(this), getString(R.string.pb_title), getString(R.string.pb_me_sub)) { PlaybackSettingsActivity.open(this) },
                SettingsPage.Line(R.drawable.pi_globe, Neo.green(this), getString(R.string.language), langLabel) { chooseLanguage() },
                SettingsPage.Line(R.drawable.ic_wifi_arcs, Neo.cyan(this), getString(R.string.dl_wifi_only), null, wifi) { WifiOnly.set(this, !wifi); refreshAppearanceRows() },
                SettingsPage.Line(R.drawable.pi_copy, Neo.orange(this), getString(R.string.pg_space), getString(R.string.pg_space_sub)) { spaceMenu() },
                SettingsPage.Line(R.drawable.pi_save, Neo.violet(this), getString(R.string.pg_backup), getString(R.string.pg_backup_sub)) { backupMenu() },
                SettingsPage.Line(R.drawable.pi_pc, Neo.cyan(this), getString(R.string.pg_pc), null) { openNas(); nasFromSettings = true },
                SettingsPage.Line(R.drawable.pi_info, UiColors.muted(this), getString(R.string.pg_about), null) { aboutMenu(version) },
            ),
        )
    }

    /** Where Back goes from Recent and from the PC page. */
    private var recentFromSettings = false
    private var nasFromSettings = false
    private var looksOpen = false

    private fun openMonth() = MonthPage.open(this, allVideos, play = { openPlayer(listOf(it), 0) }, more = { videoMenu(it) })

    private fun spaceMenu() = Afterlight.menu(this, getString(R.string.pg_space), listOf(
        Afterlight.Option(getString(R.string.dup_title), getString(R.string.dup_row_sub), icon = R.drawable.pi_copy),
        Afterlight.Option(getString(R.string.bin_title), getString(R.string.bin_sub), icon = R.drawable.pi_bin),
        Afterlight.Option(getString(R.string.scan_videos), icon = R.drawable.pi_refresh),
    )) { when (it) { 0 -> findDuplicates(); 1 -> openRecycleBin(); else -> scanForVideos() } }

    private fun aboutMenu(version: String) = Afterlight.menu(this, getString(R.string.about), listOf(
        Afterlight.Option(getString(R.string.privacy_policy_title), icon = R.drawable.pi_lock),
        Afterlight.Option(getString(R.string.pg_licences), icon = R.drawable.pi_info),
        Afterlight.Option(getString(R.string.crash_report_title), icon = R.drawable.pi_flag),
    ), getString(R.string.version, version)) { when (it) { 0 -> showPrivacyPolicy(); 1 -> Legal.showLicences(this); else -> showCrashReport() } }

    private fun renderLooks() {
        hideEmpty()
        subTitle.visibility = View.GONE
        val now = AccentColour.current
        val colours = (listOfNotNull(AccentColour.wallpaper(this)?.let { getString(R.string.accent_wallpaper) to it }) +
            AccentColour.presets.mapIndexed { k, c -> getString(presetNames[k]) to c }).map { (name, c) ->
            LooksPage.Colour(name, c.swatch, c.key == now.key) { useAppColour(c) }
        }.sortedByDescending { it.on && now.key == AccentColour.WALLPAPER }
        val density = resources.displayMetrics.density
        val fill = UiColors.background(this)
        val back = currentBackdrop()
        val hasPhoto = WallpaperPhoto.exists(this)
        val pack = IconPack.current(this)
        val mips = mapOf(IconPack.CLASSIC to R.mipmap.ic_launcher, IconPack.DARK to R.mipmap.ic_launcher_dark, IconPack.GOLD to R.mipmap.ic_launcher_gold)
        val look = TorrentLook.current(this)
        val blocks = listOfNotNull(
            LooksPage.Block(getString(R.string.pg_dl_page), TorrentLook.entries.map { l ->
                LooksPage.Tile(getString(l.label), l == look, l.icon, l.accent(this)) {
                    settings.edit().putString(TorrentLook.PREF, l.id).apply(); refreshAppearanceRows()
                }
            }).takeIf { RemoteSwitches.torrent() },
            LooksPage.Block(getString(R.string.pg_background), AppBackdrop.entries.filter { it != AppBackdrop.PHOTO }.map { b ->
                LooksPage.Tile(getString(b.label), b == back, art = if (b == AppBackdrop.PLAIN) android.graphics.drawable.ColorDrawable(UiColors.surface2(this)) else WallpaperDrawable(fill, b, density * .6f, null)) { useBackdrop(b) }
            } + LooksPage.Tile(getString(R.string.pg_your_photo), back == AppBackdrop.PHOTO, R.drawable.pi_cam, Neo.cyan(this),
                wallpaperBitmap?.takeIf { back == AppBackdrop.PHOTO }?.let { android.graphics.drawable.BitmapDrawable(resources, it).apply { gravity = android.view.Gravity.FILL } }) {
                if (hasPhoto) chooseWallpaper() else pickWallpaper()
            }),
            LooksPage.Block(getString(R.string.launcher_icon), IconPack.entries.map { k ->
                LooksPage.Tile(getString(k.label), k == pack, art = ContextCompat.getDrawable(this, mips.getValue(k))) {
                    if (k != IconPack.current(this)) { IconPack.use(this, k); toast(getString(R.string.launcher_icon_done)); refreshAppearanceRows() }
                }
            }),
        )
        recycler.adapter = LooksPage.page(colours, blocks, listOf(
            SettingsPage.Line(R.drawable.pi_gift, Neo.pink(this), getString(R.string.festival_looks), null, Festival.enabled(this)) {
                settings.edit().putBoolean(Festival.PREF, !Festival.enabled(this)).apply(); refreshAppearanceRows()
            },
            SettingsPage.Line(R.drawable.pi_palette, UiColors.accent(this), getString(R.string.pg_more_colours), appColourLabel()) { chooseCustomShade() },
            SettingsPage.Line(R.drawable.pi_star, Neo.violet(this), getString(R.string.app_icon_colour), getString(currentIconColour().label)) { chooseIconColour() },
            SettingsPage.Line(R.drawable.pi_tune, Neo.cyan(this), getString(R.string.dock_colour_title), getString(dockAccent().label)) { chooseDockAccent() },
        ))
    }

    private fun useBackdrop(choice: AppBackdrop) {
        settings.edit().putString(AppBackdrop.PREF, choice.key).apply()
        if (choice == AppBackdrop.PHOTO && wallpaperBitmap == null) restoreWallpaper()
        refreshWallpaper()
        refreshAppearanceRows()
    }

    private fun pickWallpaper() = try {
        wallpaperLauncher.launch("image/*")
    } catch (_: android.content.ActivityNotFoundException) {
        toast(getString(R.string.backdrop_photo_error))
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
        tab = i
        bottomNav.selectedItemId = R.id.nav_local
        render()
    }

    /** Which chip is lit: Home, Folders, Playlists or All. */
    private fun localChip() = when {
        foldersOpen -> 1
        tab == 2 -> 2
        tab == 1 -> 3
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

    private val pickTorrent = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) downloads().addTorrentUri(uri)
    }
    private var downloadsPage: DownloadsPage? = null

    /** The Downloads tab lies over the list, under the floating bar. */
    private fun downloads(): DownloadsPage = downloadsPage ?: DownloadsPage(this,
        pickFile = { runCatching { pickTorrent.launch(DownloaderActivity.TORRENT_TYPES) } },
        play = { uri, name -> launchPlayer(listOf(uri.toString()), listOf(name), 0, audio = isAudioName(name)) },
    ).also { page ->
        downloadsPage = page
        page.popcornKey = keptPopcorn
        keptPopcorn = null
        page.view.setPadding(0, 0, 0, recycler.paddingBottom)
        val host = recycler.parent as ViewGroup
        host.addView(page.view, host.indexOfChild(recycler) + 1, ViewGroup.LayoutParams(-1, -1))
    }

    private var keptPopcorn: String? = null

    private fun renderNetwork() {
        val server = openServer
        if (server == null && nasOpen) { renderNas(null); return }
        if (server == null) {
            hideEmpty()
            subTitle.visibility = View.GONE
            header.visibility = View.GONE
            recycler.visibility = View.GONE
            downloads().show()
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
        if (retainAppearanceMenu) outState.apply {
            putBoolean("nexplay_restore_appearance_menu", true)
            putBoolean("looks_open", looksOpen)
        }
        outState.putString(DownloaderActivity.STATE_POPCORN, downloadsPage?.popcornKey)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdown()
        netIo.shutdown()
    }
}
