# NexPlay Signal Grid

Signal Grid replaces the launcher dashboard with the three original editable SVG layouts (Video console, Sound console, Downloads). The app renders the SVG elements as a local document, not as a screenshot. The Android system supplies the status bar and navigation insets; real filenames, rates and durations replace the mock data.

The dashboard uses a local, network-disabled WebView with no JavaScript interface. An allowlisted set of local actions opens existing native video/audio/transfer flows. The Android media library honors existing private-media marks, permissions, and scoped storage. Download rates and ETA exclude sample numbers; the rate tiles report torrent payload speeds, with Android-managed link downloads reporting progress separately. Some actions, such as adding a torrent or opening the equalizer, open the existing native screens.

The debug build uses a different app ID so that Signal Grid Test can be installed beside the existing app. The test APK does not use the Play release key. Playback, storage permissions and real-network transfers still need a real-device smoke test.

Build: `./gradlew :app:assembleDebug` with Android API 36, NDK r27, CMake 3.22.1 and a JDK. Optional `NEXPLAY_WHISPER_SOURCE` may point to the locally unpacked upstream whisper.cpp v1.9.6 sources.
DOM test: `CHROMIUM=/path/to/chromium python tests/signal/verify.py` (or use Chromium on PATH).


## Signal Grid 2: three dashboard changes

- Video: Resume button opens the current file at native saved progress. Fullscreen leaves the seek bar and main Play button visible, with direct Tracks, Speed and Fit controls. More opens the less frequently used actions.
- Music: The mini-player stays on Video, Music and Downloads while a non-private audio item is loaded. Tap to open Music, tap pause/play, or swipe up/open Queue.
- Downloads: The first two active rows show measured speed and ETA when available and a dedicated button. Torrents can pause and resume. Android-managed downloads open the existing management screen rather than pretending to support a pause API. The latest completed playable file gets a Play button; other completed files get Open. Currently seeding torrents get a separate badge.
