from pathlib import Path
p = Path('app/src/main/java/com/drishya/player/SplashActivity.kt')
s = p.read_text()
marker = '        super.onCreate(savedInstanceState)\n'
assert s.count(marker) == 1
s = s.replace(marker, marker + '''
        if (intent.getBooleanExtra("nav_qa_seed", false)) {
            for (folder in listOf("Travel", "Camera", "Downloads")) {
                for (i in 1..2) {
                    val values = android.content.ContentValues().apply {
                        val titles = mapOf("Travel" to listOf("Coastal Drive", "Mountain Trail"),
                            "Camera" to listOf("Evening Walk", "City Lights"),
                            "Downloads" to listOf("Ocean Breeze", "Sunday Highlights"))
                        put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, titles.getValue(folder)[i - 1] + ".mp4")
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
                    if (intent.getBooleanExtra("qa_home_resume", false) && folder == "Downloads" && i == 2) {
                        val key = uri.toString()
                        Library.markPlayed(this, key)
                        check(getSharedPreferences(Prefs.RESUME, MODE_PRIVATE).edit().putLong(key, 7000).commit())
                    }
                }
            }
        }
''',1)
p.write_text(s)

p=Path('app/src/main/java/com/drishya/player/PlayerActivity.kt')
s=p.read_text()
needle='        p.setMediaItems(items, pendingIndex, pos)\n'
assert s.count(needle)==1
p.write_text(s.replace(needle,needle+'        android.util.Log.i("NexHomeQA", "SEEK=" + pos)\n',1))
