# Agent Rules

**Read this file first before making any change in this repository.** These rules apply uniformly to every AI coding agent (Antigravity, Claude Code, Codex, Cursor, Gemini CLI) and human contributor so outputs remain consistent, secure, and mergeable.

---

## 1. Worktree Isolation (One Chat = One Worktree)

- Maintain **one worktree per chat/session** under `.worktrees/<branch-name>`. Do all branch work and revisions for a task inside that single worktree instead of spawning parallel worktrees.
- Configure tracked repository hooks once per clone/worktree:
  ```bash
  git config core.hooksPath .githooks
  ```
- Copy `.env` / `.env.local` (if present in the repository root) into any newly created worktree. Never commit `.env*` files.
- Clean up merged or abandoned worktrees promptly:
  ```bash
  git worktree remove --force .worktrees/<name> && git worktree prune
  ```

---

## 2. Branch & Pull Request Workflow (Never Push to `main`)

- **NEVER commit or push directly to `main`.** Local `.githooks/pre-push` enforces this, and CI validates PRs targeting `main`.
- Always create a descriptive branch:
  - `feat/<short-name>` — new features (triggers a **minor** version bump `x.Y.0` on merge)
  - `fix/<short-name>` — bug fixes or UI/media adjustments (triggers a **patch** version bump `x.y.Z` on merge)
  - `chore/<short-name>`, `docs/<short-name>`, `refactor/<short-name>`, `test/<short-name>` — maintenance, docs, or tooling
- Push the branch (`git push -u origin <branch-name>`) and **always open the Pull Request yourself** using `gh pr create` with:
  - A Conventional Commit PR title (`feat: ...`, `fix: ...`, `chore: ...`, `docs: ...`)
  - A concise summary, verification commands run, and any screenshots
