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
    override val id: String = "media_${media.filePath}"
    override val title: String = media.name
    override val subtitle: String = "${media.relativePath} • ${(media.sizeBytes / 1024).coerceAtLeast(1)} KB"
  }
}

enum class XmbMediaKind { PHOTO, MUSIC, VIDEO }

enum class XmbActionType {
  INSTALL_XMB_PACKAGE,
  THEME_SETTINGS,
  SOUND_SETTINGS,
  DISPLAY_SCANLINES,
  MEMORY_STICK_EXPLORER,
  EXPORT_PSP_FOLDER,
  IMPORT_GAME_ROM,
  IMPORT_PHOTO,
  IMPORT_MUSIC,
  IMPORT_VIDEO,
  SAVED_DATA_UTILITY_HEADER,
  OPEN_GAME_COMPAT_INFO,
}

sealed interface ActiveOverlay {
  data object None : ActiveOverlay
  data object MemoryStickExplorer : ActiveOverlay
  data object XmbPackageInstaller : ActiveOverlay
  data object ThemePicker : ActiveOverlay
  data class PhotoPreview(val media: PspMediaEntry) : ActiveOverlay
  data class VideoPreview(val media: PspMediaEntry) : ActiveOverlay
  data class GameInspector(val game: PspGameEntry) : ActiveOverlay
  data class SaveOptions(val save: PspSaveEntry) : ActiveOverlay
}
