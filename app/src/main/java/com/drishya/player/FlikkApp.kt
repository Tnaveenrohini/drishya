package com.drishya.player

import android.app.Application
import android.content.Context
import java.io.File

/** App crash ayithe report save chestundi — next open lo user ki chupinchi share cheyyochu. */
class FlikkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(AppAppearance.current(this).nightMode)
        AccentColour.load(this)
        // Old resume points saved under content://media/external_primary/… move to the one shared name.
        runCatching {
            val rp = getSharedPreferences(Prefs.RESUME, MODE_PRIVATE)
            val moves = rp.all.filter { (k, v) -> v is Long && PlayerHolder.resumeKey(k) != k }
            if (moves.isNotEmpty()) rp.edit().apply {
                moves.forEach { (k, v) -> remove(k); putLong(PlayerHolder.resumeKey(k), v as Long) }
            }.apply()
        }
        RemoteSwitches.init(this)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                CrashLog.save(this, t, e)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }
    }
}

object CrashLog {
    private fun file(c: Context) = File(c.filesDir, "last_crash.txt")

    fun save(c: Context, t: Thread, e: Throwable) {
        file(c).writeText(CrashDiagnostics.recordJava(c, t, e))
    }

    fun text(t: Throwable): String = buildString {
        appendLine("NexPlay · ${t.javaClass.name}")
        t.stackTrace.asSequence().filter { it.className.startsWith("com.drishya.player.") }
            .take(8).forEach { appendLine("${it.className}.${it.methodName}:${it.lineNumber}") }
    }.trimEnd()

    /** Okkasari chadivi delete. */
    fun take(c: Context): String? {
        val f = file(c)
        if (!f.exists()) return null
        val s = f.readText()
        f.delete()
        return s
    }
}
