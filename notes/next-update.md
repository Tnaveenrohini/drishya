# 2.25.51 (103): the owner said "update" on 31 Dec 2026

Merged into `redesign/filmi-play-refresh` with PR #25 (holds #23 and #21). Signed bundle: private draft release
"Filmi Play 2.25.51 (103) internal". Still to do by hand: upload it in Play Console, with `play-store/icon-512.png`.
PR #24's later pages are not in it. Known gap: about 240 older Hindi and Tamil texts still fall back to English.
For later work, wait for the owner to say "update" again before merging or releasing.

| Item | Where | State |
|---|---|---|
| Popcorn download screen, Wi-Fi only, Status clip/GIF, month card, Backup | PR #24 | Ready, tested on the emulator |
| Cutting films with Dolby or DTS sound | PR #24 | Ready, tested on the emulator; the player's own cut not run |
| Christmas / New Year mode | PR #23 | Ready |
| Pause button label | PR #21 | Ready |
| Animated buttons, look **B (Neon line)** | PR #24 | Ready, tested on the emulator in dark and light |
| Torrents page: 5 looks to pick from, Popcorn tub by default | PR #24 | Ready; checked in dark, light and Telugu |
| Fix: the app closed when a torrent finished while another was downloading | PR #24 | Ready; crash reproduced, then gone |
| Videos icon no longer cut off at the top while it opens | PR #24 | Ready |
| **The look the user kept**: the app as it was at f5875f3, with its faults fixed | branch `claude/keep-look` | Fixes done, test APK sent. The next update is built from this branch, plus #23 and #21 |
| Approved design on that base: 5 Home tools, Settings in place of Me, Music turntable (design A), All videos, Folders, Playlists, Downloads, Playback, Now playing | PR #25, branch `claude/keep-look` | Coded; pages checked in dark, some in light, black, Telugu and landscape. Not run on a real phone, nor as a release build |
| New app icon: design 4B, same shape and colours with a sparkle, pure black; also logo, opening screen, `play-store/icon-512.png` | PR #25 | Coded. The Play Console listing needs the new 512 icon uploaded with the release |
| New opening page: design C, stage light with the logo, name, loading ring and "NexWave Studio × Waverise"; no outline round the logo; the old "Welcome back" card and blurred last-video picture are gone | PR #25 | Coded |
| One Downloads page and the new look for all pages | PR #24, commits after f5875f3 | Set aside: the user did not like it. Not deleted. Do not release |
