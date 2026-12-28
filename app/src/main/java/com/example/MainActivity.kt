package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.psp.ui.EmulatorScreen
import com.example.psp.ui.XmbScreen
import com.example.psp.xmb.XmbMediaKind
import com.example.psp.xmb.XmbViewModel
import com.example.ui.theme.XmbPocketTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      XmbPocketTheme {
        XmbPocketApp()
      }
    }
  }
}

@Composable
fun XmbPocketApp(
  vm: XmbViewModel = viewModel(),
) {
  val state by vm.uiState.collectAsStateWithLifecycle()
  val frameBitmap by vm.emulator.frameBitmap.collectAsStateWithLifecycle()
  val telemetry by vm.emulator.telemetry.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  val importGameLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) vm.handleGameImport(uri)
  }

  val importPhotoLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) vm.handleMediaImport(uri, XmbMediaKind.PHOTO)
  }

  val importVideoLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) vm.handleMediaImport(uri, XmbMediaKind.VIDEO)
  }

  val importMusicLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) vm.handleMediaImport(uri, XmbMediaKind.MUSIC)
  }

  val exportTreeLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocumentTree(),
  ) { treeUri ->
    if (treeUri != null) vm.handleExportMemoryStickTree(treeUri)
  }

  LaunchedEffect(state.statusToast) {
    val msg = state.statusToast ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    vm.clearToast()
  }

  val launchImportGame = {
    importGameLauncher.launch(arrayOf("application/octet-stream", "*/*"))
  }
  val launchImportPhoto = {
    importPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
  }
  val launchImportVideo = {
    importVideoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
  }
  val launchImportMusic = {
    importMusicLauncher.launch(arrayOf("audio/*"))
  }
  val launchExportTree = {
    exportTreeLauncher.launch(null)
  }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
  ) { innerPadding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      val activeGame = state.activeGame
      if (activeGame != null) {
        EmulatorScreen(
          game = activeGame,
          frameBitmap = frameBitmap,
          telemetry = telemetry,
          isPaused = state.isEmulatorPaused,
          scanlinesEnabled = state.scanlinesEnabled,
          onButtonChange = vm.emulator::setButton,
          onAnalogChange = vm.emulator::setAnalog,
          onTogglePause = vm::toggleEmulatorPause,
          onSaveState = vm::saveCurrentGameState,
          onLoadState = vm::loadCurrentGameState,
          onCaptureScreenshot = vm::captureScreenshotToPhotoFolder,
          onExitToXmb = vm::exitGameToXmb,
        )
      } else {
        XmbScreen(
          state = state,
          itemsForCategory = vm::itemsForCategory,
          onSelectCategory = vm::selectCategory,
          onMoveHorizontal = vm::moveHorizontal,
          onSelectItem = vm::selectItem,
          onMoveVertical = vm::moveVertical,
          onActivateItem = { item ->
            vm.activateItem(
              item = item,
              onRequestImportGame = launchImportGame,
              onRequestImportPhoto = launchImportPhoto,
              onRequestImportMusic = launchImportMusic,
              onRequestImportVideo = launchImportVideo,
              onRequestExportTree = launchExportTree,
            )
          },
          onActivateCurrent = {
            vm.activateCurrentItem(
              onRequestImportGame = launchImportGame,
              onRequestImportPhoto = launchImportPhoto,
              onRequestImportMusic = launchImportMusic,
              onRequestImportVideo = launchImportVideo,
              onRequestExportTree = launchExportTree,
            )
          },
          onInspectGame = vm::inspectGame,
          onOpenMemoryStick = { vm.openExplorer("") },
          onToggleMusic = vm::toggleMusicTrack,
          onStopMusic = vm::stopMusic,
          onDismissOverlay = vm::dismissOverlay,
          onNavigateExplorer = vm::openExplorer,
          onNavigateExplorerUp = vm::navigateExplorerUp,
          onExportPspFolder = launchExportTree,
          onImportGame = launchImportGame,
          onInstallXmbPackage = vm::runXmbPackageInstall,
          onSelectTheme = vm::setThemePalette,
          onLaunchGame = vm::launchGame,
          onDeleteSave = vm::deleteSaveFolder,
        )
      }
    }
  }
}
