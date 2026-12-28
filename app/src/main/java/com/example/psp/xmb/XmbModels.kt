package com.example.psp.xmb

import com.example.psp.fs.PspGameEntry
import com.example.psp.fs.PspMediaEntry
import com.example.psp.fs.PspSaveEntry

enum class XmbCategory(val title: String, val subtitle: String) {
  SETTINGS("Settings", "System, Theme & Memory Stick"),
  PHOTO("Photo", "ms0:/PSP/PHOTO"),
  MUSIC("Music", "ms0:/PSP/MUSIC"),
  VIDEO("Video", "ms0:/PSP/VIDEO"),
  GAME("Game", "Memory Stick™ & Saved Data"),
  NETWORK("Network", "XMB Package & Docs"),
}

enum class PspFolderSlot(
  val defaultMsPath: String,
  val label: String,
  val category: XmbCategory,
  val description: String,
) {
  MEMORY_STICK("", "Memory Stick™ Root (ms0:/)", XmbCategory.SETTINGS, "Root PSP Memory Stick directory (auto-links all subfolders)"),
  PSP("PSP", "PSP System Root", XmbCategory.SETTINGS, "Top-level ms0:/PSP folder containing GAME, SAVEDATA & media"),
  GAME("PSP/GAME", "Game Folder (All Games)", XmbCategory.GAME, "Flat PSP games (.ISO/.CSO/.PBP/.ELF); subfolders for PS1 & PS1-to-PSP"),
  SAVEDATA("PSP/SAVEDATA", "Saved Data Folder", XmbCategory.GAME, "All PSP save files (PARAM.SFO, ICON0.PNG, STATE0.BIN)"),
  PHOTO("PSP/PHOTO", "Photo", XmbCategory.PHOTO, "JPG, PNG, WEBP, BMP & GIF images"),
  MUSIC("PSP/MUSIC", "Music", XmbCategory.MUSIC, "MP3, WAV, OGG, FLAC & M4A audio"),
  VIDEO("PSP/VIDEO", "Video", XmbCategory.VIDEO, "MP4, MKV, WEBM & 3GP videos"),
  COMMON("PSP/COMMON", "Common / Downloads", XmbCategory.NETWORK, "Web browser downloads & shared PSP files"),
  THEME("PSP/THEME", "Themes & Icon Packs", XmbCategory.SETTINGS, "PTF themes & XMB icon pack ZIPs"),
  SYSTEM("PSP/SYSTEM", "System Configuration", XmbCategory.SETTINGS, "XMB_SHELL.CFG, FOLDER_DIRS.CFG & system settings"),
  FIRMWARE("PSP/SYSTEM/FIRMWARE", "Firmware (OFW / CFW)", XmbCategory.SETTINGS, "Official & Custom firmware EBOOTs"),
  SEPLUGINS("seplugins", "Plugins (seplugins)", XmbCategory.SETTINGS, "CFW .PRX plugins, vsh.txt, game.txt & pops.txt");

  companion object {
    fun fromRelativePath(relPath: String): PspFolderSlot? {
      val normalized = relPath.trim('/').uppercase()
      return entries.firstOrNull { it.defaultMsPath.uppercase() == normalized }
    }
  }
}

sealed interface XmbItem {
  val id: String
  val title: String
  val subtitle: String

  data class ActionItem(
    override val id: String,
    override val title: String,
    override val subtitle: String,
    val badge: String? = null,
    val actionType: XmbActionType,
    val folderSlot: PspFolderSlot? = null,
  ) : XmbItem

  data class GameItem(
    val game: PspGameEntry,
  ) : XmbItem {
    override val id: String = "game_${game.filePath}"
    override val title: String = game.title
    override val subtitle: String = "${game.format.name} • ${game.discId} • v${game.version}"
  }

  data class SaveItem(
    val save: PspSaveEntry,
  ) : XmbItem {
    override val id: String = "save_${save.folderName}"
    override val title: String = save.title
    override val subtitle: String = "${save.detail} (${save.totalBytes / 1024} KB)"
  }