- **Merge only when every check on the latest commit is green.** A check GitHub shows as skipped is fine: the Android jobs skip PRs that only touch docs, scripts or hooks. GitHub cannot enforce this on the current plan. Stacked PRs (a PR based on another PR's branch) run the same checks; merge them from the bottom up.
- **Claude reviews each PR once**, when it is opened or leaves draft (`.github/workflows/claude-review.yml`). One reviewer looks for real bugs, and a second one joins when a PR can affect how photos are deleted, moved, imported or dated. It skips trivial changes, Dependabot PRs and PRs from forks. Fix or answer its comments before merging; a green check only means that the review ran.
- **UI PRs require Before/After screenshots (enforced by CI):** Whenever a PR changes Android (or future iOS/Web) UI (`apps/android/app/src/main/kotlin/com/charmera/app/ui/**` or `apps/android/app/src/main/res/**`):
  1. Capture **Before (`main`)** and **After (branch)** phone-viewport PNGs headlessly with `android preview render --build-working-dir <dir>/apps/android/app --fqn <PreviewFqn> --output <dir>` (or `adb exec-out screencap -p` from a connected Android device).
  2. Upload them to the dedicated orphan `pr-assets` branch so `main` stays free of binary PR assets:
     ```bash
     node scripts/upload-pr-screenshots.mjs <pr-number> \
       before-camera.png=/path/to/before.png \
       after-camera.png=/path/to/after.png
     ```
  3. Embed a **Before / After** comparison table in the PR body using GitHub's `?raw=true` blob URLs (which render inline in private and public repos):
     ```markdown
     | Screen | Before (`main`) | After (PR) |
     | --- | :---: | :---: |
     | Camera | <img src="https://github.com/MaksimVerzakov/charmatic/blob/pr-assets/pr-<N>/before-camera.png?raw=true" width="260" /> | <img src="https://github.com/MaksimVerzakov/charmatic/blob/pr-assets/pr-<N>/after-camera.png?raw=true" width="260" /> |
     ```

---

## 3. Conventional Commits & Tag-Driven Semantic Versioning

- Use Conventional Commits for all commits and PR titles (`feat:`, `fix:`, `feat!:`, `chore:`, `docs:`, `refactor:`, `test:`).
- Do **not** manually bump hardcoded version strings inside feature branches (avoids merge conflicts across PRs).
- Merging to `main` triggers `.github/workflows/release.yml`, which inspects the latest `vX.Y.Z` Git tag and the merged commit message to tag and push the next semantic version automatically.

---

## 4. Incremental, Quota-Conscious Delivery (One Milestone = One PR)

- Break multi-step work into small, self-contained milestones (do not use Linear or external issue trackers).
- **Never bundle multiple milestones into one monolithic PR.**
- Complete, test, push, and open the PR for **one milestone at a time**, and end every session with a clear **Next Step** so work can resume seamlessly across sessions or agents.
- **Concise PR Handoff:** Do not repeat a full change summary in chat after opening/updating a PR — the PR already describes it. Only share the PR link and the **Next Step** needed from the user.

---

## 5. Design System Gate (Read `DESIGN.md` Before Any UI Work)

- Before adding or modifying any screen, component, dialog, or control, read [`DESIGN.md`](./DESIGN.md).
- **Single Source of Truth:** All colors, type scales, radii, and spacing originate in [`packages/design-tokens/tokens.json`](./packages/design-tokens/tokens.json).
- **Order of preference:** Reusable UI component → Theme style/recipe → Design token. Never hardcode hex literals (`Color(0x...)`, `#...`), ad-hoc corner radii, or off-scale font sizes in feature screens.
- Automated guardrail tests enforce token sync, forbid raw hex/radii outside theme packages, and require every reusable UI component to be documented in `DESIGN.md`. A drifting change must fail CI.

---

## 6. Security & Media Data Safety (Read `SECURITY.md`)

- **Camera Storage Safety:** Browsing and One-Way Auto-Sync remain strictly read-only. Only the explicit user-confirmed **"Clean up Charmera"** action in Settings or on the empty gallery (which by default deletes only files whose SHA-256 fingerprint is in `SyncLedgerDatabase` and whose phone copy still exists, with an unchecked-by-default opt-in checkbox to delete all photos and videos) or user-confirmed item deletion may unlink files over FAT32 or exFAT, never touching LBA 0 (MBR). One-way sync must never delete phone media if the camera is empty or cleared.
- **Offline-First / Zero Telemetry:** Do not add `android.permission.INTERNET`, analytics SDKs, or network calls without explicit user approval and an update to `SECURITY.md` and the Play Store Privacy Policy.
- **Untrusted USB Media Hardening:** Treat every JPEG, EXIF block, and RIFF/AVI file from FAT32 or exFAT USB storage as untrusted binary input. Enforce strict bounds checks, integer-overflow guards, and path-traversal sanitization (`..`, absolute paths).
- **Atomic Phone Writes:** Always commit `MediaStore` writes using `IS_PENDING = 1` → write & flush → `IS_PENDING = 0`, deleting pending rows on failure or USB disconnect.
- **Secret Hygiene:** Never commit `.env*`, signing keystores (`*.jks`, `*.keystore`, `*.p12`), API tokens, or personal user photos/videos from a real camera. Use synthetic test fixtures only.

---

## 7. Hardware & Architecture References

- Real Kodak Charmera USB VID/PID, FAT32 layout, JPEG EXIF defects, and `Generalplus AviPackerV3` `idx1` frame-hold behavior are documented in [`docs/HARDWARE.md`](./docs/HARDWARE.md).
- Monorepo layout and platform pipelines are documented in [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md).
- Always run repository validation before committing:
  ```bash
  node scripts/validate-repo.mjs
  ```
  *(Once `apps/android` is scaffolded in M2+, also run `./gradlew testDebugUnitTest lintDebug` inside `apps/android`.)*

---

## 8. Verify Named References Before Implementing

- Whenever the user cites an existing product, app, UI pattern, or spec as a reference (for example, *"like Google Photos"* or *"use the Material 3 component"*), verify the actual reference (real visuals, official spec, or exact behavior) before designing or building.
- If you cannot directly inspect or verify how the reference actually looks or behaves, **stop and ask the user to clarify (or share a screenshot/description)** instead of guessing and implementing an approximation.
