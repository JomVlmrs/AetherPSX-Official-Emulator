package com.example.psp.xmb

import android.app.Application
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.psp.emu.HomebrewRomBuilder
import com.example.psp.emu.PspEmulatorEngine
import com.example.psp.fs.ImportedFirmwareRecord
import com.example.psp.fs.PspFolderNode
import com.example.psp.fs.PspGameEntry
import com.example.psp.fs.PspMediaEntry
import com.example.psp.fs.PspMemoryStickManager
import com.example.psp.fs.PspSaveEntry
import com.example.psp.fs.XmbSnapshotConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Context.xmbDataStore by preferencesDataStore(name = "xmb_pocket_prefs")

data class XmbUiState(
  val showColdboot: Boolean = true,
  val selectedCategoryIndex: Int = 4, // Start on Game column like classic PSP!
  val selectedItemIndices: Map<XmbCategory, Int> = emptyMap(),
  val themePalette: XmbThemePalette = XmbThemePalette.CLASSIC_BLUE,
  val soundEnabled: Boolean = true,
  val scanlinesEnabled: Boolean = false,
  val xmbPackageInstalled: Boolean = true,
  val xmbFirmwareVersion: String = "6.61",
  val activeFirmware: FirmwareType = FirmwareType.OFW_661,
  val customFirmwareTitle: String? = null,
  val importedFirmwares: List<ImportedFirmwareRecord> = emptyList(),
  val activeFirmwareIconPng: ByteArray? = null,
  val activeFirmwarePic1Png: ByteArray? = null,
  val customCategoryIcons: Map<XmbCategory, ByteArray> = emptyMap(),
  val customIconPackName: String? = null,
  val customWallpaperBytes: ByteArray? = null,
  val cpuClockXmb: String = "Default",
  val cpuClockGame: String = "Default",
  val umdIsoMode: String = "Inferno",
  val usbDevice: String = "Memory Stick",
  val games: List<PspGameEntry> = emptyList(),
  val saves: List<PspSaveEntry> = emptyList(),
  val photos: List<PspMediaEntry> = emptyList(),
  val music: List<PspMediaEntry> = emptyList(),
  val videos: List<PspMediaEntry> = emptyList(),
  val activeOverlay: ActiveOverlay = ActiveOverlay.None,
  val activeGame: PspGameEntry? = null,
  val isEmulatorPaused: Boolean = false,
  val showGamebootBanner: PspGameEntry? = null,
  val playingAudio: PspMediaEntry? = null,
  val isAudioPlaying: Boolean = false,
  val explorerPath: String = "",
  val explorerNodes: List<PspFolderNode> = emptyList(),
  val memoryStickUsedBytes: Long = 0L,
  val statusToast: String? = null,
  val isBusy: Boolean = false,
  val installProgress: Float = 0f,
)

class XmbViewModel(application: Application) : AndroidViewModel(application) {
  companion object {
    private val KEY_THEME = stringPreferencesKey("xmb_theme")
    private val KEY_SOUND = booleanPreferencesKey("xmb_sound")
    private val KEY_SCANLINES = booleanPreferencesKey("xmb_scanlines")
    private val KEY_PKG_INSTALLED = booleanPreferencesKey("xmb_pkg_installed")
    private val KEY_ACTIVE_FW = stringPreferencesKey("active_firmware_id")
    private val KEY_CUSTOM_FW_TITLE = stringPreferencesKey("custom_firmware_title")
    private val KEY_VSH_CLOCK_XMB = stringPreferencesKey("vsh_clock_xmb")
    private val KEY_VSH_CLOCK_GAME = stringPreferencesKey("vsh_clock_game")
    private val KEY_VSH_UMD_MODE = stringPreferencesKey("vsh_umd_mode")
    private val KEY_VSH_USB_DEV = stringPreferencesKey("vsh_usb_dev")
    const val OFFICIAL_SONY_UPDATE_URL = "http://du01.psp.update.playstation.org/update/psp/image/us/2014_1212_6be8878f475ac5b1a499b95ab2f7d301/EBOOT.PBP"
  }

  val memoryStick = PspMemoryStickManager(application)
  val soundEngine = XmbSoundEngine()
  val emulator = PspEmulatorEngine()

  private val _uiState = MutableStateFlow(XmbUiState())
  val uiState: StateFlow<XmbUiState> = _uiState.asStateFlow()

  private var mediaPlayer: MediaPlayer? = null

  init {
    initializeEnvironment()
  }

