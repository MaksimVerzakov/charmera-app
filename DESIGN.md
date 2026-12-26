# Charmatic — Design System

**Read this before adding any screen, component, dialog, or styling.** Do not invent ad-hoc styles. Every color, radius, spacing step, and typography role is defined in [`packages/design-tokens/tokens.json`](./packages/design-tokens/tokens.json) and mapped into platform theme files (`apps/android` Compose theme first; iOS SwiftUI and Web CSS tokens in future milestones).

**Order of preference:** Reusable UI component → Theme style/recipe → Design token.

---

## 1. Visual Identity in One Paragraph

Charmatic channels the official **Kodak Charmera** (1987 Kodak Fling homage) product design from `kodak.com` and `kodak.retopro.co`:
- **Color Blocking:** High-contrast **Kodak Amber Yellow (`#FFB700`)** edge-to-edge top brand chrome, crisp **Pure White (`#FFFFFF`)** gallery canvas, **Spec Gray (`#F4F4F4`)** metadata/settings cards, **Pure Black (`#000000`)** video/dark badge fills, and **Deep Ink (`#1A1A1A`)** typography and solid pill buttons.
- **Accents with Purpose:** **Kodak Red (`#E30613`)** signals video/recording badges and Kodak heritage accents; **Success Green (`#007E33`)** signals synced media; **Warning Amber (`#FFB74A`)** flags unset camera clocks or fallback dates.
- **Typography:** Bold, tight-tracked **Barlow** (`700 Bold`, `-0.02em`) headlines paired with clean **Barlow** (`500 Medium`) body copy and tabular monospace numerals for capture dates, `1987` retro labels, resolutions, and EXIF tags.
- **Flat, Tactile Geometry:** Flat surfaces separated by `1dp` hairline borders (`rgba(26, 26, 26, 0.12)`), generous `24dp` card rounding on hero/spec panels, `12dp` media grid tiles, and full-pill `60dp` action buttons. Soft shadows are reserved strictly for floating menus/popovers.
- **Trademark-Safe Publishing Rule:** Use the Kodak Charmera visual language (palette, typography, retro 1987 Fling geometric striping, 35mm sprocket motifs) while positioning the app clearly as an **unofficial companion app** and using an original camera icon (never copying Kodak's trademarked K-logo verbatim).

---

## 2. Hard Rules (Enforced by Automated Guardrail Tests)

1. **Tokens only — zero raw colors in feature code.**
   - No `Color(0x...)` literals or hex strings outside the generated/mapped theme package (`ui/theme/`).
   - Every color token in `ui/theme/` must match [`packages/design-tokens/tokens.json`](./packages/design-tokens/tokens.json) exactly.
2. **Type scale only.**
   - Use only the semantic typography roles defined in §4 (`display`, `headline`, `title`, `body`, `label`, `monoMeta`). Never pass raw `sp` values directly in feature screens.
3. **Radius tokens only.**
   - Use only `radius.xs` (`4dp`), `radius.sm` (`6dp`), `radius.input` (`8dp`), `radius.card` (`12dp`), `radius.panel` (`24dp`), `radius.pill` (`60dp`), and `radius.full` (`999dp`). No hardcoded `RoundedCornerShape(14.dp)` etc. in feature screens.
4. **Flat hairline hierarchy.**
   - Use `border.hairline` (`1dp` at `12%` ink opacity) and `#F4F4F4` surface contrast for cards and EXIF spec rows. Reserve elevation shadows strictly for floating sheets/tooltips.
5. **Document every reusable UI component.**
   - Every component added to `ui/components/` must have a row in §6 of this file. Guardrail tests fail if an undocumented component is added.

---

## 3. Color Tokens

Canonical source: [`packages/design-tokens/tokens.json`](./packages/design-tokens/tokens.json).

| Token | Hex / Value | Role |
| :--- | :--- | :--- |
| `brand.yellow` | `#FFB700` | Sticky top bar, primary brand chrome, active brand highlights |
| `brand.gold` | `#F0C417` | Secondary CTA fill, warm retro accent |
| `brand.red` | `#E30613` | Video indicator dot, record accent, heritage stripe |
| `surface.canvas` | `#FFFFFF` | Primary app canvas, gallery background, dialogs |
| `surface.spec` | `#F4F4F4` | EXIF/AVI spec table cards, grouped settings panels, empty states |
| `surface.ticker` | `#000000` | Top connection/sync status ticker bar, dark badges |
| `ink.primary` | `#1A1A1A` | Primary headings, body text, solid primary pill button fill |
| `ink.secondary` | `#5B5F73` | Secondary descriptions, timestamps, helper captions (WCAG AA on light surfaces) |
| `ink.inverse` | `#FFFFFF` | Text on `surface.ticker` or `ink.primary` fills |
| `ink.inverseSecondary` | `#B8BCCB` | Secondary metadata on dark `surface.ticker` surfaces (viewer counter, durations) |
| `border.hairline` | `#1F1A1A1A` (`rgba(26,26,26,0.12)`) | Card borders and `1dp` horizontal dividers inside spec cards |
| `status.success` | `#007E33` | Synced checkmark icon & success text (WCAG AA on light & `status.successBg`) |
| `status.successBg` | `#E0F4E8` | Synced pill badge background |
| `status.warning` | `#FFB74A` | Unset RTC / date-fallback warning icon & accent |
| `status.warningBg` | `#FFF6E9` | Warning banner background |
| `status.error` | `#C62828` | Error text, destructive actions, failed transfer badge (WCAG AA on light & `status.errorBg`) |
| `status.errorBg` | `#FEE7E7` | Error banner background |

### Colorway Full-App Themes (1987 Charmera Editions)
Every Charmera edition drives the full app palette (top bar, tinted canvas, card panels, floating pills, ink, borders, interactive accents, and live-animated Settings sheet). `edition.secretClear` (Frosted / Transparent) adapts transparently to the Android device's current light/dark system theme (and Material You dynamic color on Android 12+):

| Edition Token | Display Name | Mode | Header Fill / Ink | Canvas / Card | Accent Fill / Ink |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `edition.fling1987` (Default) | Amber | Light | `#FFB700` / `#1A1A1A` | `#FFFDF7` / `#F8F1DE` | `#FFB700` / `#1A1A1A` |
| `edition.redWordmark` | Crimson | Light | `#E30613` / `#FFFFFF` | `#FFF9F9` / `#FBEBEC` | `#E30613` / `#FFFFFF` |
| `edition.blackRainbow` | Midnight | Dark | `#121216` / `#F5F6FA` | `#0E0E12` / `#1B1C24` | `#FFB700` / `#121216` |
| `edition.retroBlue` | Cobalt | Light | `#1E64C8` / `#FFFFFF` | `#F6F9FF` / `#E6EFFC` | `#1E64C8` / `#FFFFFF` |
| `edition.classicGray` | Silver | Light | `#D9D9D9` / `#1A1A1A` | `#F7F7F8` / `#EAECEF` | `#C9185B` / `#FFFFFF` |
| `edition.creamGeometric` | Warm Cream | Light | `#F5EFE0` / `#1A1A1A` | `#FBF8F1` / `#EFE7D6` | `#1E64C8` / `#FFFFFF` |
| `edition.secretClear` | Frosted | System Light/Dark | Device system (fallback `#F3EDF7` / `#1D1B20`) | Device system (fallback `#FEF7FF` / `#ECE6F0`) | Device system (fallback `#6750A4` / `#FFFFFF`) |

### Millennium Editions (2000)
The second blind-box series, picked with `CharmeraSeriesSwitch`. Metallic shells with a silver lens ring; the artwork keeps the real layout and colors with neutral lettering in place of Kodak's names and logos.

| Edition Token | Display Name | Mode | Header Fill / Ink | Canvas / Card | Accent Fill / Ink |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `edition.platinumStripe` | Platinum | Light | `#D3D8E0` / `#14182B` | `#F8F9FB` / `#E8EBF1` | `#2340B8` / `#FFFFFF` |
| `edition.pinkSunset` | Bubblegum | Light | `#E6B3D1` / `#2E1224` | `#FFF8FB` / `#FCE6F0` | `#C2256F` / `#FFFFFF` |
| `edition.orangePixel` | Tangerine | Light | `#F0702E` / `#1F1006` | `#FFFAF6` / `#FCEADD` | `#F0702E` / `#1F1006` |
| `edition.greenRibbed` | Lime | Light | `#98CF50` / `#14200A` | `#FBFDF5` / `#EDF5DC` | `#98CF50` / `#14200A` |
| `edition.blueDots` | Ocean | Dark | `#1D4F8C` / `#F2F7FD` | `#08182C` / `#10294A` | `#5CD0E6` / `#08182C` |
| `edition.blackGold` | Gold | Dark | `#17130B` / `#DDB950` | `#0D0B07` / `#1E1A11` | `#DDB950` / `#17130B` |
| `edition.secretMirror` | Mirror | Light | `#AEB4BC` / `#131A24` | `#F5F7FA` / `#E2E7EE` | `#36475E` / `#FFFFFF` |

---

## 4. Typography

- **Primary Font Family:** `Barlow` (`Bold 700` for headings/buttons; `Medium 500` for body/labels).
- **Monospace Family:** Tabular monospace (`JetBrains Mono` or platform `FontFamily.Monospace` with `tnum`) for dates, frame counters, file sizes, EXIF tags, and `1987` badges.

| Token | Font & Weight | Size | Line Height | Tracking | Usage |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `type.display` | Barlow Bold (700) | `32sp` | `36sp` | `-0.02em` | Onboarding hero headlines, empty-state display |
| `type.headline` | Barlow Bold (700) | `24sp` | `28sp` | `-0.02em` | Screen titles, date group section headers |
| `type.title` | Barlow Bold (700) | `18sp` | `24sp` | `-0.01em` | Card titles, spec sheet titles, dialog headers |
| `type.body` | Barlow Medium (500) | `15sp` | `22sp` | `0em` | Descriptions, body copy, spec row values |
| `type.label` | Barlow Bold (700) | `13sp` | `16sp` | `0.02em` | Pill button labels, filter chips, nav items |
| `type.monoMeta` | Monospace Medium (500) | `11sp` | `15sp` | `0.04em` | Top black status ticker, EXIF keys/dates, video durations, `1987` badges |

---

## 5. Geometry & Spacing

- **4dp Base Grid:** `spacing.xs = 4dp`, `spacing.sm = 8dp`, `spacing.md = 12dp`, `spacing.lg = 16dp`, `spacing.xl = 24dp`, `spacing.xxl = 32dp`.
- **Corner Radii:**
  - `radius.xs` = `4dp` (micro tags)
  - `radius.sm` = `6dp` (thumbnail inner badges)
  - `radius.input` = `8dp` (inputs, search boxes)
  - `radius.card` = `12dp` (gallery photo/video tiles)
  - `radius.panel` = `24dp` (hero banners, `#F4F4F4` EXIF spec sheets, bottom sheets, empty states)
  - `radius.pill` = `60dp` (primary/secondary buttons, filter chips, status pills)
  - `radius.full` = `999dp` (circular play/close/hotspot buttons, status dots)
- **Gallery Grid:** 3 columns, or 6 from `600dp` wide (phones in landscape). Both mix plain tiles with `2x2`, `3x2` and `2x3` ones, using the patterns in `BentoGridPlanner`, and a wide gallery of two or more items never ends in a gap. Turning the phone keeps the same photos on screen.
- **Photo and Video Viewer:** In portrait the controls sit on black above and below the picture. In landscape the picture fills the screen and the controls lie on top of it, on a soft `surface.ticker` shadow from the top and bottom edges, with the date next to the back arrow and the video times in the same row as the slider. A tap hides them together with Android's own bars, also on a video, where the play button plays and pauses.
- **Touch Targets:** Minimum `48dp × 48dp` for all interactive controls.

---

### Motion

All motion comes from `CharmeraMotion` in `ui/theme/`. Don't write one-off durations or springs in feature screens.

- **Moving or resizing:** `CharmeraMotion.spatial()`, a spring without bounce that can be interrupted halfway.
- **Badges, bars and loaded thumbnails:** `CharmeraMotion.fade()`. Never fade two full screens of photos through each other.
- **Opening a photo or video:** it grows out of its tile and shrinks back into the tile of the item on screen. Pulling it down and Android's back gesture move the same picture (`ViewerTransition`).
- **Rotating a photo:** it turns a quarter clockwise with `CharmeraMotion.spatial()` while it grows or shrinks to fit. No message, because the result is visible.
- **Photo/Video switch and pages inside Settings:** both sides slide together in the direction of travel.
- **Blind box opening:** the one showpiece. Its times live in `BlindBoxTimeline`, and one phone-motor tick follows each shake. With animations turned off in Android's settings, the camera appears at once.
- **Floating date & fast scroller:** only while scrolling, never on open or after switching mode. Dragging the right-edge fast-scroll thumb expands it with `CharmeraMotion.spatial()` in the active accent, reveals subtle floating Year/Month anchor chips alongside the right edge (no solid track), replaces the top date pill with an attached Month+Year floating bubble, and fires crisp `SegmentTick` haptics on month and year boundaries.

---

## 6. Core UI Component Registry

*(Components implemented starting in Milestone 2; every reusable component in `apps/android/.../ui/components/` must be registered here.)*

| Component | Role & Visual Pattern |
| :--- | :--- |
| `CharmeraTopBar` | `#FFB700` (or active colorway) Material 3 `TopAppBar` with bold `Barlow` `Charmatic` title and right-corner actions |
| `CharmeraDeviceIcon` | Borderless `72dp × 48dp` button showing the active Charmera edition's strict straight-on front view directly in the header's top-right corner that opens Settings |
| `CharmeraBottomBar` | Compact Google Camera-style floating pill switcher with icon-only Photo/Video modes, spring-animated sliding thumb, horizontal swipe support, and active Blind-Box colorway. Hidden while the gallery is empty |
| `CharmeraFastScroller` | Google Photos-style right-edge flush pill handle (`48dp` touch target) with `UnfoldMore` glyph, active-accent expansion, subtle floating Year/Month anchor chips while scrubbing (no rail backdrop), attached Month+Year date bubble, and `SegmentTick` haptics on month/year crossings. Fades out while idle |
| `CharmeraSelectionBar` | Google Photos-style sheet at the bottom edge with `Share` and `Delete`, sliding in while photos or videos are selected in place of `CharmeraBottomBar`. `Share` opens Android's own share sheet, which previews everything selected and, from Android 15, lets items be unselected |
| `CharmeraCard` | Reusable Material 3 `OutlinedCard` panel (`#F4F4F4`, `24dp` radius, `1dp` hairline border) used across Settings, banners, spec cards, and empty states |
| `Charmera3dTurntablePicker` | Gyroscope-driven 3D Charmera edition selector rendering a live 60/120 FPS native OpenGL ES 3.0 `TextureView` hero camera that tilts smoothly in both yaw and pitch with phone hand movement, paired with a bottom strip of visual camera preview thumbnails, 7 for the selected series (no variant text labels, TalkBack accessible) |
| `CharmeraSeriesSwitch` | Material 3 segmented control, `1987` / `Millennium`, in the active accent. Switching picks a camera of that series right away |
| `CharmeraEditionCard` | `Select your Charmera` card with the `CharmeraSeriesSwitch` and `Charmera3dTurntablePicker`, plus `Blind box` to leave the choice to chance. Shared by Settings and the empty gallery |
| `BlindBoxScreen` | Game on a dark stage, shown on first launch and from `Blind box` in `CharmeraEditionCard`: tap a `1987` or `Millennium` blind box in 3D, and a random Charmera of that series bursts out, never the current one (secret design 1 in 48) and sets the theme. `Start` goes to the gallery, `Try again` brings two new boxes, `Choose another` opens Settings. The way out before opening is `Skip` on first launch and `Choose myself` later |
| `CharmeraStorageCard` | Space used on the camera with a flat bar and a subtle right-aligned `Clean up Charmera` text button. Only while connected, shared by Settings and the empty gallery |
| `CharmeraSyncCard` | One-row `Sync Charmera` state, shared by Settings and the empty gallery: Material 3 wavy ring with `3 items left` and a cancel icon while syncing, green check with `Sync complete`, or a `Sync now` / `Connect` button on the right |
| `CharmeraPhotoAccessCard` | One-row `Photo access` with an `Allow` button, below the camera picker in Settings, where it shows without scrolling, and only while access is missing or limited to selected photos |
| `CharmeraSyncStatus` | `Sync complete`, `Sync incomplete` or `Charmera not connected` headline with one card, above the gallery. The Material 3 loading indicator uses an area of the same size, so the photos stay put when one replaces the other or a pull turns into a sync, and only one shows at a time. Swiping up hides it; Settings keeps showing a problem |
| `CharmeraPillButton` | `60dp` pill CTA built on Material 3 `Button` in 3 variants: `Primary` (`#1A1A1A` fill / `#FFFFFF` ink), `Outlined` (`#FFFFFF` fill / `1dp #1A1A1A` border), `Accent` (`#FFB700` or `#F0C417` fill / `#1A1A1A` ink) |
| `CharmeraSpecCard` | `#F4F4F4` `24dp` rounded panel with key-value rows (`0.38f`/`0.62f` columns, `12dp` gap) separated by `1dp` `border.hairline` rules (mirrors Kodak's `feature-chart` table for EXIF/AVI metadata) |
| `CharmeraStatusBadge` | Compact pill chip (`Synced`, `AVI`, `Date Fixed`, `Clock Warning`) using semantic status tokens |
| `CharmeraEmptyState` | Centered `#F4F4F4` `24dp` panel with bold `Barlow` headline, optional badge, helper copy, and primary pill CTA. Used when only photos or only videos are missing; a fully empty gallery shows `CharmeraEditionCard`, `CharmeraStorageCard` and `CharmeraSyncCard` |

---

## 7. UX Writing & Information Minimalism

Every visible string, subtitle, badge, and banner competes with the user's photos and slows decisions. Apply these four canonical principles on every screen, dialog, and empty state:

1. **Maximize Signal-to-Noise Ratio (NN/g Heuristic #8 — Aesthetic & Minimalist Design):**
   - Only show information the user needs to make the *current* decision.
   - Never repeat state that is already visually obvious (e.g., do not print the active colorway name as a subtitle directly above the highlighted colorway chip, and do not show raw camera filenames like `PICT0003.jpg` in the viewer header when the date/time is already shown).
2. **Ruthless Dialog Brevity (Material Design 3 UX Writing):**
   - **Titles:** 2–4 words framed as a direct question or action (`Delete photo?`, `Clean up Charmera?`).
   - **Body text:** Omit completely when the title and controls are self-explanatory. Never explain default expected behavior (e.g., users already expect deleted photos to stay deleted).
   - **Controls & Checkboxes:** Single concise label only — **never attach helper subtitles to checkboxes or switches** (`Also delete from Charmera`, not a 2-line explanation underneath).
   - **Action buttons:** 1–2 verb-first words matching the title (`Delete`, `Cancel`, `Connect`).
3. **Quiet Feedback (Apple HIG Alerts & Direct Manipulation):**
   - When an action's visual result is already visible (a deleted item disappears, a theme color changes, background housekeeping runs), **do not show a persistent banner or notification narrating it**.
   - Reserve top banners and alerts strictly for **errors** or **blocking actions required from the user**.
4. **Progressive Disclosure & Plain User Language:**
   - Hide implementation mechanics and hardware jargon (`one-way`, `read-only`, `SD card`, `queued`, `ledger`, `MediaStore`) from user-facing copy.
   - Keep empty-state and card subtitles to **one short sentence** (ideally ≤ 8 words).

| Element | Do This | Avoid This |
| :--- | :--- | :--- |
| **Delete dialog** | Title `Delete photo?` + single-line checkbox `Also delete from Charmera` + `Cancel` / `Delete` | Explaining sync-tombstone behavior in a paragraph + adding a subtitle under the checkbox |
| **Post-delete feedback** | Remove the item immediately from the grid/viewer (no banner) | Showing a persistent dismissible banner `"Deleted from phone · Queued to delete..."` |
| **Settings card** | `"Remove synced files from Charmera."` | `"Delete photos and videos from your Charmera that are already synced to this phone."` |
| **Viewer header** | Two-row date & time, centered in portrait (`Tue, 22 Dec 2026` / `12:35`) | Adding raw camera filenames (`PICT0003.jpg`), item counters, or format tags |
| **Sync progress** | Main screen: only the Material 3 loading indicator (no container, above the photos), then the result in an area of the same size. Never a message at the bottom. Settings: `"3 items left"` | `"Fingerprinting 3/8"`, `"Transcoding 3/8 · PICT0003.avi (40%)"` |

---

## 8. Extending the Design System

1. Add or update the token in [`packages/design-tokens/tokens.json`](./packages/design-tokens/tokens.json).
2. Map the token in platform theme code (`apps/android/.../ui/theme/`).
3. Update the matching table in this `DESIGN.md`.
4. Run `node scripts/validate-repo.mjs` and the Android design-system guardrail tests.

---

## 9. Before Opening Any UI PR

- [ ] Used registered components first, then tokens from `packages/design-tokens/tokens.json`.
- [ ] Zero hardcoded hex colors, corner radii, or off-scale font sizes in feature code.
- [ ] Audited all visible copy and feedback against §7 (no checkbox subtitles, no redundant titles/filenames, no post-action success banners, plain user language).
- [ ] Verified phone portrait viewport and accessible touch targets (`>= 48dp`) + content descriptions.
- [ ] Captured Before/After screenshots on the `pr-assets` branch and linked them in the PR description.
