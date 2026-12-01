package com.drishya.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.media3.common.MediaMetadata

/** Home-screen widget: shows what is playing, with previous · play/pause · next. */
class NexWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val p = PlayerHolder.peek()
        when (intent.action) {
            ACTION_TOGGLE -> p?.let { if (it.isPlaying) it.pause() else it.play() }
            ACTION_NEXT -> p?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
            ACTION_PREV -> p?.let { it.seekToPrevious() }
        }
        if (intent.action in listOf(ACTION_TOGGLE, ACTION_NEXT, ACTION_PREV)) update(context)
    }

    companion object {
        private const val ACTION_TOGGLE = "com.drishya.player.widget.TOGGLE"
        private const val ACTION_NEXT = "com.drishya.player.widget.NEXT"
        private const val ACTION_PREV = "com.drishya.player.widget.PREV"

        private fun broadcast(c: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            c, code, Intent(c, NexWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Redraw every NexPlay widget from the current player state. */
        fun update(context: Context) {
            val c = context.applicationContext
            val manager = AppWidgetManager.getInstance(c)
            val ids = try {
                manager.getAppWidgetIds(ComponentName(c, NexWidget::class.java))
            } catch (_: Exception) {
                return
            }
            if (ids.isEmpty()) return
            val v = RemoteViews(c.packageName, R.layout.widget_player)
            val p = PlayerHolder.peek()
            val item = p?.currentMediaItem
            // Open the right screen: music player for songs, the app otherwise
            val music = item?.mediaMetadata?.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC
            val openIntent = Intent(c, if (music) MusicActivity::class.java else MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val open = PendingIntent.getActivity(c, 10, openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_root, open)
            if (p == null || item == null) {
                v.setTextViewText(R.id.w_title, c.getString(R.string.app_name))
                v.setTextViewText(R.id.w_sub, c.getString(R.string.widget_idle))
                v.setImageViewResource(R.id.w_play, R.drawable.ic_w_play_white)
                listOf(R.id.w_prev, R.id.w_play, R.id.w_next).forEach { v.setOnClickPendingIntent(it, open) }
            } else {
                val meta = item.mediaMetadata
                v.setTextViewText(R.id.w_title, meta.title ?: c.getString(R.string.app_name))
                v.setTextViewText(R.id.w_sub, meta.artist ?: c.getString(R.string.now_playing))
                v.setImageViewResource(R.id.w_play, if (p.isPlaying) R.drawable.ic_w_pause_white else R.drawable.ic_w_play_white)
                v.setOnClickPendingIntent(R.id.w_play, broadcast(c, ACTION_TOGGLE, 1))
                v.setOnClickPendingIntent(R.id.w_next, broadcast(c, ACTION_NEXT, 2))
                v.setOnClickPendingIntent(R.id.w_prev, broadcast(c, ACTION_PREV, 3))
            }
            try {
                manager.updateAppWidget(ids, v)
            } catch (_: Exception) {
            }
        }
    }
}
