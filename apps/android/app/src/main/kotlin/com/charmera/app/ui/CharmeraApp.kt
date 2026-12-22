package com.charmera.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.prefs.AppPreferences
import com.charmera.app.data.sync.SyncSettings
import com.charmera.app.ui.components.CharmeraBottomBar
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraDeviceIcon
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.components.CharmeraSpecCard
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.CharmeraTopBar
import com.charmera.app.ui.components.GalleryTab
import com.charmera.app.ui.components.SpecRow
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.gallery.PhoneGalleryScreen
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.app.ui.gallery.PhoneGalleryViewModel
import com.charmera.app.ui.settings.CharmeraSettingsSheet
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.sync.SyncViewModel
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.core.model.MediaType

@Composable
fun CharmeraApp(
  galleryViewModel: PhoneGalleryViewModel = viewModel(),
  syncViewModel: SyncViewModel = viewModel(),
) {
  val context = LocalContext.current
  val appPrefs = remember(context) { AppPreferences.getInstance(context) }
  val uiPrefs by appPrefs.uiPrefs.collectAsState()
  val galleryState by galleryViewModel.uiState.collectAsState()
  val syncState by syncViewModel.uiState.collectAsState()
  val appVersionName = remember(context) { resolveAppVersionName(context) }

  val permissionsLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions(),
  ) { _ ->
    galleryViewModel.refreshPhoneGallery()
  }

  LaunchedEffect(Unit) {
    val missingPermissions = buildList {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
          add(Manifest.permission.READ_MEDIA_IMAGES)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
          add(Manifest.permission.READ_MEDIA_VIDEO)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
          add(Manifest.permission.POST_NOTIFICATIONS)
        }
      } else if (
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
      ) {
        add(Manifest.permission.READ_EXTERNAL_STORAGE)
      }
    }
    if (missingPermissions.isNotEmpty()) {
      permissionsLauncher.launch(missingPermissions.toTypedArray())
    }
  }

  var cleanupNotice by remember { mutableStateOf<String?>(null) }

  CharmeraAppShell(
    galleryState = galleryState,
    syncState = syncState,
    thumbnailLoader = galleryViewModel.thumbnailLoader,
    appVersionName = appVersionName,
    selectedEdition = uiPrefs.selectedEdition,
    cleanupNotice = cleanupNotice,
    onSelectEdition = appPrefs::setEdition,
    onConnectCamera = galleryViewModel::connectCamera,
    onSyncNow = syncViewModel::startSyncNow,
    onCancelSync = syncViewModel::cancelSync,
    onCleanUpCharmera = {
      cleanupNotice = "USB card cleanup for synced files is coming in the next update. No files were deleted from your Charmera."
    },
    onDismissBanner = galleryViewModel::dismissBanner,
    onItemClick = { _ ->
      // Full-screen photo/video viewer with Share & Delete ships in TES-26.
    },
  )
}

@Composable
fun CharmeraAppShell(
  galleryState: PhoneGalleryUiState = PhoneGalleryUiState(isLoadingGallery = false),
  syncState: SyncUiState = SyncUiState(),
  thumbnailLoader: ThumbnailLoader? = null,
  appVersionName: String = "0.10.0",
  initialTab: GalleryTab = GalleryTab.Photos,
  initialShowSettings: Boolean = false,
  selectedEdition: BlindBoxEdition? = null,
  cleanupNotice: String? = null,
  onSelectEdition: ((BlindBoxEdition) -> Unit)? = null,
  onConnectCamera: () -> Unit = {},
  onSyncNow: () -> Unit = {},
  onCancelSync: () -> Unit = {},
  onCleanUpCharmera: () -> Unit = {},
  onDismissBanner: () -> Unit = {},
  onItemClick: (PhoneMediaItem) -> Unit = {},
) {
  var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
  var showSettings by rememberSaveable { mutableStateOf(initialShowSettings) }
  var previewEdition by rememberSaveable { mutableStateOf(BlindBoxEdition.FLING_1987) }
  val activeEdition = selectedEdition ?: previewEdition

  BackHandler(enabled = showSettings) {
    showSettings = false
  }

  CharmeraTheme(edition = activeEdition) {
    val colors = CharmeraTheme.colors
    Box(modifier = Modifier.fillMaxSize()) {
      Scaffold(
        containerColor = colors.surfaceCanvas,
        topBar = {
          CharmeraTopBar(
            title = "CHARMERA",
            badgeText = null,
            actions = {
              CharmeraDeviceIcon(
                isConnected = galleryState.isDeviceConnected,
                onClick = { showSettings = true },
              )
            },
          )
        },
      ) { innerPadding ->
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        ) {
          PhoneGalleryScreen(
            uiState = galleryState,
            syncState = syncState,
            activeTab = selectedTab,
            thumbnailLoader = thumbnailLoader,
            onConnectCamera = onConnectCamera,
            onCancelSync = onCancelSync,
            onDismissBanner = onDismissBanner,
            onItemClick = onItemClick,
          )

          CharmeraBottomBar(
            selectedTab = selectedTab,
            onSelectTab = { selectedTab = it },
            modifier = Modifier.align(Alignment.BottomCenter),
          )
        }
      }

      if (showSettings) {
        CharmeraSettingsSheet(
          selectedEdition = activeEdition,
          syncState = syncState,
          isDeviceConnected = galleryState.isDeviceConnected,
          appVersionName = appVersionName,
          cleanupNotice = cleanupNotice,
          onSelectEdition = { edition ->
            previewEdition = edition
            onSelectEdition?.invoke(edition)
          },
          onSyncNow = onSyncNow,
          onCancelSync = onCancelSync,
          onCleanUpCharmera = onCleanUpCharmera,
          onClose = { showSettings = false },
        )
      }
    }
  }
}