  private fun initializeEnvironment() {
    viewModelScope.launch {
      val prefs = getApplication<Application>().xmbDataStore.data.first()
      val themeId = prefs[KEY_THEME] ?: XmbThemePalette.CLASSIC_BLUE.id
      val palette = XmbThemePalette.entries.firstOrNull { it.id == themeId } ?: XmbThemePalette.CLASSIC_BLUE
      val soundOn = prefs[KEY_SOUND] ?: true
      val scanlinesOn = prefs[KEY_SCANLINES] ?: false
      val pkgInstalled = prefs[KEY_PKG_INSTALLED] ?: false
      val fwId = prefs[KEY_ACTIVE_FW] ?: FirmwareType.OFW_661.id
      val activeFw = FirmwareType.entries.firstOrNull { it.id == fwId } ?: FirmwareType.OFW_661
      val customTitle = prefs[KEY_CUSTOM_FW_TITLE]
      val clockXmb = prefs[KEY_VSH_CLOCK_XMB] ?: "Default"
      val clockGame = prefs[KEY_VSH_CLOCK_GAME] ?: "Default"
      val umdMode = prefs[KEY_VSH_UMD_MODE] ?: "Inferno"
      val usbDev = prefs[KEY_VSH_USB_DEV] ?: "Memory Stick"

      soundEngine.enabled = soundOn
      memoryStick.ensureMemoryStickStructure()

      HomebrewRomBuilder.installOfficialUpdate(memoryStick, getApplication())
      if (!pkgInstalled) {
        memoryStick.installXmbSystemPackage(palette.displayName)
        getApplication<Application>().xmbDataStore.edit { it[KEY_PKG_INSTALLED] = true }
      }

      val fwDisplay = when {
        activeFw == FirmwareType.CUSTOM_IMPORTED && !customTitle.isNullOrBlank() -> customTitle
        else -> activeFw.displayName.removePrefix("Version ")
      }

      _uiState.value = _uiState.value.copy(
        themePalette = palette,
        soundEnabled = soundOn,
        scanlinesEnabled = scanlinesOn,
        xmbPackageInstalled = true,
        activeFirmware = activeFw,
        customFirmwareTitle = customTitle,
        xmbFirmwareVersion = fwDisplay,
        cpuClockXmb = clockXmb,
        cpuClockGame = clockGame,
        umdIsoMode = umdMode,
        usbDevice = usbDev,
      )
      refreshMemoryStick()

      if (soundOn) soundEngine.playColdbootChord()
      delay(1400L)
      _uiState.value = _uiState.value.copy(showColdboot = false)
    }
  }

  fun refreshMemoryStick() {
    viewModelScope.launch {
      val games = memoryStick.scanGames()
      val saves = memoryStick.scanSaves()
      val photos = memoryStick.scanMedia(memoryStick.photoDir, "ms0:/PSP/PHOTO")
      val music = memoryStick.scanMedia(memoryStick.musicDir, "ms0:/PSP/MUSIC")
      val videos = memoryStick.scanMedia(memoryStick.videoDir, "ms0:/PSP/VIDEO")
      val firmwares = memoryStick.scanImportedFirmwares()
      val iconPack = memoryStick.loadCustomIconPack()
      val nodes = memoryStick.listDirectory(_uiState.value.explorerPath)
      val used = memoryStick.totalMemoryStickBytes()

      val curFw = _uiState.value.activeFirmware
      val matchedFwRecord = firmwares.firstOrNull {
        it.id == curFw.id || it.folderName.equals(curFw.folderName, ignoreCase = true)
      }

      _uiState.value = _uiState.value.copy(
        games = games,
        saves = saves,
        photos = photos,
        music = music,
        videos = videos,
        importedFirmwares = firmwares,
        activeFirmwareIconPng = matchedFwRecord?.iconPng ?: _uiState.value.activeFirmwareIconPng,
        activeFirmwarePic1Png = matchedFwRecord?.pic1Png ?: _uiState.value.activeFirmwarePic1Png,
        customCategoryIcons = iconPack?.icons ?: emptyMap(),
        customIconPackName = iconPack?.packName,
        customWallpaperBytes = iconPack?.wallpaperBytes,
        explorerNodes = nodes,
        memoryStickUsedBytes = used,
      )
    }
  }

