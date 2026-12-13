package com.drishya.player

import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Uses WaveRise's public, video-only API without opening any web page. */
internal object WaveRiseLinks {
    private const val ORIGIN = "https://www.waverise.in"
    private const val MAX_INFO = 256 * 1024
    private val instagram = setOf("instagram.com", "www.instagram.com")
    private val facebook = setOf("facebook.com", "www.facebook.com", "m.facebook.com", "web.facebook.com",
        "mbasic.facebook.com", "touch.facebook.com", "fb.watch")
    private val threads = setOf("threads.com", "www.threads.com", "threads.net", "www.threads.net")
    private val x = setOf("x.com", "www.x.com", "mobile.x.com", "twitter.com", "www.twitter.com", "mobile.twitter.com")

    private data class Post(val url: String, val tool: String)

    private fun post(link: String): Post? {
        if (link.length !in 1..2048) return null
        val uri = try { URI(link) } catch (_: Exception) { return null }
        val host = uri.host?.lowercase() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.userInfo != null ||
            (uri.port != -1 && uri.port != 443) || uri.path.isNullOrBlank() || uri.path == "/") return null
        val tool = when (host) {
            in instagram -> "instagram"
            in facebook -> "facebook"
            in threads -> "threads"
            in x -> "x"
            else -> return null
        }
        val parsed = Uri.parse(link)
        val clean = parsed.buildUpon().scheme("https").encodedAuthority(host).clearQuery().fragment(null)
        if (tool == "facebook") {
            for (key in listOf("v", "id", "story_fbid")) {
                parsed.getQueryParameter(key)?.takeIf { it.isNotEmpty() && it.length <= 120 }
                    ?.let { clean.appendQueryParameter(key, it) }
            }
        }
        return Post(clean.build().toString(), tool)
    }

    fun supports(link: String): Boolean = post(link) != null

    private fun mediaUrl(post: Post, index: Int, inline: Boolean, shortSide: Int? = null): String =
        Uri.parse("$ORIGIN/api/download").buildUpon()
            .appendQueryParameter("url", post.url)
            .appendQueryParameter("index", index.toString())
            .appendQueryParameter("inline", if (inline) "1" else "0")
            .apply { if (!inline && shortSide != null) appendQueryParameter("q", shortSide.toString()) }
            .build().toString()

    // WaveRise advertises ready-made MP4s for this exact item by their short side.
    // Do not infer a rendition from the thumbnail or from the item's generic dimensions.
    internal fun nativeShortSides(item: JSONObject): List<Int> {
        val variants = item.optJSONArray("qs") ?: return emptyList()
        return (0 until variants.length()).mapNotNull { index ->
            val raw = variants.opt(index) as? Number ?: return@mapNotNull null
            val side = raw.toInt()
            side.takeIf { it in 64..8192 && raw.toDouble() == it.toDouble() }
        }.distinct().sortedDescending().take(4)
    }

    fun downloadName(info: LinkInfo, label: String): String {
        // Keep different explicit qualities in distinct files. Direct links and
        // unlabelled originals retain the existing naming behavior.
        if (info.playUrl == null || !label.matches(Regex("[0-9]{2,4}p"))) return info.name
        return info.name.removeSuffix(".mp4") + "_" + label + ".mp4"
    }

    private fun publicThumbnail(raw: String): String? {
        val u = try { URI(raw) } catch (_: Exception) { return null }
        val host = u.host?.lowercase() ?: return null
        val cdn = listOf("cdninstagram.com", "fbcdn.net", "twimg.com")
        return raw.takeIf { u.scheme.equals("https", true) && u.userInfo == null &&
            (u.port == -1 || u.port == 443) && cdn.any { host == it || host.endsWith(".$it") } }
    }

    /** Call off the UI thread. Failed checks never fall back to scraping or opening a webpage. */
    fun probe(link: String): LinkInfo? {
        val original = post(link) ?: return null
        val conn = (URL("$ORIGIN/api/info").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            instanceFollowRedirects = false
            connectTimeout = 12_000
            readTimeout = 25_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-WaveRise-Tool", original.tool)
        }
        return try {
            val body = JSONObject().put("url", original.url).toString().toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            if (conn.responseCode !in 200..299 || conn.contentType?.substringBefore(';')
                    ?.trim()?.equals("application/json", true) != true) return null
            val response = conn.inputStream.use { stream ->
                val output = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val length = stream.read(chunk)
                    if (length < 0) break
                    if (output.size() + length > MAX_INFO) return null
                    output.write(chunk, 0, length)
                }
                JSONObject(output.toString("UTF-8"))
            }
            if (response.optString("site") != original.tool) return null
            val items = response.optJSONArray("items") ?: return null
            val index = (0 until items.length()).firstOrNull {
                items.optJSONObject(it)?.optString("type") == "video"
            } ?: return null
            val item = items.optJSONObject(index) ?: return null
            val candidate = listOf("title", "caption", "uploader").asSequence()
                .mapNotNull { k -> response.optString(k, "").takeIf { !response.isNull(k) } }
                .map { it.lineSequence().firstOrNull().orEmpty().trim() }
                .firstOrNull { it.isNotBlank() }.orEmpty()
            val title = candidate.filter { it.code >= 32 && it.code != 127 }.take(72)
            val name = if (title.isBlank()) "WaveRise-${original.tool}-video.mp4"
                else title.map { if (it in "/\\:*?\"<>|.%") '_' else it }.joinToString("").trim().ifBlank { "WaveRise-video" } + ".mp4"
            val sides = if (original.tool == "instagram" || original.tool == "x") {
                nativeShortSides(item)
            } else emptyList()
            val choices = sides.map { side -> "${side}p" to mediaUrl(original, index, inline = false, shortSide = side) }
                .ifEmpty { listOf("Original" to mediaUrl(original, index, inline = false)) }
            // The item's generic size is for the default source, not for each variant.
            val size = if (sides.isEmpty()) item.optLong("size", -1).coerceAtLeast(-1) else -1L
            LinkInfo(choices.first().second, name, "video/mp4", size, false, choices,
                playUrl = mediaUrl(original, index, inline = true),
                thumbnailUrl = if (index == 0) publicThumbnail(response.optString("thumb", "")) else null)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