private fun resolveAppVersionName(context: Context): String = runCatching {
  val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    context.packageManager.getPackageInfo(
      context.packageName,
      PackageManager.PackageInfoFlags.of(0),
    )
  } else {
    @Suppress("DEPRECATION")
    context.packageManager.getPackageInfo(context.packageName, 0)
  }
  pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: "0.10.0"
}.getOrDefault("0.10.0")

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun PhotosEmptyDisconnectedPreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(isLoadingGallery = false),
    initialTab = GalleryTab.Photos,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun PhotosWithMediaDisconnectedPreview() {
  val sampleTime = 1797970000000L
  val samplePhotos = listOf(
    PhoneMediaItem("img:1", 1L, "", "PICT0001.jpg", MediaType.Photo, 420_000, sampleTime),
    PhoneMediaItem("img:2", 2L, "", "PICT0002.jpg", MediaType.Photo, 415_000, sampleTime - 60_000),
    PhoneMediaItem("img:3", 3L, "", "PICT0003.jpg", MediaType.Photo, 438_000, sampleTime - 120_000),
    PhoneMediaItem("img:4", 4L, "", "PICT0004.jpg", MediaType.Photo, 412_000, sampleTime - 86_400_000),
    PhoneMediaItem("img:5", 5L, "", "PICT0005.jpg", MediaType.Photo, 449_000, sampleTime - 86_500_000),
    PhoneMediaItem("img:6", 6L, "", "PICT0006.jpg", MediaType.Photo, 405_000, sampleTime - 86_600_000),
  )
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      allMedia = samplePhotos,
    ),
    initialTab = GalleryTab.Photos,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun VideosWithMediaPreview() {
  val sampleTime = 1797970000000L
  val sampleVideos = listOf(
    PhoneMediaItem("vid:1", 10L, "", "MOVI0004.mp4", MediaType.Video, 2_400_000, sampleTime, durationMs = 6_200L),
    PhoneMediaItem("vid:2", 11L, "", "MOVI0008.mp4", MediaType.Video, 5_100_000, sampleTime - 3600_000, durationMs = 67_000L),
    PhoneMediaItem("vid:3", 12L, "", "MOVI0011.mp4", MediaType.Video, 3_300_000, sampleTime - 86_400_000, durationMs = 18_000L),
  )
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      allMedia = sampleVideos,
    ),
    initialTab = GalleryTab.Videos,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun SettingsSheetPreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = true,
    ),
    syncState = SyncUiState(
      settings = SyncSettings(
        lastSyncSummary = "Synced 6 photo(s) & 2 MP4 video(s)",
      ),
      hasConnectedCamera = true,
    ),
    appVersionName = "0.10.0",
    initialShowSettings = true,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun ComponentGalleryPreview() {
  CharmeraTheme {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .background(CharmeraTheme.colors.surfaceCanvas)
        .padding(CharmeraSpacing.Lg),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      CharmeraTopBar(
        title = "CHARMERA",
        badgeText = null,
        actions = {
          CharmeraDeviceIcon(isConnected = true, onClick = {})
        },
      )
      CharmeraPillButton(text = "Primary Pill CTA", onClick = {}, variant = CharmeraButtonVariant.Primary)
      CharmeraPillButton(text = "Outlined Pill CTA", onClick = {}, variant = CharmeraButtonVariant.Outlined)
      CharmeraPillButton(text = "Kodak Yellow CTA", onClick = {}, variant = CharmeraButtonVariant.Accent)
      Row(horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm)) {
        CharmeraStatusBadge(label = "Synced", tone = StatusBadgeTone.Success, showDot = true)
        CharmeraStatusBadge(label = "AVI 0:06", tone = StatusBadgeTone.Video, showDot = true)
        CharmeraStatusBadge(label = "Clock Fix", tone = StatusBadgeTone.Warning)
        CharmeraStatusBadge(label = "Failed", tone = StatusBadgeTone.Error)
      }
      CharmeraSpecCard(
        title = "Shot Metadata",
        rows = listOf(
          SpecRow("Captured", "2026-12-21 19:12:35", monoValue = true),
          SpecRow("Resolution", "1440 × 1080", monoValue = true),
          SpecRow("Format", "JPEG · EXIF Repaired"),
        ),
      )
    }
  }
}
