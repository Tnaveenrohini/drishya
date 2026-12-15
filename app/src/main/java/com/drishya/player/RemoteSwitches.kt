package com.drishya.player

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings

/**
 * Switches you change from the Firebase website (Remote Config), no app update needed:
 *   torrent_enabled          true   Torrents in Downloads / Downloader
 *   link_downloader_enabled  true   Video links in Downloads / Downloader
 *   social_downloads_enabled false  Instagram / Facebook / X / Threads links (via WaveRise); off for Play safety
 *   ads_enabled              false  For later, when ads are added
 *   min_version_code         0      Older versions are asked to update
 *   force_update             false  …and cannot skip it
 *   notice_text              ""     A one-time message on Home (shown once per new text)
 * Also turns on Crashlytics crash reports and App Check with Play Integrity.
 * Without google-services.json (BuildConfig.HAS_FIREBASE false) every switch keeps its default.
 */
object RemoteSwitches {
    private val defaults: Map<String, Any> = mapOf(
        "torrent_enabled" to true,
        "link_downloader_enabled" to true,
        "social_downloads_enabled" to false,
        "ads_enabled" to false,
        "min_version_code" to 0L,
        "force_update" to false,
        "notice_text" to "",
    )

    private var ready = false
    private fun rc(): FirebaseRemoteConfig? = if (ready) runCatching { FirebaseRemoteConfig.getInstance() }.getOrNull() else null

    fun init(app: Application) {
        if (!BuildConfig.HAS_FIREBASE) return
        runCatching {
            if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app) ?: return
            // Play Integrity: Firebase answers only a real copy of Filmi Play installed from Play.
            if (!BuildConfig.DEBUG) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
            }
            FirebaseCrashlytics.getInstance().apply {
                isCrashlyticsCollectionEnabled = !BuildConfig.DEBUG
                setCustomKey("installer", installer(app))
                setCustomKey("abi", Build.SUPPORTED_ABIS.firstOrNull().orEmpty())
            }
            FirebaseRemoteConfig.getInstance().apply {
                setConfigSettingsAsync(FirebaseRemoteConfigSettings.Builder()
                    .setMinimumFetchIntervalInSeconds(if (BuildConfig.DEBUG) 60 else 3600).build())
                setDefaultsAsync(defaults)
                fetchAndActivate()
            }
            ready = true
        }
    }

    /** Who installed this copy: "com.android.vending" is the Play Store; anything else is a side-loaded copy. */
    fun installer(c: Context): String = runCatching {
        if (Build.VERSION.SDK_INT >= 30) c.packageManager.getInstallSourceInfo(c.packageName).installingPackageName
        else @Suppress("DEPRECATION") c.packageManager.getInstallerPackageName(c.packageName)
    }.getOrNull() ?: "unknown"

    fun torrent() = rc()?.getBoolean("torrent_enabled") ?: true
    fun linkDownloader() = rc()?.getBoolean("link_downloader_enabled") ?: true
    fun socialDownloads() = rc()?.getBoolean("social_downloads_enabled") ?: false
    fun ads() = rc()?.getBoolean("ads_enabled") ?: false

    /** Log a handled problem to Crashlytics (no-op without Firebase). */
    fun report(t: Throwable) {
        if (ready) runCatching { FirebaseCrashlytics.getInstance().recordException(t) }
    }

    /** Update request and the one-time notice; call from the main screen. */
    fun checkOnHome(a: Activity) {
        val r = rc() ?: return
        val min = r.getLong("min_version_code")
        val mine = runCatching {
            val info = a.packageManager.getPackageInfo(a.packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        }.getOrDefault(Long.MAX_VALUE)
        if (min > 0 && mine < min) {
            val force = r.getBoolean("force_update")
            Afterlight.menu(a, a.getString(R.string.rc_update_title), listOf(
                Afterlight.Option(a.getString(R.string.rc_update_now), a.getString(R.string.rc_update_sub), icon = R.drawable.ic_down_small),
            ) + if (force) emptyList() else listOf(Afterlight.Option(a.getString(R.string.rc_later)))) { i ->
                if (i == 0) runCatching {
                    a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${a.packageName}")))
                }.onFailure {
                    a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${a.packageName}")))
                }
                if (force) a.finish()
            }
            return
        }
        val notice = r.getString("notice_text").trim()
        val prefs = a.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE)
        if (notice.isNotEmpty() && prefs.getString("rc_notice_seen", "") != notice) {
            prefs.edit().putString("rc_notice_seen", notice).apply()
            Afterlight.menu(a, a.getString(R.string.app_name), listOf(Afterlight.Option(a.getString(R.string.close))), subtitle = notice) {}
        }
    }
}
