# Charmera App — Architecture

## 1. Multi-Platform Monorepo Strategy

Charmera App is organized as a single monorepo targeting **Android** (v1.0 active), **iOS** (planned), and **Web** (planned):

- **`packages/design-tokens/tokens.json`**: Platform-agnostic visual tokens (colors, typography scale, spacing, radii, Blind-Box colorway themes). Each platform maps/validates against this file.
- **`packages/charmera-core/`**: **Kotlin Multiplatform (`commonMain`)** shared core containing all hardware-verified binary parsers, date repair, USB classification, path safety, and sync diffing — compiler-verified free of `java.*` and `android.*` imports so iOS (`XCFramework`) and Web (`Wasm/JS`) reuse 100% of the core engine with zero rewrites.
- **`docs/HARDWARE.md`**: Verified Kodak Charmera USB, FAT32, EXIF, and AVI byte-level contract shared by all platform implementations.
- **`apps/android/`**: Native Kotlin + Jetpack Compose + Material 3 Android app consuming `:charmera-core`.
- **`apps/ios/`** & **`apps/web/`**: Reserved platform directories for future companion builds consuming `:charmera-core`.

---

## 2. Android Application Architecture (`apps/android`)

Clean, modular MVVM + Unidirectional Data Flow (UDF) with strict separation between pure-JVM testable core logic and Android framework adapters:

```text
apps/android/app/src/main/java/com/charmera/app/
├── ui/
│   ├── theme/          # CharmeraTheme mapped from packages/design-tokens/tokens.json
│   ├── components/     # Registered Kodak UI components (DESIGN.md §6)
│   ├── gallery/        # Chronological date-grouped Charmera media browser
│   ├── viewer/         # Full-screen photo viewer, AVI player & EXIF/AVI spec sheet
│   ├── sync/           # One-Way Auto-Sync status, progress & history
│   └── settings/       # Auto-Sync toggle, Blind-Box colorway theme, About/Disclaimer
├── domain/
│   ├── model/          # CameraMediaItem, CaptureTimestamp, SyncRecord, AviMetadata
│   ├── date/           # Deterministic capture-date resolver & batch offset calculator
│   ├── exif/           # Pure-Kotlin lossless JPEG segment walker & EXIF APP1 rebuilder
│   ├── avi/            # Pure-Kotlin bounds-checked RIFF/AVI + idx1 demuxer
│   └── sync/           # Content fingerprinting & one-way deduplication planner
└── data/
    ├── usb/            # UsbManager attach detector (0x1b3f:0x8301) + SAF read-only scanner
    ├── media/          # Atomic Android MediaStore writer (IS_PENDING) + MediaCodec MP4 transcoder
    ├── player/         # In-app MJPEG BitmapFactory + AudioTrack PCM A/V-synced player
    ├── db/             # Room SyncLedger database & DAOs
    └── worker/         # WorkManager expedited foreground One-Way Auto-Sync worker
```

> **Testability Principle:** Everything under `domain/` (EXIF date normalization, lossless APP1 rebuilding, RIFF/AVI `idx1` parsing, path sanitization, sync diffing) is **100% pure Kotlin** with zero Android framework dependencies, enabling fast JVM unit & fuzz tests in CI.

---

## 3. Core Media Pipelines

### A. Capture Date Resolution Precedence
1. **Normalized EXIF timestamp** (`DateTimeOriginal` → `DateTimeDigitized` → `DateTime`), normalizing Charmera's `YYYY:MM:DD:HH:MM:SS` extra-colon bug and rejecting bogus factory years (`<= 2010` or `1970`) when `mtime` is plausible.
2. **Filename timestamp** (if a filename encodes `YYYYMMDD_HHMMSS`).
3. **FAT32 file `LAST_MODIFIED` (`mtime`)** — primary reliable source for `.avi` videos (ignoring hardcoded `ICRD = "2010-06-29"`).
4. **Optional Batch Date-Offset** (M8) when a user's camera RTC was never set.

### B. Lossless Photo Import (`.jpg` → `Pictures/Charmera`)
1. Read source `.jpg` stream from read-only camera SAF URI.
2. Parse JPEG markers (`SOF0` for true dimensions, existing `APP1` for valid exposure tags + malformed dates).
3. Build a fresh, standards-compliant EXIF `APP1` segment placed immediately after `SOI`, omitting corrupt `MakerNote`/`InteropIFD`, fixing dates & `1440×1080` dimensions, and copying all remaining JPEG scan segments byte-for-byte.
4. Commit atomically to `MediaStore.Images.Media` (`IS_PENDING = 1` → write → `DATE_TAKEN` / `DATE_MODIFIED` → `IS_PENDING = 0`).

### C. In-App AVI Playback & Hardware MP4 Transcoding (`.avi` → `Movies/Charmera`)
1. **Demux (`domain/avi`):** Parse `avih`, `strh`/`strf`, and `idx1` (fallback to `movi` scan only if `idx1` is absent). Build a logical `30 fps` frame table mapping each frame index to its `movi` byte offset and noting consecutive duplicate offsets.
2. **In-App Playback (M5):** Stream `01wb` `16 kHz` mono 16-bit PCM directly to Android `AudioTrack` as the master clock; decode unique `00dc` JPEG frames via `BitmapFactory` (reusing the cached bitmap on repeated `idx1` offsets) and render on sync to a Compose surface.
3. **Import Transcode (M6):**
   - Video: Decode unique `00dc` JPEGs and draw onto a hardware `MediaCodec` (`video/avc` H.264) input `Surface` at `1440 × 1080`, submitting timestamps at `frameIndex * 33_333 µs` (re-drawing cached bitmap on repeated `idx1` frames for 2× speed and exact A/V sync).
   - Audio: Encode `01wb` `16 kHz` mono PCM via `MediaCodec` (`audio/mp4a-latm` AAC).
   - Mux: Combine H.264 + AAC into `.mp4` via `MediaMuxer`, write accurate `creation_time` metadata from the resolved capture date, and commit atomically to `MediaStore.Video.Media` (`DATE_TAKEN`, `DATE_MODIFIED`, `IS_PENDING`).

### D. One-Way Auto-Sync & Deduplication (M7)
- Fingerprint every camera item deterministically (`relativePath + byteSize + SHA-256(first 64KB + last 64KB)`).
- Query Room `SyncLedger`: skip fingerprints already synced.
- Process new items sequentially inside a `WorkManager` foreground worker with progress notification, recording each item in `SyncLedger` only *after* `MediaStore` `IS_PENDING = 0` succeeds.
- Never issue deletes against either the camera (strict read-only) or the phone gallery.
