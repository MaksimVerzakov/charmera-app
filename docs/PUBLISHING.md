# Publishing & Release Guide (Google Play & GitHub Releases)

This guide walks through building signed release artifacts (`.aab` for Google Play, `.apk` for direct sideloading / GitHub Releases), hosting the Privacy Policy, and completing the Google Play Console submission for **Charmera Gallery** (`com.charmera.app`).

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
- **Option A (Fastest for private repo):** Create a public GitHub Gist or small public repo containing `docs/PRIVACY_POLICY.md` and enable **GitHub Pages** on it (`https://<username>.github.io/charmera-privacy/`).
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
  > • **Accurate Shot Dates (Lossless EXIF Repair):** Fixes malformed camera EXIF timestamps so imported photos keep their true shot date in Google Photos & Gallery instead of saving as "today". Includes a Batch Date-Offset Repair tool for rolls shot when the camera clock was unset.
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
  5. Batch Date-Offset Repair sheet
  6. 7 Blind-Box Colorway theme picker in Settings

### C. Play Console Declarations
- **App Access:** All functionality is available without login (note the built-in **Demo Roll** so Play reviewers can test gallery, EXIF repair, AVI playback, MP4 transcoding, and one-way sync without needing physical USB hardware!).
- **Data Safety:**
  - Does your app collect or share any of the required user data types? → **No**.
- **Foreground Service Permission (`FOREGROUND_SERVICE_DATA_SYNC`):**
  - Justification: *"Used strictly while transferring and transcoding user-initiated or USB-triggered camera photos/videos from local USB OTG / microSD storage to local MediaStore so Android does not terminate active MP4 transcoding when the user switches apps."*
- **Ads:** No ads.
- **Content Rating (IARC):** Utility / Photography — Everyone / PEGI 3.
- **Play Account Closed Testing Requirement:** New personal Google Play Developer accounts (created after Nov 2023) require a **Closed Testing track with at least 12 opted-in testers for 14 consecutive days** before Production access is unlocked. Use the Internal Testing track first on your own device (`TES-23`), then promote to Closed Testing.

---

## 6. Physical Device QA Checklist (`TES-23`)

Before uploading to Play Console, verify on a real Android phone + physical Kodak Charmera:
1. Install signed `app-release.apk` (R8 enabled) via `adb install -r`.
2. Verify first-run onboarding sheet appears, try **Demo Roll**, and confirm Blind-Box theme persists across app force-stop/restart.
3. Plug in Kodak Charmera (`0x1b3f:0x8301`) via USB-C OTG → verify status ticker detects camera → grant read-only SAF folder access to `/DCIM`.
4. Inspect a real `PICT*.jpg` → verify **EXIF Fixed (Extra Colon)** is shown → tap **Save Photo** → verify photo appears in Google Photos / Gallery under `Pictures/Charmera` with the **exact original shot date**, NOT today.
5. Tap a real `MOVI*.avi` → verify smooth 30fps video + 16 kHz audio playback → tap **Transcode & Save** → verify `.mp4` plays in Android Gallery with synced audio and accurate creation date.
6. Test **Batch Date-Offset Repair** (`Fix Date` on multi-selected shots) → verify shifted dates preserve intervals.
7. Enable **Auto-Sync on Connect**, run **Sync Now**, run a second **Sync Now** → verify 0 duplicates imported, and verify zero files were written or modified on the Charmera microSD card.
