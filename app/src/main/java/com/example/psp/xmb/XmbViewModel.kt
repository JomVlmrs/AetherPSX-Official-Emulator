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
import com.example.psp.fs.PspFolderNode
import com.example.psp.fs.PspGameEntry
import com.example.psp.fs.PspMediaEntry
import com.example.psp.fs.PspMemoryStickManager
import com.example.psp.fs.PspSaveEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
  val xmbFirmwareVersion: String = "6.61 XMB-HLE",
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

      soundEngine.enabled = soundOn
      memoryStick.ensureMemoryStickStructure()

      if (!pkgInstalled) {
        memoryStick.installXmbSystemPackage(palette.displayName)
        getApplication<Application>().xmbDataStore.edit { it[KEY_PKG_INSTALLED] = true }
      }

      _uiState.value = _uiState.value.copy(
        themePalette = palette,
        soundEnabled = soundOn,
        scanlinesEnabled = scanlinesOn,
        xmbPackageInstalled = true,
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
      val nodes = memoryStick.listDirectory(_uiState.value.explorerPath)
      val used = memoryStick.totalMemoryStickBytes()

      _uiState.value = _uiState.value.copy(
        games = games,
        saves = saves,
        photos = photos,
        music = music,
        videos = videos,
        explorerNodes = nodes,
        memoryStickUsedBytes = used,
      )
    }
  }

  fun itemsForCategory(category: XmbCategory): List<XmbItem> {
    val state = _uiState.value
    return when (category) {
      XmbCategory.SETTINGS -> listOf(
        XmbItem.ActionItem(
          id = "set_xmb_pkg",
          title = "XMB System & Theme Installer",
          subtitle = if (state.xmbPackageInstalled) "Installed: ${state.xmbFirmwareVersion}" else "Install XMB Shell & Homebrew Pack",
          badge = "6.61",
          actionType = XmbActionType.INSTALL_XMB_PACKAGE,
        ),
        XmbItem.ActionItem(
          id = "set_theme",
          title = "Theme Settings",
          subtitle = "Wave Color: ${state.themePalette.displayName}",
          badge = "PTF",
          actionType = XmbActionType.THEME_SETTINGS,
        ),
        XmbItem.ActionItem(
          id = "set_ms_explorer",
          title = "Memory Stick™ Folder Browser",
          subtitle = "Browse ms0:/PSP/GAME, SAVEDATA, ISO, SYSTEM",
          badge = "ms0:",
          actionType = XmbActionType.MEMORY_STICK_EXPLORER,
        ),
        XmbItem.ActionItem(
          id = "set_export_psp",
          title = "Sync / Export PSP Folder to Device",
          subtitle = "Write real PSP/ & ISO/ folders to external storage",
          badge = "SYNC",
          actionType = XmbActionType.EXPORT_PSP_FOLDER,
        ),
        XmbItem.ActionItem(
          id = "set_sound",
          title = "Key Tone & Game Audio",
          subtitle = if (state.soundEnabled) "On — XMB clicks & emulator audio active" else "Muted",
          actionType = XmbActionType.SOUND_SETTINGS,
        ),
        XmbItem.ActionItem(
          id = "set_scanlines",
          title = "LCD Scanline Filter",
          subtitle = if (state.scanlinesEnabled) "PSP-1000 LCD grid overlay enabled" else "Crisp native pixels",
          actionType = XmbActionType.DISPLAY_SCANLINES,
        ),
      )
      XmbCategory.PHOTO -> buildList {
        add(
          XmbItem.ActionItem(
            id = "photo_folder",
            title = "ms0:/PSP/PHOTO Folder",
            subtitle = "Manual picture & wallpaper directory",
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
            title = "ms0:/PSP/MUSIC Folder",
            subtitle = "Manual audio track directory",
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
            title = "ms0:/PSP/VIDEO Folder",
            subtitle = "Manual video clip directory",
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
            title = "ms0:/ISO & ms0:/PSP/GAME Folders",
            subtitle = "Drop ISO, CSO, PBP, & homebrew here manually",
            badge = "ISO",
            actionType = XmbActionType.MEMORY_STICK_EXPLORER,
          ),
        )
        state.games.forEach { add(XmbItem.GameItem(it)) }
        if (state.saves.isNotEmpty()) {
          add(
            XmbItem.ActionItem(
              id = "game_savedata_hdr",
              title = "Saved Data Utility (Memory Stick™)",
              subtitle = "${state.saves.size} save folder(s) in ms0:/PSP/SAVEDATA",
              badge = "${state.saves.size}",
              actionType = XmbActionType.SAVED_DATA_UTILITY_HEADER,
            ),
          )
          state.saves.forEach { add(XmbItem.SaveItem(it)) }
        }
      }
      XmbCategory.NETWORK -> listOf(
        XmbItem.ActionItem(
          id = "net_pkg_dl",
          title = "XMB Shell & Homebrew Pack",
          subtitle = "Download / Reinstall built-in XMB wave engine & MIPS demos",
          badge = "VSH",
          actionType = XmbActionType.INSTALL_XMB_PACKAGE,
        ),
        XmbItem.ActionItem(
          id = "net_ms_sync",
          title = "PSP Memory Stick Folder Structure",
          subtitle = "Inspect & sync ms0:/PSP/ directories",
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

  fun clearToast() {
    _uiState.value = _uiState.value.copy(statusToast = null)
  }

  private fun showToast(message: String) {
    _uiState.value = _uiState.value.copy(statusToast = message)
  }

}
