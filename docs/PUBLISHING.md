# Publishing & Release Guide (Google Play & GitHub Releases)

This guide walks through building signed release artifacts (`.aab` for Google Play, `.apk` for direct sideloading / GitHub Releases), hosting the Privacy Policy, and completing the Google Play Console submission for **Charmera Gallery** (`com.xamvz.photosync`).

---

## 1. Generate & Secure Your Android Upload Keystore (One-Time)

> **Never commit `*.jks`, `*.keystore`, or passwords to Git.** `.gitignore` and `.githooks/pre-commit` block keystore files from entering the repository.

Run on your local Mac outside the repository (e.g. `~/CharmeraKeys/`):

```bash
mkdir -p ~/CharmeraKeys
keytool -genkeypair -v \
  -keystore ~/CharmeraKeys/charmera-upload.jks \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -alias charmera-upload
```

Back up `charmera-upload.jks` and its passwords in a password manager (1Password, iCloud Keychain, Bitwarden). If you enroll in **Google Play App Signing**, Google manages the final distribution key and this keystore serves as your **upload key**.

---

## 2. Build Signed `.aab` and `.apk` Locally

Export the four signing environment variables (never hardcode them in `build.gradle.kts`):

```bash
export JAVA_HOME="/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
export CHARMERA_KEYSTORE_PATH="$HOME/CharmeraKeys/charmera-upload.jks"
export CHARMERA_KEYSTORE_PASSWORD="<your-keystore-password>"
export CHARMERA_KEY_ALIAS="charmera-upload"
export CHARMERA_KEY_PASSWORD="<your-key-password>"

cd apps/android
./gradlew :charmera-core:jvmTest :app:testDebugUnitTest :app:bundleRelease :app:assembleRelease
```

Artifacts produced:
- **Play Store Bundle (`.aab`):** `apps/android/app/build/outputs/bundle/release/app-release.aab`
- **Direct Install APK (`.apk`):** `apps/android/app/build/outputs/apk/release/app-release.apk`
- **R8 Deobfuscation Mapping:** `apps/android/app/build/outputs/mapping/release/mapping.txt`

### Deterministic SemVer Versioning
`apps/android/app/build.gradle.kts` automatically derives `versionName` and monotonic `versionCode` (`major * 1000000 + minor * 1000 + patch`) from the latest `vX.Y.Z` Git tag. You can also override explicitly:
```bash
./gradlew :app:bundleRelease -PcharmeraVersionName=1.0.0 -PcharmeraVersionCode=1000000
```

---

## 3. Configure Automated GitHub Releases

Every merge to `main` automatically creates a `vX.Y.Z` tag via `.github/workflows/release.yml`, which then calls `.github/workflows/android-release.yml` to build that tag and publish a GitHub Release. To attach signed, installable `.aab` and `.apk` files, add these four **Repository Secrets** in GitHub (**Settings → Secrets and variables → Actions**):

| Secret Name | Value |
| --- | --- |
| `CHARMERA_KEYSTORE_BASE64` | Output of `base64 -i ~/CharmeraKeys/charmera-upload.jks \| pbcopy` |
| `CHARMERA_KEYSTORE_PASSWORD` | Your keystore password |
| `CHARMERA_KEY_ALIAS` | `charmera-upload` |
| `CHARMERA_KEY_PASSWORD` | Your key password |

*(If these secrets are not yet configured, the workflow still builds unsigned release artifacts to verify R8 shrinking and uploads them as a draft release. Android refuses to install an unsigned APK.)*

---

## 4. Publish the Privacy Policy URL

Google Play requires a publicly accessible HTTPS URL for your Privacy Policy (`docs/PRIVACY_POLICY.md`):
- **Option A:** Once this repository is public, use the link to `docs/PRIVACY_POLICY.md` on GitHub, or turn on **GitHub Pages** for a plain web page.
- **Option B:** Host `PRIVACY_POLICY.md` on your personal website or Cloudflare Pages.

---

## 5. Google Play Console Checklist

### A. Store Listing Copy (Trademark-Safe)
- **App Name (max 30 chars):** `Charmera Gallery`
- **Short Description (max 80 chars):**  
  `Fix shot dates, play & convert AVI clips to MP4, and auto-sync your Charmera.`
