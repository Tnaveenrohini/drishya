package com.drishya.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.Closeable
import java.net.Inet4Address

/** QR/manual sender UI for the existing Wi-Fi Transfer Activity. The receiving phone needs no app. */
internal class LocalVideoShareUi(
    private val activity: AppCompatActivity,
    private val uri: Uri,
    private val name: String,
    private val length: Long,
) : Closeable {
    private var server: LocalVideoShareServer? = null
    private var starting = false
    private var generation = 0
    private val status = label(14f)
    private val address = label(14f).apply {
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
        textDirection = View.TEXT_DIRECTION_LTR
        visibility = View.GONE
    }
    private val qr = ImageView(activity).apply {
        contentDescription = activity.getString(R.string.wifi_send_qr)
        setBackgroundColor(Color.WHITE)
        scaleType = ImageView.ScaleType.FIT_CENTER
        visibility = View.GONE
    }
    private val start = Button(activity).apply {
        setText(R.string.wifi_send_start)
        setOnClickListener { startShare() }
    }
    private val stop = Button(activity).apply {
        setText(R.string.wifi_send_stop)
        setOnClickListener { close() }
        visibility = View.GONE
    }

    fun show() {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(16), dp(22), dp(24))
            addView(Button(activity).apply {
                setText(R.string.back)
                setOnClickListener { activity.finish() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
            addView(label(24f).apply {
                setText(R.string.wifi_send_title)
                setTypeface(null, Typeface.BOLD)
            })
            addView(label(16f).apply {
                text = name
                setTypeface(null, Typeface.BOLD)
            })
            addView(label(14f).apply { setText(R.string.wifi_send_disclosure) })
            addView(start)
            addView(qr, LinearLayout.LayoutParams(dp(208), dp(208)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(10)
            })
            addView(address)
            addView(status)
            addView(stop)
        }
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            addView(body)
        }
        activity.setContentView(scroll)
        UiKit.fitSystemBars(scroll)
    }

    private fun startShare() {
        if (server != null || starting) return
        val (ip, prefix) = findPrivateWifi() ?: run {
            status.setText(R.string.wifi_send_need_private_wifi)
            return
        }
        val current = ++generation
        starting = true
        start.visibility = View.GONE
        stop.visibility = View.VISIBLE
        status.setText(R.string.wifi_send_preparing)
        Thread({
            var pending: LocalVideoShareServer? = null
            try {
                val actualLength = activity.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
                    it.declaredLength.takeIf { n -> n >= 0 } ?: length
                } ?: throw java.io.FileNotFoundException()
                val share = LocalVideoShareServer(
                    ip, prefix, name, actualLength, TEN_MINUTES_MS,
                    { activity.contentResolver.openInputStream(uri) },
                    {
                        activity.runOnUiThread {
                            if (current == generation) endShare(R.string.wifi_send_expired)
                        }
                    },
                )
                pending = share
                val url = share.url()
                val pixels = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 512, 512)
                val colors = IntArray(512 * 512) { i -> if (pixels[i % 512, i / 512]) Color.BLACK else Color.WHITE }
                val bitmap = Bitmap.createBitmap(colors, 512, 512, Bitmap.Config.ARGB_8888)
                activity.runOnUiThread {
                    if (current != generation) {
                        share.close()
                        return@runOnUiThread
                    }
                    starting = false
                    server = share
                    qr.setImageBitmap(bitmap)
                    qr.visibility = View.VISIBLE
                    address.text = url
                    address.visibility = View.VISIBLE
                    status.setText(R.string.wifi_send_active)
                }
            } catch (_: Exception) {
                pending?.close()
                activity.runOnUiThread {
                    if (current == generation) endShare(R.string.wifi_failed)
                }
            }
        }, "NexPlay-prepare-share").start()
    }

    @Suppress("DEPRECATION")
    private fun findPrivateWifi(): Pair<Inet4Address, Int>? {
        val cm = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        return try {
            cm.allNetworks.asSequence().mapNotNull { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@mapNotNull null
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
                cm.getLinkProperties(network)?.linkAddresses?.firstNotNullOfOrNull { link ->
                    val ip = link.address as? Inet4Address ?: return@firstNotNullOfOrNull null
                    if (ip.isSiteLocalAddress && link.prefixLength in 8..30) ip to link.prefixLength else null
                }
            }.firstOrNull()
        } catch (_: SecurityException) {
            null
        }
    }

    private fun label(size: Float) = TextView(activity).apply {
        textSize = size
        setTextColor(UiColors.text(activity))
        setPadding(0, dp(8), 0, dp(8))
    }

    private fun dp(value: Int) = (activity.resources.displayMetrics.density * value + .5f).toInt()

    private fun endShare(message: Int) {
        generation++
        starting = false
        server?.close()
        server = null
        qr.setImageDrawable(null)
        qr.visibility = View.GONE
        address.text = null
        address.visibility = View.GONE
        stop.visibility = View.GONE
        start.visibility = View.VISIBLE
        status.setText(message)
    }

    override fun close() {
        if (server != null || starting) endShare(R.string.wifi_send_stopped)
    }

    private companion object {
        const val TEN_MINUTES_MS = 10 * 60 * 1000L
    }
}
