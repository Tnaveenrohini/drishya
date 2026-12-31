package com.drishya.player

import android.content.Context

/** Me > Playback (design "Playback settings"). Everything lives in the shared settings file. */
object PlaybackPrefs {
    const val RESUME = "pb_resume"        // 0 always, 1 ask, 2 never
    const val SPEED = "pb_speed"          // index into SPEEDS
    const val AUTO_NEXT = "pb_auto_next"
    const val SUB_LANG = "pb_sub_lang"
    const val SWIPE = "pb_swipe"
    const val SKIP = "pb_skip"            // index into SKIPS
    const val ROTATE = "pb_rotate"        // 0 auto, 1 landscape, 2 phone (follow the phone)
    const val AWAKE = "pb_awake"
    const val PIP = "pb_pip_home"
    const val DECODER = "pb_decoder"      // 0 hardware first, 1 software first

    val SPEEDS = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    val SKIPS = longArrayOf(5_000L, 10_000L, 30_000L)

    private fun p(c: Context) = c.getSharedPreferences(Prefs.SETTINGS, Context.MODE_PRIVATE)

    fun resume(c: Context) = p(c).getInt(RESUME, 0).coerceIn(0, 2)
    fun speed(c: Context) = SPEEDS[p(c).getInt(SPEED, 2).coerceIn(0, SPEEDS.size - 1)]
    fun autoNext(c: Context) = p(c).getBoolean(AUTO_NEXT, true)
    fun subLang(c: Context) = p(c).getString(SUB_LANG, "").orEmpty()
    fun swipe(c: Context) = p(c).getBoolean(SWIPE, true)
    fun skipMs(c: Context) = SKIPS[p(c).getInt(SKIP, 1).coerceIn(0, SKIPS.size - 1)]
    fun rotate(c: Context) = p(c).getInt(ROTATE, 0).coerceIn(0, 2)
    fun awake(c: Context) = p(c).getBoolean(AWAKE, true)
    fun pipOnHome(c: Context) = p(c).getBoolean(PIP, true)
    fun softwareFirst(c: Context) = p(c).getInt(DECODER, 0) == 1

    fun reset(c: Context) {
        p(c).edit().apply {
            listOf(RESUME, SPEED, AUTO_NEXT, SUB_LANG, SWIPE, SKIP, ROTATE, AWAKE, PIP, DECODER, Prefs.AUDIO_LANG, Prefs.BG_PLAY,
                PlayerActivity.PREF_SUB_SIZE, PlayerActivity.PREF_SUB_BG).forEach { remove(it) }
        }.apply()
    }
}
