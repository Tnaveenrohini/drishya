"""Log playback facts from the disposable Android QA copy only."""
from pathlib import Path
p=Path('app/src/main/java/com/drishya/player/CompareVideoActivity.kt')
s=p.read_text()
tick='''            updateUi()
            main.postDelayed(this, TICK_MS)'''
obs='''            val leftSample = players[0]
            val rightSample = players[1]
            if (leftSample?.isPlaying == true && rightSample?.isPlaying == true &&
                kotlin.math.abs(leftSample.currentPosition - rightSample.currentPosition) <= 450L
            ) {
                android.util.Log.i("NexCompareQA", "BOTH_PLAYING " +
                    leftSample.currentPosition + "," + rightSample.currentPosition)
            }
'''
assert s.count(tick)==1
s=s.replace(tick,obs+tick)
needle='''    private fun togglePlayback() {
        if (wantsPlay) {
            wantsPlay = false'''
assert s.count(needle)==1
s=s.replace(needle,needle+'''
            android.util.Log.i("NexCompareQA", "USER_PAUSED")
''')
p.write_text(s)
