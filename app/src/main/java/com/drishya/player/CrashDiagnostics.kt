package com.drishya.player

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi

/** Local-only diagnostics. Never retain URLs, magnet hashes, filenames or native trace bytes. */
internal object CrashDiagnostics {
    const val TORRENT_QUEUED = 1
    const val PEER_CONNECTED = 2
    const val TRANSFER_STARTED = 3
    private const val STAGE_WINDOW_MS = 30 * 60 * 1000L
    private const val RETENTION_MS = 7 * 24 * 60 * 60 * 1000L

    private fun prefs(c: Context) =
        c.getSharedPreferences("nexplay_crash_diagnostics", Context.MODE_PRIVATE)

    fun torrentStage(c: Context, stage: Int) {
        val p = prefs(c)
        val pid = Process.myPid()
        if (stage != TORRENT_QUEUED &&
            p.getInt("stage_pid", -1) == pid &&
            p.getInt("stage", 0) >= stage) return
        p.edit().putInt("stage_pid", pid).putInt("stage", stage)
            .putLong("stage_at", System.currentTimeMillis()).apply()
    }

    private fun appVersion(c: Context): String =
        runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: "unknown"

    fun recordJava(c: Context, t: Thread, e: Throwable): String {
        val now = System.currentTimeMillis()
        val stage = stageNearExit(c, Process.myPid(), now)
        val summary = buildString {
            appendLine("Filmi Play ${appVersion(c)} Crash Report")
            appendLine("Android API ${Build.VERSION.SDK_INT}")
            appendLine("Exception: ${e.javaClass.name}")
            appendLine(if (t == android.os.Looper.getMainLooper().thread) "Thread: Main" else "Thread: Worker")
            if (stage != null) appendLine("Last Torrent Step: $stage")
            e.stackTrace.asSequence().filter { it.className.startsWith("com.drishya.player.") }
                .take(8).forEach { appendLine("${it.className}.${it.methodName}:${it.lineNumber}") }
        }.trimEnd()
        // This is the uncaught exception handler: persist the small report before exit.
        prefs(c).edit().putString("java_summary", summary).putLong("java_at", now).commit()
        return summary
    }

    fun report(c: Context): String? {
        val now = System.currentTimeMillis()
        val p = prefs(c)
        val javaAt = p.getLong("java_at", 0)
        val java = p.getString("java_summary", null)?.takeIf { now - javaAt in 0..RETENTION_MS }
        val system = if (Build.VERSION.SDK_INT >= 30) runCatching { systemExit(c, now) }.getOrNull() else null
        if (system != null && (java == null || system.first > javaAt + 10_000L)) return system.second
        if (java != null && system != null) return "$java\n\n${system.second}"
        return java ?: system?.second
    }

    private fun stageNearExit(c: Context, pid: Int, at: Long): String? {
        val p = prefs(c)
        if (p.getInt("stage_pid", -1) != pid || at - p.getLong("stage_at", 0) !in 0..STAGE_WINDOW_MS) return null
        return when (p.getInt("stage", 0)) {
            TORRENT_QUEUED -> "Queued"
            PEER_CONNECTED -> "Peer Connected"
            TRANSFER_STARTED -> "Downloading Data"
            else -> null
        }
    }

    @RequiresApi(30)
    private fun systemExit(c: Context, now: Long): Pair<Long, String>? {
        val am = c.getSystemService(ActivityManager::class.java) ?: return null
        val exit = am.getHistoricalProcessExitReasons(c.packageName, 0, 10)
            .firstOrNull { it.processName == c.packageName && now - it.timestamp in 0..RETENTION_MS &&
                reasonLabel(it.reason, it.status) != null } ?: return null
        val reason = reasonLabel(exit.reason, exit.status) ?: return null
        val stage = stageNearExit(c, exit.pid, exit.timestamp)
        val text = buildString {
            appendLine("Filmi Play · Android Process Report")
            appendLine("Installed Version: ${appVersion(c)}")
            appendLine("Android API ${Build.VERSION.SDK_INT}")
            appendLine("Exit: $reason (Status ${exit.status})")
            if (stage != null) appendLine("Last Torrent Step: $stage")
        }.trimEnd()
        return exit.timestamp to text
    }

    @RequiresApi(30)
    private fun reasonLabel(reason: Int, status: Int): String? = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "Java Crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native Crash"
        ApplicationExitInfo.REASON_ANR -> "App Not Responding"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Android Stopped The App For Low Memory"
        ApplicationExitInfo.REASON_SIGNALED ->
            if (status == 6 || status == 11) "Abnormal Process Signal" else null
        else -> null
    }
}
