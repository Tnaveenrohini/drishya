# NexPlay 2.25.19: Afterlight

Based on the source checkout used to build the Play Console 2.25.18 bundle, with version code 71 and the same application ID. This branch is for GitHub distribution; it does not change the Google Play rollout.

- **Opening and Videos:** wordmark-first intro, motion respecting the platform animation setting, a full-width Continue Watching cover, and glass-outline filters.
- **Music:** large album art, Artwork / Lyrics / Queue views and fixed transport controls; lyrics use a user-selected, bounded local LRC file.
- **Downloads:** live transfer overview, equal Torrent and Social Link tiles, progress, pause/resume for torrents, and Play for completed media. Network tools remain available. The dashboard does not initiate downloads or a torrent session.
- **Me:** Afterlight title and appearance card. Dark Black, Normal White and Transparent keep compatible preference IDs. Tapping a theme changes the pending selection; only Apply commits it.
- **Landscape video:** the same player controls and seek bar are moved to the edges at landscape widths. The transparent Audio Track picker keeps the video in view and offers one track, Off, and local audio delay.

[Afterlight design reference](https://www.figma.com/design/LndZRtqSdJRt9K0jYJuSYf?node-id=3-3)

The GitHub signing certificate differs from the Play-signed 2.25.18 APK. It cannot update that APK in place. Do not uninstall an existing copy just to try this build if you need its local data.
