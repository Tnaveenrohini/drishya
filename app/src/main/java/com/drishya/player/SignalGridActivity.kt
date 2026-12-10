package com.drishya.player

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import org.libtorrent4j.TorrentFlags

/** The selected Signal Grid layout. Playback and transfers stay on the existing native services. */
@OptIn(UnstableApi::class)
class SignalGridActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private var mode = "video"
    private var ready = false
    private var visible = false
    private var queryRunning = false
    private var videos = emptyList<Video>()
    private var nextVideos = emptyList<Video>()
    private var songs = emptyList<Track>()
    private var nextSongs = emptyList<Track>()
    private var featuredVideo: Video? = null
    private var transfers = TransferState()
    private val worker = Executors.newSingleThreadExecutor()
    private val ticker = object : Runnable {
        override fun run() {
            if (!visible || isDestroyed) return
            if (mode == "downloads") refreshAsync(loadMedia = false)
            else paint()
            web.postDelayed(this, 1050L)
        }
    }

    private data class Transfer(val name: String, val info: String, val progress: Int, val rate: Long = 0,
        val upload: Long = 0, val eta: String = "", val hash: String? = null, val uri: Uri? = null,
        val paused: Boolean = false, val complete: Boolean = false, val torrent: Boolean = false,
        val seeding: Boolean = false, val playable: Boolean = false)
    private data class TransferState(val pending: List<Transfer> = emptyList(), val saved: List<Transfer> = emptyList())

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshAsync(loadMedia = true)
    }
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        if (mode == "music") launchMusic(listOf(Track(uri, fileName(uri), "", "", 0)), 0)
        else launchVideo(listOf(Video(uri, fileName(uri), 0, 0, "", null)), 0)
    }
    private fun fileName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()?.take(100) ?: "Local file"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = savedInstanceState?.getString("mode")?.takeIf { it in setOf("video","music","downloads") } ?: "video"
        window.decorView.setBackgroundColor(0xFF0E1512.toInt())
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        web = WebView(this).apply {
            setBackgroundColor(0xFF0E1512.toInt())
            settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                domStorageEnabled = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    if (request.isForMainFrame && u.scheme == "signal" && u.host == "ui") {
                        action(u.lastPathSegment.orEmpty(), u.getQueryParameter("pct")?.toIntOrNull()?.coerceIn(0,100))
                    }
                    return true
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (url.startsWith("https://signal.invalid/")) {
                        ready = true
                        paint()
                    }
                }
            }
        }
        setContentView(web)
        UiKit.fitSystemBars(web)
        val fragments = listOf("Video","Music","Downloads").joinToString("") { section ->
            assets.open("signal/05-Signal-Grid-$section.svg").bufferedReader().use { it.readText() }
                .replaceFirst("<svg ", "<svg id=\"${section.lowercase()}\" hidden=\"hidden\" ")
        }
        val page = assets.open("signal/dashboard.html").bufferedReader().use { it.readText() }
        web.loadDataWithBaseURL("https://signal.invalid/home", page.replace("@@SCREENS@@", fragments), "text/html", "utf-8", null)
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("mode",mode) }
    override fun onStart() { super.onStart(); visible = true; refreshAsync(true); web.post(ticker) }
    override fun onStop() { visible = false; web.removeCallbacks(ticker); super.onStop() }
    override fun onDestroy() { worker.shutdownNow(); web.destroy(); super.onDestroy() }

    private fun refreshAsync(loadMedia: Boolean) {
        if (queryRunning || isDestroyed || !visible) return
        queryRunning = true
        val downloads = mode == "downloads"
        worker.execute {
            val newMedia: Triple<List<Video>, List<Track>, List<Video>>? = if (loadMedia) {
                val vid = runCatching { VideoRepository.load(this).filterNot { Privacy.isPrivate(this,it.uri.toString()) } }.getOrDefault(emptyList())
                val aud = runCatching { AudioRepository.load(this).filterNot { Privacy.isPrivate(this,it.uri.toString()) } }.getOrDefault(emptyList())
                Triple(vid, aud, runCatching { Library.recent(this,vid) }.getOrDefault(emptyList()))
            } else null
            val dl = if (downloads) readTransfers() else null
            runOnUiThread {
                queryRunning = false
                if (isDestroyed || !visible) return@runOnUiThread
                newMedia?.let { (v,a,rec) ->
                    videos = v; songs = a
                    featuredVideo = rec.firstOrNull() ?: v.firstOrNull()
                    nextVideos = (rec + v).distinctBy { it.uri }.filter { it.uri != featuredVideo?.uri }.take(2)
                }
                dl?.let { transfers = it }
                paint()
            }
        }
    }

    private fun readTransfers(): TransferState {
        val all = mutableListOf<Transfer>()
        runCatching { TorrentEngine.ensure(this) }
        for (h in TorrentEngine.handles) runCatching {
            if (!h.isValid) return@runCatching
            val st = runCatching { h.status() }.getOrNull()
            val done = TorrentEngine.isReady(h,st)
            val paused = (st?.flags()?.and_(TorrentFlags.PAUSED)?.to_int() ?: 0) != 0
            val pct = if(done)100 else (((st?.progress() ?: 0f)*100).toInt()).coerceIn(0,100)
            val size = st?.totalWanted() ?: 0
            val soFar = st?.totalWantedDone() ?: 0
            val rate = (st?.downloadPayloadRate() ?: 0).toLong().coerceAtLeast(0)
            val up = (st?.uploadPayloadRate() ?: 0).toLong().coerceAtLeast(0)
            val eta = if (!done && !paused && rate > 0 && size > soFar) formatTime((size-soFar)/rate*1000) else ""
            val meta = when {
                done -> "Torrent · Ready"
                paused -> "Torrent · Paused"
                size > 0 -> "Torrent · ${formatSize(soFar)} / ${formatSize(size)}"
                else -> "Torrent · Waiting for metadata"
            }
            val name = TorrentText.clean(h.name ?: st?.name() ?: "Torrent")
            all += Transfer(name,meta,pct,rate,up,eta,TorrentEngine.hex(h),paused=paused,complete=done,torrent=true,
                seeding=done && !paused && st?.state()==org.libtorrent4j.TorrentStatus.State.SEEDING,
                playable=done && TorrentEngine.mainMedia(h)?.isFile==true)
        }
        runCatching {
            FetchService.listJobs(this).filter { it.state != FetchService.FAILED }.forEach {
                val done=it.state==FetchService.DONE && it.uri!=null
                all += Transfer(it.name, if(done)"Social · Ready" else "Social · ${it.progress}%",it.progress,uri=it.uri,complete=done,playable=done)
            }
            val ids=DownloadStore.ids(this)
            val dm=getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            if (ids.isNotEmpty()) dm.query(DownloadManager.Query().setFilterById(*ids.toLongArray()))?.use { cur ->
                fun col(name:String)=cur.getColumnIndexOrThrow(name)
                while(cur.moveToNext()){
                    val status=cur.getInt(col(DownloadManager.COLUMN_STATUS))
                    if(status==DownloadManager.STATUS_FAILED) continue
                    val id=cur.getLong(col(DownloadManager.COLUMN_ID))
                    val name=cur.getString(col(DownloadManager.COLUMN_TITLE)) ?: "Download"
                    val n=cur.getLong(col(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total=cur.getLong(col(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val done=status==DownloadManager.STATUS_SUCCESSFUL
                    val pct=if(done)100 else if(total>0)(n.toDouble()/total*100).toInt().coerceIn(0,100) else 0
                    all += Transfer(name,if(done)"Social · Ready" else "Social · $pct%",pct,uri=if(done)dm.getUriForDownloadedFile(id) else null,complete=done,playable=done && (dm.getMimeTypeForDownloadedFile(id)?.let { it.startsWith("video/") || it.startsWith("audio/") } == true || name.substringAfterLast('.').lowercase() in setOf("mp4","mkv","webm","mov","m4v","mp3","m4a","flac","wav")))
                }
            }
        }
        return TransferState(all.filterNot { it.complete },all.filter { it.complete })
    }

    private fun mediaPermission(): String = if(Build.VERSION.SDK_INT<33) Manifest.permission.READ_EXTERNAL_STORAGE
      else if(mode=="music") Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_MEDIA_VIDEO
    private fun hasMedia(): Boolean = checkSelfPermission(mediaPermission()) == PackageManager.PERMISSION_GRANTED ||
      (mode=="video" && Build.VERSION.SDK_INT>=34 &&
        checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)==PackageManager.PERMISSION_GRANTED)
    private fun scanOrOpen() {
        val choices = if(hasMedia()) arrayOf("Open a file","Refresh library") else arrayOf("Open a file","Allow library access")
        MaterialAlertDialogBuilder(this).setTitle(if(mode=="music")"Local music" else "Local videos")
            .setItems(choices){_,i-> if(i==0)openFile.launch(arrayOf(if(mode=="music")"audio/*" else "video/*"))
                 else if(hasMedia())refreshAsync(true) else permission.launch(mediaPermission()) }.show()
    }

    private fun isMusic(): Boolean {
        val item = PlayerHolder.peek()?.currentMediaItem ?: return false
        return item.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC && !Privacy.isPrivate(this, item.mediaId)
    }
    private fun paint() {
        if(!ready || isDestroyed)return
        val f=JSONObject()
        fun set(i:Int,value:Any?) { f.put(i.toString(),value ?: "") }
        var progress=0f
        when(mode){
            "video"->{
                val v=featuredVideo
                val resume=v?.let { getSharedPreferences(Prefs.RESUME,MODE_PRIVATE).getLong(it.uri.toString(),0L) } ?: 0L
                set(2,"OFFLINE");set(3,v?.quality ?: "LOCAL")
                set(4,v?.name ?: "Open a local video");set(5,formatTime(resume));set(6,formatTime(v?.durationMs ?: 0L))
                progress=if(v!=null && v.durationMs>0)(resume.toDouble()/v.durationMs).toFloat().coerceIn(0f,1f) else 0f
                set(12,if(videos.isEmpty())"Browse files" else "${videos.size} videos")
                for(i in 0..1){val x=nextVideos.getOrNull(i);set(13+2*i,x?.name ?: if(i==0)"No videos in queue" else "");set(14+2*i,x?.let { listOfNotNull(it.quality,formatTime(it.durationMs)).joinToString(" · ") } ?: if(i==0)"Search or open a file" else "")}
            }
            "music"->{
                val p=PlayerHolder.peek()?.takeIf{isMusic()}
                val played=p?.currentMediaItem?.mediaId
                val featured=songs.firstOrNull()
                nextSongs=songs.filter{it.uri.toString() != (played ?: featured?.uri?.toString())}.take(3)
                set(2,if(p?.isPlaying==true)"LIVE PLAYBACK" else "LOCAL AUDIO")
                set(3,p?.mediaMetadata?.title ?: featured?.title ?: "Open a local song")
                set(4,"${formatTime(p?.currentPosition ?: 0)} / ${formatTime((p?.duration ?: featured?.durationMs ?: 0).coerceAtLeast(0))}")
                set(8,"${nextSongs.size} tracks")
                for(i in 0..2){val x=nextSongs.getOrNull(i);set(9+2*i,x?.title ?: if(i==0)"No tracks in queue" else "");set(10+2*i,x?.let { listOf(it.artist,formatTime(it.durationMs)).filter(String::isNotBlank).joinToString(" · ") } ?: "")}
            }
            "downloads"->{
                val a=transfers.pending;val b=transfers.saved;val first=a.getOrNull(0);val second=a.getOrNull(1);val done=b.firstOrNull()
                val dl=a.sumOf{it.rate};val up=(a+b).sumOf{it.upload}
                set(6,String.format(Locale.US,"%.2f",dl/1_000_000.0));set(8,String.format(Locale.US,"%.2f",up/1_000_000.0));set(10,a.size)
                val cm=getSystemService(android.net.ConnectivityManager::class.java)
                val net=cm?.getNetworkCapabilities(cm.activeNetwork)
                set(13,when {
                    net==null -> "Offline"
                    net.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    net.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
                    else -> "Connected"
                })
                set(14,first?.name ?: "No active transfers");set(15,first?.info ?: "Add a torrent or social link")
                set(16,first?.let{ listOfNotNull("${it.progress}%", if(it.rate>0)formatSize(it.rate)+"/s" else null, it.eta.takeIf(String::isNotBlank)?.let{e->"$e left"}).joinToString(" · ") } ?: "")
                set(17,second?.name ?: "");set(18,second?.info ?: "")
                set(20,"${b.size} files");set(21,done?.name ?: "No saved files");set(22,done?.info ?: "")
                progress=(first?.progress ?: 0)/100f
            }
        }
        val playingAudio=PlayerHolder.peek()?.takeIf { isMusic() }
        val payload=JSONObject().put("mode",mode).put("fields",f).put("progress",progress.toDouble())
            .put("playing",playingAudio?.isPlaying==true)
        if (mode=="video") payload.put("hasVideo",featuredVideo!=null)
        if(playingAudio!=null){
            payload.put("mini",JSONObject().put("title",playingAudio.mediaMetadata.title?.toString() ?: "Now playing")
                .put("artist",playingAudio.mediaMetadata.artist?.toString() ?: "")
                .put("playing",playingAudio.isPlaying))
        }
        if(mode=="downloads"){
            val arr=org.json.JSONArray()
            transfers.pending.take(2).forEach { item ->
                arr.put(JSONObject().put("name",item.name).put("info",item.info).put("pct",item.progress)
                    .put("speed",if(item.rate>0)formatSize(item.rate)+"/s" else "—")
                    .put("eta",item.eta.ifBlank{"—"})
                    .put("action",if(!item.torrent)"Manage" else if(item.paused)"Resume" else "Pause"))
            }
            payload.put("active",arr)
            transfers.saved.firstOrNull()?.let { item ->
                payload.put("completed",JSONObject().put("name",item.name).put("info",item.info)
                    .put("seeding",item.seeding).put("playable",item.playable))
            }
        }
        web.evaluateJavascript("window.renderSignal && window.renderSignal(JSON.parse(${JSONObject.quote(payload.toString())}))",null)
    }

    private fun action(key:String, pct:Int?) {
        if (key in setOf("video","music","downloads")) {
            if(mode!=key){ mode=key; paint(); refreshAsync(mode!="downloads");web.scrollTo(0,0) }
            return
        }
        when(key){
            "search","allvideo","allmusic"-> browse()
            "featured","tracks","speed","audio","fit","seekvideo"->{
                val v=featuredVideo
                if (v==null) scanOrOpen()
                else launchVideo(listOf(v)+nextVideos,0,key,pct)
            }
            "video0","video1"-> nextVideos.getOrNull(key.last().digitToInt())?.let { v->
                launchVideo(nextVideos,nextVideos.indexOf(v))
            } ?: scanOrOpen()
            "music0","music1","music2"->{
                val i=key.last().digitToInt()
                if(i in nextSongs.indices)launchMusic(nextSongs,i) else scanOrOpen()
            }
            "togglemusic"-> {
                val p=PlayerHolder.peek()?.takeIf{isMusic()}
                if(p==null && songs.isNotEmpty())launchMusic(songs,0)
                else if(p!=null){if(p.isPlaying)p.pause() else p.play();paint()} else scanOrOpen()
            }
            "seekmusic"->{
                val p=PlayerHolder.peek()?.takeIf{isMusic()}
                if(p!=null && pct!=null && p.duration>0){p.seekTo(p.duration*pct/100);paint()}
                else if(p!=null)startActivity(Intent(this,MusicActivity::class.java))
                else if(songs.isNotEmpty())launchMusic(songs,0) else scanOrOpen()
            }
            "mini","miniqueue"->{
                if(isMusic())startActivity(Intent(this,MusicActivity::class.java)
                    .putExtra("signal_music_tool",if(key=="miniqueue")"queue" else null))
            }
            "equalizer","sleep"->{
                if(isMusic())startActivity(Intent(this,MusicActivity::class.java).putExtra("signal_music_tool",key))
                else if(songs.isNotEmpty())launchMusic(songs,0,key) else scanOrOpen()
            }
            "torrent","add"->downloader(DownloaderActivity.TAB_TORRENT)
            "social"->downloader(DownloaderActivity.TAB_LINK)
            "down0","down1"-> {val item=transfers.pending.getOrNull(key.last().digitToInt())
                if(item?.hash!=null){runCatching{val h=TorrentEngine.find(item.hash);if(item.paused)h?.resume() else h?.pause()};refreshAsync(false)}
                else downloader(DownloaderActivity.TAB_LINK)}
            "done"->{val item=transfers.saved.firstOrNull()
                if(item?.hash!=null)downloader(DownloaderActivity.TAB_TORRENT,item.hash.takeIf{item.playable})
                else if(item?.uri!=null && item.playable)startActivity(Intent(this,PlayerActivity::class.java).setData(item.uri).setAction(Intent.ACTION_VIEW))
                else downloader(DownloaderActivity.TAB_LINK)}
        }
    }
    private fun downloader(tab:Int,hash:String?=null){
        val i=Intent(this,DownloaderActivity::class.java).putExtra(DownloaderActivity.EXTRA_TAB,tab)
        if(hash!=null)i.putExtra(TorrentEngine.EXTRA_PLAY_HASH,hash)
        startActivity(i)
    }
    private fun browse(){
        val music=mode=="music"
        val names=if(music)songs.map{it.title} else videos.map{it.name}
        if(names.isEmpty()){scanOrOpen();return}
        val input=EditText(this).apply{hint=if(music)"Search songs" else "Search videos";isSingleLine=true}
        val list=android.widget.ListView(this)
        val container=android.widget.LinearLayout(this).apply{
            orientation=android.widget.LinearLayout.VERTICAL
            val pad=(resources.displayMetrics.density*20).toInt()
            setPadding(pad,0,pad,0)
            addView(input);addView(list,android.widget.LinearLayout.LayoutParams(-1,(resources.displayMetrics.density*285).toInt()))
        }
        var indexes=names.indices.take(300)
        fun update(q:String){indexes=names.indices.filter{names[it].contains(q,true)}.take(300)
           list.adapter=ArrayAdapter(this,android.R.layout.simple_list_item_1,indexes.map{names[it]}) }
        update("")
        input.addTextChangedListener(object:android.text.TextWatcher{
          override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
          override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){update(s.toString())}
          override fun afterTextChanged(s:android.text.Editable?){}
        })
        val dialog=MaterialAlertDialogBuilder(this).setTitle(if(music)"Music library" else "Video library").setView(container)
            .setNeutralButton("Options"){_,_->scanOrOpen()}.setNegativeButton(android.R.string.cancel,null).show()
        list.setOnItemClickListener{_,_,position,_->
            val at=indexes.getOrNull(position) ?: return@setOnItemClickListener
            dialog.dismiss()
            if(music)launchMusic(songs,at) else launchVideo(videos,at)
        }
    }
    private fun launchVideo(items:List<Video>,index:Int,control:String?=null,pct:Int?=null){
        if(index !in items.indices)return
        val from=(index-30).coerceAtLeast(0);val to=(index+61).coerceAtMost(items.size);val xs=items.subList(from,to)
        val i=Intent(this,PlayerActivity::class.java)
            .putStringArrayListExtra(PlayerActivity.EXTRA_URIS,ArrayList(xs.map{it.uri.toString()}))
            .putStringArrayListExtra(PlayerActivity.EXTRA_TITLES,ArrayList(xs.map{it.name}))
            .putExtra(PlayerActivity.EXTRA_SIZES,xs.map{it.sizeBytes}.toLongArray())
            .putExtra(PlayerActivity.EXTRA_INDEX,index-from)
        if(control in setOf("tracks","speed","audio","fit"))i.putExtra("signal_control",true).putExtra("signal_control_name",control)
        if(control=="seekvideo" && pct!=null)i.putExtra("signal_start_percent",pct)
        startActivity(i)
    }
    private fun launchMusic(items:List<Track>,index:Int,tool:String?=null){
        if(index !in items.indices)return
        val from=(index-30).coerceAtLeast(0);val to=(index+61).coerceAtMost(items.size);val xs=items.subList(from,to)
        startActivity(Intent(this,MusicActivity::class.java)
            .putStringArrayListExtra(PlayerActivity.EXTRA_URIS,ArrayList(xs.map{it.uri.toString()}))
            .putStringArrayListExtra(PlayerActivity.EXTRA_TITLES,ArrayList(xs.map{it.title}))
            .putStringArrayListExtra(PlayerActivity.EXTRA_ARTISTS,ArrayList(xs.map{it.artist}))
            .putExtra(EXTRA_DURATIONS_KEY,xs.map{it.durationMs}.toLongArray())
            .putExtra(PlayerActivity.EXTRA_INDEX,index-from)
            .putExtra(PlayerActivity.EXTRA_AUDIO,true)
            .putExtra("signal_music_tool",tool))
    }
}
