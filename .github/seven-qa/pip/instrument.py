"""Instrument the QA copy of PlayerActivity only; never ship this code."""
from pathlib import Path
p=Path('app/src/main/java/com/drishya/player/PlayerActivity.kt')
s=p.read_text()
marker='    private fun handleIntent(i: Intent) {\n'
assert s.count(marker)==1
s=s.replace(marker,marker+'''
        if (i.getBooleanExtra("qa_pip_caption_fixture", false)) {
            val fixture = java.io.File(cacheDir, "nexplay-pip-test.mp4")
            assets.open(fixture.name).use { src -> fixture.outputStream().use { src.copyTo(it) } }
            i.data = Uri.fromFile(fixture)
        }
''',1)
marker='        p.setMediaItems(items, pendingIndex, pos)\n'
assert s.count(marker)==1
s=s.replace(marker,'''
        if (first.mediaId.endsWith("/nexplay-pip-test.mp4")) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setPreferredTextLanguage("en").build()
        }
'''+marker,1)
marker='        applySubtitleStyle(inPip = isInPictureInPictureMode)\n'
assert s.count(marker)==1
s=s.replace(marker,marker+'''
        handler.postDelayed({
            val cue = player?.currentCues?.cues?.any {
                it.text?.contains("PIP CAPTION TEST") == true
            } == true
            val sv = activeView.subtitleView
            val position = intArrayOf(0, 0)
            sv?.getLocationOnScreen(position)
            android.util.Log.i("NexPipQA", "pip=$isInPictureInPictureMode cue=$cue " +
                "actual=${this.isInPictureInPictureMode} " +
                "bounds=${position[0]},${position[1]},${sv?.width ?: 0},${sv?.height ?: 0}")
        }, 1000)
''',1)
marker='        override fun onRenderedFirstFrame() {\n'
assert s.count(marker)==1
s=s.replace(marker,marker+'''
            android.util.Log.i("NexPipQA", "video-frame")
''',1)
# Keep initial caption wait robust against app selecting default language later.
marker='    private val listener = object : Player.Listener {\n'
if s.count(marker)!=1:
    raise RuntimeError('Expected one Player listener; locate and adapt if its name changed.')
s=s.replace(marker,marker+'''
        override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
            if (cueGroup.cues.any { it.text?.contains("PIP CAPTION TEST") == true }) {
                android.util.Log.i("NexPipQA", "caption-cue")
            }
        }
''',1)
p.write_text(s)
