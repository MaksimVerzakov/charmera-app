# `packages/charmera-core` (Kotlin Multiplatform Shared Core)

Compiler-enforced multiplatform business logic shared across **Android**, **iOS**, and **Web** (`src/commonMain/`).

## Rules
- **Zero `java.*` or `android.*` imports** inside `src/commonMain/`. Use pure Kotlin stdlib, `kotlinx-datetime`, and `kotlinx-serialization`.
- All core binary/domain logic lives here:
  - Media domain models & chronological grouping (`com.charmera.core.model`, `com.charmera.core.scanner`)
  - Kodak Charmera USB hardware classification (`com.charmera.core.usb`)
  - Lossless JPEG EXIF APP1 rebuilder & capture-date resolver (Milestone 4)
  - Bounds-checked RIFF/AVI `idx1` frame-hold demuxer (Milestone 5)
  - Content fingerprinting & one-way sync diff planner (Milestone 7)

## Running Tests
```bash
cd apps/android
./gradlew :charmera-core:jvmTest
```
