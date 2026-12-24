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
packages/charmera-core/src/commonMain/kotlin/com/charmera/core/   # Pure Kotlin, no Android or java.*
├── date/       # Capture-date resolver and batch date offset
├── exif/       # Lossless JPEG segment walker and EXIF APP1 rebuilder
├── avi/        # Bounds-checked RIFF/AVI + idx1 demuxer
├── mp4/        # MP4 creation-time patcher
├── fat32/      # FAT32 reader, and the delete used by user-confirmed cleanup
├── exfat/      # exFAT reader, and the delete used by user-confirmed cleanup
├── sync/       # Fingerprinting and one-way sync planning
├── gallery/    # Bento grid layout and smart crop
├── usb/        # Camera detection by USB ids
├── scanner/    # Path safety rules
└── model/      # Shared media types

apps/android/app/src/main/kotlin/com/charmera/app/
├── ui/
│   ├── theme/          # CharmeraTheme mapped from packages/design-tokens/tokens.json
│   ├── components/     # Registered UI components (DESIGN.md §6)
│   ├── gallery/        # Phone gallery grid and delete dialog
│   ├── viewer/         # Full-screen photo and video viewer
│   ├── sync/           # Sync progress and problems
│   └── settings/       # Camera colorway, storage and cleanup, privacy policy
└── data/
    ├── usb/            # Camera detection (0x1b3f:0x8301) and USB Mass Storage block device
    ├── media/          # MediaStore writers (IS_PENDING), AVI to MP4 conversion, thumbnails
    ├── player/         # In-app AVI player (JPEG frames + AudioTrack PCM)
    ├── db/             # SyncLedgerDatabase (SQLiteOpenHelper)
    ├── prefs/          # App preferences
    ├── sync/           # One-way sync engine and cleanup planner
    └── worker/         # WorkManager foreground sync worker
```

> **Testability Principle:** Everything in `charmera-core` is pure Kotlin and tested on the JVM, including against damaged files. The sync engine takes its Android parts through the interfaces in `SyncDependencies.kt`, so it is tested without a phone. The app looks for the camera through `CameraPort`. Debug builds add a simulated camera there (`src/debug`), for emulators.

---

## 3. Core Media Pipelines

### A. Capture Date Resolution Precedence
1. **Normalized EXIF timestamp** (`DateTimeOriginal` → `DateTimeDigitized` → `DateTime`), normalizing Charmera's `YYYY:MM:DD:HH:MM:SS` extra-colon bug and rejecting bogus factory years (`<= 2010` or `1970`) when `mtime` is plausible.
2. **Filename timestamp** (if a filename encodes `YYYYMMDD_HHMMSS`).
3. **FAT32 or exFAT file `LAST_MODIFIED` (`mtime`)** — primary reliable source for `.avi` videos (ignoring hardcoded `ICRD = "2010-06-29"`).
4. **Optional Batch Date-Offset** (M8) when a user's camera RTC was never set.

### B. Lossless Photo Import (`.jpg` → `Pictures/Charmera`)
1. Read the source `.jpg` from the camera over USB, read-only.
2. Parse JPEG markers (`SOF0` for true dimensions, existing `APP1` for valid exposure tags + malformed dates).
3. Build a fresh, standards-compliant EXIF `APP1` segment placed immediately after `SOI`, omitting corrupt `MakerNote`/`InteropIFD`, fixing dates & `1440×1080` dimensions, and copying all remaining JPEG scan segments byte-for-byte.
4. Commit atomically to `MediaStore.Images.Media` (`IS_PENDING = 1` → write → `DATE_TAKEN` / `DATE_MODIFIED` → `IS_PENDING = 0`).

### C. In-App AVI Playback & Hardware MP4 Transcoding (`.avi` → `Movies/Charmera`)
1. **Demux (`charmera-core/avi`):** Parse `avih`, `strh`/`strf`, and `idx1` (fallback to `movi` scan only if `idx1` is absent). Build a logical `30 fps` frame table mapping each frame index to its `movi` byte offset and noting consecutive duplicate offsets.
2. **In-App Playback (M5):** Stream `01wb` `16 kHz` mono 16-bit PCM directly to Android `AudioTrack` as the master clock; decode unique `00dc` JPEG frames via `BitmapFactory` (reusing the cached bitmap on repeated `idx1` offsets) and render on sync to a Compose surface.
3. **Import Transcode (M6):**
   - Video: Decode unique `00dc` JPEGs and draw onto a hardware `MediaCodec` (`video/avc` H.264) input `Surface` at `1440 × 1080`, submitting timestamps at `frameIndex * 33_333 µs` (re-drawing cached bitmap on repeated `idx1` frames for 2× speed and exact A/V sync).
   - Audio: Encode `01wb` `16 kHz` mono PCM via `MediaCodec` (`audio/mp4a-latm` AAC).
   - Mux: Combine H.264 + AAC into `.mp4` via `MediaMuxer`, write accurate `creation_time` metadata from the resolved capture date, and commit atomically to `MediaStore.Video.Media` (`DATE_TAKEN`, `DATE_MODIFIED`, `IS_PENDING`).

### D. One-Way Auto-Sync & Deduplication (M7)
- Fingerprint every camera item deterministically (`relativePath + byteSize + SHA-256(first 64KB + last 64KB)`).
- Query `SyncLedgerDatabase`: skip fingerprints already synced.
- Process new items sequentially inside a `WorkManager` foreground worker with progress notification, recording each item in `SyncLedgerDatabase` only *after* `MediaStore` `IS_PENDING = 0` succeeds.
- Sync never deletes anything on the camera or the phone. Deleting only happens when the user confirms it (SECURITY.md §1).
