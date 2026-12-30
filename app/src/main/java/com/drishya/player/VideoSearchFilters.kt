package com.drishya.player

/** One of 4K, 1080p and Long at a time; the Unwatched flag is independent. */
internal enum class VideoFilterChip(val quality: String? = null) {
    ALL, UNWATCHED, UHD("4K"), HD("1080p"), LONG,
}

internal data class VideoSearchFilters(
    val resolution: VideoFilterChip? = null,
    val unwatched: Boolean = false,
) {
    val isDefault: Boolean get() = resolution == null && !unwatched

    fun selected(chip: VideoFilterChip): Boolean = when (chip) {
        VideoFilterChip.ALL -> isDefault
        VideoFilterChip.UNWATCHED -> unwatched
        else -> resolution == chip
    }

    fun toggle(chip: VideoFilterChip): VideoSearchFilters = when (chip) {
        VideoFilterChip.ALL -> VideoSearchFilters()
        VideoFilterChip.UNWATCHED -> copy(unwatched = !unwatched)
        else -> copy(resolution = if (resolution == chip) null else chip)
    }

    fun matches(
        terms: List<String>,
        title: String,
        folder: String,
        quality: String?,
        durationMs: Long = 0L,
        isUnwatched: () -> Boolean,
    ): Boolean {
        if (resolution == VideoFilterChip.LONG) { if (durationMs < LONG_MS) return false }
        else if (resolution != null && !resolution.quality.equals(quality, ignoreCase = true)) return false
        if (!terms.all { term ->
                title.contains(term, ignoreCase = true) || folder.contains(term, ignoreCase = true)
            }) return false
        return !unwatched || isUnwatched()
    }

    companion object {
        private const val LONG_MS = 20 * 60_000L
        private val whitespace = Regex("\\s+")
        fun terms(query: String): List<String> = query.trim().split(whitespace).filter(String::isNotEmpty)
    }
}