  data class MediaItem(
    val media: PspMediaEntry,
    val mediaKind: XmbMediaKind,
  ) : XmbItem {
    override val id: String = "media_${media.contentUri ?: media.filePath}"
    override val title: String = media.name
    override val subtitle: String = "${media.relativePath} • ${(media.sizeBytes / 1024).coerceAtLeast(1)} KB"
  }
}

enum class XmbMediaKind { PHOTO, MUSIC, VIDEO }

enum class XmbActionType {
  SYSTEM_UPDATE,
  SYSTEM_INFORMATION,
  FIRMWARE_MANAGER,
  CFW_VSH_MENU,
  INSTALL_XMB_PACKAGE,
  THEME_SETTINGS,
  SOUND_SETTINGS,
  DISPLAY_SCANLINES,
  MEMORY_STICK_EXPLORER,
  FOLDER_DIRECTORIES,
  SELECT_FOLDER_DIR,
  SYNC_ALL_FOLDERS,
  TOGGLE_AUTO_SCAN,
  EXPORT_PSP_FOLDER,
  IMPORT_GAME_ROM,
  IMPORT_PHOTO,
  IMPORT_MUSIC,
  IMPORT_VIDEO,
  SAVED_DATA_UTILITY_HEADER,
  OPEN_GAME_COMPAT_INFO,
}

enum class FirmwareType(
  val id: String,
  val displayName: String,
  val isCustom: Boolean,
  val defaultTitle: String,
  val folderName: String,
  val description: String,
) {
  OFW_661(
    id = "ofw_661",
    displayName = "Version 6.61 (Official Sony)",
    isCustom = false,
    defaultTitle = "PSP™ Update ver 6.61",
    folderName = "UPDATE",
    description = "Official Sony PlayStation®Portable System Software v6.61",
  ),
  CFW_661_PRO_C2(
    id = "cfw_pro_c2",
    displayName = "Version 6.61 PRO-C2",
    isCustom = true,
    defaultTitle = "6.61 PRO-C Updater",
    folderName = "PROUPDATE",
    description = "Team PRO Custom Firmware • VSH Menu • Inferno ISO Driver • PS1 Popcorn Engine",
  ),
  CFW_661_LME(
    id = "cfw_lme",
    displayName = "Version 6.61 LME-2.3",
    isCustom = true,
    defaultTitle = "6.61 LME Installer",
    folderName = "LMEUPDATE",
    description = "Light Minimum Edition 2.3 by neur0n & rahWr • MIPS Kernel HLE • Homebrew Flasher",
  ),
  CFW_ARK4(
    id = "cfw_ark4",
    displayName = "Version 6.61 ARK-4",
    isCustom = true,
    defaultTitle = "ARK-4 CFW Loader",
    folderName = "ARK4",
    description = "Modern Universal Custom Firmware by Acid_Snake • Enhanced Memory & Plugins",
  ),
  CUSTOM_IMPORTED(
    id = "custom_imported",
    displayName = "Custom Imported Firmware",
    isCustom = true,
    defaultTitle = "Custom Firmware",
    folderName = "CUSTOM_FW",
    description = "User-imported custom firmware EBOOT / archive package",
  ),
}

sealed interface ActiveOverlay {
  data object None : ActiveOverlay
  data object SystemUpdateDialog : ActiveOverlay
  data object SystemInformation : ActiveOverlay
  data object FirmwareManager : ActiveOverlay
  data object CfwVshMenu : ActiveOverlay
  data object MemoryStickExplorer : ActiveOverlay
  data object FolderDirectories : ActiveOverlay
  data object XmbPackageInstaller : ActiveOverlay
  data object ThemePicker : ActiveOverlay
  data class PhotoPreview(val media: PspMediaEntry) : ActiveOverlay
  data class VideoPreview(val media: PspMediaEntry) : ActiveOverlay
  data class GameInspector(val game: PspGameEntry) : ActiveOverlay
  data class SaveOptions(val save: PspSaveEntry) : ActiveOverlay
}
