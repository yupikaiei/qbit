# Qbit

A native Android download manager — an ADM-style clone with no ads. Kotlin + Jetpack Compose, min SDK 29 (Android 10).

## What it does

- Download any HTTP(S) link via the share sheet, the browser "open with" menu, a pasted URL, or the clipboard.
- Clipboard monitor: a link copied while the app is open is auto-detected (with a settings toggle); opening the add dialog also prefills a copied link.
- Multi-segment parallel downloads (byte-range splitting) with an adjustable segment count.
- Pause / resume at any point, including across app restarts — progress is checkpointed as completed byte ranges in a Room database.
- Download queue with a configurable "simultaneous downloads" cap.
- Global speed limit (token bucket), Wi-Fi-only mode, charge-only mode, and a scheduled start time.
- Auto-retry with exponential backoff on retryable failures (network / 5xx; 4xx is not retried).
- Batch add: paste multiple URLs (one per line) at once.
- Link grabber: extract and batch-queue every link on a page.
- Custom save location (global folder via the settings, or per-download), plus per-download custom headers and user-agent.
- Sort (date / name / size / status), filter (all / active / done / failed / paused), search, and group-by-date.
- Foreground service with a live summary notification (progress + aggregate speed + pause-all) and a per-file "Download complete" notification that opens the file.
- Files land in the system Downloads folder (MediaStore/scoped storage) or a user-chosen folder (SAF).
- Light / dark / system theme (with dynamic color on Android 12+).
- Automatic resume of in-flight downloads after a process restart or network change.
- Keeps downloading in the background after you close the app (foreground service); an explicit "Exit" button in Settings pauses everything and quits.

## Downloading from Stremio

Stremio hands streams to external apps as plain HTTP(S) URLs (debrid links are direct HTTPS; torrent streams are served from Stremio's local server). Qbit is registered as a video handler, so two paths work:

1. External player: in Stremio, pick a stream, tap "External Player" (bottom-left) and choose Qbit. The add-dialog opens with the URL and the media title prefilled — tap Add.
2. Copy stream link: in Stremio's player menu choose "Copy stream link"; with clipboard monitor enabled, Qbit detects it and prompts to download.

Debrid links (Real-Debrid and friends) download directly and land in your Downloads folder. Torrent streams need Stremio to keep running/serving while the download proceeds.

## Build

```bash
./gradlew :app:assembleDebug
# output: app/build/outputs/apk/debug/app-debug.apk
```

Requires JDK 17 and the Android SDK (paths are in `gradle.properties` / `local.properties`). Release build: `./gradlew :app:assembleRelease` (signing not configured yet).

## Architecture

```
app/src/main/java/com/qbit/app/
  engine/        DownloadTask (segments/resume/headers/output), DownloadEngine (queue/retry/scheduler),
                 LinkGrabber (page link extraction), RangeCodec (range serialization),
                 RateLimiter (global speed cap), NetworkUtil, DownloadStatus
  service/       DownloadService (foreground + summary notification),
                 PauseReceiver (notification action), Notifier (completion notification)
  data/          Room (DownloadEntity, DownloadDao, AppDatabase v2) + SettingsRepository (DataStore)
  ui/            Compose: App, DownloadsScreen, SettingsScreen, AddDownloadDialog, LinkGrabberDialog, theme
  MainActivity   intent handling (ACTION_SEND / ACTION_VIEW / clipboard monitor)
  QbitApp        application scope wiring
```

## Verified on emulator (API 36)

Fresh and segmented downloads, pause/resume to exact byte, DNS/HTTP-429/cleartext failure handling, MediaStore save, both notifications, auto-retry (retryCount increments then settles), link grabber (16 links extracted and batch-added), batch add, date grouping, sort/filter/search UI, all settings screens.

## Known limits

- No ads, no analytics, no network telemetry. Permissions: INTERNET, network/wifi state, wake lock, foreground service, notifications.
- Downloads without `Accept-Ranges` can't resume mid-file (correctly restart instead).
- `readTimeout(0)` on the download stream means a server that stalls mid-transfer (connection open, no bytes) is not auto-aborted; retry via the list handles it.
- Clipboard monitor and charge/schedule conditions are evaluated while the app process is alive (foreground + background service), not via a persistent always-on listener.

## Future ideas

- Download history cleanup / "clear completed".
- Per-download speed limit and per-download segment count.
- Custom DNS / proxy settings.
- Directory watcher to auto-download dropped .torrent/.url files.
