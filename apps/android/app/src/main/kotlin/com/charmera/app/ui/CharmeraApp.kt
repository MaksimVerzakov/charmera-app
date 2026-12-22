package com.charmera.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.viewmodel.compose.viewModel
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.prefs.AppPreferences
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.components.CharmeraSpecCard
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.CharmeraTopBar
import com.charmera.app.ui.components.SpecRow
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.components.StatusTickerStrip
import com.charmera.app.ui.gallery.CameraGalleryScreen
import com.charmera.app.ui.gallery.CameraGalleryUiState
import com.charmera.app.ui.gallery.CameraGalleryViewModel
import com.charmera.app.ui.onboarding.CharmeraOnboardingSheetContent
import com.charmera.app.ui.sync.SyncScreen
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.sync.SyncViewModel
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.core.model.MediaSourceKind
import com.charmera.app.ui.theme.CharmeraBorders
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme

enum class CharmeraTab(
  val label: String,
  val icon: ImageVector,
) {
  Camera("Camera", Icons.Outlined.PhotoCamera),
  Sync("Sync", Icons.Outlined.Sync),
  Settings("Settings", Icons.Outlined.Settings),
}

@Composable
fun CharmeraApp(
  galleryViewModel: CameraGalleryViewModel = viewModel(),
  syncViewModel: SyncViewModel = viewModel(),
) {
  val context = LocalContext.current
  val appPrefs = remember(context) { AppPreferences.getInstance(context) }
  val uiPrefs by appPrefs.uiPrefs.collectAsState()
  val galleryState by galleryViewModel.uiState.collectAsState()
  val syncState by syncViewModel.uiState.collectAsState()
  var manualShowOnboarding by rememberSaveable { mutableStateOf(false) }

  val folderPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocumentTree(),
  ) { treeUri ->
    if (treeUri != null) {
      galleryViewModel.onFolderSelected(treeUri)
    }
  }

  val notificationPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { _ ->
    // Auto-Sync continues cleanly even if notification permission is declined.
  }

  CharmeraAppShell(
    galleryState = galleryState,
    syncState = syncState,
    thumbnailLoader = galleryViewModel.thumbnailLoader,
    selectedEdition = uiPrefs.selectedEdition,
    showOnboarding = !uiPrefs.onboardingCompleted || manualShowOnboarding,
    onSelectEdition = appPrefs::setEdition,
    onDismissOnboarding = {
      manualShowOnboarding = false
      appPrefs.markOnboardingCompleted()
    },
    onTryDemoFromOnboarding = {
      manualShowOnboarding = false
      appPrefs.markOnboardingCompleted()
      galleryViewModel.openDemoRoll()
    },
    onOpenOnboardingGuide = { manualShowOnboarding = true },
    onSelectCameraFolder = { folderPickerLauncher.launch(null) },
    onOpenDemoRoll = galleryViewModel::openDemoRoll,
    onRefresh = galleryViewModel::refreshCurrentSource,
    onDisconnect = galleryViewModel::disconnectSource,
    onSelectFilter = galleryViewModel::selectFilter,
    onToggleSelection = galleryViewModel::toggleItemSelection,
    onSelectAll = galleryViewModel::selectAllVisible,
    onClearSelection = galleryViewModel::clearSelection,
    onInspectItem = galleryViewModel::inspectItem,
    onSaveSingleItem = galleryViewModel::saveSingleItem,
    onSaveSelected = galleryViewModel::saveSelectedItems,
    onSaveSelectedWithOffset = galleryViewModel::saveSelectedItemsWithOffset,
    onDismissBanner = galleryViewModel::dismissBanner,
    onToggleAutoSync = { enabled ->
      if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val granted = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
          notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
      }
      syncViewModel.setAutoSyncOnConnect(enabled)
    },
    onToggleSkipDeleted = syncViewModel::setSkipDeletedFromPhone,
    onSyncNow = { syncViewModel.startSyncNow(useDemoRoll = galleryState.activeSource == MediaSourceKind.DemoRoll) },
    onCancelSync = syncViewModel::cancelSync,
    onClearSyncHistory = syncViewModel::clearLedgerHistory,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharmeraAppShell(
  galleryState: CameraGalleryUiState = CameraGalleryUiState(),
  syncState: SyncUiState = SyncUiState(),
  thumbnailLoader: ThumbnailLoader? = null,
  initialTab: CharmeraTab = CharmeraTab.Camera,
  selectedEdition: BlindBoxEdition? = null,
  showOnboarding: Boolean = false,
  onSelectEdition: ((BlindBoxEdition) -> Unit)? = null,
  onDismissOnboarding: () -> Unit = {},
  onTryDemoFromOnboarding: () -> Unit = {},
  onOpenOnboardingGuide: () -> Unit = {},
  onSelectCameraFolder: () -> Unit = {},
  onOpenDemoRoll: () -> Unit = {},
  onRefresh: () -> Unit = {},
  onDisconnect: () -> Unit = {},
  onSelectFilter: (com.charmera.core.model.MediaFilter) -> Unit = {},
  onToggleSelection: (String) -> Unit = {},
  onSelectAll: () -> Unit = {},
  onClearSelection: () -> Unit = {},
  onInspectItem: (com.charmera.core.model.CameraMediaItem?) -> Unit = {},
  onSaveSingleItem: (com.charmera.core.model.CameraMediaItem) -> Unit = {},
  onSaveSelected: () -> Unit = {},
  onSaveSelectedWithOffset: (Long) -> Unit = {},
  onDismissBanner: () -> Unit = {},
  onToggleAutoSync: (Boolean) -> Unit = {},
  onToggleSkipDeleted: (Boolean) -> Unit = {},
  onSyncNow: () -> Unit = {},
  onCancelSync: () -> Unit = {},
  onClearSyncHistory: () -> Unit = {},
) {
  var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
  var previewEdition by rememberSaveable { mutableStateOf(BlindBoxEdition.FLING_1987) }
  val activeEdition = selectedEdition ?: previewEdition

  CharmeraTheme(edition = activeEdition) {
    val colors = CharmeraTheme.colors
    Scaffold(
      containerColor = colors.surfaceCanvas,
      topBar = {
        Column(modifier = Modifier.fillMaxWidth()) {
          StatusTickerStrip(
            message = galleryState.tickerMessage,
            tone = galleryState.tickerTone,
          )
          CharmeraTopBar(
            title = when (selectedTab) {
              CharmeraTab.Camera -> "CHARMERA"
              CharmeraTab.Sync -> "ONE-WAY SYNC"
              CharmeraTab.Settings -> "SETTINGS"
            },
            badgeText = "1987",
          )
        }
      },
      bottomBar = {
        Column {
          HorizontalDivider(
            thickness = CharmeraBorders.Hairline,
            color = colors.borderHairline,
          )
          NavigationBar(
            containerColor = colors.surfaceCanvas,
            tonalElevation = CharmeraSpacing.Xs * 0,
          ) {
            CharmeraTab.entries.forEach { tab ->
              NavigationBarItem(
                selected = selectedTab == tab,
                onClick = { selectedTab = tab },
                icon = {
                  Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                  )
                },
                label = {
                  Text(
                    text = tab.label,
                    style = CharmeraTheme.type.label,
                  )
                },
                colors = NavigationBarItemDefaults.colors(
                  selectedIconColor = colors.inkPrimary,
                  selectedTextColor = colors.inkPrimary,
                  indicatorColor = colors.brandYellow,
                  unselectedIconColor = colors.inkSecondary,
                  unselectedTextColor = colors.inkSecondary,
                ),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
      ) {
        when (selectedTab) {
          CharmeraTab.Camera -> CameraGalleryScreen(
            uiState = galleryState,
            thumbnailLoader = thumbnailLoader,
            onSelectCameraFolder = onSelectCameraFolder,
            onOpenDemoRoll = onOpenDemoRoll,
            onRefresh = onRefresh,
            onDisconnect = onDisconnect,
            onSelectFilter = onSelectFilter,
            onToggleSelection = onToggleSelection,
            onSelectAll = onSelectAll,
            onClearSelection = onClearSelection,
            onInspectItem = onInspectItem,
            onSaveSingleItem = onSaveSingleItem,
            onSaveSelected = onSaveSelected,
            onSaveSelectedWithOffset = onSaveSelectedWithOffset,
            onDismissBanner = onDismissBanner,
          )
          CharmeraTab.Sync -> SyncScreen(
            uiState = syncState,
            activeCameraSource = galleryState.activeSource,
            onToggleAutoSync = onToggleAutoSync,
            onToggleSkipDeleted = onToggleSkipDeleted,
            onSyncNow = onSyncNow,
            onCancelSync = onCancelSync,
            onSelectCameraFolder = onSelectCameraFolder,
            onClearHistory = onClearSyncHistory,
          )
          CharmeraTab.Settings -> SettingsShellScreen(
            selectedEdition = activeEdition,
            onSelectEdition = { edition ->
              previewEdition = edition
              onSelectEdition?.invoke(edition)
            },
            onOpenOnboardingGuide = onOpenOnboardingGuide,
          )
        }
      }
    }

    if (showOnboarding) {
      ModalBottomSheet(
        onDismissRequest = onDismissOnboarding,
        containerColor = colors.surfaceCanvas,
        shape = CharmeraShapes.Panel,
      ) {
        CharmeraOnboardingSheetContent(
          onGetStarted = onDismissOnboarding,
          onTryDemoRoll = {
            selectedTab = CharmeraTab.Camera
            onTryDemoFromOnboarding()
          },
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsShellScreen(
  selectedEdition: BlindBoxEdition,
  onSelectEdition: (BlindBoxEdition) -> Unit,
  onOpenOnboardingGuide: () -> Unit,
) {
  val colors = CharmeraTheme.colors

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(CharmeraSpacing.Lg),
    verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Lg),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(CharmeraShapes.Panel)
        .background(colors.surfaceSpec)
        .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Panel)
        .padding(CharmeraSpacing.Xl),
      verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Md),
    ) {
      Text(
        text = "Blind-Box Colorway",
        style = CharmeraTheme.type.title,
        color = colors.inkPrimary,
      )
      Text(
        text = "Match your app header to your Charmera shell edition.",
        style = CharmeraTheme.type.body,
        color = colors.inkSecondary,
      )
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
      ) {
        BlindBoxEdition.entries.forEach { edition ->
          val isSelected = edition == selectedEdition
          Row(
            modifier = Modifier
              .clip(CharmeraShapes.Pill)
              .background(if (isSelected) colors.inkPrimary else colors.surfaceCanvas)
              .border(
                width = if (isSelected) CharmeraBorders.Emphasis else CharmeraBorders.Hairline,
                color = if (isSelected) colors.inkPrimary else colors.borderHairline,
                shape = CharmeraShapes.Pill,
              )
              .clickable(role = Role.RadioButton) { onSelectEdition(edition) }
              .padding(horizontal = CharmeraSpacing.Md, vertical = CharmeraSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CharmeraSpacing.Sm),
          ) {
            Box(
              modifier = Modifier
                .size(CharmeraSpacing.Md)
                .clip(CharmeraShapes.Full)
                .background(edition.headerBg)
                .border(CharmeraBorders.Hairline, colors.borderHairline, CharmeraShapes.Full),
            )
            Text(
              text = edition.displayName,
              style = CharmeraTheme.type.label,
              color = if (isSelected) colors.inkInverse else colors.inkPrimary,
            )
          }
        }
      }
    }

    CharmeraSpecCard(
      title = "Privacy & Safety",
      rows = listOf(
        SpecRow("Internet Access", "None (No INTERNET Permission)"),
        SpecRow("Camera Access", "Read-Only SAF Grant"),
        SpecRow("Photo Destination", "Pictures/Charmera", monoValue = true),
        SpecRow("Video Destination", "Movies/Charmera", monoValue = true),
      ),
    )

    CharmeraSpecCard(
      title = "About",
      rows = listOf(
        SpecRow("App", "Companion for Charmera"),
        SpecRow("Disclaimer", "Unofficial companion · Not affiliated with Kodak or RETO"),
      ),
    )

    CharmeraPillButton(
      text = "Quick Start Guide",
      onClick = onOpenOnboardingGuide,
      variant = CharmeraButtonVariant.Outlined,
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun CameraTabPreview() {
  CharmeraAppShell(initialTab = CharmeraTab.Camera)
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun SyncTabPreview() {
  CharmeraAppShell(initialTab = CharmeraTab.Sync)
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun SettingsTabPreview() {
  CharmeraAppShell(initialTab = CharmeraTab.Settings)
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
      CharmeraTopBar(title = "CHARMERA", badgeText = "1987")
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
