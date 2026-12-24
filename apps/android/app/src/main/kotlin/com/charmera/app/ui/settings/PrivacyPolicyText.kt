package com.charmera.app.ui.settings

internal data class PrivacyPolicySection(
  val title: String,
  val paragraphs: List<String>,
)

/** In-app copy of `docs/PRIVACY_POLICY.md`. `PrivacyPolicyTest` keeps the two identical. */
internal object PrivacyPolicyText {
  const val EFFECTIVE = "Effective December 25, 2026"

  val sections = listOf(
    PrivacyPolicySection(
      title = "Summary",
      paragraphs = listOf(
        "Charmera Gallery works entirely on your phone. It collects no personal data, and the developer receives none.",
        "The app has no internet permission and contains no ads, analytics or crash reporting.",
      ),
    ),
    PrivacyPolicySection(
      title = "What the app uses on your phone",
      paragraphs = listOf(
        "Your Charmera: the app reads photos and videos from the camera over USB so you can browse and import them.",
        "Your photo library: the app saves imports to the Charmera folders in Pictures and Movies, and shows the photos and videos it saved there. If you allow access to your photos and videos, it also looks in the Charmera folders in Pictures, Movies and DCIM for shots from an earlier installation, shows them, and doesn't import them again. It does not look at your other photos. Without this access the app still works, but after a reinstall it doesn't show earlier imports and may import them again.",
        "Sync history: the app keeps a private list of imported and deleted files, with their names, sizes, dates and a digital fingerprint, so it doesn't import them twice.",
        "Settings: the app remembers your choices, such as the selected camera color.",
        "Motion sensor: the 3D camera tilts as you move your phone. Sensor readings are not saved.",
        "Notifications: the app never asks to send them. Android 12 and older show one with sync progress during an import.",
      ),
    ),
    PrivacyPolicySection(
      title = "Deleting photos and videos",
      paragraphs = listOf(
        "Importing never deletes anything from your camera. Files are only deleted when you confirm it.",
        "Clean up Charmera deletes files from the camera that are also saved on your phone. If you also choose to delete all photos and videos, it deletes files that are not on your phone too.",
        "When you delete an item from your phone in the app, you can choose to delete it from the camera as well. If the camera isn't connected, this happens the next time you connect it.",
      ),
    ),
    PrivacyPolicySection(
      title = "Sharing",
      paragraphs = listOf(
        "The app does not send or sell your data to anyone.",
        "If backup is turned on in your phone's settings, Android may include the app's settings, such as the selected theme, in your own backup. The sync history is left out. The developer cannot see your backup.",
      ),
    ),
    PrivacyPolicySection(
      title = "How long data is kept",
      paragraphs = listOf(
        "Sync history and settings stay on your phone until you clear the app's storage in Android settings or uninstall the app.",
        "Imported photos and videos stay in your phone's library until you delete them, even if you uninstall the app.",
      ),
    ),
    PrivacyPolicySection(
      title = "Security",
      paragraphs = listOf(
        "Sync history and settings are kept in the app's private storage, which other apps cannot normally read. Imported photos and videos are in your shared library, so apps you allow to see your photos can open them.",
      ),
    ),
    PrivacyPolicySection(
      title = "Children",
      paragraphs = listOf(
        "The app collects no data from anyone, including children.",
      ),
    ),
    PrivacyPolicySection(
      title = "Changes and contact",
      paragraphs = listOf(
        "If the app's use of data changes, this policy will be updated before the change is released.",
        "For privacy questions, contact the developer at the email address on the app's Google Play page.",
      ),
    ),
    PrivacyPolicySection(
      title = "Unofficial app",
      paragraphs = listOf(
        "Charmera Gallery is an independent app. It is not affiliated with, endorsed by or sponsored by Eastman Kodak Company or RETO Production Limited.",
      ),
    ),
  )
}