  fun itemsForCategory(category: XmbCategory): List<XmbItem> {
    val state = _uiState.value
    return when (category) {
      XmbCategory.SETTINGS -> buildList {
        add(
          XmbItem.ActionItem(
            id = "set_fw_manager",
            title = "Firmware Manager (OFW / CFW)",
            subtitle = "Active: ${state.xmbFirmwareVersion} • Import & embed current XMB",
            badge = if (state.activeFirmware.isCustom) "CFW" else "OFW",
            actionType = XmbActionType.FIRMWARE_MANAGER,
          ),
        )
        if (state.activeFirmware.isCustom) {
          add(
            XmbItem.ActionItem(
              id = "set_cfw_vsh",
              title = "CFW VSH Menu",
              subtitle = "CPU ${state.cpuClockXmb} • ISO ${state.umdIsoMode} • USB ${state.usbDevice}",
              badge = "VSH",
              actionType = XmbActionType.CFW_VSH_MENU,
            ),
          )
        }
        add(
          XmbItem.ActionItem(
            id = "set_sys_update",
            title = "System Update",
            subtitle = "Update via Storage Media or Internet (ver 6.61)",
            badge = "6.61",
            actionType = XmbActionType.SYSTEM_UPDATE,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "set_usb_conn",
            title = "USB Connection",
            subtitle = "Browse ms0:/ Memory Stick™ root directory",
            badge = "USB",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "set_sys_info",
            title = "System Settings",
            subtitle = "System Information • System Software ${state.xmbFirmwareVersion}",
            badge = "INFO",
            actionType = XmbActionType.SYSTEM_INFORMATION,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "set_theme",
            title = "Theme Settings",
            subtitle = "Wave: ${state.themePalette.displayName} • Icons: ${state.customIconPackName ?: "Original XMB+ (White)"}",
            badge = "PTF",
            actionType = XmbActionType.THEME_SETTINGS,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "set_sound",
            title = "Sound Settings",
            subtitle = if (state.soundEnabled) "Key Tone: On" else "Key Tone: Off",
            actionType = XmbActionType.SOUND_SETTINGS,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "set_scanlines",
            title = "Display Settings",
            subtitle = if (state.scanlinesEnabled) "LCD Grid: On" else "LCD Grid: Off",
            actionType = XmbActionType.DISPLAY_SCANLINES,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "set_export_psp",
            title = "Sync / Mirror PSP/ Tree",
            subtitle = "Mirror full PSP folder structure to chosen storage",
            badge = "SYNC",
            actionType = XmbActionType.EXPORT_PSP_FOLDER,
          ),
        )
      }
      XmbCategory.PHOTO -> buildList {
        add(
          XmbItem.ActionItem(
            id = "photo_folder",
            title = "Memory Stick™",
            subtitle = if (state.photos.isNotEmpty()) "${state.photos.size} image(s)" else "There are no tracks.",
            badge = "PHOTO",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        state.photos.forEach { add(XmbItem.MediaItem(it, XmbMediaKind.PHOTO)) }
      }
      XmbCategory.MUSIC -> buildList {
        add(
          XmbItem.ActionItem(
            id = "music_folder",
            title = "Memory Stick™",
            subtitle = if (state.music.isNotEmpty()) "${state.music.size} track(s)" else "There are no tracks.",
            badge = "MUSIC",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        state.music.forEach { add(XmbItem.MediaItem(it, XmbMediaKind.MUSIC)) }
      }
      XmbCategory.VIDEO -> buildList {
        add(
          XmbItem.ActionItem(
            id = "video_folder",
            title = "Memory Stick™",
            subtitle = if (state.videos.isNotEmpty()) "${state.videos.size} video(s)" else "There are no tracks.",
            badge = "VIDEO",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        state.videos.forEach { add(XmbItem.MediaItem(it, XmbMediaKind.VIDEO)) }
      }
      XmbCategory.GAME -> buildList {
        add(
          XmbItem.ActionItem(
            id = "iso_folder",
            title = "Memory Stick™",
            subtitle = if (state.games.isNotEmpty()) "${state.games.size} item(s)" else "There are no tracks.",
            badge = "ms0:",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        state.games.forEach { add(XmbItem.GameItem(it)) }
        if (state.saves.isNotEmpty()) {
          add(
            XmbItem.ActionItem(
              id = "game_savedata_hdr",
              title = "Saved Data Utility (Memory Stick™)",
              subtitle = "${state.saves.size} save file(s)",
              badge = "${state.saves.size}",
              actionType = XmbActionType.SAVED_DATA_UTILITY_HEADER,
            ),
          )
          state.saves.forEach { add(XmbItem.SaveItem(it)) }
        }
      }
      XmbCategory.NETWORK -> listOf(
        XmbItem.ActionItem(
          id = "net_sys_update",
          title = "System Update via Internet",
          subtitle = "Official firmware download from playstation.org",
          badge = "HTTP",
          actionType = XmbActionType.SYSTEM_UPDATE,
        ),
        XmbItem.ActionItem(
          id = "net_online_manual",
          title = "Online Instruction Manuals",
          subtitle = "Official PlayStation(R)Portable documentation",
          badge = "WWW",
          actionType = XmbActionType.INSTALL_XMB_PACKAGE,
        ),
        XmbItem.ActionItem(
          id = "net_ms_browser",
          title = "Memory Stick™ Browser",
          subtitle = "Inspect ms0:/ directory tree and files",
          badge = "ms0:",
          actionType = XmbActionType.MEMORY_STICK_EXPLORER,
        ),
      )
    }
  }

  fun selectCategory(index: Int) {
    val clamped = index.coerceIn(0, XmbCategory.entries.lastIndex)
    if (clamped != _uiState.value.selectedCategoryIndex) {
      soundEngine.playTick()
      _uiState.value = _uiState.value.copy(selectedCategoryIndex = clamped)
    }
  }

  fun moveHorizontal(delta: Int) {
    val next = (_uiState.value.selectedCategoryIndex + delta).coerceIn(0, XmbCategory.entries.lastIndex)
    selectCategory(next)
  }

  fun selectItem(category: XmbCategory, index: Int) {
    val items = itemsForCategory(category)
    if (items.isEmpty()) return
    val clamped = index.coerceIn(0, items.lastIndex)
    val prev = _uiState.value.selectedItemIndices[category] ?: 0
    if (prev != clamped) {
      soundEngine.playTick()
      _uiState.value = _uiState.value.copy(
        selectedItemIndices = _uiState.value.selectedItemIndices + (category to clamped),
      )
    }
  }

  fun moveVertical(delta: Int) {
    val cat = XmbCategory.entries[_uiState.value.selectedCategoryIndex]
    val items = itemsForCategory(cat)
    if (items.isEmpty()) return
    val cur = _uiState.value.selectedItemIndices[cat] ?: 0
    val next = (cur + delta).coerceIn(0, items.lastIndex)
    selectItem(cat, next)
  }

  fun activateCurrentItem(
    onRequestImportGame: () -> Unit,
    onRequestImportPhoto: () -> Unit,
    onRequestImportMusic: () -> Unit,
    onRequestImportVideo: () -> Unit,
    onRequestExportTree: () -> Unit,
  ) {
    val cat = XmbCategory.entries[_uiState.value.selectedCategoryIndex]
    val items = itemsForCategory(cat)
    if (items.isEmpty()) return
    val idx = (_uiState.value.selectedItemIndices[cat] ?: 0).coerceIn(0, items.lastIndex)
    activateItem(
      item = items[idx],
      onRequestImportGame = onRequestImportGame,
      onRequestImportPhoto = onRequestImportPhoto,
      onRequestImportMusic = onRequestImportMusic,
      onRequestImportVideo = onRequestImportVideo,
      onRequestExportTree = onRequestExportTree,
    )
  }

  fun activateItem(
    item: XmbItem,
    onRequestImportGame: () -> Unit,
    onRequestImportPhoto: () -> Unit,
    onRequestImportMusic: () -> Unit,
    onRequestImportVideo: () -> Unit,
    onRequestExportTree: () -> Unit,
  ) {
    soundEngine.playConfirm()
    when (item) {
      is XmbItem.GameItem -> launchGame(item.game)
      is XmbItem.SaveItem -> {
        _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.SaveOptions(item.save))
      }
      is XmbItem.MediaItem -> {
        when (item.mediaKind) {
          XmbMediaKind.PHOTO -> _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.PhotoPreview(item.media))
          XmbMediaKind.MUSIC -> toggleMusicTrack(item.media)
          XmbMediaKind.VIDEO -> _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.VideoPreview(item.media))
        }
      }
      is XmbItem.ActionItem -> {
        when (item.actionType) {
          XmbActionType.SYSTEM_UPDATE -> _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.SystemUpdateDialog)
          XmbActionType.SYSTEM_INFORMATION -> _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.SystemInformation)
          XmbActionType.FIRMWARE_MANAGER -> _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.FirmwareManager)
          XmbActionType.CFW_VSH_MENU -> _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.CfwVshMenu)
          XmbActionType.INSTALL_XMB_PACKAGE -> _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.XmbPackageInstaller)
          XmbActionType.THEME_SETTINGS -> _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.ThemePicker)
          XmbActionType.SOUND_SETTINGS -> toggleSound()
          XmbActionType.DISPLAY_SCANLINES -> toggleScanlines()
          XmbActionType.MEMORY_STICK_EXPLORER -> {
            val path = when (item.id) {
              "photo_folder" -> "PSP/PHOTO"
              "music_folder" -> "PSP/MUSIC"
              "video_folder" -> "PSP/VIDEO"
              "iso_folder" -> "ISO"
              "game_folder" -> "PSP/GAME"
              else -> ""
            }
            openExplorer(path)
          }
          XmbActionType.EXPORT_PSP_FOLDER -> onRequestExportTree()
          XmbActionType.IMPORT_GAME_ROM -> onRequestImportGame()
          XmbActionType.IMPORT_PHOTO -> onRequestImportPhoto()
          XmbActionType.IMPORT_MUSIC -> onRequestImportMusic()
          XmbActionType.IMPORT_VIDEO -> onRequestImportVideo()
          XmbActionType.SAVED_DATA_UTILITY_HEADER -> openExplorer("PSP/SAVEDATA")
          XmbActionType.OPEN_GAME_COMPAT_INFO -> Unit
        }
      }
    }
  }

  fun downloadOfficialSonyUpdate() {
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isBusy = true, installProgress = 0.05f)
      showToast("Downloading official Sony PSP 6.61 Update (EBOOT.PBP)...")
      withContext(Dispatchers.IO) {
        try {
          val url = java.net.URL(OFFICIAL_SONY_UPDATE_URL)
          val conn = url.openConnection() as java.net.HttpURLConnection
          conn.connectTimeout = 15000
          conn.readTimeout = 30000
          conn.requestMethod = "GET"
          conn.connect()
          val totalBytes = conn.contentLengthLong.takeIf { it > 0 } ?: 32580549L
          val updateDir = File(memoryStick.gameDir, "UPDATE")
          updateDir.mkdirs()
          val outFile = File(updateDir, "EBOOT.PBP")
          val tmpFile = File(updateDir, "EBOOT.PBP.tmp")
          conn.inputStream.use { input ->
            java.io.FileOutputStream(tmpFile).use { output ->
              val buffer = ByteArray(64 * 1024)
              var downloaded = 0L
              var bytesRead: Int
              var lastReport = System.currentTimeMillis()
              while (input.read(buffer).also { bytesRead = it } != -1) {
                output.write(buffer, 0, bytesRead)
                downloaded += bytesRead
                val now = System.currentTimeMillis()
                if (now - lastReport > 250) {
                  lastReport = now
                  val progress = (downloaded.toFloat() / totalBytes).coerceIn(0.05f, 0.95f)
                  _uiState.value = _uiState.value.copy(installProgress = progress)
                }
              }
            }
          }
          if (outFile.exists()) outFile.delete()
          tmpFile.renameTo(outFile)
          _uiState.value = _uiState.value.copy(isBusy = false, installProgress = 1f)
          refreshMemoryStick()
          showToast("Official Sony 6.61 Update downloaded to ms0:/PSP/GAME/UPDATE/EBOOT.PBP")
        } catch (e: Exception) {
          _uiState.value = _uiState.value.copy(isBusy = false)
          showToast("Network error: ${e.message}. Using built-in verified 6.61 update.")
          HomebrewRomBuilder.installOfficialUpdate(memoryStick, getApplication())
          refreshMemoryStick()
        }
      }
    }
  }

  fun inspectGame(game: PspGameEntry) {
    soundEngine.playConfirm()
    _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.GameInspector(game))
  }

  fun launchGame(game: PspGameEntry) {
    stopMusic()
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(
        activeOverlay = ActiveOverlay.None,
        showGamebootBanner = game,
      )
      delay(850L)
      _uiState.value = _uiState.value.copy(
        showGamebootBanner = null,
        activeGame = game,
        isEmulatorPaused = false,
      )
      emulator.loadAndStart(game, viewModelScope, _uiState.value.soundEnabled)
    }
  }

  fun exitGameToXmb() {
    soundEngine.playBack()
    emulator.stop()
    _uiState.value = _uiState.value.copy(
      activeGame = null,
      isEmulatorPaused = false,
    )
    refreshMemoryStick()
  }

  fun toggleEmulatorPause() {
    val next = !_uiState.value.isEmulatorPaused
    emulator.setPaused(next)
    _uiState.value = _uiState.value.copy(isEmulatorPaused = next)
  }

  fun saveCurrentGameState() {
    val game = _uiState.value.activeGame ?: return
    viewModelScope.launch {
      val stateBytes = emulator.captureStateBytes()
      val shotPng = emulator.captureScreenshotPng()
      memoryStick.saveStateSnapshot(game, stateBytes, shotPng)
      refreshMemoryStick()
      showToast("Saved state to ms0:/PSP/SAVEDATA/${game.discId}_STATE0")
    }
  }

  fun loadCurrentGameState() {
    val game = _uiState.value.activeGame ?: return
    viewModelScope.launch {
      val bytes = memoryStick.loadStateSnapshot(game.discId)
      if (bytes != null && emulator.restoreStateBytes(bytes)) {
        showToast("Loaded state from ms0:/PSP/SAVEDATA")
      } else {
        showToast("No saved state found for ${game.discId}")
      }
    }
  }

  fun captureScreenshotToPhotoFolder() {
    val game = _uiState.value.activeGame ?: return
    viewModelScope.launch {
      val png = emulator.captureScreenshotPng() ?: return@launch
      val outFile = File(memoryStick.photoDir, "${game.discId}_${System.currentTimeMillis() % 100000}.png")
      outFile.writeBytes(png)
      refreshMemoryStick()
      showToast("Screenshot saved to ms0:/PSP/PHOTO/${outFile.name}")
    }
  }

  fun runXmbPackageInstall() {
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isBusy = true, installProgress = 0.1f)
      delay(240)
      _uiState.value = _uiState.value.copy(installProgress = 0.4f)
      memoryStick.installXmbSystemPackage(_uiState.value.themePalette.displayName)
      delay(280)
      _uiState.value = _uiState.value.copy(installProgress = 0.75f)
      getApplication<Application>().xmbDataStore.edit { it[KEY_PKG_INSTALLED] = true }
      delay(220)
      _uiState.value = _uiState.value.copy(
        isBusy = false,
        installProgress = 1f,
        xmbPackageInstalled = true,
        activeOverlay = ActiveOverlay.None,
      )
      refreshMemoryStick()
      showToast("XMB Core 6.61 & PSP/ folder pack installed to ms0:/")
    }
  }

  fun setThemePalette(palette: XmbThemePalette) {
    soundEngine.playConfirm()
    _uiState.value = _uiState.value.copy(themePalette = palette)
    viewModelScope.launch {
      getApplication<Application>().xmbDataStore.edit { it[KEY_THEME] = palette.id }
      memoryStick.installXmbSystemPackage(palette.displayName)
    }
  }

  fun toggleSound() {
    val next = !_uiState.value.soundEnabled
    soundEngine.enabled = next
    emulator.kernel.soundEnabled = next
    if (next) soundEngine.playConfirm()
    _uiState.value = _uiState.value.copy(soundEnabled = next)
    viewModelScope.launch {
      getApplication<Application>().xmbDataStore.edit { it[KEY_SOUND] = next }
    }
  }

  fun toggleScanlines() {
    val next = !_uiState.value.scanlinesEnabled
    soundEngine.playConfirm()
    _uiState.value = _uiState.value.copy(scanlinesEnabled = next)
    viewModelScope.launch {
      getApplication<Application>().xmbDataStore.edit { it[KEY_SCANLINES] = next }
    }
  }

  fun openExplorer(relativePath: String) {
    viewModelScope.launch {
      val nodes = memoryStick.listDirectory(relativePath)
      _uiState.value = _uiState.value.copy(
        explorerPath = relativePath,
        explorerNodes = nodes,
        activeOverlay = ActiveOverlay.MemoryStickExplorer,
      )
    }
  }

  fun navigateExplorerUp() {
    val cur = _uiState.value.explorerPath
    if (cur.isBlank()) {
      dismissOverlay()
    } else {
      val parent = cur.substringBeforeLast('/', "")
      openExplorer(parent)
    }
  }

  fun dismissOverlay() {
    soundEngine.playBack()
    _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.None)
  }

  fun handleGameImport(uri: Uri) {
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isBusy = true)
      val res = memoryStick.importGameFromUri(uri)
      _uiState.value = _uiState.value.copy(isBusy = false)
      res.onSuccess { game ->
        refreshMemoryStick()
        showToast("Imported ${game.title} -> ${game.relativePath}")
      }.onFailure { err ->
        showToast("Import failed: ${err.message}")
      }
    }
  }

  fun handleMediaImport(uri: Uri, kind: XmbMediaKind) {
    viewModelScope.launch {
      val (dir, fallback) = when (kind) {
        XmbMediaKind.PHOTO -> memoryStick.photoDir to "photo_${System.currentTimeMillis() % 10000}.jpg"
        XmbMediaKind.MUSIC -> memoryStick.musicDir to "track_${System.currentTimeMillis() % 10000}.mp3"
        XmbMediaKind.VIDEO -> memoryStick.videoDir to "clip_${System.currentTimeMillis() % 10000}.mp4"
      }
      val res = memoryStick.importMediaFromUri(uri, dir, fallback)
      res.onSuccess { file ->
        refreshMemoryStick()
        showToast("Saved ${file.name} to ms0:/PSP/${dir.name}")
      }.onFailure { err ->
        showToast("Media import failed: ${err.message}")
      }
    }
  }

  fun handleExportMemoryStickTree(treeUri: Uri) {
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isBusy = true)
      val res = memoryStick.exportMemoryStickToTree(treeUri)
      _uiState.value = _uiState.value.copy(isBusy = false)
      res.onSuccess { count ->
        showToast("Synced $count file(s) & full PSP/ folder tree to chosen storage")
      }.onFailure { err ->
        showToast("Export failed: ${err.message}")
      }
    }
  }

  fun deleteSaveFolder(folderName: String) {
    viewModelScope.launch {
      memoryStick.deleteSave(folderName)
      _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.None)
      refreshMemoryStick()
      showToast("Deleted ms0:/PSP/SAVEDATA/$folderName")
    }
  }

  fun toggleMusicTrack(media: PspMediaEntry) {
    val cur = _uiState.value.playingAudio
    if (cur?.filePath == media.filePath) {
      val mp = mediaPlayer
      if (mp != null) {
        if (mp.isPlaying) {
          mp.pause()
          _uiState.value = _uiState.value.copy(isAudioPlaying = false)
        } else {
          mp.start()
          _uiState.value = _uiState.value.copy(isAudioPlaying = true)
        }
      }
      return
    }
    stopMusic()
    try {
      val mp = MediaPlayer().apply {
        setDataSource(media.filePath)
        setOnCompletionListener {
          _uiState.value = _uiState.value.copy(isAudioPlaying = false)
        }
        prepare()
        start()
      }
      mediaPlayer = mp
      _uiState.value = _uiState.value.copy(playingAudio = media, isAudioPlaying = true)
    } catch (e: Exception) {
      showToast("Cannot play ${media.name}: ${e.message}")
    }
  }

  fun stopMusic() {
    mediaPlayer?.release()
    mediaPlayer = null
    _uiState.value = _uiState.value.copy(playingAudio = null, isAudioPlaying = false)
  }

  private fun currentXmbSnapshot(overrideFw: FirmwareType? = null, overrideTitle: String? = null): XmbSnapshotConfig {
    val s = _uiState.value
    val fw = overrideFw ?: s.activeFirmware
    return XmbSnapshotConfig(
      firmwareId = fw.id,
      firmwareDisplayName = overrideTitle ?: s.xmbFirmwareVersion,
      isCustom = fw.isCustom,
      themePaletteId = s.themePalette.id,
      themePaletteName = s.themePalette.displayName,
      soundEnabled = s.soundEnabled,
      scanlinesEnabled = s.scanlinesEnabled,
      cpuClockXmb = s.cpuClockXmb,
      cpuClockGame = s.cpuClockGame,
      umdIsoMode = s.umdIsoMode,
      usbDevice = s.usbDevice,
    )
  }

  fun openFirmwareManager() {
    soundEngine.playConfirm()
    refreshMemoryStick()
    _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.FirmwareManager)
  }

  fun openCfwVshMenu() {
    if (!_uiState.value.activeFirmware.isCustom) {
      showToast("VSH Menu requires Custom Firmware (PRO-C2, LME-2.3, ARK-4, or Custom).")
      return
    }
    soundEngine.playConfirm()
    _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.CfwVshMenu)
  }

  fun selectAndActivateFirmware(fw: FirmwareType) {
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isBusy = true)
      when (fw) {
        FirmwareType.OFW_661 -> HomebrewRomBuilder.installOfficialUpdate(memoryStick, getApplication())
        FirmwareType.CFW_661_PRO_C2 -> HomebrewRomBuilder.installCfwProC2(memoryStick)
        FirmwareType.CFW_661_LME -> HomebrewRomBuilder.installCfwLme(memoryStick)
        FirmwareType.CFW_ARK4 -> HomebrewRomBuilder.installCfwArk4(memoryStick)
        FirmwareType.CUSTOM_IMPORTED -> Unit
      }
      val displayLabel = fw.displayName.removePrefix("Version ")
      memoryStick.saveCurrentXmbIntoFirmware(
        folderName = fw.folderName,
        firmwareTitle = fw.defaultTitle,
        firmwareVersion = displayLabel,
        snapshot = currentXmbSnapshot(overrideFw = fw, overrideTitle = displayLabel),
      )
      getApplication<Application>().xmbDataStore.edit {
        it[KEY_ACTIVE_FW] = fw.id
        if (fw != FirmwareType.CUSTOM_IMPORTED) it.remove(KEY_CUSTOM_FW_TITLE)
      }
      _uiState.value = _uiState.value.copy(
        activeFirmware = fw,
        xmbFirmwareVersion = displayLabel,
        isBusy = false,
      )
      refreshMemoryStick()
      soundEngine.playConfirm()
      showToast("Switched XMB to ${fw.displayName} & synced current XMB profile")
    }
  }

  fun handleFirmwareImport(uri: Uri, forceCustom: Boolean?) {
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isBusy = true)
      val res = memoryStick.importFirmwareFromUri(
        uri = uri,
        forceCustom = forceCustom,
        currentXmb = currentXmbSnapshot(),
      )
      res.onSuccess { record ->
        val fwType = FirmwareType.entries.firstOrNull { it.id == record.id }
          ?: if (record.isCustom) FirmwareType.CUSTOM_IMPORTED else FirmwareType.OFW_661
        val displayLabel = if (record.isCustom) {
          record.title
        } else {
          "ver ${record.version} (Official)"
        }
        getApplication<Application>().xmbDataStore.edit {
          it[KEY_ACTIVE_FW] = fwType.id
          if (record.isCustom) {
            it[KEY_CUSTOM_FW_TITLE] = record.title
          } else {
            it.remove(KEY_CUSTOM_FW_TITLE)
          }
        }
        _uiState.value = _uiState.value.copy(
          activeFirmware = fwType,
          customFirmwareTitle = if (record.isCustom) record.title else null,
          xmbFirmwareVersion = displayLabel,
          activeFirmwareIconPng = record.iconPng ?: _uiState.value.activeFirmwareIconPng,
          activeFirmwarePic1Png = record.pic1Png ?: _uiState.value.activeFirmwarePic1Png,
          isBusy = false,
        )
        refreshMemoryStick()
        soundEngine.playConfirm()
        showToast("Imported ${if (record.isCustom) "CFW" else "OFW"} '${record.title}' & embedded current XMB -> ${record.relativePath}")
      }.onFailure { err ->
        _uiState.value = _uiState.value.copy(isBusy = false)
        showToast("Firmware import failed: ${err.message}")
      }
    }
  }

  fun saveCurrentXmbToActiveFirmware() {
    viewModelScope.launch {
      val s = _uiState.value
      val res = memoryStick.saveCurrentXmbIntoFirmware(
        folderName = s.activeFirmware.folderName,
        firmwareTitle = s.customFirmwareTitle ?: s.activeFirmware.defaultTitle,
        firmwareVersion = s.xmbFirmwareVersion,
        snapshot = currentXmbSnapshot(),
      )
      res.onSuccess { profileFile ->
        refreshMemoryStick()
        soundEngine.playConfirm()
        showToast("Saved current XMB profile into ${s.activeFirmware.folderName}/${profileFile.name}")
      }.onFailure { err ->
        showToast("Failed to save XMB profile: ${err.message}")
      }
    }
  }

  fun cycleCpuClockXmb() {
    val options = listOf("Default", "222/111", "266/133", "300/150", "333/166")
    val next = options[(options.indexOf(_uiState.value.cpuClockXmb) + 1) % options.size]
    soundEngine.playTick()
    _uiState.value = _uiState.value.copy(cpuClockXmb = next)
    viewModelScope.launch {
      getApplication<Application>().xmbDataStore.edit { it[KEY_VSH_CLOCK_XMB] = next }
      saveCurrentXmbQuietly()
    }
  }

  fun cycleCpuClockGame() {
    val options = listOf("Default", "222/111", "266/133", "300/150", "333/166")
    val next = options[(options.indexOf(_uiState.value.cpuClockGame) + 1) % options.size]
    soundEngine.playTick()
    _uiState.value = _uiState.value.copy(cpuClockGame = next)
    viewModelScope.launch {
      getApplication<Application>().xmbDataStore.edit { it[KEY_VSH_CLOCK_GAME] = next }
      saveCurrentXmbQuietly()
    }
  }

  fun cycleUmdIsoMode() {
    val options = listOf("Inferno", "M33 driver", "NP9660", "Normal")
    val next = options[(options.indexOf(_uiState.value.umdIsoMode) + 1) % options.size]
    soundEngine.playTick()
    _uiState.value = _uiState.value.copy(umdIsoMode = next)
    viewModelScope.launch {
      getApplication<Application>().xmbDataStore.edit { it[KEY_VSH_UMD_MODE] = next }
      saveCurrentXmbQuietly()
    }
  }

  fun cycleUsbDevice() {
    val options = listOf("Memory Stick", "Flash0", "Flash1", "UMD Disc")
    val next = options[(options.indexOf(_uiState.value.usbDevice) + 1) % options.size]
    soundEngine.playTick()
    _uiState.value = _uiState.value.copy(usbDevice = next)
    viewModelScope.launch {
      getApplication<Application>().xmbDataStore.edit { it[KEY_VSH_USB_DEV] = next }
      saveCurrentXmbQuietly()
    }
  }

  fun rebootVsh() {
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.None, showColdboot = true)
      if (_uiState.value.soundEnabled) soundEngine.playColdbootChord()
      refreshMemoryStick()
      delay(1100L)
      _uiState.value = _uiState.value.copy(showColdboot = false)
    }
  }

  private suspend fun saveCurrentXmbQuietly() {
    val s = _uiState.value
    memoryStick.saveCurrentXmbIntoFirmware(
      folderName = s.activeFirmware.folderName,
      firmwareTitle = s.customFirmwareTitle ?: s.activeFirmware.defaultTitle,
      firmwareVersion = s.xmbFirmwareVersion,
      snapshot = currentXmbSnapshot(),
    )
  }

  fun handleIconPackImport(uri: Uri) {
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isBusy = true)
      val res = memoryStick.importIconPackZip(uri)
      _uiState.value = _uiState.value.copy(isBusy = false)
      res.onSuccess { pack ->
        _uiState.value = _uiState.value.copy(
          customCategoryIcons = pack.icons,
          customIconPackName = pack.packName,
          customWallpaperBytes = pack.wallpaperBytes,
        )
        refreshMemoryStick()
        soundEngine.playConfirm()
        val extra = if (pack.totalExtractedImages > 0) "${pack.totalExtractedImages} image(s)" else if (pack.hasTopmenuRco) "topmenu_plugin.rco saved" else "pack imported"
        showToast("Loaded icon pack '${pack.packName}' ($extra)")
      }.onFailure { err ->
        showToast("Icon pack import failed: ${err.message}")
      }
    }
  }

  fun clearCustomIconPack() {
    viewModelScope.launch {
      memoryStick.clearCustomIconPack()
      _uiState.value = _uiState.value.copy(
        customCategoryIcons = emptyMap(),
        customIconPackName = null,
        customWallpaperBytes = null,
      )
      refreshMemoryStick()
      soundEngine.playConfirm()
      showToast("Reverted to built-in Original XMB+ (White) icons")
    }
  }

  fun clearToast() {
    _uiState.value = _uiState.value.copy(statusToast = null)
  }

  private fun showToast(message: String) {
    _uiState.value = _uiState.value.copy(statusToast = message)
  }

}
