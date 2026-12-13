package com.drishya.player

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

/**
 * Wi-Fi transfer: a tiny web server on the phone. The computer opens http://<phone-ip>:<port>
 * in a browser and drops files; each file is sent as the raw body of POST /upload?name=…
 * and saved to Movies/NexPlay (videos), Music/NexPlay (songs) or Download/NexPlay.
 */
class WifiServer(private val ctx: Context, private val onSaved: (String) -> Unit) {
    private var socket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    @Volatile
    private var running = false

    /** 4-digit code a sender must give; in the QR already, typed by hand otherwise. */
    val code: String = String.format(java.util.Locale.US, "%04d", java.security.SecureRandom().nextInt(10000))

    /** Wrong codes so far; after 10 the server takes no more uploads until it is restarted. */
    private val misses = java.util.concurrent.atomic.AtomicInteger()

    private fun codeOk(path: String): Boolean {
        if (misses.get() >= 10) return false
        val given = path.substringAfter("?", "").split('&').firstOrNull { it.startsWith("k=") }?.substringAfter("k=").orEmpty()
        val ok = java.security.MessageDigest.isEqual(given.toByteArray(), code.toByteArray())
        if (!ok) misses.incrementAndGet()
        return ok
    }

    /** Starts listening; returns the port, or -1. */
    fun start(): Int {
        for (port in 8080..8090) {
            try {
                socket = ServerSocket(port)
                break
            } catch (_: Exception) {
            }
        }
        val s = socket ?: return -1
        running = true
        pool.execute {
            while (running) {
                val c = try {
                    s.accept()
                } catch (_: Exception) {
                    break
                }
                pool.execute { handle(c) }
            }
        }
        return s.localPort
    }

    fun stop() {
        running = false
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        pool.shutdownNow()
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 8192) return null
        }
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val status = when (code) {
            200 -> "OK"
            403 -> "Forbidden"
            404 -> "Not Found"
            411 -> "Length Required"
            else -> "Error"
        }
        out.write(
            ("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
                "Connection: close\r\nCache-Control: no-store\r\n\r\n").toByteArray()
        )
        out.write(body)
        out.flush()
    }

    private fun handle(c: Socket) {
        try {
            c.use { sock ->
                val input = BufferedInputStream(sock.getInputStream(), 64 * 1024)
                val out = sock.getOutputStream()
                val req = readLine(input) ?: return
                val headers = HashMap<String, String>()
                while (true) {
                    val l = readLine(input) ?: break
                    if (l.isEmpty()) break
                    val i = l.indexOf(':')
                    if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
                }
                val parts = req.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val path = parts[1]
                when {
                    method == "GET" && (path == "/" || path.startsWith("/?") || path.startsWith("/index")) ->
                        respond(out, 200, "text/html; charset=utf-8", PAGE.toByteArray())
                    method == "POST" && path.startsWith("/upload") && !codeOk(path) ->
                        respond(out, 403, "application/json", "{\"ok\":false,\"code\":true}".toByteArray())
                    method == "POST" && path.startsWith("/upload") -> {
                        val len = headers["content-length"]?.toLongOrNull()
                        if (len == null || len < 0) {
                            respond(out, 411, "text/plain", "length".toByteArray())
                            return
                        }
                        val raw = path.substringAfter("name=", "").substringBefore('&')
                        val name = clean(URLDecoder.decode(raw, "UTF-8"))
                        val ok = save(name, input, len)
                        respond(out, if (ok) 200 else 500, "application/json", "{\"ok\":$ok}".toByteArray())
                        if (ok) onSaved(name)
                    }
                    else -> respond(out, 404, "text/plain", "not found".toByteArray())
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun clean(n: String): String {
        val s = n.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), "_").trim()
        return s.ifBlank { "file_" + System.currentTimeMillis() }.take(150)
    }

    private fun copy(input: InputStream, out: OutputStream, len: Long): Boolean {
        val buf = ByteArray(256 * 1024)
        var left = len
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) return false
            out.write(buf, 0, n)
            left -= n
        }
        out.flush()
        return true
    }

    private fun save(name: String, input: InputStream, len: Long): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val video = mime.startsWith("video/") || ext in listOf("mkv", "ts", "m2ts", "webm", "flv", "avi", "mov", "3gp")
        val audio = !video && (mime.startsWith("audio/") || ext in listOf("flac", "opus", "m4a"))
        if (Build.VERSION.SDK_INT >= 29) {
            val (collection, dir) = when {
                video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
                audio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
                else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, if (video && !mime.startsWith("video/")) "video/*" else mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/NexPlay")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val uri: Uri = (try {
                r.insert(collection, values)
            } catch (_: Exception) {
                null
            }) ?: return false
            val ok = try {
                r.openOutputStream(uri)?.use { copy(input, it, len) } ?: false
            } catch (_: Exception) {
                false
            }
            if (!ok) {
                try {
                    r.delete(uri, null, null)
                } catch (_: Exception) {
                }
                return false
            }
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return true
        }
        // Android 8–9: public folder if allowed, else the app's own folder
        val type = when {
            video -> Environment.DIRECTORY_MOVIES
            audio -> Environment.DIRECTORY_MUSIC
            else -> Environment.DIRECTORY_DOWNLOADS
        }
        @Suppress("DEPRECATION")
        var dir = File(Environment.getExternalStoragePublicDirectory(type), "NexPlay")
        if (!dir.exists() && !dir.mkdirs()) dir = File(ctx.getExternalFilesDir(type), "NexPlay").apply { mkdirs() }
        val f = File(dir, name)
        val ok = try {
            f.outputStream().use { copy(input, it, len) }
        } catch (_: Exception) {
            false
        }
        if (!ok) {
            f.delete()
            return false
        }
        MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), null, null)
        return true
    }

    companion object {
        /** Wi-Fi address of the phone (IPv4), or null when not on Wi-Fi. */
        fun localIp(): String? {
            return try {
                val all = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                val sorted = all.sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("ap")) 0 else 1 }
                sorted.flatMap { it.inetAddresses.toList() }
                    .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
            } catch (_: Exception) {
                null
            }
        }

        private val PAGE = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Filmi Play Wi-Fi transfer</title>
