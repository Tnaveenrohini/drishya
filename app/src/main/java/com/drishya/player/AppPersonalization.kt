package com.drishya.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.AtomicFile
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import kotlin.math.max

/** Background choice is independent of the light/dark app theme and dock colour. */
internal enum class AppBackdrop(val key: String, val label: Int, val hue: Int) {
    PLAIN("plain", R.string.backdrop_plain, Color.TRANSPARENT),
    MINT("mint", R.string.backdrop_mint, 0xFF279F81.toInt()),
    LILAC("lilac", R.string.backdrop_lilac, 0xFF8659E1.toInt()),
    PEACH("peach", R.string.backdrop_peach, 0xFFE5834A.toInt()),
    OCEAN("ocean", R.string.backdrop_ocean, 0xFF3C83D8.toInt()),
    PHOTO("photo", R.string.backdrop_photo, Color.TRANSPARENT);

    companion object {
        const val PREF = "app_backdrop_v1"
        fun read(key: String?) = entries.firstOrNull { it.key == key } ?: PLAIN
    }
}

internal enum class AppIconColour(val key: String, val label: Int, val overlay: Int) {
    DEFAULT("default", R.string.app_icon_colour_default, 0),
    VIOLET("violet", R.string.app_icon_colour_violet, R.style.ThemeOverlay_Flikk_Icon_Violet),
    BLUE("blue", R.string.app_icon_colour_blue, R.style.ThemeOverlay_Flikk_Icon_Blue),
    EMERALD("emerald", R.string.app_icon_colour_emerald, R.style.ThemeOverlay_Flikk_Icon_Emerald),
    ROSE("rose", R.string.app_icon_colour_rose, R.style.ThemeOverlay_Flikk_Icon_Rose),
    AMBER("amber", R.string.app_icon_colour_amber, R.style.ThemeOverlay_Flikk_Icon_Amber);

    companion object {
        const val PREF = "app_icon_colour_v1"
        fun read(key: String?) = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

internal object WallpaperPhoto {
    private const val MAX_EDGE = 1440

    private fun file(context: Context) =
        AtomicFile(java.io.File(context.noBackupFilesDir, "nexplay-wallpaper.jpg"))

    fun exists(context: Context) = file(context).baseFile.isFile

    fun remove(context: Context) = file(context).delete()

    fun read(context: Context): Bitmap? =
        runCatching { file(context).openRead().use { BitmapFactory.decodeStream(it) } }.getOrNull()

    /** Re-encode a small local bitmap; do not keep the original URI, image metadata or permission. */
    fun importPhoto(context: Context, uri: Uri): Bitmap? = runCatching {
        require(uri.scheme == "content")
        val bitmap = if (Build.VERSION.SDK_INT >= 28) decodeModern(context, uri)
        else decodeLegacy(context, uri)
        requireNotNull(bitmap)
        val storage = file(context)
        val output = storage.startWrite()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output))
            storage.finishWrite(output)
        } catch (error: Exception) {
            storage.failWrite(output)
            throw error
        }
        bitmap
    }.getOrNull()

    @RequiresApi(28)
    private fun decodeModern(context: Context, uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            require(width > 0 && height > 0)
            val scale = (MAX_EDGE.toDouble() / max(width, height)).coerceAtMost(1.0)
            decoder.setTargetSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    private fun decodeLegacy(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: Unit
        require(options.outWidth > 0 && options.outHeight > 0)
        var sample = 1
        while (max(options.outWidth, options.outHeight) / sample > MAX_EDGE) sample *= 2
        options.inSampleSize = sample
        options.inJustDecodeBounds = false
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
}

/** Original media-inspired line doodles, composited over the existing readable theme background. */
internal class WallpaperDrawable(
    private val themeBackground: Int,
    private val mode: AppBackdrop,
    private val density: Float,
    private val photo: Bitmap?,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = RectF()
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val area = bounds
        paint.color = if (mode.hue == Color.TRANSPARENT) themeBackground
            else ColorUtils.blendARGB(themeBackground, mode.hue, .13f)
        paint.style = Paint.Style.FILL
        canvas.drawRect(area, paint)
        if (mode == AppBackdrop.PHOTO) {
            val image = photo ?: return
            if (area.isEmpty) return
            val scale = max(area.width().toFloat() / image.width, area.height().toFloat() / image.height)
            val halfW = image.width * scale / 2f
            val halfH = image.height * scale / 2f
            val x = area.exactCenterX()
            val y = area.exactCenterY()
            destination.set(x - halfW, y - halfH, x + halfW, y + halfH)
            paint.style = Paint.Style.FILL
            paint.alpha = 74
            val save = canvas.save()
            canvas.clipRect(area)
            canvas.drawBitmap(image, null, destination, paint)
            canvas.restoreToCount(save)
            return
        }
        val save = canvas.save()
        canvas.clipRect(area)
        canvas.translate(area.left.toFloat(), area.top.toFloat())
        canvas.scale(density, density)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.35f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = ColorUtils.setAlphaComponent(mode.hue, 66)
        val width = area.width() / density
        val height = area.height() / density
        var y = 0f
        var line = 0
        while (y < height) {
            var x = if (line % 2 == 0) -16f else 19f
            while (x < width) {
                drawTile(canvas, x, y)
                x += 100f
            }
            line++
            y += 90f
        }
        canvas.restoreToCount(save)
    }

    private fun drawTile(canvas: Canvas, x: Float, y: Float) {
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.drawRoundRect(14f, 18f, 41f, 36f, 4f, 4f, paint)
        path.reset()
        path.moveTo(24f, 22f)
        path.lineTo(32f, 27f)
        path.lineTo(24f, 32f)
        path.close()
        canvas.drawPath(path, paint)
        path.reset()
        path.moveTo(70f, 39f)
        path.lineTo(70f, 19f)
        path.lineTo(80f, 16f)
        path.lineTo(80f, 34f)
        canvas.drawPath(path, paint)
        canvas.drawOval(62f, 35f, 70f, 41f, paint)
        canvas.drawOval(73f, 31f, 80f, 36f, paint)
        canvas.drawCircle(27f, 65f, 8f, paint)
        canvas.drawCircle(27f, 65f, 2f, paint)
        path.reset()
        path.moveTo(61f, 65f)
        path.lineTo(66f, 65f)
        path.lineTo(69f, 59f)
        path.lineTo(74f, 72f)
        path.lineTo(78f, 62f)
        path.lineTo(83f, 65f)
        path.lineTo(89f, 65f)
        canvas.drawPath(path, paint)
        canvas.drawPoint(49f, 48f, paint)
        canvas.drawPoint(56f, 11f, paint)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.OPAQUE
}
