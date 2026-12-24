package com.charmera.app.ui

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.ThumbnailLoader
import com.charmera.app.data.prefs.AppPreferences
import com.charmera.app.data.sync.CameraCleanupPlan
import com.charmera.app.data.sync.SyncPreferences
import com.charmera.app.ui.blindbox.BlindBoxScreen
import com.charmera.app.ui.components.CharmeraBottomBar
import com.charmera.app.ui.components.CharmeraButtonVariant
import com.charmera.app.ui.components.CharmeraDeviceIcon
import com.charmera.app.ui.components.CharmeraPillButton
import com.charmera.app.ui.components.CharmeraSelectionBar
import com.charmera.app.ui.components.CharmeraSpecCard
import com.charmera.app.ui.components.CharmeraStatusBadge
import com.charmera.app.ui.components.CharmeraTopBar
import com.charmera.app.ui.components.GalleryTab
import com.charmera.app.ui.components.SpecRow
import com.charmera.app.ui.components.StatusBadgeTone
import com.charmera.app.ui.gallery.CameraCleanupUiState
import com.charmera.app.ui.gallery.CleanUpDialog
import com.charmera.app.ui.gallery.DeleteMediaDialog
import com.charmera.app.ui.gallery.PhoneGalleryScreen
import com.charmera.app.ui.gallery.PhoneGalleryUiState
import com.charmera.app.ui.gallery.PhoneGalleryViewModel
import com.charmera.app.ui.settings.CharmeraSettingsSheet
import com.charmera.app.ui.sync.PullToSyncBox
import com.charmera.app.ui.sync.SyncUiState
import com.charmera.app.ui.sync.SyncViewModel
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraMotion
import com.charmera.app.ui.theme.CharmeraShapes
import com.charmera.app.ui.theme.CharmeraSizes
import com.charmera.app.ui.theme.CharmeraSpacing
import com.charmera.app.ui.theme.CharmeraTheme
import com.charmera.app.ui.viewer.MediaTilePositions
import com.charmera.app.ui.viewer.MediaViewerOverlay
import com.charmera.app.ui.viewer.ViewerTransition
import com.charmera.core.fat32.Fat32StorageStats
import com.charmera.core.model.CameraMediaItem
import com.charmera.core.model.MediaType
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

