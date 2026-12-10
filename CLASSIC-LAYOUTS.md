# NexPlay Classic UI refinements

NexPlay 2.25.18 (version code 70) keeps the native launcher, navigation, and downloader UI of the version branch. The Classic refinements are included without Signal Grid assets or layouts.

- Video: the Home Continue Watching card offers a labeled Resume action. Fullscreen highlights play and seek and keeps Tracks, Speed and Fit directly accessible. The other actions remain in More.
- Music: the original mini-player stays available when music is loaded while browsing local video, music and Downloads. Tap to open the player, or swipe up to open the queue. Private items and Kids Mode do not surface music metadata here.
- Downloads: active torrent cards show measured speed and an ETA when known, alongside Pause/Resume. Completed playable files have Play and a separate badge for an actively seeding torrent. Existing WaveRise link resolution and per-torrent tracker controls are retained.

`./gradlew :app:assembleDebug` creates a side-by-side test app, `com.nexwavestudio.nexplay.classictest`. Release application ID and publishing workflow are unchanged. Before a real release, confirm the production base and the version code in Play Console, then verify signed bundles and on-device playback and transfers.
