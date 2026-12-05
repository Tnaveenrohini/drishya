from pathlib import Path
import sys

markers = {
    'SplashActivity': ('        super.onCreate(savedInstanceState)\n', 'OPEN'),
    'MainActivity': ('                loaded = true\n                render()\n', 'LIBRARY'),
    'PlayerActivity': ('        override fun onRenderedFirstFrame() {\n', 'FIRST_FRAME'),
}
for root in map(Path, sys.argv[1:]):
    for activity, (needle, label) in markers.items():
        path = root / f'app/src/main/java/com/drishya/player/{activity}.kt'
        text = path.read_text()
        assert text.count(needle) == 1, path
        condition = 'if (allVideos.isNotEmpty()) ' if label == 'LIBRARY' else ''
        marker = f'            {condition}android.util.Log.i("NexBench", "{label}=" + android.os.SystemClock.elapsedRealtime())\n'
        path.write_text(text.replace(needle, needle + marker, 1))
