package com.drishya.player

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Playlists, favourites, watch positions, bookmarks, skip points and settings in one JSON file.
 * Media ids differ on every phone, so each video is stored by name, size and length and looked up again
 * on restore. Private videos, the PIN and saved PC / NAS passwords never go into the file.
 */
internal object Backup {
    class Result(val found: Int, val missing: Int)

    private const val VERSION = 1
    private const val MAX_BYTES = 8 * 1024 * 1024

    /** Only plain looks and playback choices; nothing about consent, devices or accounts. */
    private val FLAGS = setOf(PlaybackPrefs.AUTO_NEXT, PlaybackPrefs.SWIPE, PlaybackPrefs.AWAKE, PlaybackPrefs.PIP, Prefs.BG_PLAY,
        Festival.PREF, WifiOnly.PREF, "all_audio")
    private val WORDS = setOf(PlaybackPrefs.SUB_LANG, Prefs.AUDIO_LANG, AccentColour.PREF, "sort", "dl_quality_pref", TorrentLook.PREF)
    private val NUMBERS = setOf(
        PlaybackPrefs.RESUME, PlaybackPrefs.SPEED, PlaybackPrefs.SKIP, PlaybackPrefs.ROTATE, PlaybackPrefs.DECODER, Prefs.THEME,
        PlayerActivity.PREF_SUB_SIZE, PlayerActivity.PREF_SUB_COLOR, PlayerActivity.PREF_SUB_BG, "surround", "play_mode",
        "music_mode", "panel_glass",
    )

    private fun prefs(c: Context, name: String) = c.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun make(c: Context): ByteArray {
        val private = Privacy.all(c)
        val videos = VideoRepository.load(c).filter { it.uri.toString() !in private }
        val index = HashMap<String, Int>()
        val list = JSONArray()
        val byUri = videos.associateBy { it.uri.toString() }
        fun ref(uri: String): Int? {
            val v = byUri[uri] ?: return null
            return index.getOrPut(uri) {
                list.put(JSONObject().put("name", v.name).put("size", v.sizeBytes).put("ms", v.durationMs))
                list.length() - 1
            }
        }
        val playlists = JSONObject()
        Library.playlists(c).forEach { p -> playlists.put(p.key, JSONArray(p.uris.mapNotNull { ref(it) })) }
        val played = JSONObject()
        val resume = JSONObject()
        val marks = JSONObject()
        val positions = prefs(c, Prefs.RESUME).all
        videos.forEach { v ->
            val uri = v.uri.toString()
            Library.lastPlayed(c, uri).takeIf { it > 0 }?.let { played.put(ref(uri).toString(), it) }
            (positions[uri] as? Long)?.let { resume.put(ref(uri).toString(), it) }
            Bookmarks.list(c, uri).takeIf { it.isNotEmpty() }?.let { marks.put(ref(uri).toString(), JSONArray(it)) }
        }
        val skips = JSONObject()
        prefs(c, "skip_points").all.forEach { (k, v) -> if (v is Long) skips.put(k, v) }
        val settings = JSONObject()
        val now = prefs(c, Prefs.SETTINGS).all
        (FLAGS + WORDS + NUMBERS).forEach { k -> now[k]?.let { settings.put(k, it) } }
        return JSONObject().put("app", "filmi-play").put("version", VERSION).put("videos", list).put("playlists", playlists)
            .put("played", played).put("resume", resume).put("bookmarks", marks).put("skips", skips).put("settings", settings)
            .toString().toByteArray()
    }

    fun save(c: Context, to: Uri): Boolean = try {
        val bytes = make(c)
        c.contentResolver.openOutputStream(to, "wt")!!.use { it.write(bytes) }
        true
    } catch (_: Exception) {
        false
    }

    /** Adds to what is already here: nothing on this phone is removed. Null when the file is not a backup. */
    fun restore(c: Context, from: Uri): Result? = try {
        val root = JSONObject(String(read(c, from)))
        require(root.getString("app") == "filmi-play" && root.getInt("version") <= VERSION)
        val here = VideoRepository.load(c)
        val exact = here.associateBy { it.name to it.sizeBytes }
        val byLength = here.groupBy { it.name }
        val list = root.getJSONArray("videos")
        val uris = (0 until list.length()).map { i ->
            val o = list.getJSONObject(i)
            val name = o.getString("name")
            val ms = o.getLong("ms")
            (exact[name to o.getLong("size")] ?: byLength[name]?.firstOrNull { ms > 0 && kotlin.math.abs(it.durationMs - ms) < 1000 })?.uri?.toString()
        }
        fun each(name: String, use: (String, JSONObject, String) -> Unit) {
            val o = root.optJSONObject(name) ?: return
            o.keys().forEach { k -> k.toIntOrNull()?.let { uris.getOrNull(it) }?.let { uri -> use(uri, o, k) } }
        }

        val lists = LinkedHashMap<String, List<String>>()
        val stored = root.getJSONObject("playlists")
        stored.keys().forEach { k ->
            val a = stored.getJSONArray(k)
            lists[k] = (0 until a.length()).mapNotNull { uris.getOrNull(a.getInt(it)) }
        }
        Library.merge(c, lists)
        val resume = prefs(c, Prefs.RESUME)
        val positions = resume.edit()
        each("resume") { uri, o, k -> if (!resume.contains(uri)) positions.putLong(uri, o.getLong(k)) }
        positions.apply()
        each("played") { uri, o, k -> Library.restorePlayed(c, uri, o.getLong(k)) }
        each("bookmarks") { uri, o, k -> o.getJSONArray(k).let { a -> repeat(a.length()) { Bookmarks.add(c, uri, a.getLong(it)) } } }

        val points = prefs(c, "skip_points")
        val skips = points.edit()
        root.optJSONObject("skips")?.let { o ->
            o.keys().forEach { k -> if ((k.startsWith("intro|") || k.startsWith("credits|")) && !points.contains(k)) skips.putLong(k, o.getLong(k)) }
        }
        skips.apply()

        val settings = prefs(c, Prefs.SETTINGS).edit()
        root.optJSONObject("settings")?.let { o ->
            FLAGS.forEach { k -> (o.opt(k) as? Boolean)?.let { settings.putBoolean(k, it) } }
            WORDS.forEach { k -> (o.opt(k) as? String)?.let { settings.putString(k, it) } }
            NUMBERS.forEach { k -> (o.opt(k) as? Int)?.let { settings.putInt(k, it) } }
        }
        settings.apply()
        Result(uris.count { it != null }, uris.count { it == null })
    } catch (_: Exception) {
        null
    }

    private fun read(c: Context, from: Uri): ByteArray = c.contentResolver.openInputStream(from)!!.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size() + n <= MAX_BYTES)
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    }
}
