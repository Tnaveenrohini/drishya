package com.drishya.player

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/** Series helpers: find the next episode in the same folder, and remember skip-intro points per folder. */
object Episodes {
    data class Ep(val season: Int, val episode: Int)
    data class Next(val uri: Uri, val name: String)

    private val seasonEp = listOf(
        Regex("(?i)s(\\d{1,2})[ ._-]*e(\\d{1,3})"),
        Regex("(?i)(?<![0-9])(\\d{1,2})x(\\d{2,3})(?![0-9])"),
        Regex("(?i)season[ ._-]*(\\d{1,2}).*?episode[ ._-]*(\\d{1,3})"),
    )
    private val epOnly = Regex("(?i)(?:\\bep|\\bepisode|\\be)[ ._-]*(\\d{1,3})(?![0-9])")

    fun parse(name: String): Ep? {
        for (r in seasonEp) {
            val m = r.find(name) ?: continue
            return Ep(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        val m = epOnly.find(name) ?: return null
        return Ep(0, m.groupValues[1].toInt())
    }

    /** MediaStore folder id of a phone video (null for links, network shares, other apps' files). */
    fun bucketOf(c: Context, uri: Uri): String? {
        if (uri.scheme != "content" || uri.authority != MediaStore.AUTHORITY) return null
        return try {
            c.contentResolver.query(uri, arrayOf(MediaStore.Video.Media.BUCKET_ID), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) cur.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Key for per-folder settings: the MediaStore folder, else the link without its file name. */
    fun folderKey(c: Context, uri: Uri): String =
        bucketOf(c, uri) ?: uri.toString().substringBeforeLast('/')

    /** Next episode (same season +1, else next season episode 1) in the same phone folder. */
    fun next(c: Context, uri: Uri, name: String): Next? {
        val ep = parse(name) ?: return null
        val bucket = bucketOf(c, uri) ?: return null
        val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val found = ArrayList<Triple<Long, String, Ep>>()
        try {
            c.contentResolver.query(
                base,
                arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME),
                "${MediaStore.Video.Media.BUCKET_ID}=?", arrayOf(bucket), null,
            )?.use { cur ->
                while (cur.moveToNext()) {
                    val n = cur.getString(1) ?: continue
                    val e = parse(n) ?: continue
                    found += Triple(cur.getLong(0), n, e)
                }
            }
        } catch (_: Exception) {
            return null
        }
        val pick = found.firstOrNull { it.third.season == ep.season && it.third.episode == ep.episode + 1 }
            ?: found.filter { it.third.season == ep.season + 1 }.minByOrNull { it.third.episode }
                ?.takeIf { ep.season > 0 }
            ?: return null
        return Next(ContentUris.withAppendedId(base, pick.first), pick.second)
    }

    // ---- Skip intro / credits, remembered per folder

    private fun prefs(c: Context) = c.getSharedPreferences("skip_points", Context.MODE_PRIVATE)

    fun intro(c: Context, key: String) = prefs(c).getLong("intro|$key", 0L)
    fun credits(c: Context, key: String) = prefs(c).getLong("credits|$key", 0L)

    fun setIntro(c: Context, key: String, endMs: Long) = prefs(c).edit().putLong("intro|$key", endMs).apply()

    /** Stored as "how long before the end" so it fits every episode. */
    fun setCredits(c: Context, key: String, beforeEndMs: Long) =
        prefs(c).edit().putLong("credits|$key", beforeEndMs).apply()

    fun clear(c: Context, key: String) = prefs(c).edit().remove("intro|$key").remove("credits|$key").apply()
}
