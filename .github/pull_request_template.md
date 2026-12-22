## Summary
<!-- Concise description of what this PR changes and why -->

- **Linear Issue:** `TES-XX`

## Before / After Screenshots *(Required for any UI change)*
<!-- Capture with `android preview render` or `adb screencap`, upload via `node scripts/upload-pr-screenshots.mjs <pr-number> ...`, and embed below -->
| Screen | Before (`main`) | After (PR) |
| --- | :---: | :---: |
| Camera | <!-- `<img src="https://github.com/MaksimVerzakov/charmera-app/blob/pr-assets/pr-XX/before-camera.png?raw=true" width="260" />` --> | <!-- `<img src="https://github.com/MaksimVerzakov/charmera-app/blob/pr-assets/pr-XX/after-camera.png?raw=true" width="260" />` --> |

## Verification
<!-- Exact commands run and results -->
- [ ] `node scripts/validate-repo.mjs`
- [ ] Android tests (`./gradlew testDebugUnitTest`) *(if applicable)*

## Checklist
- [ ] Follows [`AGENTS.md`](AGENTS.md) (branch prefix, Conventional Commits, one milestone per PR)
- [ ] Follows [`DESIGN.md`](DESIGN.md) & [`packages/design-tokens/tokens.json`](packages/design-tokens/tokens.json) *(if UI changed)*
- [ ] Follows [`SECURITY.md`](SECURITY.md) (read-only camera invariant, offline-first, no secrets)
- [ ] Before/After UI screenshots uploaded to `pr-assets` *(if UI changed)*
