from pathlib import Path
import sys

markers = {
    'SplashActivity': ('        super.onCreate(savedInstanceState)\n', 'OPEN'),
    'MainActivity': ('                loaded = true\n                render()\n', 'LIBRARY'),
    'PlayerActivity': ('        override fun onRenderedFirstFrame() {\n', 'FIRST_FRAME'),
}
seed = """
        if (intent.getBooleanExtra("nexbench_seed", false)) {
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

    path = root / 'app/src/main/java/com/drishya/player/PlayerActivity.kt'
    text = path.read_text()
    seek = '        p.setMediaItems(items, pendingIndex, pos)\n'
    finish = '            if (playbackState == Player.STATE_ENDED) {\n'
    assert text.count(seek) == 1 and text.count(finish) == 1
    text = text.replace(seek, seek + '        android.util.Log.i("NexBench", "SEEK=" + pos)\n')
    text = text.replace(finish, finish + '                android.util.Log.i("NexBench", "ENDED=1")\n')
    path.write_text(text)
