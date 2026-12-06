package com.drishya.player

/** Run with kotlinc alongside VideoSearchFilters.kt, then execute the resulting JAR. */
fun main() {
    val all = VideoSearchFilters()
    check(all.selected(VideoFilterChip.ALL))
    val combined = all.toggle(VideoFilterChip.HD).toggle(VideoFilterChip.UNWATCHED)
    check(combined.selected(VideoFilterChip.HD) && combined.selected(VideoFilterChip.UNWATCHED))
    check(!combined.selected(VideoFilterChip.ALL))
    val terms = VideoSearchFilters.terms("  CAMERA   hill \t ")
    check(terms == listOf("CAMERA", "hill"))
    check(combined.matches(terms, "Hill Ride.mp4", "Camera", "1080p") { true })
    check(!combined.matches(terms, "River Ride.mp4", "Camera", "1080p") { true })
    check(!combined.matches(terms, "Hill Ride.mp4", "Camera", "1080p") { false })
    check(!combined.matches(terms, "Hill Ride.mp4", "Camera", "4K") { true })
    check(!combined.matches(terms, "Hill Ride.mp4", "Camera", null) { true })
    val fourK = combined.toggle(VideoFilterChip.UHD)
    check(fourK.selected(VideoFilterChip.UNWATCHED) && !fourK.selected(VideoFilterChip.HD))
    check(fourK.matches(terms, "Hill Ride.mp4", "Camera", "4k") { true })
    check(fourK.toggle(VideoFilterChip.UHD).selected(VideoFilterChip.UNWATCHED))
    check(fourK.toggle(VideoFilterChip.ALL) == all)
    check(all.matches(emptyList(), "Clip.mp4", "", null) { error("No history read when Unwatched is off") })
    check(all.matches(VideoSearchFilters.terms("వీడియో"), "కొత్త వీడియో.mp4", "Camera", "720p") { false })
    println("Video search: query, combined filters, no metadata, clear, and Telugu passed.")
}
