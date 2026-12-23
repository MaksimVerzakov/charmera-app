# Charmera App — Android (`apps/android`)

Native **Kotlin + Jetpack Compose + Material 3** companion app for the Kodak Charmera keychain digital camera.

- **Status:** Active v1.0 target (`minSdk 29`, `targetSdk 36`, `compileSdk 37.1`).
- **Offline-First:** Declares zero `INTERNET` permission (enforced by `SecurityGuardrailTest`).
- **Design System:** Mapped 1:1 from [`../../packages/design-tokens/tokens.json`](../../packages/design-tokens/tokens.json) and enforced by `DesignSystemGuardrailTest`.

## Local Commands

```bash
cd apps/android
./gradlew testDebugUnitTest   # Unit + design-system & security guardrail tests
./gradlew assembleDebug       # Build debug APK
```

## References
- [`../../DESIGN.md`](../../DESIGN.md)
- [`../../SECURITY.md`](../../SECURITY.md)
- [`../../docs/HARDWARE.md`](../../docs/HARDWARE.md)
- [`../../docs/ARCHITECTURE.md`](../../docs/ARCHITECTURE.md)
