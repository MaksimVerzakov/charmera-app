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

## Simulated Camera (debug builds only)

An emulator has no USB port, so debug builds contain a simulated Charmera with a 32 GB FAT32 card. The app reads it through its own USB storage protocol, file system, sync and clean up. Only Android's USB calls and its USB permission dialog are left out, so test those with a real camera. Release builds don't contain it.

```bash
sim() { adb -s emulator-5554 shell am broadcast -n com.xamvz.photosync/com.charmera.app.simulated.SimulatedCameraReceiver -a "$@"; }
sim PLUG                                     # first time: a card with 8 photos and 2 videos
sim UNPLUG
sim SHOOT --ei photos 2 --ei videos 1        # adds shots to the card
sim NEW_CARD --ei photos 5 --ei damaged 1    # swaps the card; no extras means an empty card
sim UNREADABLE_CARD
sim PLUG --ei unplug_after_kb 2000           # the cable comes out during the sync
sim PLUG --ei kb_per_second 500              # slow enough to watch the progress
sim PLUG --ez needs_permission true          # then: sim ALLOW
```

Commands that change the card also unplug the camera. Each one logs `<command> done` under the tag `SimulatedCamera`.

## E2E Tests

`MainFlowsTest` taps through first launch, sync, a pulled cable, share, delete and clean up, with the simulated camera. Gradle starts its own emulator for it:

```bash
./gradlew e2ePhoneDebugAndroidTest
```

GitHub runs these tests after each merge to `main`, and a failing test stops the release. Pull requests don't run them, so start the **E2E (Android Emulator)** workflow by hand to check one. Don't use `connectedDebugAndroidTest` with a phone attached: it replaces the app on every connected device and clears its data.

## References
- [`../../DESIGN.md`](../../DESIGN.md)
- [`../../SECURITY.md`](../../SECURITY.md)
- [`../../docs/HARDWARE.md`](../../docs/HARDWARE.md)
- [`../../docs/ARCHITECTURE.md`](../../docs/ARCHITECTURE.md)