@Composable
fun CharmeraApp(
  galleryViewModel: PhoneGalleryViewModel = viewModel(),
  syncViewModel: SyncViewModel = viewModel(),
) {
  val context = LocalContext.current
  val appPrefs = remember(context) { AppPreferences.getInstance(context) }
  val syncPrefs = remember(context) { SyncPreferences.getInstance(context) }
  val uiPrefs by appPrefs.uiPrefs.collectAsState()
  val galleryState by galleryViewModel.uiState.collectAsState()
  val syncState by syncViewModel.uiState.collectAsState()
  val appVersionName = remember(context) { resolveAppVersionName(context) }

  val currentItems = { galleryViewModel.uiState.value.allMedia }
  var viewerItem by rememberSaveable(stateSaver = mediaItemSaver(currentItems)) {
    mutableStateOf<PhoneMediaItem?>(null)
  }
  var pendingDeleteDialogItems by rememberSaveable(stateSaver = mediaItemListSaver(currentItems)) {
    mutableStateOf(emptyList<PhoneMediaItem>())
  }
  var pendingSystemDeleteRequest by rememberSaveable(stateSaver = pendingSystemDeleteSaver(currentItems)) {
    mutableStateOf<PendingSystemDelete?>(null)
  }

  val deleteRequestLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartIntentSenderForResult(),
  ) { result ->
    val req = pendingSystemDeleteRequest
    pendingSystemDeleteRequest = null
    if (result.resultCode == Activity.RESULT_OK && req != null) {
      val (targets, alsoDeleteFromCharmera) = req
      val targetIds = targets.mapTo(HashSet()) { it.id }
      val firstTarget = targets.firstOrNull()
      val nextViewerItem = if (viewerItem != null && firstTarget != null) {
        val currentList = if (firstTarget.type == MediaType.Photo) galleryState.photos else galleryState.videos
        val idx = currentList.indexOfFirst { it.id in targetIds }.coerceAtLeast(0)
        currentList.filterNot { it.id in targetIds }
          .let { remaining -> remaining.getOrNull(idx.coerceAtMost(remaining.lastIndex)) }
      } else {
        viewerItem
      }
      galleryViewModel.onMediaDeletedInApp(targets, alsoDeleteFromCharmera)
      if (viewerItem != null && viewerItem?.id in targetIds) {
        viewerItem = nextViewerItem
      }
    }
  }

  var pendingRotation by rememberSaveable(stateSaver = mediaItemSaver(currentItems)) {
    mutableStateOf<PhoneMediaItem?>(null)
  }
  val reportRotationFailure = {
    Toast.makeText(context, "Couldn't rotate this photo", Toast.LENGTH_SHORT).show()
  }
  val rotationConsentLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartIntentSenderForResult(),
  ) { result ->
    val item = pendingRotation
    pendingRotation = null
    if (result.resultCode == Activity.RESULT_OK && item != null) {
      galleryViewModel.rotatePhoto(item, onNeedsConsent = reportRotationFailure, onFailed = reportRotationFailure)
    }
  }

  val photoAccess = rememberPhotoAccessRequest(
    onAnswered = syncPrefs::setPhotoAccessAnswered,
    onAccessChanged = galleryViewModel::refreshPhoneGallery,
  )

  CharmeraAppShell(
    galleryState = galleryState,
    syncState = syncState,
    thumbnailLoader = galleryViewModel.thumbnailLoader,
    appVersionName = appVersionName,
    selectedEdition = uiPrefs.selectedEdition,
    startWithBlindBox = !uiPrefs.blindBoxDone,
    onBlindBoxDone = appPrefs::setBlindBoxDone,
    viewedItem = viewerItem,
    onSelectEdition = appPrefs::setEdition,
    onConnectCamera = galleryViewModel::connectCamera,
    onSyncNow = syncViewModel::startSyncNow,
    onCancelSync = syncViewModel::cancelSync,
    onDismissSyncResult = syncViewModel::dismissSyncResult,
    onCleanUpCharmera = galleryViewModel::prepareCleanup,
    onConfirmCleanUp = galleryViewModel::confirmCleanup,
    onDismissCleanUp = galleryViewModel::dismissCleanup,
    onDismissBanner = galleryViewModel::dismissBanner,
    onItemClick = { item -> viewerItem = item },
    onToggleSelection = galleryViewModel::toggleSelection,
    onSelectAllForTab = galleryViewModel::selectAllForTab,
    onClearSelection = galleryViewModel::clearSelection,
    onShareSelected = { shareMedia(context, galleryState.selectedItems) },
    onDeleteSelected = {
      val chosen = galleryState.selectedItems
      if (chosen.isNotEmpty()) {
        pendingDeleteDialogItems = chosen
      }
    },
    onCloseViewer = { viewerItem = null },
    onShareItem = { item -> shareMedia(context, listOf(item)) },
    onRotateItem = { item ->
      galleryViewModel.rotatePhoto(
        item = item,
        onNeedsConsent = {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val consent = MediaStore.createWriteRequest(context.contentResolver, listOf(Uri.parse(item.contentUriString)))
            pendingRotation = item
            rotationConsentLauncher.launch(IntentSenderRequest.Builder(consent.intentSender).build())
          } else {
            reportRotationFailure()
          }
        },
        onFailed = reportRotationFailure,
      )
    },
    onDeleteItem = { item ->
      pendingDeleteDialogItems = listOf(item)
    },
    onGalleryShown = { if (!syncPrefs.photoAccessAnswered.value) photoAccess.askFirstTime() },
    hasPhotoAccess = photoAccess.isFull,
    onAllowPhotoAccess = photoAccess::askAgain,
  )

  if (pendingDeleteDialogItems.isNotEmpty()) {
    val dialogItems = pendingDeleteDialogItems
    CharmeraTheme(edition = uiPrefs.selectedEdition) {
      DeleteMediaDialog(
        items = dialogItems,
        initialAlsoDeleteFromCharmera = uiPrefs.deleteFromCharmeraByDefault,
        onConfirm = { alsoDeleteFromCharmera ->
          pendingDeleteDialogItems = emptyList()
          appPrefs.setDeleteFromCharmeraByDefault(alsoDeleteFromCharmera)
          val snapshotPhotos = galleryState.photos
          val snapshotVideos = galleryState.videos
          galleryViewModel.deleteMedia(
            items = dialogItems,
            alsoDeleteFromCharmera = alsoDeleteFromCharmera,
            onDeleted = { deleted ->
              val deletedIds = deleted.mapTo(HashSet()) { it.id }
              val activeViewer = viewerItem
              if (activeViewer != null && activeViewer.id in deletedIds) {
                val baseList = if (activeViewer.type == MediaType.Photo) snapshotPhotos else snapshotVideos
                val idx = baseList.indexOfFirst { it.id in deletedIds }.coerceAtLeast(0)
                viewerItem = baseList.filterNot { it.id in deletedIds }
                  .let { remaining -> remaining.getOrNull(idx.coerceAtMost(remaining.lastIndex)) }
              }
            },
            onNeedsSystemConsent = { remaining ->
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val uris = remaining.map { Uri.parse(it.contentUriString) }
                val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, uris)
                pendingSystemDeleteRequest = PendingSystemDelete(remaining, alsoDeleteFromCharmera)
                deleteRequestLauncher.launch(
                  IntentSenderRequest.Builder(pendingIntent.intentSender).build(),
                )
              } else {
                galleryViewModel.reportDeleteError()
              }
            },
          )
        },
        onDismiss = { pendingDeleteDialogItems = emptyList() },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharmeraAppShell(
  galleryState: PhoneGalleryUiState = PhoneGalleryUiState(isLoadingGallery = false),
  syncState: SyncUiState = SyncUiState(),
  thumbnailLoader: ThumbnailLoader? = null,
  appVersionName: String = "0.11.0",
  initialTab: GalleryTab = GalleryTab.Photos,
  initialShowSettings: Boolean = false,
  startWithBlindBox: Boolean = false,
  onBlindBoxDone: () -> Unit = {},
  viewedItem: PhoneMediaItem? = null,
  selectedEdition: BlindBoxEdition? = null,
  onSelectEdition: ((BlindBoxEdition) -> Unit)? = null,
  onConnectCamera: () -> Unit = {},
  onSyncNow: () -> Unit = {},
  onCancelSync: () -> Unit = {},
  onDismissSyncResult: () -> Unit = {},
  onCleanUpCharmera: () -> Unit = {},
  onConfirmCleanUp: (Boolean) -> Unit = {},
  onDismissCleanUp: () -> Unit = {},
  onDismissBanner: () -> Unit = {},
  onItemClick: (PhoneMediaItem) -> Unit = {},
  onToggleSelection: (String) -> Unit = {},
  onSelectAllForTab: (GalleryTab) -> Unit = {},
  onClearSelection: () -> Unit = {},
  onShareSelected: () -> Unit = {},
  onDeleteSelected: () -> Unit = {},
  onCloseViewer: () -> Unit = {},
  onShareItem: (PhoneMediaItem) -> Unit = {},
  onRotateItem: (PhoneMediaItem) -> Unit = {},
  onDeleteItem: (PhoneMediaItem) -> Unit = {},
  onGalleryShown: () -> Unit = {},
  hasPhotoAccess: Boolean = true,
  onAllowPhotoAccess: () -> Unit = {},
) {
  var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
  var showSettings by rememberSaveable { mutableStateOf(initialShowSettings) }
  var showBlindBox by rememberSaveable { mutableStateOf(startWithBlindBox) }
  var isFirstBlindBox by rememberSaveable { mutableStateOf(startWithBlindBox) }
  val blindBoxVisibility = remember { MutableTransitionState(showBlindBox) }
  blindBoxVisibility.targetState = showBlindBox
  // Nobody sees the screens under the blind box, so their own 3D cameras don't run there
  val isCovered = blindBoxVisibility.currentState && blindBoxVisibility.targetState
  val coveredScreens = rememberSaveableStateHolder()
  val openBlindBox = {
    isFirstBlindBox = false
    showBlindBox = true
  }
  var previewEdition by rememberSaveable { mutableStateOf(BlindBoxEdition.FLING_1987) }
  val activeEdition = selectedEdition ?: previewEdition
  val selectEdition: (BlindBoxEdition) -> Unit = { edition ->
    previewEdition = edition
    onSelectEdition?.invoke(edition)
  }
  LaunchedEffect(showBlindBox) {
    if (!showBlindBox) onGalleryShown()
  }
  // With nothing in the gallery there is nothing to switch between
  val showBottomBar = !galleryState.isSelectionMode && galleryState.allMedia.isNotEmpty()
  val snackbarHostState = remember { SnackbarHostState() }
  val topAppBarState = rememberTopAppBarState()
  val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(topAppBarState)
  val noticeMessage = galleryState.errorMessage

  LaunchedEffect(selectedTab, galleryState.isSelectionMode) {
    animate(topAppBarState.heightOffset, 0f, animationSpec = CharmeraMotion.spatial(1f)) { offset, _ ->
      topAppBarState.heightOffset = offset
    }
  }

  // The viewer stays on screen until its closing animation has put the picture back in the grid
  val tilePositions = remember { MediaTilePositions() }
  val viewerTransition = remember { ViewerTransition(startsOpen = viewedItem != null) }
  var lastViewedItem by remember { mutableStateOf(viewedItem) }
  if (viewedItem != null) {
    lastViewedItem = viewedItem
  }
  LaunchedEffect(viewedItem != null) {
    if (viewedItem != null) {
      viewerTransition.open()
    } else if (lastViewedItem != null) {
      viewerTransition.close()
      lastViewedItem = null
    }
  }

  LaunchedEffect(noticeMessage) {
    if (noticeMessage != null) {
      snackbarHostState.showSnackbar(
        message = noticeMessage,
        actionLabel = "Dismiss",
        duration = SnackbarDuration.Short,
      )
      onDismissBanner()
    }
  }

  BackHandler(enabled = galleryState.isSelectionMode, onBack = onClearSelection)

  // Settings shrinks a little under Android's back gesture, to show it is about to close
  val settingsBackProgress = remember { Animatable(0f) }
  val scope = rememberCoroutineScope()
  PredictiveBackHandler(enabled = showSettings) { events ->
    try {
      events.collect { event -> settingsBackProgress.snapTo(event.progress) }
      showSettings = false
    } catch (cancelled: CancellationException) {
      scope.launch { settingsBackProgress.animateTo(0f, CharmeraMotion.spatial()) }
      throw cancelled
    }
  }
  LaunchedEffect(showSettings) {
    if (showSettings) settingsBackProgress.snapTo(0f)
  }

  CharmeraTheme(edition = activeEdition) {
    val colors = CharmeraTheme.colors
    // The blind box covers everything and sets its own system bar icons
    if (!LocalInspectionMode.current && !showBlindBox) {
      val view = LocalView.current
      val useLightStatusBars = viewedItem == null && colors.headerContent.luminance() < 0.5f
      val useLightNavBars = viewedItem == null && !colors.isDark
      SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = useLightStatusBars
        controller.isAppearanceLightNavigationBars = useLightNavBars
      }
    }
    Box(modifier = Modifier.fillMaxSize()) {
      Scaffold(
        modifier = if (showBlindBox) {
          Modifier.clearAndSetSemantics {}
        } else if (galleryState.isSelectionMode) {
          Modifier
        } else {
          Modifier.nestedScroll(topAppBarScrollBehavior.nestedScrollConnection)
        },
        containerColor = colors.surfaceCanvas,
        snackbarHost = {
          SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
              .navigationBarsPadding()
              .padding(
                bottom = when {
                  galleryState.isSelectionMode -> CharmeraSizes.BottomBarClearance
                  showBottomBar -> CharmeraSpacing.Xxl * 2 + CharmeraSpacing.Lg
                  else -> CharmeraSpacing.Lg
                },
              ),
          ) { data ->
            Snackbar(
              snackbarData = data,
              containerColor = colors.statusError,
              contentColor = colors.inkInverse,
              actionColor = colors.inkInverse,
            )
          }
        },
        topBar = {
          AnimatedContent(
            targetState = galleryState.isSelectionMode,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "topBarMode",
          ) { isSelection ->
            if (isSelection) {
              SelectionTopBar(
                selectedCount = galleryState.selectedIds.size,
                onClearSelection = onClearSelection,
                onSelectAll = { onSelectAllForTab(selectedTab) },
              )
            } else {
              CharmeraTopBar(
                title = "Charmera Gallery",
                badgeText = null,
                scrollBehavior = topAppBarScrollBehavior,
                actions = {
                  CharmeraDeviceIcon(
                    isConnected = galleryState.isDeviceConnected,
                    onClick = { showSettings = true },
                  )
                },
              )
            }
          }
        },
      ) { innerPadding ->
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        ) {
          PullToSyncBox(
            galleryState = galleryState,
            syncState = syncState,
            onSyncNow = onSyncNow,
            onConnectCamera = onConnectCamera,
            onDismissSyncResult = onDismissSyncResult,
          ) { connectCamera ->
            if (!isCovered) {
              coveredScreens.SaveableStateProvider("gallery") {
                PhoneGalleryScreen(
                  uiState = galleryState,
                  syncState = syncState,
                  activeTab = selectedTab,
                  thumbnailLoader = thumbnailLoader,
                  onConnectCamera = connectCamera,
                  onCancelSync = onCancelSync,
                  onSyncNow = onSyncNow,
                  onCleanUpCharmera = onCleanUpCharmera,
                  onItemClick = onItemClick,
                  selectedEdition = activeEdition,
                  onSelectEdition = selectEdition,
                  onOpenBlindBox = openBlindBox,
                  onToggleSelection = onToggleSelection,
                  tilePositions = tilePositions,
                  viewedItemId = viewerTransition.itemId.takeIf { lastViewedItem != null && !viewerTransition.hasLanded },
                  isViewerOpen = viewerTransition.isOpen,
                )
              }
            }
          }

          AnimatedVisibility(
            visible = showBottomBar,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
          ) {
            CharmeraBottomBar(
              selectedTab = selectedTab,
              onSelectTab = {
                selectedTab = it
                onClearSelection()
              },
            )
          }
        }
      }

      // Outside the scaffold's padding, so the sheet reaches down behind the navigation bar
      AnimatedVisibility(
        visible = galleryState.isSelectionMode,
        enter = slideInVertically(CharmeraMotion.spatial(IntOffset.VisibilityThreshold)) { it },
        exit = slideOutVertically(CharmeraMotion.spatial(IntOffset.VisibilityThreshold)) { it },
        modifier = Modifier.align(Alignment.BottomCenter),
      ) {
        CharmeraSelectionBar(
          onShare = onShareSelected,
          onDelete = onDeleteSelected,
        )
      }

      AnimatedVisibility(
        visible = showSettings,
        enter = fadeIn() + slideInVertically { it / 6 },
        exit = fadeOut() + slideOutVertically { it / 6 },
        modifier = Modifier.graphicsLayer {
          val pulled = CharmeraMotion.BackGesture.transform(settingsBackProgress.value)
          scaleX = 1f - pulled * CharmeraMotion.BACK_GESTURE_SHRINK
          scaleY = scaleX
          shape = CharmeraShapes.Panel
          clip = pulled > 0f
        },
      ) {
        if (!isCovered) {
          coveredScreens.SaveableStateProvider("settings") {
            CharmeraSettingsSheet(
              selectedEdition = activeEdition,
              syncState = syncState,
              isDeviceConnected = galleryState.isCameraMounted,
              appVersionName = appVersionName,
              cleanupState = galleryState.cleanupState,
              cameraStorageStats = galleryState.cameraStorageStats,
              onSelectEdition = selectEdition,
              onOpenBlindBox = openBlindBox,
              onConnectCamera = onConnectCamera,
              isUsbAttached = galleryState.isUsbAttachedOnly,
              cameraProblem = galleryState.cameraProblem,
              isConnecting = galleryState.isMountingCamera,
              onCancelSync = onCancelSync,
              onSyncNow = onSyncNow,
              onCleanUpCharmera = onCleanUpCharmera,
              onClose = { showSettings = false },
              hasPhotoAccess = hasPhotoAccess,
              onAllowPhotoAccess = onAllowPhotoAccess,
            )
          }
        }
      }

      (galleryState.cleanupState as? CameraCleanupUiState.ConfirmReady)?.let { ready ->
        CleanUpDialog(
          plan = ready.plan,
          onConfirm = onConfirmCleanUp,
          onDismiss = onDismissCleanUp,
        )
      }

      lastViewedItem?.let { activeViewerItem ->
        // A deleted item leaves the gallery before the viewer hears which one comes next. Until then the
        // old list stays, so the viewer keeps its place.
        val previousViewerItems = remember { mutableListOf<PhoneMediaItem>() }
        val viewerItems = remember(galleryState.allMedia, activeViewerItem) {
          val list = if (activeViewerItem.type == MediaType.Photo) {
            galleryState.photos
          } else {
            galleryState.videos
          }
          when {
            list.any { it.id == activeViewerItem.id } -> list
            previousViewerItems.any { it.id == activeViewerItem.id } -> previousViewerItems.toList()
            else -> listOf(activeViewerItem)
          }.also {
            previousViewerItems.clear()
            previousViewerItems.addAll(it)
          }
        }
        val startIndex = remember(viewerItems, activeViewerItem.id) {
          viewerItems.indexOfFirst { it.id == activeViewerItem.id }.coerceAtLeast(0)
        }
        MediaViewerOverlay(
          items = viewerItems,
          initialIndex = startIndex,
          thumbnailLoader = thumbnailLoader,
          onBack = onCloseViewer,
          onShare = onShareItem,
          onRotate = onRotateItem,
          onDelete = onDeleteItem,
          transition = viewerTransition,
          tilePositions = tilePositions,
          isClosing = viewedItem == null,
        )
      }

      AnimatedVisibility(
        visibleState = blindBoxVisibility,
        enter = fadeIn(CharmeraMotion.fade()),
        exit = fadeOut(CharmeraMotion.fade()),
      ) {
        BlindBoxScreen(
          isFirstLaunch = isFirstBlindBox,
          currentEdition = activeEdition.takeUnless { isFirstBlindBox },
          onOpened = { edition ->
            selectEdition(edition)
            // From here on, "Start" goes to the gallery, also when the box was opened from Settings
            showSettings = false
            onBlindBoxDone()
          },
          onDone = {
            onBlindBoxDone()
            showBlindBox = false
          },
          onChooseAnother = {
            showSettings = true
            showBlindBox = false
          },
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
  selectedCount: Int,
  onClearSelection: () -> Unit,
  onSelectAll: () -> Unit,
) {
  val colors = CharmeraTheme.colors
  CharmeraTopBar(
    title = "$selectedCount selected",
    navigationIcon = {
      IconButton(onClick = onClearSelection) {
        Icon(
          imageVector = Icons.Outlined.Close,
          contentDescription = "Exit selection",
          tint = colors.headerContent,
        )
      }
    },
    actions = {
      IconButton(onClick = onSelectAll) {
        Icon(
          imageVector = Icons.Outlined.SelectAll,
          contentDescription = "Select all",
          tint = colors.headerContent,
        )
      }
    },
  )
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
  pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: "0.11.0"
}.getOrDefault("0.11.0")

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
fun PhotosEmptyConnectedPreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(isLoadingGallery = false, isCameraMounted = true),
    initialTab = GalleryTab.Photos,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun PhotosContinuousBentoPreview() {
  val sampleTime = 1797970000000L
  val dayMs = 86_400_000L
  val samplePhotos = List(12) { idx ->
    PhoneMediaItem(
      id = "img:$idx",
      mediaStoreId = idx.toLong(),
      contentUriString = "",
      displayName = "PICT00%02d.jpg".format(idx + 1),
      type = MediaType.Photo,
      sizeBytes = 420_000,
      capturedEpochMs = sampleTime - (idx / 3) * dayMs - idx * 60_000L,
    )
  }
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = true,
      allMedia = samplePhotos,
    ),
    initialTab = GalleryTab.Photos,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun PhotosSyncProblemPreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = true,
      allMedia = List(12) { idx ->
        PhoneMediaItem("img:$idx", idx.toLong(), "", "PICT00%02d.jpg".format(idx + 1), MediaType.Photo, 420_000, 1797970000000L)
      },
    ),
    syncState = SyncUiState(problem = "2 photos and 1 video weren't saved.", showResult = true),
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun PhotosSyncCompletePreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = true,
      allMedia = List(12) { idx ->
        PhoneMediaItem("img:$idx", idx.toLong(), "", "PICT00%02d.jpg".format(idx + 1), MediaType.Photo, 420_000, 1797970000000L)
      },
    ),
    syncState = SyncUiState(summary = "8 photos and 1 video added", showResult = true),
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun SettingsSyncProblemPreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = true,
      cameraStorageStats = Fat32StorageStats(
        totalBytes = 32_000_000_000L,
        usedBytes = 4_480_000_000L,
        freeBytes = 27_520_000_000L,
      ),
    ),
    syncState = SyncUiState(problem = "2 photos and 1 video weren't saved.", showResult = true),
    appVersionName = "0.12.0",
    initialShowSettings = true,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun PhotosMultiSelectPreview() {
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
      selectedIds = setOf("img:1", "img:3", "img:5"),
    ),
    initialTab = GalleryTab.Photos,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun PhotoViewerPreview() {
  val sampleTime = 1797970000000L
  val samplePhotos = listOf(
    PhoneMediaItem("img:1", 1L, "", "PICT0001.jpg", MediaType.Photo, 420_000L, sampleTime, mimeType = "image/jpeg"),
    PhoneMediaItem("img:2", 2L, "", "PICT0002.jpg", MediaType.Photo, 415_000L, sampleTime - 60_000L, mimeType = "image/jpeg"),
    PhoneMediaItem("img:3", 3L, "", "PICT0003.jpg", MediaType.Photo, 430_000L, sampleTime - 120_000L, mimeType = "image/jpeg"),
  )
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      allMedia = samplePhotos,
    ),
    viewedItem = samplePhotos[1],
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun VideosContinuousBentoPreview() {
  val sampleTime = 1797970000000L
  val sampleVideos = listOf(
    PhoneMediaItem("vid:1", 10L, "", "MOVI0001.mp4", MediaType.Video, 2_400_000L, sampleTime, durationMs = 67_000L, mimeType = "video/mp4"),
    PhoneMediaItem("avi:2", 11L, "", "MOVI0002.avi", MediaType.Video, 4_800_000L, sampleTime - 60_000L, durationMs = 6_200L, mimeType = "video/x-msvideo"),
    PhoneMediaItem("avi:3", 12L, "", "MOVI0003.avi", MediaType.Video, 3_100_000L, sampleTime - 120_000L, durationMs = null, mimeType = "video/x-msvideo"),
    PhoneMediaItem("vid:4", 13L, "", "MOVI0004.mp4", MediaType.Video, 5_600_000L, sampleTime - 86_400_000L, durationMs = 14_000L, mimeType = "video/mp4"),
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
fun VideoViewerPreview() {
  val sampleVideo = PhoneMediaItem(
    id = "vid:1",
    mediaStoreId = 10L,
    contentUriString = "",
    displayName = "MOVI0004.mp4",
    type = MediaType.Video,
    sizeBytes = 2_400_000L,
    capturedEpochMs = 1797970000000L,
    durationMs = 67_000L,
    mimeType = "video/mp4",
  )
  CharmeraAppShell(
    viewedItem = sampleVideo,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun AviVideoViewerPreview() {
  val sampleAvi = PhoneMediaItem(
    id = "avi:1",
    mediaStoreId = 11L,
    contentUriString = "",
    displayName = "MOVI0004.avi",
    type = MediaType.Video,
    sizeBytes = 4_800_000L,
    capturedEpochMs = 1797970000000L,
    durationMs = 6_200L,
    mimeType = "video/x-msvideo",
  )
  CharmeraAppShell(
    viewedItem = sampleAvi,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun DeleteMediaDialogPreview() {
  val samplePhoto = PhoneMediaItem(
    id = "img:1",
    mediaStoreId = 1L,
    contentUriString = "",
    displayName = "PICT0001.jpg",
    type = MediaType.Photo,
    sizeBytes = 420_000L,
    capturedEpochMs = 1797970000000L,
  )
  CharmeraTheme {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(CharmeraTheme.colors.surfaceTicker),
    ) {
      DeleteMediaDialog(
        items = listOf(samplePhoto),
        initialAlsoDeleteFromCharmera = true,
        onConfirm = {},
        onDismiss = {},
      )
    }
  }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun SettingsSheetPreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = false,
    ),
    appVersionName = "0.12.0",
    initialShowSettings = true,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun SettingsSheetMidnightPreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = true,
      cameraStorageStats = Fat32StorageStats(
        totalBytes = 32_000_000_000L,
        usedBytes = 4_480_000_000L,
        freeBytes = 27_520_000_000L,
      ),
    ),
    selectedEdition = BlindBoxEdition.BLACK_RAINBOW,
    appVersionName = "0.12.0",
    initialShowSettings = true,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun SettingsSheetCobaltPreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = true,
      cameraStorageStats = Fat32StorageStats(
        totalBytes = 32_000_000_000L,
        usedBytes = 1_280_000_000L,
        freeBytes = 30_720_000_000L,
      ),
    ),
    selectedEdition = BlindBoxEdition.RETRO_BLUE,
    appVersionName = "0.12.0",
    initialShowSettings = true,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun SettingsCleanupConfirmPreview() {
  val sampleItems = List(8) { idx ->
    CameraMediaItem(
      id = "usb:$idx",
      displayName = "PICT000$idx.jpg",
      relativePath = "DCIM/PICT000$idx.jpg",
      uriString = "charmera-usb:///DCIM/PICT000$idx.jpg",
      type = MediaType.Photo,
      sizeBytes = 480_000L,
      lastModifiedEpochMs = 1797970000000L,
    )
  }
  val unsyncedItems = List(2) { idx ->
    CameraMediaItem(
      id = "usb:u$idx",
      displayName = "MOVI000$idx.avi",
      relativePath = "DCIM/MOVI000$idx.avi",
      uriString = "charmera-usb:///DCIM/MOVI000$idx.avi",
      type = MediaType.Video,
      sizeBytes = 4_200_000L,
      lastModifiedEpochMs = 1797970000000L,
    )
  }
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = true,
      cameraStorageStats = Fat32StorageStats(
        totalBytes = 32_000_000_000L,
        usedBytes = 4_480_000_000L,
        freeBytes = 27_520_000_000L,
      ),
      cleanupState = CameraCleanupUiState.ConfirmReady(
        plan = CameraCleanupPlan(
          syncedItems = sampleItems,
          unsyncedItems = unsyncedItems,
        ),
      ),
    ),
    appVersionName = "0.12.0",
    initialShowSettings = true,
  )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun SettingsCleanupDonePreview() {
  CharmeraAppShell(
    galleryState = PhoneGalleryUiState(
      isLoadingGallery = false,
      isCameraMounted = true,
      cleanupState = CameraCleanupUiState.Completed(
        message = "Removed 8 synced files (14.8 MB freed).",
      ),
    ),
    appVersionName = "0.12.0",
    initialShowSettings = true,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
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
        title = "Charmera Gallery",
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
        CharmeraStatusBadge(label = "0:06", tone = StatusBadgeTone.Video, showDot = true)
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
