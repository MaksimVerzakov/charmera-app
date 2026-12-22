# Privacy Policy — Companion for Charmera

**Effective Date:** December 22, 2026  
**Application:** Companion for Charmera (`com.charmera.app`)

---

## 1. Summary (100% Offline, Zero Data Collection)

**Companion for Charmera collects, transmits, sells, and shares zero personal data.**

The app is engineered as a strictly offline utility. It does **not** declare the Android `INTERNET` or `ACCESS_NETWORK_STATE` permissions, contains **no** analytics, telemetry, advertising, or crash-reporting SDKs, and never communicates with any remote server.

---

## 2. Data Accessed on Your Device

To provide its core camera companion features, the app accesses the following data **locally on your device only**:

- **Camera / microSD Storage (Read-Only):** When you connect a Kodak Charmera or microSD card reader and explicitly choose a folder via Android's Storage Access Framework (SAF), the app requests **read-only** access (`FLAG_GRANT_READ_URI_PERMISSION`) to browse `.jpg` photos and `.avi` videos. The app **never writes, modifies, renames, or deletes** any file on your camera or memory card.
- **Phone Media Library (`Pictures/Charmera` & `Movies/Charmera`):** When you choose to save or auto-sync photos and transcoded `.mp4` videos, the app writes copies into your phone's local media library using Android `MediaStore`. Clearing or disconnecting your camera **never** deletes media from your phone.
- **Local Sync Ledger & App Preferences:** To avoid duplicating already-imported files during one-way sync, the app stores SHA-256 content fingerprints, filenames, timestamps, and your selected colorway theme in a private on-device SQLite database and `SharedPreferences`. You can clear this history at any time from the **Sync** tab or by uninstalling the app.
- **Notifications (Optional, Android 13+):** Used solely to display local progress notifications while foreground one-way auto-sync is running.

---

## 3. Data Sharing & Third Parties

- **Data Collected:** None.
- **Data Shared with Third Parties:** None.
- **Third-Party SDKs / Trackers:** None.

This policy matches our **Google Play Data Safety** declaration: *No data collected* and *No data shared with third parties*.

---

## 4. Children's Privacy

Because Companion for Charmera operates completely offline and does not collect any information from any user, it does not knowingly collect personal information from children under 13 (or the applicable age of digital consent in your jurisdiction).

---

## 5. Trademark & Unofficial Companion Disclaimer

**Companion for Charmera** is an independent, unofficial companion utility created for owners of the Kodak Charmera keychain digital camera. It is **not** affiliated with, endorsed by, sponsored by, or officially connected with Eastman Kodak Company or RETO Production Limited. All product names and trademarks are the property of their respective owners.

---

## 6. Changes & Contact

If future versions ever introduce optional network features, this Privacy Policy will be updated before release and users will be informed clearly.

For questions or support regarding this Privacy Policy, please open an issue on the project repository or contact the developer listed on the Google Play Store listing.