- **Full Description:**
  > **Charmera Gallery** is an offline-first Android companion built for owners of the Kodak Charmera keychain digital camera.
  >
  > **Key Features**
  > • **Accurate Shot Dates (Lossless EXIF Repair):** Fixes malformed camera EXIF timestamps so imported photos keep their true shot date in Google Photos & Gallery instead of saving as "today".
  > • **Play & Convert `.avi` Videos to `.mp4`:** Watch 30fps MJPEG + 16 kHz PCM camera clips directly in-app with accurate frame-hold timing, and transcode them to shareable H.264/AAC `.mp4` videos with original timestamps preserved.
  > • **Non-Destructive One-Way Auto-Sync:** Automatically import only new photos and videos with SHA-256 deduplication. Your camera volume is strictly read-only, and clearing your camera never deletes media from your phone.
  > • **7 Colorway Themes:** Match the app header to your camera with 7 retro colorways (Amber, Crimson, Midnight, Cobalt, Silver, Warm Cream, Frosted).
  > • **100% Offline & Private:** Zero internet permission, zero analytics, zero ads.
  >
  > *Disclaimer: Charmera Gallery is an independent, unofficial companion utility and is not affiliated with, endorsed by, or sponsored by Eastman Kodak Company or RETO Production Limited.*

### B. Store Graphics (`docs/store-assets/`)
- **App Icon (512 × 512 PNG):** `docs/store-assets/play-icon-512.png`
- **Feature Graphic (1024 × 500 PNG):** `docs/store-assets/feature-graphic-1024x500.png`
- **Phone Screenshots (1080 × 1920+ PNG):** Capture 4–6 screenshots during physical device QA (`TES-23`) showing:
  1. Connected Camera Gallery with date headers & AVI badges
  2. Photo Detail Sheet showing Lossless EXIF Repair status
  3. Built-in AVI Video Player + Transcode to MP4
  4. One-Way Auto-Sync dashboard & safety toggles
  5. 7 Blind-Box Colorway theme picker in Settings

### C. Play Console Declarations
- **App Access:** All functionality is available without login. The app has no sample photos, so reviewers without a Charmera only see the empty gallery. Add a link to a video of a real sync.
- **Data Safety:**
  - Does your app collect or share any of the required user data types? → **No**.
- **Foreground Service Permission (`FOREGROUND_SERVICE_DATA_SYNC`):**
  - Justification: *"Used strictly while transferring and transcoding user-initiated or USB-triggered camera photos/videos from local USB OTG / microSD storage to local MediaStore so Android does not terminate active MP4 transcoding when the user switches apps."*
- **Photo and Video Permissions (`READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`):** Play Console asks for a declaration, and Google decides whether the use qualifies.
  - Justification: *"The app is a gallery for photos and videos imported from a Kodak Charmera camera. It needs lasting access to its album folders to show shots from an earlier installation and to avoid importing them twice. The photo picker can't do this: the app has to compare every shot on the camera with the whole album at each sync, and the user can't know which items to pick."*
- **Ads:** No ads.
- **Content Rating (IARC):** Utility / Photography — Everyone / PEGI 3.
- **Play Account Closed Testing Requirement:** New personal Google Play Developer accounts (created after Nov 2023) require a **Closed Testing track with at least 12 opted-in testers for 14 consecutive days** before Production access is unlocked. Use the Internal Testing track first on your own device (`TES-23`), then promote to Closed Testing.

---

## 6. Physical Device QA Checklist (`TES-23`)

Before uploading to Play Console, verify on a real Android phone + physical Kodak Charmera:
1. Install signed `app-release.apk` (R8 enabled) via `adb install -r`.
2. Choose a different camera in Settings and confirm the theme is still there after a force-stop and restart.
3. Plug in the Charmera (`0x1b3f:0x8301`) over USB-C and allow USB access. Sync starts by itself.
4. Check a photo in Google Photos under `Pictures/Charmera`: it has the **original shot date**, not today.
5. Check a short and a long video with sound under `Movies/Charmera`: picture and sound are complete, in sync, and dated correctly.
6. Reconnect the camera, then pull down on the photos to sync again. Nothing is imported twice.
7. Unplug the camera during a sync. The app says what was not saved. Reconnect and confirm that the rest is imported.
8. Delete one synced photo from the phone, then run **Clean up Charmera**. That photo stays on the camera, and the other synced files are removed.
9. Rotate the phone with a photo open and with a delete dialog open.
10. Repeat steps 3 to 8 with a card formatted as exFAT. Afterwards, check the card for errors on a computer.
