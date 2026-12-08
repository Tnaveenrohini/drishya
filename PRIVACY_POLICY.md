# NexPlay Privacy Policy

Effective: 8 December 2026
App: NexPlay · Developer: NexWave Studio

## What stays on your device

NexPlay is a video and music player. It does not require an account. With your permission, it reads your device’s video and audio library for browsing and playback. Settings, playback history and positions, playlists, bookmarks, favourites, and Private Folder settings are stored on the device. If you use Android biometrics, Android verifies your identity; NexPlay does not receive your fingerprint. Notifications show playback and transfer status.

## Wi-Fi sharing and receiving

When you start sharing a video, NexPlay creates a temporary link and QR code for that selected file. Anyone on the same local network who has the link can download it until you stop sharing, leave the sharing screen, or the link expires after 10 minutes. When you open Wi-Fi Receive, another device that can reach the displayed address can send files directly to your phone. Received files are saved on your device. These transfers use local HTTP, not encrypted internet storage. Use only a trusted network, share the address with people you trust, and close the transfer screen when finished.

## Torrents

If you add a magnet link or torrent file, the app’s BitTorrent client may contact peers, trackers, and peer discovery services. These services and other peers can see your public network address and torrent identifier; peers may receive pieces while the torrent is active. Torrent sources, progress, and downloaded files are stored on your device. Use the in-app torrent controls to stop a transfer or remove it. Download and share only files you have permission to use.

## Subtitle model downloads

When you choose automatic subtitles and the selected model is not on the device, Android downloads the model over HTTPS from Hugging Face. The host can receive standard connection information such as your IP address. The download fetches the model, not your media. NexPlay processes the audio on your device and saves generated subtitles locally in app-specific storage.

## Other optional network features

If you open a stream link, the provider serving that link receives the connection request. If you connect to a PC or NAS, NexPlay connects to the address you enter and uses the credentials you provide for that connection. If you cast a video, the selected receiver can access that video to play it. External services and devices handle their own network data.

When you submit a supported public video post in Link Downloads, NexPlay sends the post link to WaveRise for preview, playback or download. WaveRise requests the media from the provider and can receive your IP address and standard connection details. NexPlay does not send login credentials or local media for this feature. Direct video links still connect to their own provider instead of going through WaveRise.

## Your choices and retention

You can change Android media permissions, stop network transfers, and delete content in the app or from device storage where available. Uninstalling removes the app’s private settings and app-specific files, including cached models and generated subtitles. Files saved to shared folders may remain until you delete them from the device.

## Questions or privacy requests

Contact NexWave Studio through the NexPlay repository: https://github.com/Tnaveenrohini/drishya/issues. Do not post private media, credentials, or other sensitive details in a public issue.

## Crash reports

Crash diagnostics stay on your device unless you choose to share a report. A report can contain an app error type, app code locations, the Android version, and the last general torrent step. It does not include media, download links, torrent hashes or filenames.

New torrent files are stored in NexPlay's private storage. Open them from the Torrents screen; they are not automatically added to the phone's shared media library. Previously completed torrents keep their existing files.

If you choose Extra trackers on a public torrent, the selected backup tracker services may receive your IP address and torrent identifier. This option is off until you use it on a particular download. It does not apply to private torrents. NexPlay keeps tracker response time and peer-count observations locally to improve the optional selection. It does not probe the list automatically.

If you choose a personal app background, NexPlay makes a resized copy of that photo in its private on-device storage. It does not retain the original photo location or upload the image. You can remove the copy from Appearance settings.
