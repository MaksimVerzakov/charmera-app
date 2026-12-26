# Security & Data-Safety Policy

Charmatic handles personal photos, videos, and removable USB/microSD hardware. Every agent and contributor must uphold these invariants without exception.

**Reporting a problem:** tell the repository owner privately. Don't put details of a vulnerability in a public issue or pull request.

---

## 1. Camera Storage Safety & One-Way Sync Invariant (Zero Data Loss)

- **Strictly Read-Only Sync:** USB camera discovery, scanning, and One-Way Auto-Sync only read from the camera. The app writes to it only for the confirmed deletes below. Sync MUST NEVER delete, rename, move, or modify files on the camera or microSD card.
- **Explicit User-Confirmed Cleanup & Delete Exceptions:** Only when the user explicitly confirms **"Clean up Charmera"** in Settings or on the empty gallery or checks **"Also delete from Charmera"** in the Delete confirmation dialog may the app issue bounded FAT32 or exFAT file unlinks (`SCSI WRITE(10)`). By default, cleanup deletes exclusively files whose fingerprint is in `SyncLedgerDatabase` and whose phone copy is found both when the list is built and right before each delete; an unchecked-by-default **"Delete all photos and videos"** opt-in checkbox inside the cleanup dialog allows explicitly removing unsynced camera media as well. User-checked item deletes run immediately if connected or execute from the local `pending_camera_deletes` queue on next USB connect. Unrequested camera files are never modified, and LBA 0 (MBR) writes are rejected.
- **What a Fingerprint Covers:** SHA-256 over the file size, the first 64 KB and the last 64 KB, not the whole file (`ContentFingerprinter.kt`). A queued delete for a phone item with no fingerprint matches by file name, media type and a time within 10 seconds, so a new shot that reuses the name is kept.
- **Copies From an Earlier Installation:** With photo access, a sync records such a copy in `SyncLedgerDatabase` instead of saving the shot again, so cleanup may then delete the camera file. A photo must have exactly the same picture data, every byte outside the metadata. A converted video can't be compared by content, so its name, shot time (within 2 seconds) and length must all match. Anything less is imported again (`EarlierImports.kt`).
- **Deleting From FAT32 Cards:** Directory entries are unlinked (`0xE5`) before the cluster chain is freed in all FAT copies. The free-space counter (FSInfo) is updated last.
- **Deleting From exFAT Cards:** The same confirmations apply. Before the first write, the file's directory slots are re-read and must hold the same file with a valid checksum, its clusters must be complete and marked as used, and none may belong to the root folder or the allocation bitmap. Otherwise nothing is written. The slots are marked unused before the clusters are freed in the allocation bitmap. The FAT and boot sectors are never written.
- **No Trust in Partial Reads:** A read that returns fewer bytes than requested is an error, never data. Before unlinking a file, its directory slots are re-read and must still hold the same name, first cluster, and size.
- **History Stays on This Phone:** The sync history and sync preferences are excluded from Android backup and device transfer. On another phone they would describe copies that are not there.
- **One-Way Sync Guarantee:** Connecting an empty, swapped, or formatted microSD card MUST NEVER delete or alter photos or videos already saved on the user's phone.

---

## 2. Offline-First & Zero Telemetry

- **No Internet Permission:** The Android app MUST NOT declare `android.permission.INTERNET` or `ACCESS_NETWORK_STATE`, including through a library. `MergedManifestTest` checks the permissions of the built app.
- Zero analytics, crash-reporting SDKs, ad networks, or external API calls. All EXIF repair, AVI decoding, MP4 transcoding, and sync ledger indexing run **100% locally on-device**.
- This invariant directly backs our Google Play Data Safety declaration (*"No data collected, no data shared"*).

---

## 3. Least-Privilege Android Permissions