<style>
*{box-sizing:border-box}body{margin:0;min-height:100vh;background:#F6F2FF;color:#1B1033;font-family:system-ui,Segoe UI,Roboto,Arial,sans-serif;display:flex;justify-content:center}
.wrap{width:100%;max-width:720px;padding:40px 20px}
.brand{display:flex;align-items:center;gap:12px;font-size:28px;font-weight:800}
.logo{width:44px;height:44px;border-radius:14px;background:#A3500C;display:flex;align-items:center;justify-content:center}
p{color:#5D4F7A;line-height:1.5}
#drop{margin-top:24px;border:2px dashed #E8B866;border-radius:28px;background:#fff;padding:48px 20px;text-align:center;cursor:pointer}
#drop.on{border-color:#A3500C;background:#FBF1DE}
#drop b{display:block;font-size:20px;margin-bottom:6px}
.btn{display:inline-block;margin-top:16px;background:#A3500C;color:#fff;border:0;border-radius:22px;padding:12px 22px;font-size:15px;font-weight:700;cursor:pointer}
.item{background:#fff;border:1px solid #E0D5FA;border-radius:18px;padding:12px 14px;margin-top:10px}
.row{display:flex;justify-content:space-between;gap:12px;font-size:14px;font-weight:700}
.row span{color:#5D4F7A;font-weight:600;white-space:nowrap}
.bar{height:6px;border-radius:3px;background:#F1EBDD;margin-top:8px;overflow:hidden}.bar i{display:block;height:100%;width:0;background:#A3500C}
.done .bar i{background:#16A34A}.fail .bar i{background:#DC2626}
</style></head><body><div class="wrap">
<div class="brand"><div class="logo"><svg width="20" height="20" viewBox="0 0 24 24"><path d="M7 4v16l13-8z" fill="#fff"/></svg></div>Filmi Play</div>
<p>Drop movies, songs or any file here. They go straight to the phone over Wi-Fi. Keep the Wi-Fi transfer screen open on the phone until every file shows Done.</p>
<div id="codebox" class="item"><b>Code</b> <span style="color:#5D4F7A">· the 4 digits shown on the phone</span><br><input id="code" inputmode="numeric" maxlength="4" autocomplete="off" style="margin-top:8px;font-size:22px;letter-spacing:8px;width:140px;padding:8px 12px;border:1px solid #E0D5FA;border-radius:12px"></div>
<label id="drop"><b>Drop files here</b>or<br><span class="btn">Choose files</span><input id="pick" type="file" multiple hidden></label>
<div id="list"></div>
</div>
<script>
var queue=[],busy=false;
var given=new URLSearchParams(location.search).get('k')||'';
var cb=document.getElementById('codebox'),ci=document.getElementById('code');
if(/^[0-9]{4}$/.test(given)){ci.value=given;cb.style.display='none'}
function size(n){var u=['B','KB','MB','GB'],i=0;while(n>=1024&&i<3){n/=1024;i++}return n.toFixed(i?1:0)+' '+u[i]}
function add(files){for(var k=0;k<files.length;k++){var f=files[k];var el=document.createElement('div');el.className='item';
el.innerHTML='<div class="row"><div></div><span>Waiting</span></div><div class="bar"><i></i></div>';
el.querySelector('.row div').textContent=f.name+'  ('+size(f.size)+')';document.getElementById('list').appendChild(el);queue.push({f:f,el:el})}next()}
function next(){if(busy||!queue.length)return;busy=true;var j=queue.shift(),x=new XMLHttpRequest();
var st=j.el.querySelector('.row span'),bar=j.el.querySelector('.bar i');
x.open('POST','/upload?k='+encodeURIComponent(ci.value)+'&name='+encodeURIComponent(j.f.name));
x.upload.onprogress=function(e){if(e.lengthComputable){var p=Math.round(e.loaded*100/e.total);bar.style.width=p+'%';st.textContent=p+'%'}};
x.onload=function(){var ok=x.status==200;j.el.className='item '+(ok?'done':'fail');bar.style.width='100%';st.textContent=ok?'Done':(x.status==403?'Wrong code':'Failed');if(x.status==403){cb.style.display='';ci.focus()}busy=false;next()};
x.onerror=function(){j.el.className='item fail';st.textContent='Failed';busy=false;next()};
x.send(j.f)}
var d=document.getElementById('drop');
document.getElementById('pick').onchange=function(e){add(e.target.files);e.target.value=''};
d.ondragover=function(e){e.preventDefault();d.className='on'};d.ondragleave=function(){d.className=''};
d.ondrop=function(e){e.preventDefault();d.className='';add(e.dataTransfer.files)};
</script></body></html>"""
    }
}

/** The phone side: shows the address to open, keeps the screen on, lists what arrived. */
/** Design: "Wi-Fi transfer" artboard. Send one video by QR, or receive files from any browser. */
class WifiTransferActivity : AppCompatActivity() {
    private var server: WifiServer? = null
    private var share: LocalVideoShareServer? = null
    private var shareGen = 0
    private var tab = 1
    private var sendUri: Uri? = null
    private var sendName = ""
    private var sendLength = -1L
    private var shareEnds = 0L
    private val receivedNames = ArrayList<String>()
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())

    private lateinit var tabs: LinearLayout
    private lateinit var qr: android.widget.ImageView
    private lateinit var qrTitle: TextView
    private lateinit var qrHint: TextView
    private lateinit var address: TextView
    private lateinit var below: LinearLayout
    private lateinit var stopBtn: TextView

    private val pickVideo = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            sendUri = uri
            sendName = queryName(uri) ?: getString(R.string.title_videos)
            sendLength = runCatching { contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
            showTab(0)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        AppAppearance.applyPalette(this)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        intent.getStringExtra(EXTRA_SEND_URI)?.let(Uri::parse)?.let { uri ->
            if (uri.scheme == "content" && uri.authority == "media") {
                sendUri = uri
                sendName = intent.getStringExtra(EXTRA_SEND_NAME) ?: getString(R.string.title_videos)
                sendLength = intent.getLongExtra(EXTRA_SEND_LENGTH, -1L)
                tab = 0
            }
        }
        build()
        showTab(tab)
    }

    private fun build() {
        val text = 0xFFF6F1E7.toInt(); val muted = 0xFFABA5B5.toInt()
        val root = android.widget.FrameLayout(this).apply { setBackgroundColor(0xFF0E0D12.toInt()) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(14), dp(8), dp(6)) }
        header.addView(android.widget.ImageButton(this).apply {
            setImageResource(R.drawable.ic_back); imageTintList = android.content.res.ColorStateList.valueOf(text)
            background = null; contentDescription = getString(R.string.back); setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            setText(R.string.wifi_title); textSize = 22f; typeface = Fonts.heading(context); letterSpacing = -.02f; setTextColor(text)
        })
        titles.addView(TextView(this).apply {
            setText(R.string.wifi_sub); textSize = 13f; typeface = Fonts.body(context); setTextColor(muted)
        })
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        col.addView(header)

        tabs = LinearLayout(this).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = Afterlight.shape(this@WifiTransferActivity, 0xFF1A1820.toInt(), 14)
        }
        listOf(R.string.wifi_tab_send, R.string.wifi_tab_receive).forEachIndexed { i, label ->
            tabs.addView(TextView(this).apply {
                setText(label); textSize = 14f; typeface = Fonts.body(context, 600); gravity = Gravity.CENTER
                isFocusable = true; setOnClickListener { showTab(i) }
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { if (i == 1) marginStart = dp(4) })
        }
        col.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(6), dp(16), 0) })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = Afterlight.shape(this@WifiTransferActivity, 0xFF1A1820.toInt(), 24, 0xFF34303D.toInt())
        }
        qr = android.widget.ImageView(this).apply {
            contentDescription = getString(R.string.wifi_send_qr)
            background = Afterlight.shape(this@WifiTransferActivity, android.graphics.Color.WHITE, 16)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }
        card.addView(qr, LinearLayout.LayoutParams(dp(196), dp(196)))
        qrTitle = TextView(this).apply { textSize = 15f; typeface = Fonts.body(context, 600); setTextColor(text); gravity = Gravity.CENTER }
        card.addView(qrTitle, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })
        qrHint = TextView(this).apply { textSize = 13f; typeface = Fonts.body(context); setTextColor(muted); gravity = Gravity.CENTER }
        card.addView(qrHint, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        address = TextView(this).apply {
            textSize = 14f; typeface = Fonts.body(context, 600); setTextColor(text); gravity = Gravity.CENTER_VERTICAL
            setTextIsSelectable(true); textDirection = android.view.View.TEXT_DIRECTION_LTR
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = Afterlight.shape(this@WifiTransferActivity, 0xFF0E0D12.toInt(), 12)
            setCompoundDrawablesRelative(ContextCompat.getDrawable(context, R.drawable.ic_wifi_arcs)?.mutate()?.apply {
                setBounds(0, 0, dp(16), dp(16)); setTint(muted)
            }, null, null, null)
            compoundDrawablePadding = dp(8)
        }
        card.addView(address, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(16), dp(16), 0) })

        below = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(below, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(12), dp(16), 0) })

        val foot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(20), dp(16), dp(28)) }
        val note = LinearLayout(this)
        note.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_lock); imageTintList = android.content.res.ColorStateList.valueOf(muted)
        }, LinearLayout.LayoutParams(dp(14), dp(14)).apply { topMargin = dp(2) })
        note.addView(TextView(this).apply {
            setText(R.string.wifi_trust); textSize = 12f; typeface = Fonts.body(context); setTextColor(muted); setLineSpacing(0f, 1.25f)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        foot.addView(note)
        stopBtn = TextView(this).apply {
            textSize = 15f; typeface = Fonts.body(context, 700); setTextColor(0xFFFF8A80.toInt()); gravity = Gravity.CENTER
            background = Afterlight.shape(this@WifiTransferActivity, 0, 26, 0xFFFF8A80.toInt())
            isFocusable = true; setOnClickListener { stop() }
        }
        foot.addView(stopBtn, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(12) })
        col.addView(android.view.View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(foot)

        root.addView(ScrollView(this).apply { isFillViewport = true; addView(col) })
        setContentView(root)
        UiKit.fitSystemBars(root)
    }

    private fun paintTabs() {
        val accent = UiColors.accent(this)
        val on = if (androidx.core.graphics.ColorUtils.calculateContrast(0xFF1A1306.toInt(), accent) >=
            androidx.core.graphics.ColorUtils.calculateContrast(android.graphics.Color.WHITE, accent)) 0xFF1A1306.toInt() else android.graphics.Color.WHITE
        for (i in 0 until tabs.childCount) (tabs.getChildAt(i) as TextView).apply {
            val sel = i == tab
            setTextColor(if (sel) on else 0xFFF6F1E7.toInt())
            background = if (sel) Afterlight.shape(this@WifiTransferActivity, accent, 10) else null
        }
    }

    private fun showTab(i: Int) {
        tab = i
        paintTabs()
        below.removeAllViews()
        qr.setImageDrawable(null)
        address.text = ""
        if (i == 0) { stopReceiving(); startSending() } else { stopSending(); startReceiving() }
        stopBtn.setText(if (i == 0) R.string.wifi_stop_send else R.string.wifi_stop_recv)
        qrTitle.setText(if (i == 0) R.string.wifi_qr_send_title else R.string.wifi_qr_recv_title)
        qrHint.setText(if (i == 0) R.string.wifi_qr_send_hint else R.string.wifi_qr_recv_hint)
    }

    private fun stop() {
        if (tab == 0 && share != null) { stopSending(); sendUri = null; showTab(0) } else finish()
    }

    // ------------------------------------------------------------ receive

    private fun startReceiving() {
        if (server == null) {
            val ip = WifiServer.localIp() ?: run { address.setText(R.string.wifi_no_wifi); return }
            val s = WifiServer(applicationContext) { name -> runOnUiThread { receivedNames.add(0, name); if (tab == 1) showReceived() } }
            val port = s.start()
            if (port < 0) { address.setText(R.string.wifi_failed); return }
            server = s
            address.tag = "http://$ip:$port"
        }
        val url = address.tag as? String ?: return
        val code = server?.code.orEmpty()
        address.text = getString(R.string.wifi_addr_code, url, code)
        qr.setImageBitmap(qrBitmap("$url/?k=$code"))
        showReceived()
    }

    private fun showReceived() {
        below.removeAllViews()
        val card = infoCard()
        val head = LinearLayout(this)
        head.addView(TextView(this).apply {
            text = if (receivedNames.isEmpty()) getString(R.string.wifi_none_yet)
            else resources.getQuantityString(R.plurals.wifi_received_n, receivedNames.size, receivedNames.size)
            textSize = 14f; typeface = Fonts.body(context, 600); setTextColor(0xFFF6F1E7.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(head)
        receivedNames.take(4).forEach { n ->
            card.addView(TextView(this).apply {
                text = n; textSize = 12f; typeface = Fonts.body(context); setTextColor(0xFFF6F1E7.toInt())
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        card.addView(TextView(this).apply {
            setText(R.string.fp_dl_saved_to); textSize = 12f; typeface = Fonts.body(context); setTextColor(0xFFABA5B5.toInt())
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        below.addView(card)
    }

    private fun stopReceiving() { server?.stop(); server = null; address.tag = null }

    // ------------------------------------------------------------ send

    private fun startSending() {
        val uri = sendUri
        if (uri == null) {
            qr.setImageBitmap(null)
            address.text = getString(R.string.wifi_pick_first)
            val card = infoCard()
            card.addView(TextView(this).apply {
                setText(R.string.wifi_pick_video); textSize = 15f; typeface = Fonts.body(context, 700)
                setTextColor(0xFFF6F1E7.toInt()); gravity = Gravity.CENTER
                background = Afterlight.shape(this@WifiTransferActivity, androidx.core.graphics.ColorUtils.setAlphaComponent(UiColors.accent(context), 0x29), 14, UiColors.accent(context))
                isFocusable = true
                setOnClickListener {
                    pickVideo.launch(androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VideoOnly))
                }
            }, LinearLayout.LayoutParams(-1, dp(48)))
            below.addView(card)
            return
        }
        // the video card: thumbnail, name, size and when the link stops working
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = Afterlight.shape(this@WifiTransferActivity, 0xFF1A1820.toInt(), 18, 0xFF34303D.toInt())
        }
        val thumb = android.widget.ImageView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            background = Afterlight.shape(this@WifiTransferActivity, 0xFF3A2A17.toInt(), 8); clipToOutline = true
        }
        runCatching { com.bumptech.glide.Glide.with(thumb).load(uri).centerCrop().into(thumb) }
        row.addView(thumb, LinearLayout.LayoutParams(dp(80), dp(45)))
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(TextView(this).apply {
            text = sendName.substringBeforeLast('.').ifBlank { sendName }; textSize = 14f; typeface = Fonts.body(context, 600)
            setTextColor(0xFFF6F1E7.toInt()); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val meta = TextView(this).apply { textSize = 12f; typeface = Fonts.body(context); setTextColor(0xFFABA5B5.toInt()) }
        words.addView(meta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        below.addView(row)
        val sizeText = sendLength.takeIf { it > 0 }?.let { android.text.format.Formatter.formatShortFileSize(this, it) }

        if (share != null) { tick(meta, sizeText); return }
        val (ip, prefix) = privateWifi() ?: run { address.setText(R.string.wifi_send_need_private_wifi); meta.text = sizeText ?: ""; return }
        val gen = ++shareGen
        address.setText(R.string.wifi_send_preparing)
        meta.text = sizeText ?: ""
        Thread({
            try {
                val len = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.declaredLength.takeIf { n -> n >= 0 } ?: sendLength }
                    ?: throw java.io.FileNotFoundException()
                val s = LocalVideoShareServer(ip, prefix, sendName, len, TEN_MINUTES_MS, { contentResolver.openInputStream(uri) }) {
                    runOnUiThread { if (gen == shareGen) { stopSending(); address.setText(R.string.wifi_send_expired) } }
                }
                val url = s.url()
                val bmp = qrBitmap(url)
                runOnUiThread {
                    if (gen != shareGen || isDestroyed) { s.close(); return@runOnUiThread }
                    share = s
                    shareEnds = System.currentTimeMillis() + TEN_MINUTES_MS
                    if (tab == 0) { qr.setImageBitmap(bmp); address.text = url; tick(meta, sizeText) }
                    address.tag = url
                }
            } catch (_: Exception) {
                runOnUiThread { if (gen == shareGen) address.setText(R.string.wifi_failed) }
            }
        }, "FilmiPlay-share").start()
    }

    private fun tick(meta: TextView, sizeText: String?) {
        ticker.removeCallbacksAndMessages(null)
        val run = object : Runnable {
            override fun run() {
                val left = (shareEnds - System.currentTimeMillis()).coerceAtLeast(0L)
                meta.text = getString(R.string.wifi_link_ends, sizeText ?: "", formatTime(left)).removePrefix(" · ")
                if (share != null && left > 0) ticker.postDelayed(this, 1000)
            }
        }
        run.run()
        if (share != null && address.tag is String) { address.text = address.tag as String }
    }

    private fun stopSending() {
        shareGen++
        ticker.removeCallbacksAndMessages(null)
        share?.close(); share = null
    }

    @Suppress("DEPRECATION")
    private fun privateWifi(): Pair<Inet4Address, Int>? {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return null
        return try {
            cm.allNetworks.asSequence().mapNotNull { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@mapNotNull null
                if (!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
                cm.getLinkProperties(network)?.linkAddresses?.firstNotNullOfOrNull { link ->
                    val ip = link.address as? Inet4Address ?: return@firstNotNullOfOrNull null
                    if (ip.isSiteLocalAddress && link.prefixLength in 8..30) ip to link.prefixLength else null
                }
            }.firstOrNull()
        } catch (_: SecurityException) { null }
    }

    // ------------------------------------------------------------ helpers

    private fun infoCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = Afterlight.shape(this@WifiTransferActivity, 0xFF1A1820.toInt(), 18, 0xFF34303D.toInt())
    }

    private fun queryName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    private fun qrBitmap(url: String): android.graphics.Bitmap {
        val n = 400
        val bits = com.google.zxing.qrcode.QRCodeWriter().encode(url, com.google.zxing.BarcodeFormat.QR_CODE, n, n,
            mapOf(com.google.zxing.EncodeHintType.MARGIN to 0))
        val ink = 0xFF0E0D12.toInt()
        val px = IntArray(n * n) { i -> if (bits[i % n, i / n]) ink else android.graphics.Color.WHITE }
        return android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopSending()
        stopReceiving()
    }

    companion object {
        private const val EXTRA_SEND_URI = "nexplay.wifi.send.uri"
        private const val EXTRA_SEND_NAME = "nexplay.wifi.send.name"
        private const val EXTRA_SEND_LENGTH = "nexplay.wifi.send.length"
        private const val TEN_MINUTES_MS = 10 * 60 * 1000L

        fun shareVideo(context: AppCompatActivity, video: Video) {
            if (video.uri.scheme != "content" || video.uri.authority != "media") {
                android.widget.Toast.makeText(context, R.string.wifi_send_local_only, android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            context.startActivity(Intent(context, WifiTransferActivity::class.java).apply {
                putExtra(EXTRA_SEND_URI, video.uri.toString())
                putExtra(EXTRA_SEND_NAME, video.name)
                putExtra(EXTRA_SEND_LENGTH, video.sizeBytes.takeIf { it > 0L } ?: -1L)
            })
        }
    }
}
