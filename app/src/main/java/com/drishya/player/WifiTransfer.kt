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
<label id="drop"><b>Drop files here</b>or<br><span class="btn">Choose files</span><input id="pick" type="file" multiple hidden></label>
<div id="list"></div>
</div>
<script>
var queue=[],busy=false;
function size(n){var u=['B','KB','MB','GB'],i=0;while(n>=1024&&i<3){n/=1024;i++}return n.toFixed(i?1:0)+' '+u[i]}
function add(files){for(var k=0;k<files.length;k++){var f=files[k];var el=document.createElement('div');el.className='item';
el.innerHTML='<div class="row"><div></div><span>Waiting</span></div><div class="bar"><i></i></div>';
el.querySelector('.row div').textContent=f.name+'  ('+size(f.size)+')';document.getElementById('list').appendChild(el);queue.push({f:f,el:el})}next()}
function next(){if(busy||!queue.length)return;busy=true;var j=queue.shift(),x=new XMLHttpRequest();
var st=j.el.querySelector('.row span'),bar=j.el.querySelector('.bar i');
x.open('POST','/upload?name='+encodeURIComponent(j.f.name));
x.upload.onprogress=function(e){if(e.lengthComputable){var p=Math.round(e.loaded*100/e.total);bar.style.width=p+'%';st.textContent=p+'%'}};
x.onload=function(){var ok=x.status==200;j.el.className='item '+(ok?'done':'fail');bar.style.width='100%';st.textContent=ok?'Done':'Failed';busy=false;next()};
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
class WifiTransferActivity : AppCompatActivity() {
    private var server: WifiServer? = null
    private var outgoing: LocalVideoShareUi? = null
    private lateinit var received: LinearLayout
    private lateinit var waiting: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        AppAppearance.applyPalette(this)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (intent.hasExtra(EXTRA_SEND_URI)) {
            val uri = intent.getStringExtra(EXTRA_SEND_URI)?.let(Uri::parse)
            if (uri == null || uri.scheme != "content" || uri.authority != "media") {
                finish()
                return
            }
            val name = intent.getStringExtra(EXTRA_SEND_NAME) ?: getString(R.string.title_videos)
            val length = intent.getLongExtra(EXTRA_SEND_LENGTH, -1L)
            outgoing = LocalVideoShareUi(this, uri, name, length).also { it.show() }
            return
        }
        val textCol = UiColors.text(this)
        val muted = UiColors.muted(this)
        val accent = UiColors.accent(this)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(24))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(android.widget.ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            background = null
            contentDescription = getString(R.string.back)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        header.addView(TextView(this).apply {
            setText(R.string.wifi_title)
            textSize = 26f; typeface = Fonts.heading(context)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(textCol)
            setPadding(dp(6), 0, 0, 0)
        })
        col.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@WifiTransferActivity, R.drawable.bg_card)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        card.addView(TextView(this).apply {
            setText(R.string.wifi_how)
            textSize = 14f
            setTextColor(muted)
            setLineSpacing(dp(2).toFloat(), 1f)
        })
        val address = TextView(this).apply {
            textSize = 24f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(accent)
            setTextIsSelectable(true)
            setPadding(0, dp(14), 0, dp(6))
        }
        card.addView(address)
        card.addView(TextView(this).apply {
            setText(R.string.wifi_keep_open)
            textSize = 12f
            setTextColor(muted)
        })
        col.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        col.addView(TextView(this).apply {
            text = getString(R.string.wifi_received).uppercase()
            textSize = 12f
            letterSpacing = 0.08f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(muted)
            setPadding(dp(4), dp(22), 0, dp(6))
        })
        waiting = TextView(this).apply {
            setText(R.string.wifi_none_yet)
            textSize = 14f
            setTextColor(muted)
            setPadding(dp(4), dp(4), 0, 0)
        }
        col.addView(waiting)
        received = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(received)

        val scroll = ScrollView(this).apply { addView(col) }
        setContentView(scroll)
        UiKit.fitSystemBars(scroll)

        val ip = WifiServer.localIp()
        if (ip == null) {
            address.setText(R.string.wifi_no_wifi)
            return
        }
        val s = WifiServer(applicationContext) { name -> runOnUiThread { addReceived(name) } }
        val port = s.start()
        if (port < 0) {
            address.setText(R.string.wifi_failed)
            return
        }
        server = s
        address.text = "http://$ip:$port"
    }

    private fun addReceived(name: String) {
        waiting.visibility = android.view.View.GONE
        received.addView(TextView(this).apply {
            text = getString(R.string.wifi_got, name)
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(UiColors.text(this@WifiTransferActivity))
            background = ContextCompat.getDrawable(this@WifiTransferActivity, R.drawable.bg_tile)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })
    }

    override fun onPause() {
        outgoing?.close()
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        outgoing?.close()
        outgoing = null
        server?.stop()
        server = null
    }

    companion object {
        private const val EXTRA_SEND_URI = "nexplay.wifi.send.uri"
        private const val EXTRA_SEND_NAME = "nexplay.wifi.send.name"
        private const val EXTRA_SEND_LENGTH = "nexplay.wifi.send.length"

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
