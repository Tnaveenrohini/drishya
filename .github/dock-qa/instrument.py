from pathlib import Path
p=Path('app/src/main/java/com/drishya/player/DockAccent.kt')
s=p.read_text()
start='''        glide = ValueAnimator.ofFloat(0f, 1f).apply {'''
assert s.count(start)==1
s=s.replace(start,'''        android.util.Log.i("NexDockQA", "ANIM_START from=" + from + " target=" + rect + " scale=" + ValueAnimator.getDurationScale())
'''+start)
s=s.replace("        glide?.cancel()", '''        if (glide?.isRunning == true) android.util.Log.i("NexDockQA", "RETARGET pos=" + position + " target=" + rect + " animated=" + animated)
        glide?.cancel()''')
needle='''                invalidateSelf()
            }
            start()'''
assert s.count(needle)==1
p.write_text(s.replace(needle,'''                android.util.Log.i("NexDockQA", "FRAME f=" + f + " x=" + position.left)
                if (f > 0f && f < 1f && position.left != from.left && position.left != rect.left) {
                    android.util.Log.i("NexDockQA", "MID_GLIDE")
                }
'''+needle))
p=Path('app/src/main/java/com/drishya/player/MainActivity.kt')
s=p.read_text()
needle='''        val accent = dockAccent().color(context)
        val muted'''
assert s.count(needle)==1
p.write_text(s.replace(needle,'''        val accent = dockAccent().color(context)
        android.util.Log.i("NexDockQA", "COLOR=" + dockAccent().key + ":" + Integer.toHexString(accent))
        val muted'''))

p=Path('app/src/main/java/com/drishya/player/Adapters.kt')
s=p.read_text()
marker='this.text = t.label; textSize = 12f'
assert s.count(marker)==1
p.write_text(s.replace(marker, marker + """
                    post {
                        val count = lineCount
                        val ellipsized = (0 until count).any { (layout?.getEllipsisCount(it) ?: 0) > 0 }
                        android.util.Log.i("NexDockQA", (if (count == 1 && !ellipsized) "SINGLE_SHORTCUT " else "WRAP_SHORTCUT ") + t.label)
                    }
"""))
