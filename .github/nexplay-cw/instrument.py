from pathlib import Path
import sys

markers = {
    'SplashActivity': ('        super.onCreate(savedInstanceState)\n', 'OPEN'),
    'MainActivity': ('                loaded = true\n                render()\n', 'LIBRARY'),
    'PlayerActivity': ('        override fun onRenderedFirstFrame() {\n', 'FIRST_FRAME'),
}
seed = """
        if (intent.getBooleanExtra("nexbench_seed", false)) {
            // Verify the one-play end state, not the default looping behavior.
            check(getSharedPreferences(Prefs.SETTINGS, MODE_PRIVATE).edit()
                .putInt("play_mode", PlayerHolder.MODE_OFF).commit())
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, "NexPlayContinueFixture.mp4")
                put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "Movies/NexPlayBenchmark")
                put(android.provider.MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = checkNotNull(contentResolver.insert(
                android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
            assets.open("nexbench.mp4").use { video ->
                checkNotNull(contentResolver.openOutputStream(uri)).use { video.copyTo(it) }
            }
            values.clear()
            values.put(android.provider.MediaStore.Video.Media.IS_PENDING, 0)
            check(contentResolver.update(uri, values, null, null) == 1)
            android.util.Log.i("NexBench", "SEED=1")
        }
"""
for root in map(Path, sys.argv[1:]):
    assets = root / 'app/src/debug/assets'
    assets.mkdir(parents=True, exist_ok=True)
    for activity, (needle, label) in markers.items():
        path = root / f'app/src/main/java/com/drishya/player/{activity}.kt'
        text = path.read_text()
        assert text.count(needle) == 1, path
        condition = 'if (allVideos.isNotEmpty()) ' if label == 'LIBRARY' else ''
        marker = f'            {condition}android.util.Log.i("NexBench", "{label}=" + android.os.SystemClock.elapsedRealtime())\n'
        path.write_text(text.replace(needle, needle + (seed if label == 'OPEN' else '') + marker, 1))

    # For the emulator fixture only, use the existing back-arrow click listener
    # without racing the player's transient controls or device orientation.
    path = root / 'app/src/main/java/com/drishya/player/PlayerActivity.kt'
    text = path.read_text()
    seek = '        p.setMediaItems(items, pendingIndex, pos)\n'
    finish = '            if (playbackState == Player.STATE_ENDED) {\n'
    frame = '        override fun onRenderedFirstFrame() {\n'
    listener = '    private fun applyPending() {\n'
    assert all(text.count(needle) == 1 for needle in (seek, finish, frame, listener))
    text = text.replace(listener, '    private var nexCwQaNewPlayback = false\n\n' + listener)
    text = text.replace(seek, seek + """
        nexCwQaNewPlayback = pos == 0L
        android.util.Log.i("NexBench", "SEEK=" + pos)
""")
    text = text.replace(frame, frame + """
            if (nexCwQaNewPlayback) {
                nexCwQaNewPlayback = false
                handler.postDelayed({
                    findViewById<View>(R.id.btn_back).performClick()
                    android.util.Log.i("NexBench", "EXIT_EARLY=1")
                }, 9_000L)
            }
""")
    text = text.replace(finish, finish + """
                android.util.Log.i("NexBench", "ENDED=1")
                handler.postDelayed({
                    findViewById<View>(R.id.btn_back).performClick()
                    android.util.Log.i("NexBench", "EXIT_DONE=1")
                }, 200L)
""")
    path.write_text(text)
