package com.drishya.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

/** A drawn cover for songs that carry no picture. The same name always gets the same drawing. */
internal class CoverArt(name: String) : Drawable() {
    private val kind = Math.floorMod(name.lowercase().hashCode() * 31 + name.length, 6)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private fun fill(c: Int) = p.apply { style = Paint.Style.FILL; color = c }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.save()
        canvas.clipRect(b)
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        val k = maxOf(b.width(), b.height()) / 96f
        canvas.translate((b.width() - 96 * k) / 2, (b.height() - 96 * k) / 2)
        canvas.scale(k, k)
        canvas.drawColor(BACK[kind])
        path.rewind()
        when (kind) {
            0 -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = 0xFFB58CFF.toInt()
                canvas.drawCircle(48f, 48f, 27f, p)
                canvas.drawCircle(48f, 48f, 8f, fill(0xFFFFC53D.toInt()))
            }
            1 -> {
                canvas.drawCircle(67f, 27f, 11f, fill(0xFFFFE3A3.toInt()))
                path.moveTo(0f, 60f); path.cubicTo(18f, 44f, 34f, 54f, 48f, 66f); path.cubicTo(64f, 80f, 82f, 74f, 96f, 62f)
                path.lineTo(96f, 96f); path.lineTo(0f, 96f); path.close()
                canvas.drawPath(path, fill(0xFF38D6FF.toInt()))
            }
            2 -> floatArrayOf(44f, 22f, 34f, 12f, 50f).forEachIndexed { i, top ->
                canvas.drawRoundRect(14f + i * 15, top, 23f + i * 15, 82f, 4.5f, 4.5f, fill(0xFFFF5C8A.toInt()))
            }
            3 -> {
                path.moveTo(48f, 19f); path.lineTo(80f, 80f); path.lineTo(16f, 80f); path.close()
                canvas.drawPath(path, fill(0xFF4DE38A.toInt()))
                path.rewind(); path.moveTo(48f, 19f); path.lineTo(60.500f, 43f); path.lineTo(48f, 51f); path.lineTo(35.500f, 43f); path.close()
                canvas.drawPath(path, fill(0xFFE8FFF1.toInt()))
            }
            4 -> {
                path.addCircle(48f, 48f, 31f, Path.Direction.CW)
                val cut = Path().apply { addCircle(66f, 40f, 27f, Path.Direction.CW) }
                path.op(cut, Path.Op.DIFFERENCE)
                canvas.drawPath(path, fill(0xFFFFC53D.toInt()))
            }
            else -> floatArrayOf(86f, 66f, 82f, 52f).forEachIndexed { i, right ->
                canvas.drawRoundRect(10f, 20f + i * 16, right, 26f + i * 16, 3f, 3f, fill(0xFF8C9BFF.toInt()))
            }
        }
        canvas.restore()
    }

    override fun setAlpha(a: Int) { p.alpha = a }
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE

    companion object {
        private val BACK = intArrayOf(0xFF2A1A4A.toInt(), 0xFF123B46.toInt(), 0xFF4A1230.toInt(), 0xFF123F2B.toInt(), 0xFF4A2A0A.toInt(), 0xFF20254A.toInt())
        private val io = Executors.newFixedThreadPool(2) { r -> Thread(r, "covers").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
        private val main = Handler(Looper.getMainLooper())
        private val none = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8)
        private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount.coerceAtLeast(256)
        }

        /** The song's own picture when it has one; until then (or without one) a drawing. */
        fun into(view: ImageView, uri: Uri?, name: String) {
            val key = uri?.toString().orEmpty()
            view.imageTintList = null
            view.scaleType = ImageView.ScaleType.CENTER_CROP
            view.tag = key
            val had = cache.get(key)
            if (had != null && had !== none) { view.setImageBitmap(had); return }
            view.setImageDrawable(CoverArt(name))
            if (uri == null || had === none || uri.scheme != "content") return
            val app = view.context.applicationContext
            io.execute {
                val art = cache.get(key) ?: (runCatching { read(app, uri) }.getOrNull() ?: none).also { cache.put(key, it) }
                if (art !== none) main.post { if (view.tag == key) view.setImageBitmap(art) }
            }
        }

        private fun read(c: Context, uri: Uri): Bitmap? {
            if (Build.VERSION.SDK_INT >= 29) return c.contentResolver.loadThumbnail(uri, Size(384, 384), null)
            val r = MediaMetadataRetriever()
            return try {
                r.setDataSource(c, uri)
                r.embeddedPicture?.let { bytes ->
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    var s = 1
                    while (minOf(o.outWidth, o.outHeight) / (s * 2) >= 384) s *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
                }
            } finally {
                r.release()
            }
        }
    }
}

