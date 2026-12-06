package com.drishya.player

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

internal object SceneTools {
    private data class ReadResult(val cues: List<SceneCueIndex.Cue> = emptyList(), val error: Int = 0)

    fun search(
        activity: AppCompatActivity,
        sidecar: Uri,
        onChooseAnother: (() -> Unit)? = null,
        onSeek: (Long) -> Unit,
    ) {
        val context = activity
        val (wrapper, content) = body(activity)
        val input = EditText(context).apply {
            hint = context.getString(R.string.scene_search_input)
            contentDescription = hint
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(200))
            isEnabled = false
        }
        val status = message(activity, R.string.scene_loading_cues)
        val list = ListView(context).apply {
            dividerHeight = 0
        }
        content.addView(input, LinearLayout.LayoutParams(-1, -2))
        content.addView(status, LinearLayout.LayoutParams(-1, -2))
        content.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.scene_search)
            .setView(wrapper)
            .setNegativeButton(android.R.string.cancel, null)
        if (onChooseAnother != null) builder.setNeutralButton(R.string.scene_choose_another) { _, _ ->
            onChooseAnother()
        }
        val dialog = builder.show()
        val worker = Executors.newSingleThreadExecutor()
        closeOnStop(activity, dialog) { worker.shutdownNow() }
        var cues = emptyList<SceneCueIndex.Cue>()
        var results = emptyList<SceneCueIndex.Cue>()
        fun update() {
            if (!input.isEnabled) return
            val query = input.text.toString().trim()
            results = SceneCueIndex.search(cues, query)
            status.setText(if (query.isNotEmpty() && results.isEmpty()) R.string.scene_no_matches else R.string.scene_search_hint)
            list.adapter = ArrayAdapter(
                context, android.R.layout.simple_list_item_1,
                results.map { cue -> "${formatTime(cue.timeMs)}    ${cue.text}" },
            )
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { update() }
        })
        list.setOnItemClickListener { _, _, at, _ ->
            val cue = results.getOrNull(at) ?: return@setOnItemClickListener
            dialog.dismiss()
            onSeek(cue.timeMs)
        }
        worker.execute {
            val result = readCues(activity, sidecar)
            activity.runOnUiThread {
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (result.error != 0) {
                    status.setText(result.error)
                } else {
                    cues = result.cues
                    input.isEnabled = true
                    update()
                }
            }
        }
    }

    fun grid(
        activity: AppCompatActivity,
        video: Uri,
        durationMs: Long,
        onSeek: (Long) -> Unit,
    ) {
        if (!isLocalUri(video) || durationMs <= 0L || durationMs > Long.MAX_VALUE / 1000L) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.scene_grid)
                .setMessage(R.string.scene_local_only)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val entries = SceneCueIndex.sampleTimes(durationMs)
        val frames = arrayOfNulls<Bitmap>(entries.size)
        val (wrapper, content) = body(activity)
        val status = message(activity, R.string.scene_grid_loading)
        val grid = GridView(activity).apply {
            numColumns = 2
            horizontalSpacing = dp(activity, 8)
            verticalSpacing = dp(activity, 8)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
        }
        content.addView(status, LinearLayout.LayoutParams(-1, -2))
        content.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.scene_grid)
            .setView(wrapper)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        val adapter = object : BaseAdapter() {
            override fun getCount() = entries.size
            override fun getItem(position: Int) = entries[position]
            override fun getItemId(position: Int) = entries[position]
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tile = convertView as? LinearLayout ?: LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    addView(ImageView(activity).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(UiColors.surface2(activity))
                    }, LinearLayout.LayoutParams(-1, dp(activity, 70)))
                    addView(TextView(activity).apply {
                        gravity = Gravity.CENTER
                        setTextColor(UiColors.text(activity))
                    }, LinearLayout.LayoutParams(-1, dp(activity, 30)))
                }
                val time = formatTime(entries[position])
                tile.contentDescription = activity.getString(R.string.scene_jump_timestamp, time)
                (tile.getChildAt(0) as ImageView).setImageBitmap(frames[position])
                (tile.getChildAt(1) as TextView).text = time
                return tile
            }
        }
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, at, _ ->
            val time = entries.getOrNull(at) ?: return@setOnItemClickListener
            dialog.dismiss()
            onSeek(time)
        }

        val worker = Executors.newSingleThreadExecutor()
        closeOnStop(activity, dialog) { worker.shutdownNow() }
        worker.execute {
            val retriever = MediaMetadataRetriever()
            var successful = 0
            try {
                retriever.setDataSource(activity, video)
                val canRead = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 || run {
                    // API 26 cannot ask the decoder to scale before allocation.
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    w > 0 && h > 0 && w.toLong() * h <= 2_073_600L
                }
                if (canRead) for ((index, time) in entries.withIndex()) {
                    if (Thread.currentThread().isInterrupted) break
                    val frame = try { readFrame(retriever, time) } catch (_: Exception) { null } ?: continue
                    successful++
                    activity.runOnUiThread {
                        if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                            frames[index] = frame
                            adapter.notifyDataSetChanged()
                        } else frame.recycle()
                    }
                }
            } catch (_: Exception) {
                // Leave the timestamp grid usable when a saved video cannot be decoded.
            } finally {
                runCatching { retriever.release() }
            }
            val complete = successful == entries.size
            activity.runOnUiThread {
                if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                    status.setText(if (complete) R.string.scene_grid_hint else R.string.scene_grid_partial)
                }
            }
        }
    }

    private fun readFrame(r: MediaMetadataRetriever, timeMs: Long): Bitmap? {
        val us = timeMs * 1_000
        val mode = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            return r.getScaledFrameAtTime(us, mode, 192, 108)
        }
        val raw = r.getFrameAtTime(us, mode) ?: return null
        // Preserve aspect ratio on API 26 and release the large source immediately.
        try {
            val scale = minOf(192f / raw.width, 108f / raw.height, 1f)
            val width = (raw.width * scale).toInt().coerceAtLeast(1)
            val height = (raw.height * scale).toInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(raw, width, height, true).also {
                if (it !== raw) raw.recycle()
            }
        } catch (e: RuntimeException) {
            raw.recycle()
            throw e
        }
    }

    private fun readCues(activity: AppCompatActivity, sidecar: Uri): ReadResult {
        if (!isLocalUri(sidecar)) return ReadResult(error = R.string.scene_read_error)
        return try {
            val buffer = ByteArray(SceneCueIndex.MAX_BYTES + 1)
            val length = activity.contentResolver.openInputStream(sidecar)?.use { stream ->
                var offset = 0
                while (offset < buffer.size) {
                    if (Thread.currentThread().isInterrupted) return ReadResult(error = R.string.scene_read_error)
                    val n = stream.read(buffer, offset, buffer.size - offset)
                    if (n < 0) break
                    if (n == 0) break
                    offset += n
                }
                offset
            } ?: return ReadResult(error = R.string.scene_read_error)
            if (length > SceneCueIndex.MAX_BYTES) return ReadResult(error = R.string.scene_too_large)
            val cues = SceneCueIndex.parse(SceneCueIndex.decodeUtf8(buffer, length))
            if (cues.isEmpty()) ReadResult(error = R.string.scene_no_cues) else ReadResult(cues = cues)
        } catch (_: Exception) {
            ReadResult(error = R.string.scene_read_error)
        }
    }

    fun isLocalUri(uri: Uri): Boolean = uri.scheme == "content" || uri.scheme == "file"

    private fun dp(activity: AppCompatActivity, value: Int): Int =
        (value * activity.resources.displayMetrics.density + .5f).toInt()

    private fun body(activity: AppCompatActivity): Pair<LinearLayout, LinearLayout> {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 6), dp(activity, 20), 0)
        }
        // A bounded height gives the results room while allowing nearby dialog controls
        // to stay visible on short landscape displays.
        val height = minOf(dp(activity, 340), (activity.resources.displayMetrics.heightPixels * .46f).toInt())
        val wrapper = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(content, LinearLayout.LayoutParams(-1, height))
        }
        return wrapper to content
    }

    private fun message(activity: AppCompatActivity, textId: Int) = TextView(activity).apply {
        setText(textId)
        setPadding(0, dp(activity, 6), 0, dp(activity, 8))
        setTextColor(UiColors.muted(activity))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun closeOnStop(
        activity: AppCompatActivity,
        dialog: androidx.appcompat.app.AlertDialog,
        cleanup: () -> Unit,
    ) {
        val observer = object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { dialog.dismiss() }
        }
        activity.lifecycle.addObserver(observer)
        dialog.setOnDismissListener {
            activity.lifecycle.removeObserver(observer)
            cleanup()
        }
    }
}
