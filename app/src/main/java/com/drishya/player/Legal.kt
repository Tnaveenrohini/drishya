package com.drishya.player

import android.content.Context
import android.text.method.LinkMovementMethod
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Play Store safety: before the first torrent or social-media download the user must agree to use them
 * only for files they have the right to download. Shown once, in English (on purpose: legal text).
 */
internal object Legal {
    const val TORRENT = "torrent"
    const val SOCIAL = "social"

    private fun prefs(c: Context) = c.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE)

    fun agreed(c: Context, kind: String) = prefs(c).getBoolean("legal_ok_$kind", false)

    /** Runs [onOk] right away if already agreed; otherwise asks first. */
    fun agree(a: AppCompatActivity, kind: String, onOk: () -> Unit) {
        if (agreed(a, kind)) { onOk(); return }
        val (title, body) = when (kind) {
            TORRENT -> "Use torrents legally" to
                "Filmi Play includes a torrent client. It does not provide, host, search for or link to any content.\n\n" +
                "Only download or share files you have the right to: your own files, or content that is free to share " +
                "(for example open-source software, public-domain or Creative Commons videos).\n\n" +
                "Downloading or sharing copyrighted movies, shows, music or software without the owner's permission is " +
                "illegal in India (Copyright Act, 1957) and in most countries, and can lead to fines or jail.\n\n" +
                "You are responsible for what you download and share."
            else -> "Download only what you may" to
                "Only save videos that you made yourself, or that the owner has allowed you to download.\n\n" +
                "Respect the creator's rights and the rules of the site the video is on (Instagram, Facebook, X, Threads). " +
                "Do not re-upload or share other people's videos without their permission.\n\n" +
                "You are responsible for what you download."
        }
        MaterialAlertDialogBuilder(a)
            .setTitle(title)
            .setMessage(body)
            .setCancelable(false)
            .setPositiveButton("I agree") { _, _ ->
                prefs(a).edit().putBoolean("legal_ok_$kind", true).apply()
                onOk()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private val LICENCES = listOf(
        "AndroidX, Media3 (ExoPlayer), Material Components" to "Apache License 2.0",
        "FFmpeg decoder (Jellyfin Media3 FFmpeg build)" to "GNU LGPL 2.1 or later — source: ffmpeg.org, github.com/jellyfin/jellyfin-androidx-media",
        "libtorrent (Arvid Norberg) via libtorrent4j" to "BSD 3-Clause / MIT",
        "smbj (SMB client)" to "Apache License 2.0",
        "Bouncy Castle" to "MIT License",
        "Glide" to "BSD, MIT and Apache License 2.0",
        "whisper.cpp (AI subtitles)" to "MIT License",
        "Google ML Kit, Firebase, Play services, Cast" to "Google APIs Terms of Service",
        "Inter, Space Grotesk fonts" to "SIL Open Font License 1.1",
    )

    fun showLicences(a: AppCompatActivity) {
        val pad = (20 * a.resources.displayMetrics.density).toInt()
        val text = TextView(a).apply {
            text = LICENCES.joinToString("\n\n") { (name, lic) -> "$name\n$lic" } +
                "\n\nFull licence texts: apache.org/licenses, gnu.org/licenses/lgpl-2.1, opensource.org/licenses/MIT, openfontlicense.org"
            setTextColor(UiColors.text(a))
            textSize = 13f
            setPadding(pad, pad / 2, pad, 0)
            movementMethod = LinkMovementMethod.getInstance()
        }
        MaterialAlertDialogBuilder(a)
            .setTitle("Open-source licences")
            .setView(ScrollView(a).apply { addView(text) })
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
