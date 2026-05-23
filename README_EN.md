# CatCatch

> M3U8 video stream downloader — from browser sniffing to local download and transcoding, all-in-one.

[中文](README.md) | **English**

[![Release](https://img.shields.io/github/v/release/echo-125/CatCatch)](https://github.com/echo-125/CatCatch/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B-green)](https://developer.android.com/about/versions/oreo)
[![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

---

## Features

### Built-in Browser + Smart Sniffing

- Browse web pages directly in the app, automatically sniff M3U8/HLS video streams
- 5 sniffing modes (Auto / Network Intercept / DOM Monitor / Deep Scan / Disguise)
- Encrypted video support (AES-128-CBC auto-decryption)
- Per-domain sniffing mode configuration with bookmark persistence

### High-Speed Download

- Multi-threaded concurrent segment download (8 concurrent by default, configurable 4/16/32)
- Resume broken downloads, auto-retry with exponential backoff
- Multi-task queue management (up to 3 concurrent downloads)
- Smart partial download: skip failed segments, continue merging at >=80% success rate

### Transcoding & Output

- TS → MP4 auto-transcoding (FFmpeg-kit / system native dual backend)
- Custom download directory with SD card support (SAF)
- Download completion notification with play and open directory options

### Browser Integration

- URL Scheme: `catcatch://add?url=...&title=...`
- Browser share (ACTION_SEND)
- Silent mode: one-click auto-add download tasks

### More Features

- Ad blocking (multi-layer filtering, configurable)
- Bookmark management (auto Favicon fetching)
- Multi-tab browsing
- Dark mode (follow system / light / dark)
- SSL strict mode (optional)

---

## Installation

Download the latest APK from [Releases](https://github.com/echo-125/CatCatch/releases).

```
Minimum: Android 8.0 (API 26)
```

---

## Quick Start

### 1. Built-in Browser

1. Open App → Browser tab
2. Navigate to a video website
3. M3U8 detected → sniffing results panel appears
4. Select link → Add download

### 2. Manual Add

1. Copy M3U8 link
2. Open App → Home → Paste link
3. Tap "Start Download"

### 3. Browser Plugin Integration

1. Sniff M3U8 link in external browser
2. Send to CatCatch via URL Scheme or Share
3. Auto-add task (silent mode) or manual confirmation

---

## Settings

| Setting | Description |
|---------|-------------|
| Download directory | Manual input or SAF picker (SD card supported) |
| Concurrent tasks | 1-5 simultaneous downloads |
| Segment concurrency | 4 / 8 / 16 / 32 |
| Transcode mode | FFmpeg-kit (recommended) / System native / Auto |
| Silent add | Auto-add tasks via Deep Link, skip confirmation |
| Ad blocking | Auto-filter ad requests (enabled by default) |
| Sniff timeout | Page sniffing wait time (default 30s) |
| Default sniff mode | Per-domain sniffing strategy |
| SSL strict mode | Strict certificate validation (disabled by default) |
| Dark mode | Follow system / Light / Dark |
| Cache management | Clear by category: browser cache / download cache |

---

## URL Scheme

```
catcatch://add?url={M3U8_URL}&title={TITLE}&headers={JSON}
```

| Parameter | Required | Description |
|-----------|----------|-------------|
| `url` | Yes | M3U8 playlist URL |
| `title` | No | Video title (auto-fills filename) |
| `headers` | No | JSON headers, e.g. `{"origin":"https://example.com"}` |

---

## Requirements

- Android 8.0+ (API 26)
- Storage permission (below Android 10) / SAF (Android 10+)
- Notification permission (Android 13+)

---

## Development

See [DEVELOPMENT.md](DEVELOPMENT.md) for technical documentation and development guide.

```bash
# Debug build
./gradlew assembleDebug

# Release build
./gradlew assembleRelease
```

---

## License

[MIT License](LICENSE)
