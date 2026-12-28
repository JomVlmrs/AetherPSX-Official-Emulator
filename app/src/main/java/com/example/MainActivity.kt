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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.psp.ui.EmulatorScreen
import com.example.psp.ui.XmbScreen
import com.example.psp.xmb.XmbMediaKind
import com.example.psp.xmb.XmbViewModel
import com.example.ui.theme.XmbPocketTheme

class MainActivity : ComponentActivity() {
  private var xmbViewModel: XmbViewModel? = null
  var requestFolderPicker: ((com.example.psp.xmb.PspFolderSlot) -> Unit)? = null
  private var lastAxisXDir: Int = 0
  private var lastAxisYDir: Int = 0
  private var lastAxisMoveMs: Long = 0L

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      XmbPocketTheme {
        val vm: XmbViewModel = viewModel()
        xmbViewModel = vm
        XmbPocketApp(vm)
      }
    }
  }

  override fun onGenericMotionEvent(event: android.view.MotionEvent?): Boolean {
    val ev = event ?: return super.onGenericMotionEvent(event)
    val vm = xmbViewModel ?: return super.onGenericMotionEvent(ev)
    val isJoystickOrGamepad = (ev.source and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK ||
      (ev.source and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD
    if (!isJoystickOrGamepad || ev.action != android.view.MotionEvent.ACTION_MOVE) {
      return super.onGenericMotionEvent(ev)
    }

    val state = vm.uiState.value
    val rawX = ev.getAxisValue(android.view.MotionEvent.AXIS_X)
    val rawY = ev.getAxisValue(android.view.MotionEvent.AXIS_Y)
    val hatX = ev.getAxisValue(android.view.MotionEvent.AXIS_HAT_X)
    val hatY = ev.getAxisValue(android.view.MotionEvent.AXIS_HAT_Y)

    if (state.activeGame != null) {
      // Forward analog stick & hat switch to running emulator
      val nx = if (kotlin.math.abs(rawX) > 0.12f) rawX else 0f
      val ny = if (kotlin.math.abs(rawY) > 0.12f) rawY else 0f
      vm.emulator.setAnalog(nx, ny)
      vm.emulator.setButton(com.example.psp.emu.PspButtons.LEFT, hatX < -0.5f)
      vm.emulator.setButton(com.example.psp.emu.PspButtons.RIGHT, hatX > 0.5f)
      vm.emulator.setButton(com.example.psp.emu.PspButtons.UP, hatY < -0.5f)
      vm.emulator.setButton(com.example.psp.emu.PspButtons.DOWN, hatY > 0.5f)
      return true
    }

    // Ignore home screen motion if an overlay is open
    if (state.activeOverlay !is com.example.psp.xmb.ActiveOverlay.None) {
      lastAxisXDir = 0
      lastAxisYDir = 0
      return super.onGenericMotionEvent(ev)
    }

    // Home screen XMB navigation via left analog stick or D-pad HAT switch
    val xVal = if (kotlin.math.abs(hatX) > 0.5f) hatX else rawX
    val yVal = if (kotlin.math.abs(hatY) > 0.5f) hatY else rawY
    val dirX = when {
      xVal > 0.55f -> 1
      xVal < -0.55f -> -1
      else -> 0
    }
    val dirY = when {
      yVal > 0.55f -> 1
      yVal < -0.55f -> -1
      else -> 0
    }

    val now = android.os.SystemClock.uptimeMillis()
    var handled = false
    if (dirX != 0 && (dirX != lastAxisXDir || now - lastAxisMoveMs > 220L)) {
      vm.moveHorizontal(dirX)
      lastAxisMoveMs = now
      handled = true
    }
    if (dirY != 0 && (dirY != lastAxisYDir || now - lastAxisMoveMs > 180L)) {
      vm.moveVertical(dirY)
      lastAxisMoveMs = now
      handled = true
    }
    lastAxisXDir = dirX
    lastAxisYDir = dirY
    return handled || super.onGenericMotionEvent(ev)
  }

  override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
    val vm = xmbViewModel ?: return super.onKeyDown(keyCode, event)
    val state = vm.uiState.value
    if (state.activeGame != null) {
      val mask = mapGameKeyMask(keyCode)
      if (mask != 0) {
        vm.emulator.setButton(mask, true)
        return true
      }
      return super.onKeyDown(keyCode, event)
    }

    // Always allow SELECT to toggle CFW VSH menu when Custom Firmware is active
    if (keyCode == android.view.KeyEvent.KEYCODE_BUTTON_SELECT && state.activeFirmware.isCustom) {
      if (state.activeOverlay is com.example.psp.xmb.ActiveOverlay.CfwVshMenu) {
        vm.dismissOverlay()
      } else {
        vm.openCfwVshMenu()
      }
      return true
    }

    // When an overlay is open, let B/BACK/ESCAPE close it and don't hijack XMB behind it
    if (state.activeOverlay !is com.example.psp.xmb.ActiveOverlay.None) {
      if (keyCode == android.view.KeyEvent.KEYCODE_BUTTON_B ||
        keyCode == android.view.KeyEvent.KEYCODE_BACK ||
        keyCode == android.view.KeyEvent.KEYCODE_ESCAPE
      ) {
        vm.dismissOverlay()
        return true
      }
      return super.onKeyDown(keyCode, event)
    }

    when (keyCode) {
      android.view.KeyEvent.KEYCODE_DPAD_LEFT,
      android.view.KeyEvent.KEYCODE_A,
      android.view.KeyEvent.KEYCODE_BUTTON_L1,
      -> { vm.moveHorizontal(-1); return true }
      android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
      android.view.KeyEvent.KEYCODE_D,
      android.view.KeyEvent.KEYCODE_BUTTON_R1,
      -> { vm.moveHorizontal(1); return true }
      android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_W -> { vm.moveVertical(-1); return true }
      android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_S -> { vm.moveVertical(1); return true }
      android.view.KeyEvent.KEYCODE_BUTTON_A,
      android.view.KeyEvent.KEYCODE_DPAD_CENTER,
      android.view.KeyEvent.KEYCODE_ENTER,
      android.view.KeyEvent.KEYCODE_SPACE,
      -> {
        val cat = com.example.psp.xmb.XmbCategory.entries[state.selectedCategoryIndex]
        val items = vm.itemsForCategory(cat)
        val idx = (state.selectedItemIndices[cat] ?: 0).coerceIn(0, (items.size - 1).coerceAtLeast(0))
        if (items.isNotEmpty()) {
          val item = items[idx]
          if (item is com.example.psp.xmb.XmbItem.GameItem) vm.launchGame(item.game)
          else if (item is com.example.psp.xmb.XmbItem.ActionItem && item.actionType == com.example.psp.xmb.XmbActionType.SELECT_FOLDER_DIR) {
            val slot = item.folderSlot
            val picker = requestFolderPicker
            if (slot != null && picker != null) picker(slot) else vm.openFolderDirectories()
          } else {
            vm.activateItem(item, {}, {}, {}, {}, {})
          }
        }
        return true
      }
      android.view.KeyEvent.KEYCODE_BUTTON_Y -> {
        val cat = com.example.psp.xmb.XmbCategory.entries[state.selectedCategoryIndex]
        val items = vm.itemsForCategory(cat)
        val idx = (state.selectedItemIndices[cat] ?: 0).coerceIn(0, (items.size - 1).coerceAtLeast(0))
        val item = items.getOrNull(idx)
        if (item is com.example.psp.xmb.XmbItem.GameItem) {
          vm.inspectGame(item.game)
          return true
        }
      }
      android.view.KeyEvent.KEYCODE_BUTTON_X -> {
        vm.openExplorer("")
        return true
      }
    }
    return super.onKeyDown(keyCode, event)
  }

  override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent?): Boolean {
    val vm = xmbViewModel ?: return super.onKeyUp(keyCode, event)
    val state = vm.uiState.value
    if (state.activeGame != null) {
      val mask = mapGameKeyMask(keyCode)
      if (mask != 0) {
        vm.emulator.setButton(mask, false)
        return true
      }
    }
    return super.onKeyUp(keyCode, event)
  }

  private fun mapGameKeyMask(keyCode: Int): Int = when (keyCode) {
    android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_W -> com.example.psp.emu.PspButtons.UP
    android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_S -> com.example.psp.emu.PspButtons.DOWN
    android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_A -> com.example.psp.emu.PspButtons.LEFT
    android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent.KEYCODE_D -> com.example.psp.emu.PspButtons.RIGHT
    android.view.KeyEvent.KEYCODE_BUTTON_A, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_SPACE -> com.example.psp.emu.PspButtons.CROSS
    android.view.KeyEvent.KEYCODE_BUTTON_B, android.view.KeyEvent.KEYCODE_ESCAPE -> com.example.psp.emu.PspButtons.CIRCLE
    android.view.KeyEvent.KEYCODE_BUTTON_X, android.view.KeyEvent.KEYCODE_Q -> com.example.psp.emu.PspButtons.SQUARE
    android.view.KeyEvent.KEYCODE_BUTTON_Y, android.view.KeyEvent.KEYCODE_E -> com.example.psp.emu.PspButtons.TRIANGLE
    android.view.KeyEvent.KEYCODE_BUTTON_L1 -> com.example.psp.emu.PspButtons.L_TRIGGER
    android.view.KeyEvent.KEYCODE_BUTTON_R1 -> com.example.psp.emu.PspButtons.R_TRIGGER
    android.view.KeyEvent.KEYCODE_BUTTON_START -> com.example.psp.emu.PspButtons.START
    android.view.KeyEvent.KEYCODE_BUTTON_SELECT -> com.example.psp.emu.PspButtons.SELECT
    else -> 0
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

  val importOfficialFirmwareLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) vm.handleFirmwareImport(uri, forceCustom = false)
  }

  val importCustomFirmwareLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) vm.handleFirmwareImport(uri, forceCustom = true)
  }

  val importIconPackLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) vm.handleIconPackImport(uri)
  }

  val context = androidx.compose.ui.platform.LocalContext.current
  val selectFolderDirLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocumentTree(),
  ) { treeUri ->
    val slot = vm.pendingFolderSlot
    vm.pendingFolderSlot = null
    if (treeUri != null && slot != null) {
      val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
      runCatching { context.contentResolver.takePersistableUriPermission(treeUri, flags) }
        .onFailure {
          runCatching {
            context.contentResolver.takePersistableUriPermission(
              treeUri,
              android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
          }
        }
      vm.handleFolderDirectorySelected(slot, treeUri)
    }
  }

  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner, vm) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        vm.triggerAutoScanIfEnabled()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
  val launchImportOfficialFw = {
    importOfficialFirmwareLauncher.launch(arrayOf("application/octet-stream", "*/*"))
  }
  val launchImportCustomFw = {
    importCustomFirmwareLauncher.launch(arrayOf("application/octet-stream", "*/*"))
  }
  val launchImportIconPack = {
    importIconPackLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
  }
  val launchSelectFolderDir: (com.example.psp.xmb.PspFolderSlot) -> Unit = { slot ->
    vm.pendingFolderSlot = slot
    selectFolderDirLauncher.launch(null)
  }
  DisposableEffect(context, launchSelectFolderDir) {
    val act = context as? MainActivity
    act?.requestFolderPicker = launchSelectFolderDir
    onDispose {
      if (act?.requestFolderPicker === launchSelectFolderDir) act.requestFolderPicker = null
    }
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
              onRequestSelectFolderDir = launchSelectFolderDir,
            )
          },
          onActivateCurrent = {
            vm.activateCurrentItem(
              onRequestImportGame = launchImportGame,
              onRequestImportPhoto = launchImportPhoto,
              onRequestImportMusic = launchImportMusic,
              onRequestImportVideo = launchImportVideo,
              onRequestExportTree = launchExportTree,
              onRequestSelectFolderDir = launchSelectFolderDir,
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
          onDownloadSonyUpdate = vm::downloadOfficialSonyUpdate,
          onSelectFirmware = vm::selectAndActivateFirmware,
          onImportOfficialFirmware = launchImportOfficialFw,
          onImportCustomFirmware = launchImportCustomFw,
          onSaveXmbToFirmware = vm::saveCurrentXmbToActiveFirmware,
          onOpenFirmwareManager = vm::openFirmwareManager,
          onCycleCpuClockXmb = vm::cycleCpuClockXmb,
          onCycleCpuClockGame = vm::cycleCpuClockGame,
          onCycleUmdIsoMode = vm::cycleUmdIsoMode,
          onCycleUsbDevice = vm::cycleUsbDevice,
          onRebootVsh = vm::rebootVsh,
          onImportIconPack = launchImportIconPack,
          onClearIconPack = vm::clearCustomIconPack,
          onSelectFolderDir = launchSelectFolderDir,
          onClearFolderDir = vm::clearFolderDirectory,
          onOpenFolderDirectories = vm::openFolderDirectories,
          onToggleAutoScan = vm::toggleAutoScan,
          onSyncAllFolders = vm::syncAllFoldersNow,
        )
      }
    }
  }
}