internal object MusicPages {
    class Song(val track: Track, val sub: String, val playing: Boolean)

    class Songs(private val songs: List<Song>, private val words: List<String> = emptyList(),
                private val open: (Int) -> Unit, private val more: (Int) -> Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = songs.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            fun dp(n: Int) = Neo.dp(c, n)
            val row = Neo.row(c).apply {
                setPadding(dp(20), dp(6), dp(12), dp(6)); isFocusable = true; background = Neo.press(c, null, 0)
                layoutParams = RecyclerView.LayoutParams(-1, -2)
            }
            row.addView(Neo.picture(c, null, 12), LinearLayout.LayoutParams(dp(52), dp(52)))
            row.addView(Neo.column(c).apply {
                addView(Neo.text(c, "", 16f, weight = 600))
                addView(Neo.text(c, "", 14f, UiColors.muted(c)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14); marginEnd = dp(8) })
            row.addView(Neo.icon(c, R.drawable.pi_eq, Neo.violet(c)), LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(4) })
            row.addView(Neo.iconButton(c, R.drawable.pi_dots, c.getString(R.string.more), UiColors.muted(c), 11) {}, LinearLayout.LayoutParams(dp(44), dp(44)))
            return object : RecyclerView.ViewHolder(row) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            val row = h.itemView as LinearLayout
            val c = row.context
            val s = songs[i]
            CoverArt.into(row.getChildAt(0) as ImageView, s.track.uri, s.track.title)
            val wordsBox = row.getChildAt(1) as LinearLayout
            (wordsBox.getChildAt(0) as TextView).apply {
                text = VideoPages.marked(s.track.title, words, Neo.violet(c)); setTextColor(if (s.playing) Neo.violet(c) else UiColors.text(c))
            }
            (wordsBox.getChildAt(1) as TextView).text = s.sub
            row.getChildAt(2).visibility = if (s.playing) View.VISIBLE else View.GONE
            (row.getChildAt(3) as ImageButton).apply { contentDescription = c.getString(R.string.more) + ", " + s.track.title; setOnClickListener { more(i) } }
            row.setOnClickListener { open(i) }
        }
    }

    class Group(val name: String, val sub: String, val cover: Uri?, val open: () -> Unit)

    /** Two covers side by side per list item. */
    class Groups(private val items: List<Group>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val rows = items.chunked(2)
        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            fun dp(n: Int) = Neo.dp(c, n)
            val side = ((parent.width.takeIf { it > 0 } ?: c.resources.displayMetrics.widthPixels) - dp(56)) / 2
            val row = LinearLayout(c).apply { setPadding(dp(20), 0, dp(20), dp(18)); layoutParams = RecyclerView.LayoutParams(-1, -2) }
            repeat(2) { k ->
                row.addView(Neo.column(c).apply {
                    isFocusable = true
                    addView(Neo.picture(c, null, 24), LinearLayout.LayoutParams(-1, side))
                    addView(Neo.text(c, "", 16f, weight = 600), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                    addView(Neo.text(c, "", 14f, UiColors.muted(c)))
                }, LinearLayout.LayoutParams(side, -2).apply { if (k > 0) marginStart = dp(16) })
            }
            return object : RecyclerView.ViewHolder(row) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            for (k in 0..1) {
                val cell = (h.itemView as LinearLayout).getChildAt(k) as LinearLayout
                val g = rows[i].getOrNull(k)
                cell.visibility = if (g == null) View.INVISIBLE else View.VISIBLE
                if (g == null) continue
                CoverArt.into(cell.getChildAt(0) as ImageView, g.cover, g.name)
                (cell.getChildAt(1) as TextView).text = g.name
                (cell.getChildAt(2) as TextView).text = g.sub
                cell.setOnClickListener { g.open() }
            }
        }
    }
}
