from pathlib import Path
p = Path('app/src/main/java/com/drishya/player/SplashActivity.kt')
s = p.read_text()
marker = '        super.onCreate(savedInstanceState)\n'
assert s.count(marker) == 1
s = s.replace(marker, marker + '''
        if (intent.getBooleanExtra("nav_qa_seed", false)) {
            for (folder in listOf("Camera", "Short Films", "Travel", "Favorites", "Screen Captures")) {
                for (i in 1..3) {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, "$folder $i.mp4")
                        put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "Movies/$folder")
                        put(android.provider.MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val uri = checkNotNull(contentResolver.insert(
                        android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
                    assets.open("nav-fixture.mp4").use { input ->
                        checkNotNull(contentResolver.openOutputStream(uri)).use { input.copyTo(it) }
                    }
                    values.clear()
                    values.put(android.provider.MediaStore.Video.Media.IS_PENDING, 0)
                    check(contentResolver.update(uri, values, null, null) == 1)
                }
            }
        }
''',1)
p.write_text(s)
