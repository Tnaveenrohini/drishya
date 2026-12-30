package com.drishya.player

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

/** The Downloads page on its own: for shares, magnet links, torrent files, widgets and notifications. */
class DownloaderActivity : AppCompatActivity() {

    companion object {
        /** From the Paste-a-link widget: read the clipboard once the window has focus (Android allows it only then). */
        const val EXTRA_PASTE = "paste"
        const val STATE_POPCORN = "popcorn"
        val TORRENT_TYPES = arrayOf("application/x-bittorrent", "application/octet-stream")
    }

    private lateinit var page: DownloadsPage
    private var pastePending = false

    private val pickTorrent = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) page.addTorrentUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppAppearance.applyPalette(this)
        super.onCreate(savedInstanceState)
        // Remote Config can switch either kind off without an app update.
        if (!RemoteSwitches.linkDownloader() && !RemoteSwitches.torrent()) {
            Toast.makeText(this, R.string.rc_dl_off, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        page = DownloadsPage(this, pickFile = { runCatching { pickTorrent.launch(TORRENT_TYPES) } }, play = ::play, back = ::leave)
        val root = FrameLayout(this).apply {
            setBackgroundColor(UiColors.background(this@DownloaderActivity))
            addView(page.view, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)
        UiKit.fitSystemBars(root)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        page.popcornKey = savedInstanceState?.getString(STATE_POPCORN)
        page.show()
        if (savedInstanceState == null) take(intent)
    }

    /** Opened from a notification or a share, this page is alone in its task: go to the app, not out of it. */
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
        take(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pastePending) { pastePending = false; page.pasteFromClipboard() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::page.isInitialized) outState.putString(STATE_POPCORN, page.popcornKey)
    }

    /** What another app, a widget or a notification asked for. */
    private fun take(i: Intent?) {
        if (i == null || !::page.isInitialized) return
        if (i.getBooleanExtra(EXTRA_PASTE, false)) {
            i.removeExtra(EXTRA_PASTE)
            pastePending = true
            if (hasWindowFocus()) { pastePending = false; page.pasteFromClipboard() }
            return
        }
        i.getStringExtra(TorrentEngine.EXTRA_PLAY_HASH)?.let {
            i.removeExtra(TorrentEngine.EXTRA_PLAY_HASH)
            page.playFromNotif(it)
            return
        }
        if (i.action == Intent.ACTION_VIEW) {
            val data = i.data ?: return
            if (!torrents()) return
            if (data.scheme == "magnet") page.addMagnet(data.toString()) else page.addTorrentUri(data)
            return
        }
        if (i.action != Intent.ACTION_SEND) return
        if (i.type == "application/x-bittorrent") {
            @Suppress("DEPRECATION")
            val file = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
            if (torrents()) page.addTorrentUri(file)
            return
        }
        i.getStringExtra(Intent.EXTRA_TEXT)?.let { page.take(it) }
    }

    private fun torrents() = RemoteSwitches.torrent().also {
        if (!it) Toast.makeText(this, R.string.rc_dl_off, Toast.LENGTH_LONG).show()
    }

    private fun play(uri: Uri, name: String) {
        runCatching {
            startActivity(Intent(this, if (isAudioName(name)) MusicActivity::class.java else PlayerActivity::class.java)
                .putStringArrayListExtra(PlayerActivity.EXTRA_URIS, arrayListOf(uri.toString()))
                .putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, arrayListOf(name))
                .putExtra(PlayerActivity.EXTRA_AUDIO, isAudioName(name)))
        }
    }
}
