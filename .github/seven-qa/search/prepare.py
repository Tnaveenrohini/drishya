"""Prepare disposable emulator fixtures. Run in a throwaway Android test checkout."""
from pathlib import Path
import subprocess

assets = Path("app/src/debug/assets")
assets.mkdir(parents=True, exist_ok=True)
for tag, size in [("1080", "1920x1080"), ("4k", "3840x2160")]:
    subprocess.run([
        "ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
        f"color=c=navy:s={size}:d=1:r=2", "-frames:v", "2", "-c:v", "libx264",
        "-threads", "1", "-pix_fmt", "yuv420p", str(assets / f"smart-search-{tag}.mp4"),
    ], check=True)

fixture = """
        if (intent.getBooleanExtra("nex_smart_search_seed", false)) {
            val items = listOf(
                Triple("Ridge New.mp4", "1080", false),
                Triple("Ridge Watched.mp4", "1080", true),
                Triple("Ridge FourK.mp4", "4k", false),
                Triple("Other New.mp4", "1080", false)
            )
            for ((name, quality, watched) in items) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "Movies/Camera QA")
                    put(android.provider.MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = checkNotNull(contentResolver.insert(
                    android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values
                ))
                assets.open("smart-search-$quality.mp4").use { input ->
                    checkNotNull(contentResolver.openOutputStream(uri)).use { output -> input.copyTo(output) }
                }
                values.clear()
                values.put(android.provider.MediaStore.Video.Media.IS_PENDING, 0)
                check(contentResolver.update(uri, values, null, null) == 1)
                if (watched) Library.markPlayed(this, uri.toString())
            }
        }
"""
splash = Path("app/src/main/java/com/drishya/player/SplashActivity.kt")
code = splash.read_text()
needle = "        super.onCreate(savedInstanceState)\n"
assert code.count(needle) == 1 and "nex_smart_search_seed" not in code
splash.write_text(code.replace(needle, needle + fixture, 1))
