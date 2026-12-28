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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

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
  val customFolderDirs: Map<PspFolderSlot, String> = emptyMap(),
  val customFolderLabels: Map<PspFolderSlot, String> = emptyMap(),
  val autoScanEnabled: Boolean = true,
  val isSyncing: Boolean = false,
  val lastSyncTimeMs: Long = 0L,
  val lastSyncLabel: String = "Waiting for initial scan",
  val customThemeFileCount: Int = 0,
  val customFirmwareFileCount: Int = 0,
  val commonFiles: List<PspMediaEntry> = emptyList(),
  val customSlotFileCounts: Map<PspFolderSlot, Int> = emptyMap(),
  val memoryStickUsedBytes: Long = 0L,
  val statusToast: String? = null,
  val isBusy: Boolean = false,
  val installProgress: Float = 0f,
) {
  fun effectiveFolderLabel(slot: PspFolderSlot): String? {
    customFolderLabels[slot]?.let { return it }
    if (slot != PspFolderSlot.MEMORY_STICK && slot != PspFolderSlot.PSP && slot != PspFolderSlot.SEPLUGINS) {
      customFolderLabels[PspFolderSlot.PSP]?.let { pspLbl ->
        val rel = slot.defaultMsPath.removePrefix("PSP/")
        return "$pspLbl/$rel"
      }
    }
    if (slot != PspFolderSlot.MEMORY_STICK) {
      customFolderLabels[PspFolderSlot.MEMORY_STICK]?.let { msLbl ->
        return "$msLbl/${slot.defaultMsPath}"
      }
    }
    return null
  }

  fun isInheritedFolder(slot: PspFolderSlot): Boolean {
    if (customFolderDirs.containsKey(slot)) return false
    return effectiveFolderLabel(slot) != null
  }
}

