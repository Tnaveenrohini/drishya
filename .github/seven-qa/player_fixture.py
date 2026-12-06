from pathlib import Path
p=Path('app/src/main/java/com/drishya/player/PlayerActivity.kt')
s=p.read_text()
needle='        if (i.getBooleanExtra("qa_pip_caption_fixture", false)) {'
assert s.count(needle)==1
s=s.replace(needle,'''        if (i.hasExtra("qa_seven_tool")) i.putExtra("qa_pip_caption_fixture", true)
'''+needle,1)
needle='            android.util.Log.i("NexPipQA", "video-frame")'
assert s.count(needle)==1
s=s.replace(needle,needle+'''
            val qaTool = intent.getStringExtra("qa_seven_tool")
            if (qaTool != null) {
                intent.removeExtra("qa_seven_tool")
                handler.postDelayed({
                    when (qaTool) {
                        "scene" -> {
                            val fixture = java.io.File(cacheDir, "scene-qa.srt")
                            fixture.writeText("1\\n00:00:07,000 --> 00:00:09,000\\nMoonlit ridge\\n")
                            subOriginal = Uri.fromFile(fixture)
                            startSceneSearch()
                        }
                        "grid" -> startSceneGrid()
                        "doctor" -> openPlaybackDoctor()
                    }
                }, 1500L)
            }
''',1)
needle='        showControls()\n    }\n\n    private fun attachSubtitle'
assert s.count(needle)==1
s=s.replace(needle,'''        android.util.Log.i("NexSevenQA", "SCENE_SEEK=" + position)
'''+needle,1)
p.write_text(s)
