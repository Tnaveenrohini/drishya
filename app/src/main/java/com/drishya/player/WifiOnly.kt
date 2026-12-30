package com.drishya.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

/** "Wi-Fi only": no download uses a metered connection (mobile data, most hotspots). */
object WifiOnly {
    const val PREF = "dl_wifi_only"
    private val watchers = CopyOnWriteArraySet<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val fire = Runnable { watchers.forEach { it() } }
    private var registered = false

    private fun prefs(c: Context) = c.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE)
    private fun cm(c: Context) = c.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun on(c: Context) = prefs(c).getBoolean(PREF, false)

    fun set(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(PREF, on).apply()
        main.post(fire)
    }

    /** Asks the download services to look at their queues again. */
    fun nudge() { main.post(fire) }

    /** True while downloads have to wait. */
    fun blocked(c: Context) = on(c) && try { cm(c).isActiveNetworkMetered } catch (_: RuntimeException) { false }

    /** [w] runs on the main thread whenever the network or the setting changes. */
    @Synchronized
    fun watch(c: Context, w: () -> Unit) {
        watchers += w
        if (registered) return
        registered = try {
            cm(c).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = later()
                override fun onLost(network: Network) = later()
            })
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    fun unwatch(w: () -> Unit) { watchers -= w }

    /** The system reports the old network for a moment while it switches. */
    private fun later() {
        main.removeCallbacks(fire)
        main.postDelayed(fire, 400)
    }
}
