# Charmera Gallery

An unofficial, offline-first companion monorepo (**Android**, **iOS**, and **Web** — starting with **Android v1.0**) for the **Kodak Charmera** keychain digital camera.

> **Disclaimer:** Charmera Gallery is an independent, unofficial companion utility and is not affiliated with, endorsed by, or sponsored by Eastman Kodak Company or RETO Production Ltd.

---

## What It Solves

1. **Accurate Shot Dates (Lossless EXIF Repair):** Fixes the Kodak Charmera firmware's malformed EXIF timestamps (`YYYY:MM:DD:HH:MM:SS` extra colon), strips out-of-bounds `MakerNote`/`InteropIFD` pointers, corrects `640×480` → `1440×1080` EXIF dimensions without re-encoding JPEG pixels, and writes atomic `MediaStore` `DATE_TAKEN` timestamps so Android Gallery & Google Photos sort photos on the real date they were taken — never "today".
2. **Native `.avi` Playback & MP4 Transcoding:** Plays Charmera `1440×1080 @ 30fps` Motion-JPEG + 16 kHz PCM `.avi` clips smoothly inside the app (correctly honoring Generalplus `AviPackerV3` repeated-offset `idx1` frame holds for exact A/V sync) and hardware-transcodes clips to standard **MP4 (H.264 + AAC)** with accurate `creation_time` metadata on import.
3. **One-Way Non-Destructive Auto-Sync:** Automatically imports new photos and videos when you plug in your Charmera over USB-C, deduplicates via a local content-fingerprint ledger, keeps the camera volume strictly **read-only**, and never deletes saved files from your phone if the camera card is cleared.

---

## Monorepo Structure

```text
charmera-app/
├── AGENTS.md                   # Universal agentic workflow, PR, SemVer & guardrail rules
├── CLAUDE.md                   # Pointer to AGENTS.md
├── DESIGN.md                   # Kodak Charmera visual design system & component registry
├── SECURITY.md                 # Read-only camera, offline-first & binary-parser safety rules
├── docs/
│   ├── HARDWARE.md             # Real-device verified USB VID/PID, EXIF & AVI specs
│   └── ARCHITECTURE.md         # Cross-platform monorepo & Android technical architecture
├── packages/
│   ├── design-tokens/
│   │   └── tokens.json         # Single source of truth for colors, type, radii & spacing
│   └── charmera-core/          # Kotlin Multiplatform (commonMain) shared EXIF/AVI/sync core
├── apps/
│   ├── android/                # Kotlin + Jetpack Compose + Material 3 (Active v1.0 target)
│   ├── ios/                    # SwiftUI companion (Planned)
│   └── web/                    # Web companion (Planned)
├── scripts/
│   └── validate-repo.mjs       # Repo, token & governance verification script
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
3. Read [`AGENTS.md`](./AGENTS.md), [`DESIGN.md`](./DESIGN.md), and [`SECURITY.md`](./SECURITY.md) before making changes.

---

## Roadmap

Tracked in Linear under project **Charmera App (`P-TES-1`)**:
- **M1:** Repo Foundation, Agent Rules & Design Spec (`TES-10`)
- **M2:** Android App Shell & Kodak Design System (`TES-11`, `TES-12`)
- **M3:** Camera Connection & Media Browser (`TES-13`, `TES-14`)
- **M4:** Lossless EXIF Repair & Photo Import (`TES-15`, `TES-16`)
- **M5:** Native AVI Video Player & Viewer (`TES-17`, `TES-18`)
- **M6:** AVI-to-MP4 Transcoder & Video Import (`TES-19`)
- **M7:** One-Way Auto-Sync & Deduplication (`TES-20`)
- **M8:** Blind-Box Themes, Batch Date Tool & Polish (`TES-21`)
- **M9:** Publishing & Distribution — Google Play + GitHub Releases (`TES-22`, `TES-23`)
