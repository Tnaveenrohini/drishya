package com.drishya.player

import android.content.Intent
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.bumptech.glide.Glide
import kotlin.math.abs

/** Same native mini-player treatment in the library and the existing Downloads screen. */
@OptIn(UnstableApi::class)
internal class ClassicMusicMini(
    private val activity: AppCompatActivity,
    private val bar: View,
    private val art: ImageView,
    private val name: TextView,
    private val artist: TextView,
    private val play: ImageButton,
    private val canShow: () -> Boolean,
    private val onUnavailable: () -> Unit,
) : DefaultLifecycleObserver {
    private var attached: ExoPlayer? = null
    private var hasBinding = false
    private var lastId: String? = null
    private var artSignature: Int? = null
    private val listener=object: Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!showIfAvailable() && hasBinding) {
                hasBinding = false
                onUnavailable()
            }
        }
    }
    private val gesture = GestureDetector(activity, object: GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { bar.performClick(); return true }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (e1 == null) return false
            val dy = e1.y-e2.y
            if(dy < 24f*activity.resources.displayMetrics.density || dy < abs(e2.x-e1.x)) return false
            open(queue=true)
            return true
        }
    })

    init { activity.lifecycle.addObserver(this) }

    private fun current(): ExoPlayer? {
        if (!canShow() || KidsMode.on(activity)) return null
        val p=PlayerHolder.peek() ?: return null
        val item=p.currentMediaItem ?: return null
        return p.takeIf { item.mediaMetadata.mediaType==MediaMetadata.MEDIA_TYPE_MUSIC &&
            !Privacy.isPrivate(activity,item.mediaId) }
    }

    private fun open(queue:Boolean) {
        if(current()==null)return
        activity.startActivity(Intent(activity,MusicActivity::class.java)
            .putExtra(MusicActivity.EXTRA_CLASSIC_SHOW_QUEUE,queue))
    }

    fun showIfAvailable(): Boolean {
        val p=current() ?: run { bar.setOnTouchListener(null);return false }
        hasBinding=true
        val metadata=p.mediaMetadata
        val id=p.currentMediaItem?.mediaId
        bar.visibility=View.VISIBLE
        name.text=metadata.title ?: activity.getString(R.string.now_playing)
        artist.text=metadata.artist?.takeIf { it.isNotBlank() } ?: activity.getString(R.string.now_playing)
        val bytes=metadata.artworkData?.takeIf { it.isNotEmpty() && it.size<=2_000_000 }
        val sig=bytes?.contentHashCode()
        if(lastId!=id || artSignature!=sig){
            Glide.with(art).clear(art)
            art.setPadding(0,0,0,0)
            art.imageTintList=null
            if(bytes!=null){
                art.scaleType=ImageView.ScaleType.CENTER_CROP
                Glide.with(art).load(bytes).centerCrop().placeholder(R.drawable.ic_music).into(art)
            }else{
                val pad=(10f*activity.resources.displayMetrics.density).toInt()
                art.setPadding(pad,pad,pad,pad)
                art.scaleType=ImageView.ScaleType.FIT_CENTER
                art.setImageResource(R.drawable.ic_music)
            }
            lastId=id;artSignature=sig
        }
        bar.setOnClickListener { open(queue=false) }
        bar.setOnTouchListener { _,event -> gesture.onTouchEvent(event); true }
        play.setImageResource(if(p.playWhenReady)R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription=activity.getString(if(p.playWhenReady)R.string.play_pause else R.string.play)
        play.setOnClickListener {
            val player=current() ?: return@setOnClickListener
            if(player.playWhenReady)player.pause() else{
                if(player.playbackState==Player.STATE_ENDED)player.seekTo(0L)
                player.play()
            }
            showIfAvailable()
        }
        return true
    }

    fun resetBinding() {
        hasBinding=false
        lastId=null
        artSignature=null
        bar.setOnTouchListener(null)
    }

    override fun onResume(owner:LifecycleOwner) {
        if(attached!==PlayerHolder.peek()){
            attached?.removeListener(listener)
            attached=PlayerHolder.peek()
            attached?.addListener(listener)
        }
        if(!showIfAvailable() && hasBinding){resetBinding();onUnavailable()}
    }

    override fun onPause(owner:LifecycleOwner) {
        attached?.removeListener(listener)
        attached=null
    }

    companion object {
        fun attachToDownloads(activity:AppCompatActivity) {
            val content=activity.findViewById<ViewGroup>(android.R.id.content)
            val root=content.getChildAt(0) as? LinearLayout ?: return
            val bar=LayoutInflater.from(activity).inflate(R.layout.classic_music_mini,root,false)
            root.addView(bar)
            ClassicMusicMini(activity,bar,bar.findViewById(R.id.mini_thumb),bar.findViewById(R.id.mini_title),
                bar.findViewById(R.id.mini_sub),bar.findViewById(R.id.mini_play),{true},{bar.visibility=View.GONE})
        }
    }
}