private data class SlotTreeSource(
  val uri: Uri,
  val subPath: String?,
  val label: String,
  val isInherited: Boolean,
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
    private val KEY_AUTO_SCAN = booleanPreferencesKey("auto_scan_enabled")
    private val KEY_LEGACY_ISO_URI = stringPreferencesKey("custom_dir_uri_iso")
    private val KEY_LEGACY_ISO_LABEL = stringPreferencesKey("custom_dir_label_iso")
    private fun keyFolderUri(slot: PspFolderSlot) = stringPreferencesKey("custom_dir_uri_${slot.name.lowercase()}")
    private fun keyFolderLabel(slot: PspFolderSlot) = stringPreferencesKey("custom_dir_label_${slot.name.lowercase()}")
    const val OFFICIAL_SONY_UPDATE_URL = "http://du01.psp.update.playstation.org/update/psp/image/us/2014_1212_6be8878f475ac5b1a499b95ab2f7d301/EBOOT.PBP"
  }

  val memoryStick = PspMemoryStickManager(application)
  val soundEngine = XmbSoundEngine()
  val emulator = PspEmulatorEngine()

  private val _uiState = MutableStateFlow(XmbUiState())
  val uiState: StateFlow<XmbUiState> = _uiState.asStateFlow()

  private var mediaPlayer: MediaPlayer? = null
  private val syncInFlight = AtomicBoolean(false)
  var pendingFolderSlot: PspFolderSlot? = null

  init {
    initializeEnvironment()
    startAutoScanLoop()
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

      val autoScanOn = prefs[KEY_AUTO_SCAN] ?: true
      val loadedDirs = mutableMapOf<PspFolderSlot, String>()
      val loadedLabels = mutableMapOf<PspFolderSlot, String>()
      PspFolderSlot.entries.forEach { slot ->
        val uri = prefs[keyFolderUri(slot)]
        if (!uri.isNullOrBlank()) {
          loadedDirs[slot] = uri
          loadedLabels[slot] = prefs[keyFolderLabel(slot)] ?: memoryStick.formatTreeUriLabel(Uri.parse(uri))
        }
      }
      // Migrate legacy separate ISO directory selection into the unified GAME folder slot
      if (PspFolderSlot.GAME !in loadedDirs) {
        val legacyIsoUri = prefs[KEY_LEGACY_ISO_URI]
        if (!legacyIsoUri.isNullOrBlank()) {
          val legacyLabel = prefs[KEY_LEGACY_ISO_LABEL] ?: memoryStick.formatTreeUriLabel(Uri.parse(legacyIsoUri))
          loadedDirs[PspFolderSlot.GAME] = legacyIsoUri
          loadedLabels[PspFolderSlot.GAME] = legacyLabel
          getApplication<Application>().xmbDataStore.edit {
            it[keyFolderUri(PspFolderSlot.GAME)] = legacyIsoUri
            it[keyFolderLabel(PspFolderSlot.GAME)] = legacyLabel
            it.remove(KEY_LEGACY_ISO_URI)
            it.remove(KEY_LEGACY_ISO_LABEL)
          }
          memoryStick.writeFolderDirsManifest(loadedDirs, loadedLabels)
        }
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
        customFolderDirs = loadedDirs,
        customFolderLabels = loadedLabels,
        autoScanEnabled = autoScanOn,
      )
      refreshMemoryStick()

      if (soundOn) soundEngine.playColdbootChord()
      delay(1400L)
      _uiState.value = _uiState.value.copy(showColdboot = false)
    }
  }

  private fun startAutoScanLoop() {
    viewModelScope.launch {
      while (true) {
        delay(20_000L)
        val s = _uiState.value
        if (s.autoScanEnabled && s.activeGame == null && !s.isBusy && !s.isSyncing) {
          refreshMemoryStick(manualToast = false)
        }
      }
    }
  }

  fun triggerAutoScanIfEnabled() {
    val s = _uiState.value
    if (s.autoScanEnabled && s.activeGame == null && !s.isBusy) {
      refreshMemoryStick(manualToast = false)
    }
  }

  fun toggleAutoScan() {
    val next = !_uiState.value.autoScanEnabled
    soundEngine.playConfirm()
    _uiState.value = _uiState.value.copy(autoScanEnabled = next)
    viewModelScope.launch {
      getApplication<Application>().xmbDataStore.edit { it[KEY_AUTO_SCAN] = next }
      showToast(if (next) "Auto-Scan enabled for all PSP folders" else "Auto-Scan paused (manual sync available)")
      if (next) refreshMemoryStick(manualToast = false)
    }
  }

  fun syncAllFoldersNow() {
    soundEngine.playConfirm()
    refreshMemoryStick(manualToast = true)
  }

  private fun resolveSlotTreeSource(
    slot: PspFolderSlot,
    dirs: Map<PspFolderSlot, String>,
    labels: Map<PspFolderSlot, String>,
  ): SlotTreeSource? {
    dirs[slot]?.let { uriStr ->
      return SlotTreeSource(
        uri = Uri.parse(uriStr),
        subPath = null,
        label = labels[slot] ?: slot.defaultMsPath.ifBlank { "ms0:/" },
        isInherited = false,
      )
    }
    if (slot != PspFolderSlot.MEMORY_STICK && slot != PspFolderSlot.PSP && slot != PspFolderSlot.SEPLUGINS) {
      dirs[PspFolderSlot.PSP]?.let { pspUriStr ->
        val rel = slot.defaultMsPath.removePrefix("PSP/")
        val base = labels[PspFolderSlot.PSP] ?: "PSP"
        return SlotTreeSource(
          uri = Uri.parse(pspUriStr),
          subPath = rel,
          label = "$base/$rel",
          isInherited = true,
        )
      }
    }
    if (slot != PspFolderSlot.MEMORY_STICK) {
      dirs[PspFolderSlot.MEMORY_STICK]?.let { msUriStr ->
        val rel = slot.defaultMsPath
        val base = labels[PspFolderSlot.MEMORY_STICK] ?: "ms0:"
        return SlotTreeSource(
          uri = Uri.parse(msUriStr),
          subPath = rel,
          label = "$base/$rel",
          isInherited = true,
        )
      }
    }
    return null
  }

  fun refreshMemoryStick(manualToast: Boolean = false) {
    if (!syncInFlight.compareAndSet(false, true)) return
    viewModelScope.launch {
      try {
        _uiState.value = _uiState.value.copy(isSyncing = true)
        val dirs = _uiState.value.customFolderDirs
        val labels = _uiState.value.customFolderLabels

        val defaultGames = memoryStick.scanGames()
        val gameSrc = resolveSlotTreeSource(PspFolderSlot.GAME, dirs, labels)
        val customGameEntries = gameSrc?.let { src ->
          memoryStick.scanGamesFromTree(PspFolderSlot.GAME, src.uri, src.label, src.subPath)
        }.orEmpty()
        val games = (customGameEntries + defaultGames).distinctBy { it.filePath }

        val defaultSaves = memoryStick.scanSaves()
        val saveSrc = resolveSlotTreeSource(PspFolderSlot.SAVEDATA, dirs, labels)
        val customSaves = saveSrc?.let { src ->
          memoryStick.scanSavesFromTree(src.uri, src.label, src.subPath)
        }.orEmpty()
        // Prefer external selected SAVEDATA copy when both exist so handheld/external save info stays authoritative
        val saves = (customSaves + defaultSaves).distinctBy { it.folderName }

        val defaultPhotos = memoryStick.scanMedia(memoryStick.photoDir, "ms0:/PSP/PHOTO")
        val photoSrc = resolveSlotTreeSource(PspFolderSlot.PHOTO, dirs, labels)
        val customPhotos = photoSrc?.let { src ->
          memoryStick.scanMediaFromTree(src.uri, src.label, setOf("jpg", "jpeg", "png", "webp", "bmp", "gif"), src.subPath)
        }.orEmpty()
        val photos = (customPhotos + defaultPhotos)

        val defaultMusic = memoryStick.scanMedia(memoryStick.musicDir, "ms0:/PSP/MUSIC")
        val musicSrc = resolveSlotTreeSource(PspFolderSlot.MUSIC, dirs, labels)
        val customMusic = musicSrc?.let { src ->
          memoryStick.scanMediaFromTree(src.uri, src.label, setOf("mp3", "wav", "ogg", "flac", "m4a", "aac", "at3"), src.subPath)
        }.orEmpty()
        val music = (customMusic + defaultMusic)

        val defaultVideos = memoryStick.scanMedia(memoryStick.videoDir, "ms0:/PSP/VIDEO")
        val videoSrc = resolveSlotTreeSource(PspFolderSlot.VIDEO, dirs, labels)
        val customVideos = videoSrc?.let { src ->
          memoryStick.scanMediaFromTree(src.uri, src.label, setOf("mp4", "mkv", "webm", "3gp", "pmf"), src.subPath)
        }.orEmpty()
        val videos = (customVideos + defaultVideos)

        val defaultCommon = memoryStick.scanMedia(memoryStick.commonDir, "ms0:/PSP/COMMON")
        val commonSrc = resolveSlotTreeSource(PspFolderSlot.COMMON, dirs, labels)
        val customCommon = commonSrc?.let { src ->
          memoryStick.scanMediaFromTree(src.uri, src.label, null, src.subPath)
        }.orEmpty()
        val commonFiles = (customCommon + defaultCommon)

        val themeSrc = resolveSlotTreeSource(PspFolderSlot.THEME, dirs, labels)
        val themeCount = themeSrc?.let { src ->
          memoryStick.scanThemeFileCountFromTree(src.uri, src.subPath)
        } ?: 0

        val fwSrc = resolveSlotTreeSource(PspFolderSlot.FIRMWARE, dirs, labels)
        val fwDirCount = fwSrc?.let { src ->
          memoryStick.scanFirmwareCountFromTree(src.uri, src.subPath)
        } ?: 0

        val slotCounts = mutableMapOf<PspFolderSlot, Int>()
        listOf(
          PspFolderSlot.MEMORY_STICK,
          PspFolderSlot.PSP,
          PspFolderSlot.COMMON,
          PspFolderSlot.SYSTEM,
          PspFolderSlot.SEPLUGINS,
        ).forEach { slot ->
          resolveSlotTreeSource(slot, dirs, labels)?.let { src ->
            slotCounts[slot] = memoryStick.scanSlotFileCountFromTree(src.uri, src.subPath)
          }
        }
        slotCounts[PspFolderSlot.GAME] = games.size
        slotCounts[PspFolderSlot.SAVEDATA] = saves.size
        slotCounts[PspFolderSlot.PHOTO] = photos.size
        slotCounts[PspFolderSlot.MUSIC] = music.size
        slotCounts[PspFolderSlot.VIDEO] = videos.size
        slotCounts[PspFolderSlot.THEME] = themeCount
        slotCounts[PspFolderSlot.FIRMWARE] = fwDirCount

        val firmwares = memoryStick.scanImportedFirmwares()
        val iconPack = memoryStick.loadCustomIconPack()
        val nodes = memoryStick.listDirectory(_uiState.value.explorerPath)
        val used = memoryStick.totalMemoryStickBytes()

        val curFw = _uiState.value.activeFirmware
        val matchedFwRecord = firmwares.firstOrNull {
          it.id == curFw.id || it.folderName.equals(curFw.folderName, ignoreCase = true)
        }

        val now = System.currentTimeMillis()
        val timeText = SimpleDateFormat("h:mm a", Locale.US).format(Date(now))
        val syncSummary = "Synced ${PspFolderSlot.entries.size} folders • $timeText"

        _uiState.value = _uiState.value.copy(
          games = games,
          saves = saves,
          photos = photos,
          music = music,
          videos = videos,
          commonFiles = commonFiles,
          importedFirmwares = firmwares,
          activeFirmwareIconPng = matchedFwRecord?.iconPng ?: _uiState.value.activeFirmwareIconPng,
          activeFirmwarePic1Png = matchedFwRecord?.pic1Png ?: _uiState.value.activeFirmwarePic1Png,
          customCategoryIcons = iconPack?.icons ?: emptyMap(),
          customIconPackName = iconPack?.packName,
          customWallpaperBytes = iconPack?.wallpaperBytes,
          customThemeFileCount = themeCount,
          customFirmwareFileCount = fwDirCount,
          customSlotFileCounts = slotCounts,
          explorerNodes = nodes,
          memoryStickUsedBytes = used,
          isSyncing = false,
          lastSyncTimeMs = now,
          lastSyncLabel = syncSummary,
        )
        if (manualToast) {
          showToast("Synced ${PspFolderSlot.entries.size} folders: ${games.size} game(s), ${saves.size} save(s), ${photos.size + music.size + videos.size} media")
        }
      } finally {
        _uiState.value = _uiState.value.copy(isSyncing = false)
        syncInFlight.set(false)
      }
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
            id = "set_folder_dirs",
            title = "PSP Folder Directories",
            subtitle = "${state.customFolderDirs.size} custom dir(s) • Auto-Scan ${if (state.autoScanEnabled) "ON" else "OFF"} • ${state.lastSyncLabel}",
            badge = "DIRS",
            actionType = XmbActionType.FOLDER_DIRECTORIES,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_ms_root",
            title = "Select Memory Stick™ Root (ms0:/)",
            subtitle = state.effectiveFolderLabel(PspFolderSlot.MEMORY_STICK) ?: "Choose root folder to auto-link all PSP/ folders",
            badge = "ms0:",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.MEMORY_STICK,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_psp",
            title = "Select PSP Folder (ms0:/PSP)",
            subtitle = state.effectiveFolderLabel(PspFolderSlot.PSP) ?: "Default: ms0:/PSP",
            badge = "DIR",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.PSP,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_theme",
            title = "Select Theme Directory",
            subtitle = state.effectiveFolderLabel(PspFolderSlot.THEME) ?: "Default: ms0:/PSP/THEME",
            badge = "DIR",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.THEME,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_firmware",
            title = "Select Firmware Directory",
            subtitle = state.effectiveFolderLabel(PspFolderSlot.FIRMWARE) ?: "Default: ms0:/PSP/SYSTEM/FIRMWARE",
            badge = "DIR",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.FIRMWARE,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_system",
            title = "Select System Config Directory",
            subtitle = state.effectiveFolderLabel(PspFolderSlot.SYSTEM) ?: "Default: ms0:/PSP/SYSTEM",
            badge = "DIR",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.SYSTEM,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_seplugins",
            title = "Select Plugins Directory (seplugins)",
            subtitle = state.effectiveFolderLabel(PspFolderSlot.SEPLUGINS) ?: "Default: ms0:/seplugins",
            badge = "PRX",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.SEPLUGINS,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "set_auto_scan",
            title = "Auto-Scan All Folders",
            subtitle = if (state.autoScanEnabled) "On • Syncs automatically on resume & every 20s" else "Off • Tap Sync All to refresh manually",
            badge = if (state.autoScanEnabled) "ON" else "OFF",
            actionType = XmbActionType.TOGGLE_AUTO_SCAN,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "set_sync_now",
            title = "Sync All Folders Now",
            subtitle = state.lastSyncLabel,
            badge = "SYNC",
            actionType = XmbActionType.SYNC_ALL_FOLDERS,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "set_export_psp",
            title = "Mirror PSP/ Tree to Storage",
            subtitle = "Export full handheld PSP folder structure to chosen directory",
            badge = "COPY",
            actionType = XmbActionType.EXPORT_PSP_FOLDER,
          ),
        )
      }
      XmbCategory.PHOTO -> buildList {
        val photoLabel = state.effectiveFolderLabel(PspFolderSlot.PHOTO)
        add(
          XmbItem.ActionItem(
            id = "photo_folder",
            title = "Memory Stick™",
            subtitle = "${photoLabel ?: "ms0:/PSP/PHOTO"} • ${state.photos.size} image(s)",
            badge = "PHOTO",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_photo",
            title = "Select Photo Directory",
            subtitle = photoLabel ?: "Default: ms0:/PSP/PHOTO",
            badge = "DIR",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.PHOTO,
          ),
        )
        state.photos.forEach { add(XmbItem.MediaItem(it, XmbMediaKind.PHOTO)) }
      }
      XmbCategory.MUSIC -> buildList {
        val musicLabel = state.effectiveFolderLabel(PspFolderSlot.MUSIC)
        add(
          XmbItem.ActionItem(
            id = "music_folder",
            title = "Memory Stick™",
            subtitle = "${musicLabel ?: "ms0:/PSP/MUSIC"} • ${state.music.size} track(s)",
            badge = "MUSIC",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_music",
            title = "Select Music Directory",
            subtitle = musicLabel ?: "Default: ms0:/PSP/MUSIC",
            badge = "DIR",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.MUSIC,
          ),
        )
        state.music.forEach { add(XmbItem.MediaItem(it, XmbMediaKind.MUSIC)) }
      }
      XmbCategory.VIDEO -> buildList {
        val videoLabel = state.effectiveFolderLabel(PspFolderSlot.VIDEO)
        add(
          XmbItem.ActionItem(
            id = "video_folder",
            title = "Memory Stick™",
            subtitle = "${videoLabel ?: "ms0:/PSP/VIDEO"} • ${state.videos.size} video(s)",
            badge = "VIDEO",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_video",
            title = "Select Video Directory",
            subtitle = videoLabel ?: "Default: ms0:/PSP/VIDEO",
            badge = "DIR",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.VIDEO,
          ),
        )
        state.videos.forEach { add(XmbItem.MediaItem(it, XmbMediaKind.VIDEO)) }
      }
      XmbCategory.GAME -> buildList {
        val gameLabel = state.effectiveFolderLabel(PspFolderSlot.GAME)
        val saveLabel = state.effectiveFolderLabel(PspFolderSlot.SAVEDATA)
        add(
          XmbItem.ActionItem(
            id = "game_folder",
            title = "Memory Stick™",
            subtitle = "${gameLabel ?: "ms0:/PSP/GAME"} • ${state.games.size} game(s) • Auto-Scan ${if (state.autoScanEnabled) "ON" else "OFF"}",
            badge = "ms0:",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_game",
            title = "Select Game Directory",
            subtitle = "${gameLabel ?: "Default: ms0:/PSP/GAME"} • PSP, PS1 & PS1-to-PSP",
            badge = "DIR",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.GAME,
          ),
        )
        state.games.forEach { add(XmbItem.GameItem(it)) }
        add(
          XmbItem.ActionItem(
            id = "game_savedata_hdr",
            title = "Saved Data Utility (Memory Stick™)",
            subtitle = "${saveLabel ?: "ms0:/PSP/SAVEDATA"} • ${state.saves.size} save file(s)",
            badge = "${state.saves.size}",
            actionType = XmbActionType.SAVED_DATA_UTILITY_HEADER,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_savedata",
            title = "Select Saved Data Directory",
            subtitle = saveLabel?.let { "All saves stored in: $it" } ?: "Default: ms0:/PSP/SAVEDATA (real PSP save folder)",
            badge = "SAVE",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.SAVEDATA,
          ),
        )
        state.saves.forEach { add(XmbItem.SaveItem(it)) }
      }
      XmbCategory.NETWORK -> buildList {
        val commonLabel = state.effectiveFolderLabel(PspFolderSlot.COMMON)
        add(
          XmbItem.ActionItem(
            id = "net_sys_update",
            title = "System Update via Internet",
            subtitle = "Official firmware download from playstation.org",
            badge = "HTTP",
            actionType = XmbActionType.SYSTEM_UPDATE,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "net_online_manual",
            title = "Online Instruction Manuals",
            subtitle = "Official PlayStation(R)Portable documentation",
            badge = "WWW",
            actionType = XmbActionType.INSTALL_XMB_PACKAGE,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "net_common_folder",
            title = "Common / Downloads Folder",
            subtitle = "${commonLabel ?: "ms0:/PSP/COMMON"} • ${state.commonFiles.size} file(s)",
            badge = "DIR",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "select_dir_common",
            title = "Select Common / Downloads Directory",
            subtitle = commonLabel ?: "Default: ms0:/PSP/COMMON",
            badge = "DIR",
            actionType = XmbActionType.SELECT_FOLDER_DIR,
            folderSlot = PspFolderSlot.COMMON,
          ),
        )
        add(
          XmbItem.ActionItem(
            id = "net_ms_browser",
            title = "Memory Stick™ Browser",
            subtitle = state.effectiveFolderLabel(PspFolderSlot.MEMORY_STICK) ?: "Inspect ms0:/ directory tree and link any folder",
            badge = "ms0:",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
      }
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
    onRequestSelectFolderDir: (PspFolderSlot) -> Unit = {},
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
      onRequestSelectFolderDir = onRequestSelectFolderDir,
    )
  }

  fun activateItem(
    item: XmbItem,
    onRequestImportGame: () -> Unit,
    onRequestImportPhoto: () -> Unit,
    onRequestImportMusic: () -> Unit,
    onRequestImportVideo: () -> Unit,
    onRequestExportTree: () -> Unit,
    onRequestSelectFolderDir: (PspFolderSlot) -> Unit = {},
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
              "net_common_folder" -> "PSP/COMMON"
              else -> ""
            }
            openExplorer(path)
          }
          XmbActionType.FOLDER_DIRECTORIES -> openFolderDirectories()
          XmbActionType.SELECT_FOLDER_DIR -> {
            val slot = item.folderSlot
            if (slot != null) onRequestSelectFolderDir(slot) else openFolderDirectories()
          }
          XmbActionType.SYNC_ALL_FOLDERS -> syncAllFoldersNow()
          XmbActionType.TOGGLE_AUTO_SCAN -> toggleAutoScan()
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
      emulator.loadAndStart(
        game = game,
        scope = viewModelScope,
        soundEnabled = _uiState.value.soundEnabled,
        msRootOverride = memoryStick.rootDir,
      )
    }
  }

  fun exitGameToXmb() {
    soundEngine.playBack()
    emulator.stop()
    _uiState.value = _uiState.value.copy(
      activeGame = null,
      isEmulatorPaused = false,
    )
    viewModelScope.launch {
      // Sync any in-game saves written to ms0:/PSP/SAVEDATA/ into the selected external SAVEDATA folder (or Memory Stick root)
      resolveSlotTreeSource(PspFolderSlot.SAVEDATA, _uiState.value.customFolderDirs, _uiState.value.customFolderLabels)?.let { src ->
        memoryStick.syncAllSavesToTree(src.uri, src.subPath)
      }
      refreshMemoryStick()
    }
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
      val saveSrc = resolveSlotTreeSource(PspFolderSlot.SAVEDATA, _uiState.value.customFolderDirs, _uiState.value.customFolderLabels)
      val savedEntry = memoryStick.saveStateSnapshot(
        game = game,
        stateBytes = stateBytes,
        screenshotPng = shotPng,
        customSaveTreeUri = saveSrc?.uri,
        customSaveLabel = saveSrc?.label,
        subPath = saveSrc?.subPath,
      )
      refreshMemoryStick()
      showToast("Saved to ${savedEntry.displayLocation}")
    }
  }

  fun loadCurrentGameState() {
    val game = _uiState.value.activeGame ?: return
    viewModelScope.launch {
      val saveSrc = resolveSlotTreeSource(PspFolderSlot.SAVEDATA, _uiState.value.customFolderDirs, _uiState.value.customFolderLabels)
      val saveLabel = saveSrc?.label ?: "ms0:/PSP/SAVEDATA"
      val bytes = memoryStick.loadStateSnapshot(
        discId = game.discId,
        customSaveTreeUri = saveSrc?.uri,
        subPath = saveSrc?.subPath,
      )
      if (bytes != null && emulator.restoreStateBytes(bytes)) {
        showToast("Loaded state from $saveLabel/${game.discId}_STATE0")
      } else {
        showToast("No saved state found for ${game.discId}")
      }
    }
  }

  fun captureScreenshotToPhotoFolder() {
    val game = _uiState.value.activeGame ?: return
    viewModelScope.launch {
      val png = emulator.captureScreenshotPng() ?: return@launch
      val fileName = "${game.discId}_${System.currentTimeMillis() % 100000}.png"
      val outFile = File(memoryStick.photoDir, fileName)
      outFile.writeBytes(png)
      val photoSrc = resolveSlotTreeSource(PspFolderSlot.PHOTO, _uiState.value.customFolderDirs, _uiState.value.customFolderLabels)
      val synced = if (photoSrc != null) memoryStick.writeScreenshotToTree(photoSrc.uri, fileName, png, photoSrc.subPath) else false
      refreshMemoryStick()
      val loc = if (synced) "${photoSrc?.label ?: "PHOTO"}/$fileName" else "ms0:/PSP/PHOTO/$fileName"
      showToast("Screenshot saved to $loc")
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
      val gameSrc = resolveSlotTreeSource(PspFolderSlot.GAME, _uiState.value.customFolderDirs, _uiState.value.customFolderLabels)
      val res = memoryStick.importGameFromUri(
        uri,
        customGameTreeUri = gameSrc?.uri,
        customGameLabel = gameSrc?.label,
        subPath = gameSrc?.subPath,
      )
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
      val saveSrc = resolveSlotTreeSource(PspFolderSlot.SAVEDATA, _uiState.value.customFolderDirs, _uiState.value.customFolderLabels)
      val saveLabel = saveSrc?.label ?: "ms0:/PSP/SAVEDATA"
      memoryStick.deleteSave(folderName, customSaveTreeUri = saveSrc?.uri, subPath = saveSrc?.subPath)
      _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.None)
      refreshMemoryStick()
      showToast("Deleted $saveLabel/$folderName")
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
        if (media.contentUri != null) {
          setDataSource(getApplication<Application>(), Uri.parse(media.contentUri))
        } else {
          setDataSource(media.filePath)
        }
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

  fun openFolderDirectories() {
    soundEngine.playConfirm()
    _uiState.value = _uiState.value.copy(activeOverlay = ActiveOverlay.FolderDirectories)
  }

  fun handleFolderDirectorySelected(slot: PspFolderSlot, treeUri: Uri) {
    viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isBusy = true)
      val label = memoryStick.formatTreeUriLabel(treeUri)
      val updatedDirs = _uiState.value.customFolderDirs + (slot to treeUri.toString())
      val updatedLabels = _uiState.value.customFolderLabels + (slot to label)
      getApplication<Application>().xmbDataStore.edit {
        it[keyFolderUri(slot)] = treeUri.toString()
        it[keyFolderLabel(slot)] = label
      }
      memoryStick.writeFolderDirsManifest(updatedDirs, updatedLabels)

      var extra = ""
      when (slot) {
        PspFolderSlot.MEMORY_STICK -> {
          val created = memoryStick.ensureRealPspHierarchyInTree(treeUri, isPspFolderAlready = false).getOrDefault(0)
          val synced = memoryStick.syncAllSavesToTree(treeUri, subPath = "PSP/SAVEDATA").getOrDefault(0)
          extra = " • prepared $created PSP folder(s)" + if (synced > 0) " & synced $synced save(s)" else ""
        }
        PspFolderSlot.PSP -> {
          val created = memoryStick.ensureRealPspHierarchyInTree(treeUri, isPspFolderAlready = true).getOrDefault(0)
          val synced = memoryStick.syncAllSavesToTree(treeUri, subPath = "SAVEDATA").getOrDefault(0)
          extra = " • prepared $created subfolder(s)" + if (synced > 0) " & synced $synced save(s)" else ""
        }
        PspFolderSlot.SAVEDATA -> {
          val synced = memoryStick.syncAllSavesToTree(treeUri, subPath = null).getOrDefault(0)
          if (synced > 0) extra = " • synced $synced existing save(s)"
        }
        else -> Unit
      }

      _uiState.value = _uiState.value.copy(
        customFolderDirs = updatedDirs,
        customFolderLabels = updatedLabels,
        isBusy = false,
      )
      refreshMemoryStick()
      soundEngine.playConfirm()
      showToast("${slot.label} linked to $label$extra")
    }
  }

  fun clearFolderDirectory(slot: PspFolderSlot) {
    viewModelScope.launch {
      val updatedDirs = _uiState.value.customFolderDirs - slot
      val updatedLabels = _uiState.value.customFolderLabels - slot
      getApplication<Application>().xmbDataStore.edit {
        it.remove(keyFolderUri(slot))
        it.remove(keyFolderLabel(slot))
      }
      memoryStick.clearMountForSlot(slot)
      memoryStick.writeFolderDirsManifest(updatedDirs, updatedLabels)
      _uiState.value = _uiState.value.copy(
        customFolderDirs = updatedDirs,
        customFolderLabels = updatedLabels,
      )
      refreshMemoryStick()
      soundEngine.playBack()
      showToast("Reset ${slot.defaultMsPath} to default ms0:/${slot.defaultMsPath}")
    }
  }

  fun clearToast() {
    _uiState.value = _uiState.value.copy(statusToast = null)
  }

  private fun showToast(message: String) {
    _uiState.value = _uiState.value.copy(statusToast = message)
  }

}
