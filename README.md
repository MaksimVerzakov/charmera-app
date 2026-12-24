# Charmera Gallery

An unofficial, offline Android app for the **Kodak Charmera** keychain digital camera. It copies photos and videos from the camera to the phone over USB-C, with the right dates.

> **Disclaimer:** Charmera Gallery is an independent, unofficial app. It is not affiliated with, endorsed by, or sponsored by Eastman Kodak Company or RETO Production Ltd.

**Status:** in development, not on Google Play yet. iOS and web versions are planned, but no code exists for them.

**Needs:** Android 10 or later, a phone with USB host (OTG) support, and a Charmera with a FAT32 or exFAT card.

---

## What It Does

1. **One-way sync:** Plug in the camera, allow USB access, and new photos and videos are imported by themselves. Pull down on the gallery or tap **Sync now** to sync again. A local history prevents duplicates and does not bring back shots you deleted from the phone. Sync never changes the camera, and an empty card never deletes anything from the phone.
2. **Correct shot dates:** The camera writes malformed EXIF dates (`YYYY:MM:DD:HH:MM:SS`), wrong dimensions and broken pointers. The app repairs them without re-encoding the picture, so gallery apps sort photos by the date they were taken.
3. **Videos that play anywhere:** Motion-JPEG `.avi` clips are converted to MP4 (H.264 + AAC) during the import, with picture and sound kept in sync.
4. **Gallery:** View, share, rotate and delete the imported photos and videos. The app shows only what it imported itself.
5. **Camera clean-up:** **Clean up Charmera** deletes files from the camera, after you confirm, when a copy is still on the phone. Deleting files that are not on the phone is a separate choice, off by default. When you delete a shot from the phone, you can also delete it from the camera.
6. **Camera themes:** Seven 1987 and seven Millennium designs, each with a 3D camera and an app theme. A blind box picks the first one.

The app has no internet permission, ads or analytics. See [`SECURITY.md`](./SECURITY.md) and the [privacy policy](./docs/PRIVACY_POLICY.md).

### Known Limits

- The app accepts one USB ID, read from a 1987 edition camera. It has not been checked with a Millennium camera.
- exFAT import and clean-up are tested with card images, not yet with a real card from the camera.

---

## Monorepo Structure

```text
charmera-app/
├── AGENTS.md                   # Universal agentic workflow, PR, SemVer & guardrail rules
├── CLAUDE.md                   # Pointer to AGENTS.md
├── DESIGN.md                   # Kodak Charmera visual design system & component registry
├── SECURITY.md                 # Camera safety, offline-first & binary-parser rules
├── LICENSE, NOTICE             # Apache License 2.0, fonts and trademarks
├── docs/
│   ├── HARDWARE.md             # USB IDs, card layout, EXIF & AVI specs
│   ├── ARCHITECTURE.md         # Monorepo & Android technical architecture
│   ├── PRIVACY_POLICY.md       # Privacy policy, also shown in the app
│   ├── PUBLISHING.md           # Release and Google Play guide
│   └── store-assets/           # Draft store graphics
├── packages/
│   ├── design-tokens/
│   │   └── tokens.json         # Single source of truth for colors, type, radii & spacing
│   └── charmera-core/          # Kotlin Multiplatform (commonMain) shared EXIF/AVI/card/sync core
├── apps/
│   ├── android/                # Kotlin + Jetpack Compose + Material 3
│   ├── ios/                    # Placeholder (planned)
│   └── web/                    # Placeholder (planned)
├── scripts/
│   ├── validate-repo.mjs       # Repo, token & governance verification script
│   ├── upload-pr-screenshots.mjs  # Puts PR screenshots on the pr-assets branch
│   └── render-*                # Redraw the camera pictures
└── .githooks/                  # Local pre-push (blocks main pushes) & pre-commit (secret guard)
```

---

## Quick Start (Contributors & Agents)

1. Enable repository git hooks:
   ```bash
   git config core.hooksPath .githooks
   ```
2. Run repository validation:
   ```bash
   node scripts/validate-repo.mjs
   ```
3. Build and test the Android app. This needs JDK 17 and Android SDK platform 37.1:
   ```bash
   cd apps/android
   ./gradlew :charmera-core:jvmTest :app:testDebugUnitTest :app:assembleDebug
   ```
4. Read [`AGENTS.md`](./AGENTS.md), [`DESIGN.md`](./DESIGN.md), and [`SECURITY.md`](./SECURITY.md) before making changes.

---

## Releases

Each merge to `main` creates a version tag and a GitHub release with a signed `.apk` and `.aab`. [`docs/PUBLISHING.md`](./docs/PUBLISHING.md) covers signing, the test list for a real phone and camera, and Google Play.

---

## License

The code is open source under the [Apache License 2.0](./LICENSE). You can use, change and share it, also commercially, if you keep the license and the [`NOTICE`](./NOTICE) file.

The Barlow fonts have their own license, the [SIL Open Font License](./docs/licenses/Barlow-OFL.txt). The license does not cover the Kodak and Charmera names or the camera designs, which belong to their owners.