- Use **USB Host attach intents (`ACTION_USB_DEVICE_ATTACHED`)** scoped to the Kodak Charmera (`VID 0x1b3f`, `PID 0x8301`). Never accept USB sticks, card readers or other USB devices.
- Use scoped **`MediaStore`** APIs (`Pictures/Charmatic`, `Movies/Charmatic`) to save imported media — never request broad `MANAGE_EXTERNAL_STORAGE`.
- `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED` and, up to Android 12, `READ_EXTERNAL_STORAGE` have one use: finding shots from an earlier installation in the Charmatic folders, to show them and not import them again. Never query other folders with them. The app must keep working when they are refused or limited to selected photos.
- Besides those, the built app has only `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_DATA_SYNC` for the sync, `WAKE_LOCK` and `RECEIVE_BOOT_COMPLETED` from WorkManager, and AndroidX's private broadcast permission. A new one needs a change to `MergedManifestTest` and this file.
- The only content provider of the app itself, `SharedItemsProvider`, is not exported. It lists just the items in the share that Android's share sheet asks about, and access is granted for that one share.
- Debug builds also have a receiver that plugs in a simulated camera. Only adb can call it (`android.permission.DUMP`), and its code is in `src/debug`, which release builds don't include.
- Do not request `POST_NOTIFICATIONS`. The app shows sync progress itself, and the foreground sync works without the permission.

---

## 4. Untrusted External Media Hardening

FAT32 and exFAT microSD cards and USB Mass Storage volumes may contain corrupted, truncated, or maliciously crafted files. All binary parsers (FAT32 and exFAT readers, JPEG segment walker, EXIF TIFF/IFD parser, RIFF/AVI demuxer) MUST enforce:
- **Strict bounds checks** before every buffer slice, offset seek, or allocation (real Charmera JPEGs already contain out-of-bounds `MakerNote` & `InteropIFD` offsets!).
- **Integer overflow guards** on RIFF chunk sizes, `idx1` entry counts, and TIFF tag counts (`cnt * typeSize`).
- **Memory caps** to prevent OOM crashes: photos (`32 MB`), video frames (`8 MB`), sound chunks (`4 MB`), EXIF APP1 payloads (`64 KB`), and `idx1` tables (`500,000` entries).
- **Path-traversal rejection:** Reject or sanitize relative paths containing `..`, leading `/`, NUL bytes, or control characters before deriving `MediaStore` display names.
- **Damaged-input tests:** Every parser is run against cut-off and randomly changed files (`DamagedInput.kt`). A new parser needs the same test.
- **No shell interpolation:** Never invoke shell commands with file names or URIs.

---

## 5. Atomic Phone Storage Commits

- All imports to Android `MediaStore` MUST set `IS_PENDING = 1` before writing bytes, verify stream flush/close, and flip `IS_PENDING = 0` only after the camera file was read in full and the stored file has the expected size.
- On cancellation, USB disconnect, or I/O error, delete the pending `MediaStore` row and any temporary cache file, and do NOT mark the item as synced in the sync ledger.
- Rotating a photo changes one byte of the copy on the phone, the EXIF orientation, and never rewrites the picture. The copy keeps its modified time. The photo on the camera is not changed.

---

## 6. Secret & Personal Media Hygiene

- Never commit `.env`, `.env.local`, Android signing keystores (`*.jks`, `*.keystore`, `*.p12`), `keystore.properties`, or tokens. Local `.githooks/pre-commit` blocks these file types once `git config core.hooksPath .githooks` is set. It does not look for tokens inside other files.
- The upload key for releases is kept in GitHub Actions secrets (`CHARMERA_*`). `android-release.yml` writes it to temporary storage for the build and deletes it afterwards.
- Never commit personal photos or videos taken on a user's camera into git or PR assets. Unit and integration tests MUST use minimal, programmatically generated synthetic JPEG/AVI fixtures that reproduce the exact Charmera byte quirks documented in [`docs/HARDWARE.md`](./docs/HARDWARE.md).
