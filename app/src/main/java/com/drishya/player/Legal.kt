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
            TORRENT -> "Use Torrents Legally" to
                "Filmi Play Includes A Torrent Client. It Does Not Provide, Host, Search For Or Link To Any Content.\n\n" +
                "Only Download Or Share Files You Have The Right To: Your Own Files, Or Content That Is Free To Share " +
                "(For Example Open-Source Software, Public-Domain Or Creative Commons Videos).\n\n" +
                "Downloading Or Sharing Copyrighted Movies, Shows, Music Or Software Without The Owner's Permission Is " +
                "Illegal In India (Copyright Act, 1957) And In Most Countries, And Can Lead To Fines Or Jail.\n\n" +
                "You Are Responsible For What You Download And Share."
            else -> "Download Only What You May" to
                "Only Save Videos That You Made Yourself, Or That The Owner Has Allowed You To Download.\n\n" +
                "Respect The Creator's Rights And The Rules Of The Site The Video Is On (Instagram, Facebook, X, Threads). " +
                "Do Not Re-Upload Or Share Other People's Videos Without Their Permission.\n\n" +
                "You Are Responsible For What You Download."
        }
        MaterialAlertDialogBuilder(a)
            .setTitle(title)
            .setMessage(body)
            .setCancelable(false)
            .setPositiveButton("I Agree") { _, _ ->
                prefs(a).edit().putBoolean("legal_ok_$kind", true).apply()
                onOk()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private val LICENCES = listOf(
        "AndroidX, Media3 (ExoPlayer), Material Components" to "Apache License 2.0",
        "FFmpeg Decoder (Jellyfin Media3 FFmpeg Build)" to "GNU LGPL 2.1 Or Later — Source: ffmpeg.org, github.com/jellyfin/jellyfin-androidx-media",
        "libtorrent (Arvid Norberg) via libtorrent4j" to "BSD 3-Clause / MIT",
        "smbj (SMB Client)" to "Apache License 2.0",
        "Bouncy Castle" to "MIT License",
        "Glide" to "BSD, MIT And Apache License 2.0",
        "whisper.cpp (AI Subtitles)" to "MIT License",
        "Google ML Kit, Firebase, Play Services, Cast" to "Google APIs Terms of Service",
        "Inter, Space Grotesk Fonts" to "SIL Open Font License 1.1",
    )

    fun showLicences(a: AppCompatActivity) {
        val pad = (20 * a.resources.displayMetrics.density).toInt()
        val text = TextView(a).apply {
            text = LICENCES.joinToString("\n\n") { (name, lic) -> "$name\n$lic" } +
                "\n\nFull Licence Texts: apache.org/licenses, gnu.org/licenses/lgpl-2.1, opensource.org/licenses/MIT, openfontlicense.org"
            setTextColor(UiColors.text(a))
            textSize = 13f
            setPadding(pad, pad / 2, pad, 0)
            movementMethod = LinkMovementMethod.getInstance()
        }
        MaterialAlertDialogBuilder(a)
            .setTitle("Open-Source Licences")
            .setView(ScrollView(a).apply { addView(text) })
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
