# NexPlay Classic UI refinements

Base: the existing NexPlay Play test-bundle candidate `build/nexplay-play-v22514` at `c1d52f45c31f5d1f4ff2eef75d384afe5efd2c34`. The original native launcher, dashboard, navigation, palette, and downloader tabs are retained. Signal Grid dashboard code and assets are not included.

- Video: the Home Continue Watching card offers a labeled Resume action. Fullscreen highlights play and seek and keeps Tracks, Speed and Fit directly accessible. The other actions remain in More.
- Music: the original mini-player stays available when music is loaded while browsing local video, music and Downloads. Tap to open the player, or swipe up to open the queue. Private items and Kids Mode do not surface music metadata here.
- Downloads: active torrent cards show measured speed and an ETA when known, alongside Pause/Resume. Completed playable files have Play and a separate badge for an actively seeding torrent. Existing link and status download workflows are unchanged.

`./gradlew :app:assembleDebug` creates a side-by-side test app, `com.nexwavestudio.nexplay.classictest`. Release application ID and publishing workflow are unchanged. Before a real release, confirm the production base and the version code in Play Console, then verify signed bundles and on-device playback and transfers.
