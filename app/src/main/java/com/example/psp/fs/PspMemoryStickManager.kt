package com.example.psp.fs

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import com.example.psp.xmb.FirmwareType

enum class PspGameFormat {
  PBP,
  ISO,
  CSO,
  ELF,
  PS1_PBP,
  PS1_BIN,
  PSX_EXE,
}

data class PspGameEntry(
  val id: String,
  val title: String,
  val discId: String,
  val version: String,
  val systemVersion: String,
  val format: PspGameFormat,
  val filePath: String,
  val relativePath: String,
  val sizeBytes: Long,
  val iconPng: ByteArray? = null,
  val pic1Png: ByteArray? = null,
  val isEncryptedPrx: Boolean = false,
  val isoEntries: List<String> = emptyList(),
  val contentUri: String? = null,
)

data class PspSaveEntry(
  val folderName: String,
  val title: String,
  val detail: String,
  val folderPath: String,
  val totalBytes: Long,
  val lastModified: Long,
  val hasStateSnapshot: Boolean,
  val iconPng: ByteArray? = null,
  val isExternalSynced: Boolean = false,
  val displayLocation: String = "ms0:/PSP/SAVEDATA/$folderName",
)

data class PspMediaEntry(
  val name: String,
  val filePath: String,
  val relativePath: String,
  val sizeBytes: Long,
  val lastModified: Long,
  val contentUri: String? = null,
)

data class PspFolderNode(
  val name: String,
  val relativePath: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val childrenCount: Int = 0,
)

data class XmbSnapshotConfig(
  val firmwareId: String,
  val firmwareDisplayName: String,
  val isCustom: Boolean,
  val themePaletteId: String,
  val themePaletteName: String,
  val soundEnabled: Boolean,
  val scanlinesEnabled: Boolean,
  val cpuClockXmb: String,
  val cpuClockGame: String,
  val umdIsoMode: String,
  val usbDevice: String,
)

data class ImportedFirmwareRecord(
  val id: String,
  val title: String,
  val version: String,
  val isCustom: Boolean,
  val folderName: String,
  val filePath: String,
  val relativePath: String,
  val sizeBytes: Long,
  val hasEmbeddedXmb: Boolean,
  val xmbThemeName: String?,
  val iconPng: ByteArray? = null,
  val pic1Png: ByteArray? = null,
)

data class CustomIconPack(
  val packName: String,
  val icons: Map<com.example.psp.xmb.XmbCategory, ByteArray>,
  val wallpaperBytes: ByteArray? = null,
  val totalExtractedImages: Int = 0,
  val hasTopmenuRco: Boolean = false,
)

class PspMemoryStickManager(private val context: Context) {

  val rootDir: File by lazy { File(context.filesDir, "MemoryStick") }
  val pspDir: File by lazy { File(rootDir, "PSP") }
  val gameDir: File by lazy { File(pspDir, "GAME") }
  val savedataDir: File by lazy { File(pspDir, "SAVEDATA") }
  val commonDir: File by lazy { File(pspDir, "COMMON") }
  val systemDir: File by lazy { File(pspDir, "SYSTEM") }
  val firmwareDir: File by lazy { File(systemDir, "FIRMWARE") }
  val themeDir: File by lazy { File(pspDir, "THEME") }
  val iconPackDir: File by lazy { File(themeDir, "ICONS") }
  val photoDir: File by lazy { File(pspDir, "PHOTO") }
  val musicDir: File by lazy { File(pspDir, "MUSIC") }
  val videoDir: File by lazy { File(pspDir, "VIDEO") }
  val isoDir: File by lazy { File(rootDir, "ISO") }
  val sepluginsDir: File by lazy { File(rootDir, "seplugins") }
  val mountsDir: File by lazy { File(rootDir, "MOUNTS") }

  companion object {
    val STANDARD_PSP_FOLDERS = listOf(
      "PSP",
      "PSP/GAME",
      "PSP/GAME/UPDATE",
      "PSP/SAVEDATA",
      "PSP/COMMON",
      "PSP/SYSTEM",
      "PSP/SYSTEM/FIRMWARE",
      "PSP/THEME",
      "PSP/THEME/ICONS",
      "PSP/PHOTO",
      "PSP/MUSIC",
      "PSP/VIDEO",
      "ISO",
      "seplugins",
    )

    val FIRMWARE_FOLDER_NAMES = setOf(
      "UPDATE",
      "PROUPDATE",
      "FASTRECOVERY",
      "LMEUPDATE",
      "ARK4",
      "CUSTOM_FW",
    )

    fun isFirmwareFolderName(name: String): Boolean =
      FIRMWARE_FOLDER_NAMES.contains(name.uppercase())

    fun isPs1EntryFormat(format: PspGameFormat): Boolean =
      format == PspGameFormat.PS1_BIN ||
        format == PspGameFormat.PS1_PBP ||
        format == PspGameFormat.PSX_EXE
  }

  fun ensureMemoryStickStructure() {
    STANDARD_PSP_FOLDERS.forEach { rel ->
      val dir = File(rootDir, rel)
      if (!dir.exists()) dir.mkdirs()
    }
    val memstickInd = File(rootDir, "MEMSTICK.IND")
    if (!memstickInd.exists()) {
      memstickInd.writeBytes(byteArrayOf(0x01, 0x00, 0x50, 0x53, 0x50, 0x4D, 0x53, 0x00))
    }
    val mstkProInd = File(rootDir, "MSTK_PRO.IND")
    if (!mstkProInd.exists()) {
      mstkProInd.writeBytes(byteArrayOf(0x02, 0x00, 0x50, 0x52, 0x4F, 0x44, 0x55, 0x4F))
    }
    val xmbCfg = File(systemDir, "XMB_SHELL.CFG")
    if (!xmbCfg.exists()) {
      xmbCfg.writeText(
        """
        # AetherPSX Official Firmware 6.61 XMB Configuration
        FIRMWARE_VERSION=6.61
        SOURCE_EBOOT_URL=http://du01.psp.update.playstation.org/update/psp/image/us/2014_1212_6be8878f475ac5b1a499b95ab2f7d301/EBOOT.PBP
        WAVE_SHADER=SILK_RIBBON_V2
        CPU_CLOCK=333/166
        MEMSTICK_ROOT=ms0:/
        """.trimIndent(),
      )
    }
    val vshFile = File(sepluginsDir, "vsh.txt")
    if (!vshFile.exists()) {
      vshFile.writeText("# ms0:/seplugins/vsh.txt - XMB plugins registry\n")
    }
    val gamePluginsFile = File(sepluginsDir, "game.txt")
    if (!gamePluginsFile.exists()) {
      gamePluginsFile.writeText("# ms0:/seplugins/game.txt - PSP game plugins registry\n")
    }
    val popsPluginsFile = File(sepluginsDir, "pops.txt")
    if (!popsPluginsFile.exists()) {
      popsPluginsFile.writeText("# ms0:/seplugins/pops.txt - PS1/POPS plugins registry\n")
    }
  }

  suspend fun installXmbSystemPackage(themeColorName: String): Boolean = withContext(Dispatchers.IO) {
    ensureMemoryStickStructure()
    val pkgInfo = File(systemDir, "XMB_PACKAGE.INF")
    pkgInfo.writeText(
      """
      PACKAGE=XMB_POCKET_CORE_661
      FONT=PLUS_JAKARTA_SANS_LOCAL
      WAVE_ENGINE=SILK_WAVE_COMPOSITOR
      ACTIVE_THEME=$themeColorName
      STATUS=INSTALLED
      """.trimIndent(),
    )
    val defaultTheme = File(themeDir, "Classic_XMB_Wave.ptf.cfg")
    if (!defaultTheme.exists()) {
      defaultTheme.writeText("THEME_NAME=Original PSP Silk Wave\nVERSION=6.61\n")
    }
    val oceanTheme = File(themeDir, "Ocean_Midnight.ptf.cfg")
    if (!oceanTheme.exists()) {
      oceanTheme.writeText("THEME_NAME=Ocean Midnight\nACCENT=#4FD1FF\n")
    }
    true
  }

  private fun isPs1PbpFile(file: File): Boolean {
    val parsed = PbpParser.parse(file, includeDataPsp = false)?.first ?: return false
    val sfo = parsed.paramSfo?.let { SfoParser.parse(it) }
    return sfo?.category.equals("ME", ignoreCase = true) ||
      PsxDiscReader.isPs1DataPsar(file, parsed.dataPsarOffset)
  }

  private fun migrateFlatPspGamesInGameDir() {
    gameDir.listFiles()?.filter { it.isDirectory }?.forEach { subDir ->
      if (isFirmwareFolderName(subDir.name)) return@forEach
      val children = subDir.listFiles()?.filter { it.isFile } ?: return@forEach
      if (children.isEmpty()) {
        subDir.delete()
        return@forEach
      }
      // Leave PS1 game folders (.bin/.img/.cue/.exe) and PS1-to-PSP conversion folders untouched
      val hasPs1Asset = children.any { file ->
        val lower = file.name.lowercase()
        lower.endsWith(".bin") ||
          lower.endsWith(".img") ||
          lower.endsWith(".cue") ||
          lower.endsWith(".exe") ||
          (lower.endsWith(".pbp") && isPs1PbpFile(file))
      }
      if (hasPs1Asset) return@forEach

      // Move any native PSP game file flat into ms0:/PSP/GAME/ and remove the empty subfolder
      val pspFiles = children.filter { file ->
        val lower = file.name.lowercase()
        lower.endsWith(".pbp") || lower.endsWith(".elf") || lower.endsWith(".iso") || lower.endsWith(".cso")
      }
      if (pspFiles.isNotEmpty() && pspFiles.size == children.size) {
        var movedAll = true
        for (src in pspFiles) {
          val ext = src.extension.ifBlank { "pbp" }.uppercase()
          val baseName = if (src.name.equals("EBOOT.PBP", true)) {
            "${subDir.name}.$ext"
          } else {
            src.name
          }
          var dest = File(gameDir, baseName)
          var counter = 1
          while (dest.exists() && dest.absolutePath != src.absolutePath) {
            dest = File(gameDir, "${baseName.substringBeforeLast('.')}_$counter.$ext")
            counter++
          }
          if (!src.renameTo(dest)) {
            movedAll = try {
              src.copyTo(dest, overwrite = true)
              src.delete()
            } catch (_: Exception) {
              false
            }
          }
        }
        if (movedAll && subDir.listFiles().isNullOrEmpty()) {
          subDir.delete()
        }
      }
    }
  }

  private fun inspectLocalGameFile(file: File, relPath: String, id: String): PspGameEntry? {
    val lower = file.name.lowercase()
    return when {
      lower.endsWith(".pbp") -> parsePbpEntry(file, relPath, id)
      lower.endsWith(".iso") || lower.endsWith(".cso") -> {
        val format = if (lower.endsWith(".cso")) PspGameFormat.CSO else PspGameFormat.ISO
        val discInfo = IsoCsoReader.inspectDisc(file)
        val meta = discInfo?.metadata
        if (meta != null || discInfo != null) {
          PspGameEntry(
            id = file.nameWithoutExtension,
            title = meta?.title ?: file.nameWithoutExtension,
            discId = meta?.discId ?: "DISC_IMAGE",
            version = meta?.discVersion ?: "1.00",
            systemVersion = meta?.systemVersion ?: "6.61",
            format = format,
            filePath = file.absolutePath,
            relativePath = relPath,
            sizeBytes = file.length(),
            iconPng = discInfo.icon0Png,
            pic1Png = discInfo.pic1Png,
            isEncryptedPrx = discInfo.isEncryptedPrx,
            isoEntries = discInfo.rootEntries,
          )
        } else {
          val psxInfo = PsxDiscReader.inspectBinOrImg(file)
          PspGameEntry(
            id = file.nameWithoutExtension,
            title = psxInfo.title,
            discId = psxInfo.discId,
            version = "1.00",
            systemVersion = "PS1",
            format = PspGameFormat.PS1_BIN,
            filePath = file.absolutePath,
            relativePath = relPath,
            sizeBytes = file.length(),
            isoEntries = listOfNotNull(psxInfo.bootExePath, psxInfo.systemCnfText),
          )
        }
      }
      lower.endsWith(".bin") || lower.endsWith(".img") || lower.endsWith(".exe") -> {
        val psxInfo = PsxDiscReader.inspectBinOrImg(file)
        PspGameEntry(
          id = file.nameWithoutExtension,
          title = psxInfo.title,
          discId = psxInfo.discId,
          version = "1.00",
          systemVersion = "PS1",
          format = if (psxInfo.isPsxExeDirect) PspGameFormat.PSX_EXE else PspGameFormat.PS1_BIN,
          filePath = file.absolutePath,
          relativePath = relPath,
          sizeBytes = file.length(),
          isoEntries = listOfNotNull(psxInfo.bootExePath, psxInfo.systemCnfText),
        )
      }
      lower.endsWith(".elf") -> PspGameEntry(
        id = id,
        title = file.nameWithoutExtension.replace('_', ' '),
        discId = file.nameWithoutExtension.take(9).uppercase(),
        version = "1.00",
        systemVersion = "6.61",
        format = PspGameFormat.ELF,
        filePath = file.absolutePath,
        relativePath = relPath,
        sizeBytes = file.length(),
      )
      else -> null
    }
  }

  suspend fun scanGames(): List<PspGameEntry> = withContext(Dispatchers.IO) {
    ensureMemoryStickStructure()
    migrateFlatPspGamesInGameDir()
    val results = mutableListOf<PspGameEntry>()

    // 1. Scan ms0:/PSP/GAME/:
    //    - PSP games sit FLAT directly inside ms0:/PSP/GAME/ (no subfolders)
    //    - Subfolders inside ms0:/PSP/GAME/ are strictly for PS1 games, PS1-to-PSP conversions, and firmware updaters
    gameDir.listFiles()?.sortedBy { it.name }?.forEach { entry ->
      if (entry.isDirectory) {
        val isFwFolder = isFirmwareFolderName(entry.name)
        val eboot = File(entry, "EBOOT.PBP")
        if (eboot.exists() && eboot.isFile) {
          parsePbpEntry(eboot, "ms0:/PSP/GAME/${entry.name}/EBOOT.PBP", entry.name)?.let { parsed ->
            if (isFwFolder || isPs1EntryFormat(parsed.format)) {
              results.add(parsed)
            }
          }
        } else {
          entry.listFiles()?.firstOrNull {
            it.isFile && (it.name.endsWith(".pbp", true) || it.name.endsWith(".bin", true) || it.name.endsWith(".img", true) || it.name.endsWith(".exe", true) || (isFwFolder && it.name.endsWith(".elf", true)))
          }?.let { binFile ->
            inspectLocalGameFile(binFile, "ms0:/PSP/GAME/${entry.name}/${binFile.name}", entry.name)?.let { parsed ->
              if (isFwFolder || isPs1EntryFormat(parsed.format)) {
                results.add(parsed)
              }
            }
          }
        }
      } else if (entry.isFile) {
        inspectLocalGameFile(entry, "ms0:/PSP/GAME/${entry.name}", entry.nameWithoutExtension)?.let {
          results.add(it)
        }
      }
    }

    // 2. Scan legacy ms0:/ISO/ flat files (no per-game subfolders)
    isoDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
      if (!file.isFile) return@forEach
      inspectLocalGameFile(file, "ms0:/ISO/${file.name}", file.nameWithoutExtension)?.let {
        results.add(it)
      }
    }

    results
  }

  private fun parsePbpEntry(file: File, relPath: String, folderId: String): PspGameEntry? {
    val parsed = PbpParser.parse(file, includeDataPsp = false)?.first
    val sfo = parsed?.paramSfo?.let { SfoParser.parse(it) }
    val isPs1 = sfo?.category.equals("ME", ignoreCase = true) ||
      (parsed != null && PsxDiscReader.isPs1DataPsar(file, parsed.dataPsarOffset))
    val isUpdate = folderId.equals("UPDATE", true) || sfo?.discId == "MSTKUPDATE"
    val icon = parsed?.icon0Png ?: if (isUpdate) {
      try {
        context.resources.openRawResource(com.example.R.drawable.psp_update_icon0).use { it.readBytes() }
      } catch (_: Exception) { null }
    } else null

    return PspGameEntry(
      id = folderId,
      title = sfo?.title ?: if (isUpdate) "PSP™ Update ver 6.61" else folderId,
      discId = sfo?.discId ?: if (isUpdate) "MSTKUPDATE" else folderId.take(9).uppercase(),
      version = sfo?.discVersion ?: if (isUpdate) "6.61" else "1.00",
      systemVersion = if (isPs1) "PS1" else (sfo?.systemVersion ?: "6.61"),
      format = if (isPs1) PspGameFormat.PS1_PBP else PspGameFormat.PBP,
      filePath = file.absolutePath,
      relativePath = relPath,
      sizeBytes = file.length(),
      iconPng = icon,
      pic1Png = parsed?.pic1Png,
    )
  }

  suspend fun scanSaves(): List<PspSaveEntry> = withContext(Dispatchers.IO) {
    ensureMemoryStickStructure()
    val saves = mutableListOf<PspSaveEntry>()
    savedataDir.listFiles()?.sortedByDescending { it.lastModified() }?.forEach { folder ->
      if (!folder.isDirectory) return@forEach
      val sfoFile = File(folder, "PARAM.SFO")
      val sfo = if (sfoFile.exists()) SfoParser.parse(sfoFile.readBytes()) else null
      val iconFile = File(folder, "ICON0.PNG")
      val stateFile = File(folder, "STATE0.BIN")
      val totalBytes = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
      saves.add(
        PspSaveEntry(
          folderName = folder.name,
          title = sfo?.title ?: folder.name,
          detail = sfo?.savedataDetail?.ifBlank { null } ?: "Memory Stick Saved Data",
          folderPath = folder.absolutePath,
          totalBytes = totalBytes,
          lastModified = folder.lastModified(),
          hasStateSnapshot = stateFile.exists(),
          iconPng = if (iconFile.exists()) iconFile.readBytes() else null,
        ),
      )
    }
    saves
  }

  suspend fun scanMedia(dir: File, prefix: String): List<PspMediaEntry> = withContext(Dispatchers.IO) {
    ensureMemoryStickStructure()
    dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }?.map { f ->
      PspMediaEntry(
        name = f.name,
        filePath = f.absolutePath,
        relativePath = "$prefix/${f.name}",
        sizeBytes = f.length(),
        lastModified = f.lastModified(),
      )
    } ?: emptyList()
  }

  suspend fun listDirectory(relativePath: String): List<PspFolderNode> = withContext(Dispatchers.IO) {
    ensureMemoryStickStructure()
    val cleanRel = relativePath.trim('/').ifEmpty { "" }
    val target = if (cleanRel.isEmpty()) rootDir else File(rootDir, cleanRel)
    if (!target.exists() || !target.isDirectory) return@withContext emptyList()
    target.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })?.map { child ->
      val childRel = if (cleanRel.isEmpty()) child.name else "$cleanRel/${child.name}"
      PspFolderNode(
        name = child.name,
        relativePath = childRel,
        isDirectory = child.isDirectory,
        sizeBytes = if (child.isDirectory) child.walkTopDown().filter { it.isFile }.sumOf { it.length() } else child.length(),
        childrenCount = if (child.isDirectory) (child.listFiles()?.size ?: 0) else 0,
      )
    } ?: emptyList()
  }

  suspend fun importGameFromUri(
    uri: Uri,
    customGameTreeUri: Uri? = null,
    customGameLabel: String? = null,
    subPath: String? = null,
  ): Result<PspGameEntry> = withContext(Dispatchers.IO) {
    runCatching {
      ensureMemoryStickStructure()
      val fileName = resolveFileName(uri) ?: "imported_game.iso"
      val lower = fileName.lowercase()
      val safeBaseName = fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifBlank { "GAME" }
      val targetFile: File
      var remoteSubDir: String? = null
      var remoteFileName = fileName

      // Write to a temp file first so we can inspect PBP/magic headers before deciding flat vs subfolder
      val tempFile = File(context.cacheDir, "import_${System.currentTimeMillis()}.tmp")
      try {
        context.contentResolver.openInputStream(uri)?.use { input ->
          FileOutputStream(tempFile).use { output ->
            input.copyTo(output, bufferSize = 64 * 1024)
          }
        } ?: error("Could not open selected file")

        val magic = ByteArray(8)
        tempFile.inputStream().use { it.read(magic) }
        val isPbp = lower.endsWith(".pbp") ||
          (magic[0] == 0.toByte() && magic[1] == 'P'.code.toByte() && magic[2] == 'B'.code.toByte() && magic[3] == 'P'.code.toByte())
        val isElf = lower.endsWith(".elf") ||
          (magic[0] == 0x7F.toByte() && magic[1] == 'E'.code.toByte() && magic[2] == 'L'.code.toByte() && magic[3] == 'F'.code.toByte())
        val isPsxExe = lower.endsWith(".exe") || String(magic).startsWith("PS-X EXE")
        val isPs1Disc = lower.endsWith(".bin") || lower.endsWith(".img") || lower.endsWith(".cue")

        when {
          isPs1Disc || isPsxExe -> {
            // PS1 games ALWAYS get their own subfolder inside ms0:/PSP/GAME/
            val folderName = safeBaseName
            val subDir = File(gameDir, folderName)
            subDir.mkdirs()
            val finalName = if (isPsxExe && !lower.endsWith(".exe")) "$folderName.exe" else fileName
            targetFile = File(subDir, finalName)
            remoteSubDir = folderName
            remoteFileName = finalName
          }
          isPbp -> {
            val isPs1Conversion = isPs1PbpFile(tempFile)
            if (isPs1Conversion) {
              // PS1-to-PSP conversion games ALWAYS get their own subfolder inside ms0:/PSP/GAME/
              val parsed = PbpParser.parse(tempFile, includeDataPsp = false)?.first
              val sfo = parsed?.paramSfo?.let { SfoParser.parse(it) }
              val folderName = (sfo?.discId?.takeIf { it.isNotBlank() } ?: safeBaseName)
                .replace(Regex("[^A-Za-z0-9_-]"), "_")
                .take(24)
                .ifBlank { "PS1_GAME" }
              val subDir = File(gameDir, folderName)
              subDir.mkdirs()
              targetFile = File(subDir, "EBOOT.PBP")
              remoteSubDir = folderName
              remoteFileName = "EBOOT.PBP"
            } else {
              // Native PSP .PBP games sit FLAT directly inside ms0:/PSP/GAME/ with NO subfolder
              val parsed = PbpParser.parse(tempFile, includeDataPsp = false)?.first
              val sfo = parsed?.paramSfo?.let { SfoParser.parse(it) }
              val flatBase = if (fileName.equals("EBOOT.PBP", true)) {
                (sfo?.discId?.takeIf { it.isNotBlank() }
                  ?: sfo?.title?.replace(Regex("[^A-Za-z0-9_-]"), "_")?.take(24)
                  ?: "PSP_GAME_${System.currentTimeMillis() % 10000}")
              } else {
                safeBaseName
              }
              val flatName = "$flatBase.pbp"
              targetFile = File(gameDir, flatName)
              remoteFileName = flatName
            }
          }
          isElf -> {
            // Native PSP .ELF games sit FLAT directly inside ms0:/PSP/GAME/ with NO subfolder
            val flatName = if (lower.endsWith(".elf")) fileName else "$safeBaseName.elf"
            targetFile = File(gameDir, flatName)
            remoteFileName = flatName
          }
          else -> {
            // PSP .ISO / .CSO games sit FLAT directly inside ms0:/PSP/GAME/ with NO subfolder
            val flatName = when {
              lower.endsWith(".iso") || lower.endsWith(".cso") -> fileName
              else -> "$safeBaseName.iso"
            }
            targetFile = File(gameDir, flatName)
            remoteFileName = flatName
          }
        }

        if (!tempFile.renameTo(targetFile)) {
          tempFile.copyTo(targetFile, overwrite = true)
          tempFile.delete()
        }
      } finally {
        if (tempFile.exists()) tempFile.delete()
      }

      // Also save imported game into the user's selected unified Game folder if configured
      var mirroredRelPath: String? = null
      if (customGameTreeUri != null) {
        val baseDocUri = ensureSubdirUriInTree(customGameTreeUri, subPath)
        if (baseDocUri != null) {
          val destParent = if (remoteSubDir != null) {
            findOrCreateDirInTree(customGameTreeUri, baseDocUri, remoteSubDir) ?: baseDocUri
          } else {
            baseDocUri
          }
          val wrote = writeFileToTree(customGameTreeUri, destParent, targetFile, remoteFileName)
          if (wrote) {
            val baseLabel = customGameLabel ?: formatTreeUriLabel(customGameTreeUri)
            mirroredRelPath = if (remoteSubDir != null) "$baseLabel/$remoteSubDir/$remoteFileName" else "$baseLabel/$remoteFileName"
          }
        }
      }

      val scanned = scanGames()
      val matched = scanned.firstOrNull { it.filePath == targetFile.absolutePath }
      if (matched != null) {
        if (mirroredRelPath != null) matched.copy(relativePath = mirroredRelPath) else matched
      } else {
        PspGameEntry(
          id = targetFile.nameWithoutExtension,
          title = fileName,
          discId = "IMPORTED",
          version = "1.00",
          systemVersion = "6.61",
          format = when {
            targetFile.name.endsWith(".cso", true) -> PspGameFormat.CSO
            targetFile.name.endsWith(".pbp", true) -> PspGameFormat.PBP
            targetFile.name.endsWith(".elf", true) -> PspGameFormat.ELF
            targetFile.name.endsWith(".exe", true) -> PspGameFormat.PSX_EXE
            targetFile.name.endsWith(".bin", true) || targetFile.name.endsWith(".img", true) -> PspGameFormat.PS1_BIN
            else -> PspGameFormat.ISO
          },
          filePath = targetFile.absolutePath,
          relativePath = mirroredRelPath ?: targetFile.relativeTo(rootDir).path,
          sizeBytes = targetFile.length(),
        )
      }
    }
  }

  suspend fun importMediaFromUri(uri: Uri, targetDir: File, fallbackName: String): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
      ensureMemoryStickStructure()
      val fileName = resolveFileName(uri) ?: fallbackName
      val dest = File(targetDir, fileName)
      context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(dest).use { output ->
          input.copyTo(output, bufferSize = 32 * 1024)
        }
      } ?: error("Unable to read selected file")
      dest
    }
  }

  suspend fun saveStateSnapshot(
    game: PspGameEntry,
    stateBytes: ByteArray,
    screenshotPng: ByteArray?,
    customSaveTreeUri: Uri? = null,
    customSaveLabel: String? = null,
    subPath: String? = null,
  ): PspSaveEntry = withContext(Dispatchers.IO) {
    ensureMemoryStickStructure()
    val folderName = "${game.discId}_STATE0".replace(Regex("[^A-Za-z0-9_-]"), "_")
    val saveFolder = File(savedataDir, folderName)
    saveFolder.mkdirs()

    val detail = "Save Snapshot • ${game.discId} (${game.format.name})"
    val sfoBytes = SfoParser.build(
      mapOf(
        "TITLE" to game.title,
        "SAVEDATA_DIRECTORY" to folderName,
        "SAVEDATA_DETAIL" to detail,
        "CATEGORY" to "MS",
      ),
    )
    val dataBinBytes = buildString {
      appendLine("AETHERPSX_PSP_SAVE=1")
      appendLine("DISC_ID=${game.discId}")
      appendLine("TITLE=${game.title}")
      appendLine("FORMAT=${game.format.name}")
      appendLine("STATE_BYTES=${stateBytes.size}")
      appendLine("SAVED_AT_MS=${System.currentTimeMillis()}")
    }.toByteArray()

    File(saveFolder, "PARAM.SFO").writeBytes(sfoBytes)
    File(saveFolder, "STATE0.BIN").writeBytes(stateBytes)
    File(saveFolder, "DATA.BIN").writeBytes(dataBinBytes)
    val iconBytes = screenshotPng ?: game.iconPng
    if (iconBytes != null) {
      File(saveFolder, "ICON0.PNG").writeBytes(iconBytes)
    }

    var syncedToExternal = false
    var displayLoc = "ms0:/PSP/SAVEDATA/$folderName"
    if (customSaveTreeUri != null) {
      syncedToExternal = writeSaveFolderFilesToTree(
        treeUri = customSaveTreeUri,
        folderName = folderName,
        sfoBytes = sfoBytes,
        stateBytes = stateBytes,
        dataBinBytes = dataBinBytes,
        iconBytes = iconBytes,
        subPath = subPath,
      )
      if (syncedToExternal) {
        displayLoc = "${customSaveLabel ?: formatTreeUriLabel(customSaveTreeUri)}/$folderName"
      }
    }

    PspSaveEntry(
      folderName = folderName,
      title = game.title,
      detail = detail,
      folderPath = if (syncedToExternal) displayLoc else saveFolder.absolutePath,
      totalBytes = saveFolder.walkTopDown().filter { it.isFile }.sumOf { it.length() },
      lastModified = System.currentTimeMillis(),
      hasStateSnapshot = true,
      iconPng = iconBytes,
      isExternalSynced = syncedToExternal,
      displayLocation = displayLoc,
    )
  }

  suspend fun loadStateSnapshot(
    discId: String,
    customSaveTreeUri: Uri? = null,
    subPath: String? = null,
  ): ByteArray? = withContext(Dispatchers.IO) {
    val folderName = "${discId}_STATE0".replace(Regex("[^A-Za-z0-9_-]"), "_")
    if (customSaveTreeUri != null) {
      val externalBytes = readSaveStateFromTree(customSaveTreeUri, folderName, subPath)
      if (externalBytes != null) return@withContext externalBytes
    }
    val stateFile = File(File(savedataDir, folderName), "STATE0.BIN")
    if (stateFile.exists()) stateFile.readBytes() else null
  }

  suspend fun deleteSave(
    folderName: String,
    customSaveTreeUri: Uri? = null,
    subPath: String? = null,
  ): Boolean = withContext(Dispatchers.IO) {
    var deletedAny = false
    if (customSaveTreeUri != null) {
      deletedAny = deleteChildInTree(customSaveTreeUri, folderName, subPath) || deletedAny
    }
    val target = File(savedataDir, folderName)
    if (target.exists() && target.parentFile == savedataDir) {
      deletedAny = target.deleteRecursively() || deletedAny
    }
    deletedAny
  }

  suspend fun syncAllSavesToTree(treeUri: Uri, subPath: String? = null): Result<Int> = withContext(Dispatchers.IO) {
    runCatching {
      ensureMemoryStickStructure()
      val baseUri = ensureSubdirUriInTree(treeUri, subPath) ?: return@runCatching 0
      var syncedFolders = 0
      savedataDir.listFiles()?.filter { it.isDirectory }?.forEach { folder ->
        val remoteDir = findOrCreateDirInTree(treeUri, baseUri, folder.name) ?: return@forEach
        var anyFile = false
        folder.listFiles()?.filter { it.isFile }?.forEach { f ->
          if (writeFileToTree(treeUri, remoteDir, f, f.name)) {
            anyFile = true
          }
        }
        if (anyFile) syncedFolders++
      }
      syncedFolders
    }
  }

  suspend fun writeScreenshotToTree(
    treeUri: Uri,
    fileName: String,
    pngBytes: ByteArray,
    subPath: String? = null,
  ): Boolean = withContext(Dispatchers.IO) {
    val baseUri = ensureSubdirUriInTree(treeUri, subPath) ?: return@withContext false
    writeBytesToTree(treeUri, baseUri, fileName, "image/png", pngBytes)
  }

  /**
   * Mirrors the entire real PSP Memory Stick folder hierarchy (PSP/GAME, PSP/SAVEDATA, ISO, etc.)
   * into a user-chosen device directory via SAF OpenDocumentTree so the user can also access it
   * in Android's Files app or transfer from a real handheld PSP.
   */
  suspend fun exportMemoryStickToTree(treeUri: Uri): Result<Int> = withContext(Dispatchers.IO) {
    runCatching {
      ensureMemoryStickStructure()
      val resolver = context.contentResolver
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
      var copiedFiles = 0

      fun findOrCreateDir(parentUri: Uri, name: String): Uri? {
        val parentDocId = DocumentsContract.getDocumentId(parentUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        resolver.query(
          childrenUri,
          arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
          null,
          null,
          null,
        )?.use { cursor ->
          while (cursor.moveToNext()) {
            val disp = cursor.getString(1)
            val mime = cursor.getString(2)
            if (disp == name && mime == DocumentsContract.Document.MIME_TYPE_DIR) {
              return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
            }
          }
        }
        return DocumentsContract.createDocument(resolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, name)
      }

      fun writeFile(parentUri: Uri, file: File) {
        val parentDocId = DocumentsContract.getDocumentId(parentUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        var existingUri: Uri? = null
        resolver.query(
          childrenUri,
          arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
          null,
          null,
          null,
        )?.use { cursor ->
          while (cursor.moveToNext()) {
            if (cursor.getString(1) == file.name) {
              existingUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
              break
            }
          }
        }
        val targetUri = existingUri ?: DocumentsContract.createDocument(
          resolver,
          parentUri,
          "application/octet-stream",
          file.name,
        ) ?: return
        resolver.openOutputStream(targetUri, "wt")?.use { out ->
          file.inputStream().use { inp -> inp.copyTo(out) }
          copiedFiles++
        }
      }

      fun syncFolder(localDir: File, remoteParentUri: Uri) {
        localDir.listFiles()?.forEach { child ->
          if (child.isDirectory) {
            val subUri = findOrCreateDir(remoteParentUri, child.name) ?: return@forEach
            syncFolder(child, subUri)
          } else if (child.isFile) {
            writeFile(remoteParentUri, child)
          }
        }
      }

      syncFolder(rootDir, rootDocUri)
      copiedFiles
    }
  }

  /**
   * Imports an Official (OFW) or Custom (CFW) firmware file from a device URI into the PSP Memory Stick.
   * When importing, the current XMB configuration (wave palette, audio, scanlines, VSH settings, and assets)
   * is written into the firmware package folder (and into XMB_SHELL.CFG / ACTIVE_FW.CFG) so the firmware file
   * carries the current XMB profile. If the file is a valid PBP, its PARAM.SFO, ICON0.PNG, and PIC1.PNG are parsed
   * and extracted so the live XMB immediately adopts the imported firmware's identity.
   */
  suspend fun importFirmwareFromUri(
    uri: Uri,
    forceCustom: Boolean?,
    currentXmb: XmbSnapshotConfig,
  ): Result<ImportedFirmwareRecord> = withContext(Dispatchers.IO) {
    runCatching {
      ensureMemoryStickStructure()
      val originalName = resolveFileName(uri) ?: if (forceCustom == true) "CUSTOM_CFW.PBP" else "EBOOT.PBP"
      val lowerName = originalName.lowercase()

      // Read header bytes safely (or copy whole file to temp first so large 32MB official EBOOTs stream nicely)
      val tempFile = File(firmwareDir, "import_${System.currentTimeMillis()}.tmp")
      context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(tempFile).use { out -> input.copyTo(out, bufferSize = 64 * 1024) }
      } ?: error("Unable to open selected firmware file")

      val parsedPbp = if (lowerName.endsWith(".pbp")) {
        PbpParser.parse(tempFile, includeDataPsp = false)?.first
      } else null
      val sfo = parsedPbp?.paramSfo?.let { SfoParser.parse(it) }

      val detectedTitle = sfo?.title?.takeIf { it.isNotBlank() }
        ?: originalName.substringBeforeLast('.')
      val detectedVer = sfo?.systemVersion?.takeIf { it.isNotBlank() }
        ?: sfo?.discVersion?.takeIf { it.isNotBlank() }
        ?: "6.61"

      val titleLower = "$detectedTitle $originalName".lowercase()
      val isCustom = forceCustom ?: (
        titleLower.contains("pro") ||
          titleLower.contains("lme") ||
          titleLower.contains("ark") ||
          titleLower.contains("cfw") ||
          titleLower.contains("custom") ||
          titleLower.contains("recovery") ||
          titleLower.contains("infinity") ||
          titleLower.contains("m33") ||
          titleLower.contains("me-")
        )

      val targetFolderName = when {
        !isCustom -> "UPDATE"
        titleLower.contains("pro") -> "PROUPDATE"
        titleLower.contains("lme") -> "LMEUPDATE"
        titleLower.contains("ark") -> "ARK4"
        else -> "CUSTOM_FW"
      }

      val targetFolder = File(gameDir, targetFolderName)
      targetFolder.mkdirs()
      val targetFileName = if (lowerName.endsWith(".pbp")) "EBOOT.PBP" else originalName
      val destFile = File(targetFolder, targetFileName)
      if (destFile.exists()) destFile.delete()
      if (!tempFile.renameTo(destFile)) {
        tempFile.copyTo(destFile, overwrite = true)
        tempFile.delete()
      }

      // Extract firmware ICON0.PNG and PIC1.PNG to ms0:/PSP/SYSTEM/FIRMWARE/ & firmware folder
      val iconBytes = parsedPbp?.icon0Png
      val pic1Bytes = parsedPbp?.pic1Png
      if (iconBytes != null) {
        File(firmwareDir, "${targetFolderName}_ICON0.PNG").writeBytes(iconBytes)
        File(targetFolder, "ICON0.PNG").writeBytes(iconBytes)
      }
      if (pic1Bytes != null) {
        File(firmwareDir, "${targetFolderName}_PIC1.PNG").writeBytes(pic1Bytes)
        File(targetFolder, "PIC1.PNG").writeBytes(pic1Bytes)
      }

      // Bundle/save the current XMB configuration directly into the imported firmware folder and system registry
      val updatedSnapshot = currentXmb.copy(
        firmwareId = when {
          !isCustom -> FirmwareType.OFW_661.id
          targetFolderName == "PROUPDATE" -> FirmwareType.CFW_661_PRO_C2.id
          targetFolderName == "LMEUPDATE" -> FirmwareType.CFW_661_LME.id
          targetFolderName == "ARK4" -> FirmwareType.CFW_ARK4.id
          else -> FirmwareType.CUSTOM_IMPORTED.id
        },
        firmwareDisplayName = detectedTitle,
        isCustom = isCustom,
      )
      writeXmbProfileIntoFolder(targetFolder, destFile, detectedTitle, detectedVer, isCustom, updatedSnapshot)

      ImportedFirmwareRecord(
        id = updatedSnapshot.firmwareId,
        title = detectedTitle,
        version = detectedVer,
        isCustom = isCustom,
        folderName = targetFolderName,
        filePath = destFile.absolutePath,
        relativePath = "ms0:/PSP/GAME/$targetFolderName/${destFile.name}",
        sizeBytes = destFile.length(),
        hasEmbeddedXmb = true,
        xmbThemeName = updatedSnapshot.themePaletteName,
        iconPng = iconBytes,
        pic1Png = pic1Bytes,
      )
    }
  }

  /**
   * Saves the current XMB configuration into the active Official or Custom Firmware folder & manifest file
   * (and updates ms0:/PSP/SYSTEM/XMB_SHELL.CFG and ACTIVE_FW.CFG).
   */
  suspend fun saveCurrentXmbIntoFirmware(
    folderName: String,
    firmwareTitle: String,
    firmwareVersion: String,
    snapshot: XmbSnapshotConfig,
  ): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
      ensureMemoryStickStructure()
      val targetFolder = File(gameDir, folderName)
      targetFolder.mkdirs()
      val primaryFile = File(targetFolder, "EBOOT.PBP").takeIf { it.exists() }
        ?: targetFolder.listFiles()?.firstOrNull { it.isFile && !it.name.endsWith(".CFG", true) && !it.name.endsWith(".PNG", true) }
        ?: File(targetFolder, "EBOOT.PBP")

      writeXmbProfileIntoFolder(targetFolder, primaryFile, firmwareTitle, firmwareVersion, snapshot.isCustom, snapshot)
    }
  }

  private fun writeXmbProfileIntoFolder(
    targetFolder: File,
    firmwareFile: File,
    title: String,
    version: String,
    isCustom: Boolean,
    snapshot: XmbSnapshotConfig,
  ): File {
    val profileText = buildString {
      appendLine("# AetherPSX Embedded XMB Profile")
      appendLine("FIRMWARE_ID=${snapshot.firmwareId}")
      appendLine("FIRMWARE_TITLE=$title")
      appendLine("FIRMWARE_VERSION=$version")
      appendLine("FIRMWARE_TYPE=${if (isCustom) "CUSTOM_CFW" else "OFFICIAL_OFW"}")
      appendLine("FIRMWARE_FILE=${firmwareFile.name}")
      appendLine("FIRMWARE_SIZE_BYTES=${if (firmwareFile.exists()) firmwareFile.length() else 0L}")
      appendLine("XMB_THEME_ID=${snapshot.themePaletteId}")
      appendLine("XMB_THEME_NAME=${snapshot.themePaletteName}")
      appendLine("XMB_SOUND_ENABLED=${snapshot.soundEnabled}")
      appendLine("XMB_SCANLINES_ENABLED=${snapshot.scanlinesEnabled}")
      appendLine("VSH_CPU_CLOCK_XMB=${snapshot.cpuClockXmb}")
      appendLine("VSH_CPU_CLOCK_GAME=${snapshot.cpuClockGame}")
      appendLine("VSH_UMD_ISO_MODE=${snapshot.umdIsoMode}")
      appendLine("VSH_USB_DEVICE=${snapshot.usbDevice}")
      appendLine("UPDATED_AT_MS=${System.currentTimeMillis()}")
    }

    val folderProfile = File(targetFolder, "XMB_PROFILE.CFG")
    folderProfile.writeText(profileText)

    val systemFwRecord = File(firmwareDir, "${targetFolder.name}_XMB.CFG")
    systemFwRecord.writeText(profileText)

    val activeFwFile = File(firmwareDir, "ACTIVE_FW.CFG")
    activeFwFile.writeText(profileText)

    val xmbCfg = File(systemDir, "XMB_SHELL.CFG")
    xmbCfg.writeText(
      """
      # AetherPSX Active Firmware XMB Configuration
      FIRMWARE_ID=${snapshot.firmwareId}
      FIRMWARE_TITLE=$title
      FIRMWARE_VERSION=$version
      FIRMWARE_TYPE=${if (isCustom) "CUSTOM_CFW" else "OFFICIAL_OFW"}
      ACTIVE_FOLDER=ms0:/PSP/GAME/${targetFolder.name}
      THEME_PALETTE=${snapshot.themePaletteId}
      SOUND_ENABLED=${snapshot.soundEnabled}
      SCANLINES_ENABLED=${snapshot.scanlinesEnabled}
      CPU_CLOCK_XMB=${snapshot.cpuClockXmb}
      CPU_CLOCK_GAME=${snapshot.cpuClockGame}
      UMD_ISO_MODE=${snapshot.umdIsoMode}
      USB_DEVICE=${snapshot.usbDevice}
      MEMSTICK_ROOT=ms0:/
      """.trimIndent(),
    )
    return folderProfile
  }

  /**
   * Scans ms0:/PSP/GAME/ for known Official & Custom firmware folders and reads any embedded XMB profiles.
   */
  suspend fun scanImportedFirmwares(): List<ImportedFirmwareRecord> = withContext(Dispatchers.IO) {
    ensureMemoryStickStructure()
    val fwFolders = listOf("UPDATE", "PROUPDATE", "FastRecovery", "LMEUPDATE", "ARK4", "CUSTOM_FW")
    val list = mutableListOf<ImportedFirmwareRecord>()
    for (folderName in fwFolders) {
      val dir = File(gameDir, folderName)
      if (!dir.exists() || !dir.isDirectory) continue
      val fwFile = File(dir, "EBOOT.PBP").takeIf { it.exists() }
        ?: dir.listFiles()?.firstOrNull {
          it.isFile && (it.name.endsWith(".pbp", true) || it.name.endsWith(".zip", true) || it.name.endsWith(".elf", true) || it.name.endsWith(".prx", true))
        }
      if (fwFile == null) continue

      val profileFile = File(dir, "XMB_PROFILE.CFG")
      val profileMap = if (profileFile.exists()) {
        profileFile.readLines()
          .filter { it.contains('=') && !it.trimStart().startsWith('#') }
          .associate {
            val idx = it.indexOf('=')
            it.substring(0, idx).trim() to it.substring(idx + 1).trim()
          }
      } else emptyMap()

      val parsed = if (fwFile.name.endsWith(".pbp", true)) {
        PbpParser.parse(fwFile, includeDataPsp = false)?.first
      } else null
      val sfo = parsed?.paramSfo?.let { SfoParser.parse(it) }

      val isCustom = profileMap["FIRMWARE_TYPE"] == "CUSTOM_CFW" || folderName != "UPDATE"
      val title = profileMap["FIRMWARE_TITLE"] ?: sfo?.title ?: folderName
      val ver = profileMap["FIRMWARE_VERSION"] ?: sfo?.systemVersion ?: sfo?.discVersion ?: "6.61"
      val icon = parsed?.icon0Png
        ?: File(dir, "ICON0.PNG").takeIf { it.exists() }?.readBytes()
        ?: File(firmwareDir, "${folderName}_ICON0.PNG").takeIf { it.exists() }?.readBytes()
        ?: if (folderName == "UPDATE") {
          try {
            context.resources.openRawResource(com.example.R.drawable.psp_update_icon0).use { it.readBytes() }
          } catch (_: Exception) { null }
        } else null
      val pic1 = parsed?.pic1Png
        ?: File(dir, "PIC1.PNG").takeIf { it.exists() }?.readBytes()
        ?: File(firmwareDir, "${folderName}_PIC1.PNG").takeIf { it.exists() }?.readBytes()

      list.add(
        ImportedFirmwareRecord(
          id = profileMap["FIRMWARE_ID"] ?: folderName.lowercase(),
          title = title,
          version = ver,
          isCustom = isCustom,
          folderName = folderName,
          filePath = fwFile.absolutePath,
          relativePath = "ms0:/PSP/GAME/$folderName/${fwFile.name}",
          sizeBytes = fwFile.length(),
          hasEmbeddedXmb = profileFile.exists(),
          xmbThemeName = profileMap["XMB_THEME_NAME"],
          iconPng = icon,
          pic1Png = pic1,
        ),
      )
    }
    list
  }

  /**
   * Imports a PSP XMB Icon Pack .zip (such as Original_XMB_by_innercy_white.zip from Brewology).
   * Extracts PNG/JPG/BMP/WEBP icons and optional wallpaper/topmenu_plugin.rco into ms0:/PSP/THEME/ICONS/
   * and maps them automatically to the XMB categories.
   */
  suspend fun importIconPackZip(uri: Uri): Result<CustomIconPack> = withContext(Dispatchers.IO) {
    runCatching {
      ensureMemoryStickStructure()
      val originalName = resolveFileName(uri) ?: "custom_xmb_icons.zip"
      val packName = originalName.substringBeforeLast('.')

      // Clear previous extracted icons
      if (iconPackDir.exists()) iconPackDir.deleteRecursively()
      iconPackDir.mkdirs()

      // Save original zip archive under ms0:/PSP/THEME/
      val archiveDest = File(themeDir, originalName)
      context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(archiveDest).use { out -> input.copyTo(out, bufferSize = 32 * 1024) }
      } ?: error("Unable to open selected icon pack ZIP")

      val extractedImages = mutableListOf<File>()
      var hasTopmenuRco = false
      val canonicalRoot = iconPackDir.canonicalPath

      java.util.zip.ZipInputStream(archiveDest.inputStream().buffered()).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
          val entryName = entry.name
          if (!entry.isDirectory && !entryName.contains("__MACOSX")) {
            val safeFileName = File(entryName).name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val lower = entryName.lowercase()
            if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
              lower.endsWith(".bmp") || lower.endsWith(".webp")
            ) {
              // Avoid collisions when zip has nested folders with identical filenames
              val flatName = if (File(iconPackDir, safeFileName).exists()) {
                "${extractedImages.size}_$safeFileName"
              } else {
                safeFileName
              }
              val outFile = File(iconPackDir, flatName)
              if (outFile.canonicalPath.startsWith(canonicalRoot)) {
                FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                if (outFile.length() > 0) extractedImages.add(outFile)
              }
            } else if (lower.endsWith("topmenu_plugin.rco") || lower.endsWith(".ptf")) {
              val rcoOut = File(themeDir, safeFileName)
              if (rcoOut.canonicalPath.startsWith(themeDir.canonicalPath)) {
                FileOutputStream(rcoOut).use { fos -> zis.copyTo(fos) }
                hasTopmenuRco = true
              }
            }
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
      }

      // Detect wallpaper image if included
      val wallpaperFile = extractedImages.firstOrNull { f ->
        val n = f.name.lowercase()
        n.contains("wallpaper") || n.contains("pic1") || n.contains("background") || n.contains("bg_")
      }
      val iconCandidates = extractedImages.filter { it != wallpaperFile }.sortedBy { it.name.lowercase() }

      val mappedFiles = mutableMapOf<com.example.psp.xmb.XmbCategory, File>()
      val keywords = mapOf(
        com.example.psp.xmb.XmbCategory.SETTINGS to listOf("setting", "sysconf", "toolbox", "briefcase", "option", "config"),
        com.example.psp.xmb.XmbCategory.PHOTO to listOf("photo", "camera", "pic", "image"),
        com.example.psp.xmb.XmbCategory.MUSIC to listOf("music", "audio", "sound", "note"),
        com.example.psp.xmb.XmbCategory.VIDEO to listOf("video", "movie", "film", "clip"),
        com.example.psp.xmb.XmbCategory.GAME to listOf("game", "controller", "pad", "umd"),
        com.example.psp.xmb.XmbCategory.NETWORK to listOf("network", "net", "globe", "www", "web", "browser", "rss"),
      )

      val used = mutableSetOf<File>()
      for ((cat, words) in keywords) {
        val hit = iconCandidates.firstOrNull { f ->
          f !in used && words.any { w -> f.name.lowercase().contains(w) }
        }
        if (hit != null) {
          mappedFiles[cat] = hit
          used.add(hit)
        }
      }

      // Fallback positional mapping if zip uses generic names (e.g., 01.png..06.png)
      val remainingCandidates = iconCandidates.filter { it !in used }
      var remIdx = 0
      for (cat in com.example.psp.xmb.XmbCategory.entries) {
        if (cat !in mappedFiles && remIdx < remainingCandidates.size) {
          mappedFiles[cat] = remainingCandidates[remIdx++]
        }
      }

      // Persist manifest so icons survive restarts
      val cfgText = buildString {
        appendLine("PACK_NAME=$packName")
        appendLine("ARCHIVE=$originalName")
        appendLine("TOTAL_IMAGES=${extractedImages.size}")
        appendLine("HAS_TOPMENU_RCO=$hasTopmenuRco")
        wallpaperFile?.let { appendLine("WALLPAPER=${it.name}") }
        mappedFiles.forEach { (cat, f) ->
          appendLine("CAT_${cat.name}=${f.name}")
        }
      }
      File(iconPackDir, "ICON_PACK.CFG").writeText(cfgText)

      CustomIconPack(
        packName = packName,
        icons = mappedFiles.mapValues { (_, f) -> f.readBytes() },
        wallpaperBytes = wallpaperFile?.readBytes(),
        totalExtractedImages = extractedImages.size,
        hasTopmenuRco = hasTopmenuRco,
      )
    }
  }

  suspend fun loadCustomIconPack(): CustomIconPack? = withContext(Dispatchers.IO) {
    val cfgFile = File(iconPackDir, "ICON_PACK.CFG")
    if (!cfgFile.exists()) return@withContext null
    val map = cfgFile.readLines()
      .filter { it.contains('=') && !it.trimStart().startsWith('#') }
      .associate {
        val idx = it.indexOf('=')
        it.substring(0, idx).trim() to it.substring(idx + 1).trim()
      }
    val packName = map["PACK_NAME"] ?: return@withContext null
    val icons = mutableMapOf<com.example.psp.xmb.XmbCategory, ByteArray>()
    for (cat in com.example.psp.xmb.XmbCategory.entries) {
      val fname = map["CAT_${cat.name}"] ?: continue
      val f = File(iconPackDir, fname)
      if (f.exists() && f.isFile) {
        icons[cat] = f.readBytes()
      }
    }
    val wpFile = map["WALLPAPER"]?.let { File(iconPackDir, it) }
    CustomIconPack(
      packName = packName,
      icons = icons,
      wallpaperBytes = wpFile?.takeIf { it.exists() }?.readBytes(),
      totalExtractedImages = map["TOTAL_IMAGES"]?.toIntOrNull() ?: icons.size,
      hasTopmenuRco = map["HAS_TOPMENU_RCO"] == "true",
    )
  }

  suspend fun clearCustomIconPack() = withContext(Dispatchers.IO) {
    if (iconPackDir.exists()) iconPackDir.deleteRecursively()
    iconPackDir.mkdirs()
  }

  fun formatTreeUriLabel(treeUri: Uri): String {
    return try {
      val docId = DocumentsContract.getTreeDocumentId(treeUri)
      when {
        docId.startsWith("primary:") -> {
          val sub = docId.removePrefix("primary:").trim('/')
          if (sub.isEmpty()) "Internal/" else "Internal/$sub"
        }
        docId.contains(':') -> {
          val vol = docId.substringBefore(':')
          val sub = docId.substringAfter(':').trim('/')
          if (sub.isEmpty()) "$vol/" else "$vol/$sub"
        }
        else -> docId.ifBlank { treeUri.lastPathSegment ?: "Selected Folder" }
      }
    } catch (_: Exception) {
      treeUri.lastPathSegment?.substringAfterLast('/') ?: "Selected Folder"
    }
  }

  suspend fun writeFolderDirsManifest(
    dirs: Map<com.example.psp.xmb.PspFolderSlot, String>,
    labels: Map<com.example.psp.xmb.PspFolderSlot, String>,
  ) = withContext(Dispatchers.IO) {
    ensureMemoryStickStructure()
    val text = buildString {
      appendLine("# AetherPSX Per-Folder Directory Mapping")
      com.example.psp.xmb.PspFolderSlot.entries.forEach { slot ->
        val uri = dirs[slot]
        val lbl = labels[slot]
        if (!uri.isNullOrBlank()) {
          appendLine("${slot.name}_URI=$uri")
          appendLine("${slot.name}_LABEL=${lbl ?: uri}")
        } else {
          appendLine("${slot.name}_DEFAULT=ms0:/${slot.defaultMsPath}")
        }
      }
    }
    File(systemDir, "FOLDER_DIRS.CFG").writeText(text)
  }

  suspend fun ensureRealPspHierarchyInTree(
    treeUri: Uri,
    isPspFolderAlready: Boolean,
  ): Result<Int> = withContext(Dispatchers.IO) {
    runCatching {
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
      val foldersToCreate = if (isPspFolderAlready) {
        listOf("GAME", "SAVEDATA", "PHOTO", "MUSIC", "VIDEO", "COMMON", "THEME", "THEME/ICONS", "SYSTEM", "SYSTEM/FIRMWARE")
      } else {
        listOf(
          "PSP",
          "PSP/GAME",
          "PSP/SAVEDATA",
          "PSP/PHOTO",
          "PSP/MUSIC",
          "PSP/VIDEO",
          "PSP/COMMON",
          "PSP/THEME",
          "PSP/THEME/ICONS",
          "PSP/SYSTEM",
          "PSP/SYSTEM/FIRMWARE",
          "seplugins",
        )
      }
      var createdOrVerified = 0
      foldersToCreate.forEach { rel ->
        var parentUri = rootDocUri
        var ok = true
        rel.split('/').forEach { segment ->
          val next = findOrCreateDirInTree(treeUri, parentUri, segment)
          if (next == null) {
            ok = false
            return@forEach
          }
          parentUri = next
        }
        if (ok) createdOrVerified++
      }
      if (!isPspFolderAlready) {
        writeBytesToTree(treeUri, rootDocUri, "MEMSTICK.IND", "application/octet-stream", byteArrayOf(0x01, 0x00, 0x50, 0x53, 0x50, 0x4D, 0x53, 0x00))
        writeBytesToTree(treeUri, rootDocUri, "MSTK_PRO.IND", "application/octet-stream", byteArrayOf(0x02, 0x00, 0x50, 0x52, 0x4F, 0x44, 0x55, 0x4F))
      }
      createdOrVerified
    }
  }

  private fun resolveSubdirDocIdInTree(treeUri: Uri, subPath: String?): String? {
    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
    if (subPath.isNullOrBlank()) return rootDocId
    var curUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
    for (seg in subPath.trim('/').split('/').filter { it.isNotBlank() }) {
      val nextUri = findChildDocUri(treeUri, curUri, seg) ?: return null
      curUri = nextUri
    }
    return DocumentsContract.getDocumentId(curUri)
  }

  suspend fun scanMediaFromTree(
    treeUri: Uri,
    folderLabel: String,
    extensions: Set<String>?,
    subPath: String? = null,
  ): List<PspMediaEntry> = withContext(Dispatchers.IO) {
    val results = mutableListOf<PspMediaEntry>()
    val resolver = context.contentResolver
    try {
      val startDocId = resolveSubdirDocIdInTree(treeUri, subPath) ?: return@withContext emptyList()
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, startDocId)
      resolver.query(
        childrenUri,
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
          DocumentsContract.Document.COLUMN_SIZE,
          DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        ),
        null,
        null,
        null,
      )?.use { cursor ->
        while (cursor.moveToNext()) {
          val docId = cursor.getString(0) ?: continue
          val name = cursor.getString(1) ?: continue
          val mime = cursor.getString(2) ?: ""
          val size = cursor.getLong(3)
          val lastMod = cursor.getLong(4)
          if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
          if (extensions != null) {
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext !in extensions) continue
          }
          val itemUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
          results.add(
            PspMediaEntry(
              name = name,
              filePath = itemUri.toString(),
              relativePath = "$folderLabel/$name",
              sizeBytes = size,
              lastModified = lastMod,
              contentUri = itemUri.toString(),
            ),
          )
        }
      }
    } catch (_: Exception) {
    }
    results.sortedByDescending { it.lastModified }
  }

  suspend fun clearMountForSlot(slot: com.example.psp.xmb.PspFolderSlot) = withContext(Dispatchers.IO) {
    val dir = File(mountsDir, slot.name)
    if (dir.exists()) dir.deleteRecursively()
  }

  suspend fun scanGamesFromTree(
    slot: com.example.psp.xmb.PspFolderSlot,
    treeUri: Uri,
    folderLabel: String,
    subPath: String? = null,
  ): List<PspGameEntry> = withContext(Dispatchers.IO) {
    val mountRoot = File(mountsDir, slot.name)
    mountRoot.mkdirs()
    val resolver = context.contentResolver
    // Unified Game folder supports all PSP, PS1, and PS1-to-PSP formats
    val allowedExts = setOf("pbp", "elf", "exe", "iso", "cso", "bin", "img")

    val seenPaths = mutableSetOf<String>()
    val entries = mutableListOf<PspGameEntry>()

    fun syncDocFile(docId: String, name: String, size: Long, subSegments: List<String>): File? {
      val ext = name.substringAfterLast('.', "").lowercase()
      if (ext !in allowedExts) return null
      var destDir = mountRoot
      subSegments.forEach { seg ->
        val safeSeg = seg.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "sub" }
        destDir = File(destDir, safeSeg)
      }
      destDir.mkdirs()
      val safeName = name.replace(Regex("[^A-Za-z0-9._ -]"), "_")
      val dest = File(destDir, safeName)
      seenPaths.add(dest.absolutePath)
      // Avoid re-copying unchanged large ISOs/PBPs
      if (!dest.exists() || (size > 0L && dest.length() != size)) {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        try {
          resolver.openInputStream(docUri)?.use { inp ->
            FileOutputStream(dest).use { out -> inp.copyTo(out, bufferSize = 64 * 1024) }
          } ?: return null
        } catch (_: Exception) {
          return null
        }
      }
      return dest
    }

    fun inspectMountedFile(file: File, relLabel: String, folderId: String): PspGameEntry? {
      val lower = file.name.lowercase()
      return when {
        lower.endsWith(".pbp") -> parsePbpEntry(file, relLabel, folderId)
        lower.endsWith(".iso") || lower.endsWith(".cso") -> {
          val format = if (lower.endsWith(".cso")) PspGameFormat.CSO else PspGameFormat.ISO
          val discInfo = IsoCsoReader.inspectDisc(file)
          val meta = discInfo?.metadata
          if (discInfo != null) {
            PspGameEntry(
              id = file.nameWithoutExtension,
              title = meta?.title ?: file.nameWithoutExtension,
              discId = meta?.discId ?: "DISC_IMAGE",
              version = meta?.discVersion ?: "1.00",
              systemVersion = meta?.systemVersion ?: "6.61",
              format = format,
              filePath = file.absolutePath,
              relativePath = relLabel,
              sizeBytes = file.length(),
              iconPng = discInfo.icon0Png,
              pic1Png = discInfo.pic1Png,
              isEncryptedPrx = discInfo.isEncryptedPrx,
              isoEntries = discInfo.rootEntries,
            )
          } else {
            val psxInfo = PsxDiscReader.inspectBinOrImg(file)
            PspGameEntry(
              id = file.nameWithoutExtension,
              title = psxInfo.title,
              discId = psxInfo.discId,
              version = "1.00",
              systemVersion = "PS1",
              format = PspGameFormat.PS1_BIN,
              filePath = file.absolutePath,
              relativePath = relLabel,
              sizeBytes = file.length(),
              isoEntries = listOfNotNull(psxInfo.bootExePath, psxInfo.systemCnfText),
            )
          }
        }
        lower.endsWith(".bin") || lower.endsWith(".img") || lower.endsWith(".exe") -> {
          val psxInfo = PsxDiscReader.inspectBinOrImg(file)
          PspGameEntry(
            id = file.nameWithoutExtension,
            title = psxInfo.title,
            discId = psxInfo.discId,
            version = "1.00",
            systemVersion = "PS1",
            format = if (psxInfo.isPsxExeDirect) PspGameFormat.PSX_EXE else PspGameFormat.PS1_BIN,
            filePath = file.absolutePath,
            relativePath = relLabel,
            sizeBytes = file.length(),
            isoEntries = listOfNotNull(psxInfo.bootExePath, psxInfo.systemCnfText),
          )
        }
        lower.endsWith(".elf") -> PspGameEntry(
          id = folderId,
          title = file.nameWithoutExtension.replace('_', ' '),
          discId = file.nameWithoutExtension.take(9).uppercase(),
          version = "1.00",
          systemVersion = "6.61",
          format = PspGameFormat.ELF,
          filePath = file.absolutePath,
          relativePath = relLabel,
          sizeBytes = file.length(),
        )
        else -> null
      }
    }

    // Recursively walk up to depth 3 so root files, ISO/, PS1/, and PSP/GAME/<Title>/EBOOT.PBP are all discovered
    fun walkDir(parentDocId: String, subSegments: List<String>, depth: Int) {
      if (depth > 3) return
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
      try {
        resolver.query(
          childrenUri,
          arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
          ),
          null,
          null,
          null,
        )?.use { cursor ->
          while (cursor.moveToNext()) {
            val docId = cursor.getString(0) ?: continue
            val name = cursor.getString(1) ?: continue
            val mime = cursor.getString(2) ?: ""
            val size = cursor.getLong(3)
            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
              // Skip SAVEDATA/PHOTO/MUSIC/VIDEO/THEME/SYSTEM if user picked the whole PSP/ or root Memory Stick folder
              if (name.equals("SAVEDATA", true) ||
                name.equals("PHOTO", true) ||
                name.equals("MUSIC", true) ||
                name.equals("VIDEO", true) ||
                name.equals("THEME", true) ||
                name.equals("SYSTEM", true) ||
                name.equals("COMMON", true) ||
                name.equals("seplugins", true)
              ) {
                continue
              }
              walkDir(docId, subSegments + name, depth + 1)
            } else {
              val synced = syncDocFile(docId, name, size, subSegments) ?: continue
              val relLabel = buildString {
                append(folderLabel)
                subSegments.forEach { append("/").append(it) }
                append("/").append(name)
              }
              val folderId = subSegments.lastOrNull() ?: synced.nameWithoutExtension
              val lastFolder = subSegments.lastOrNull()
              val isContainerFolder = lastFolder == null ||
                lastFolder.equals("PSP", true) ||
                lastFolder.equals("GAME", true) ||
                lastFolder.equals("ISO", true) ||
                lastFolder.equals("PS1", true) ||
                lastFolder.equals("PSX", true) ||
                isFirmwareFolderName(lastFolder)
              val docContentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
              inspectMountedFile(synced, relLabel, folderId)?.let { entry ->
                // Only keep per-game subfolders for PS1 games, PS1-to-PSP conversions, and firmware updaters.
                // Native PSP games are loaded flat (no per-game subfolder).
                if (isContainerFolder || isPs1EntryFormat(entry.format)) {
                  entries.add(entry.copy(contentUri = docContentUri))
                }
              }
            }
          }
        }
      } catch (_: Exception) {
      }
    }

    try {
      val startDocId = resolveSubdirDocIdInTree(treeUri, subPath) ?: return@withContext emptyList()
      walkDir(startDocId, emptyList(), 0)
    } catch (_: Exception) {
    }

    // Remove stale mounted files no longer in the selected folder
    mountRoot.walkBottomUp().forEach { f ->
      if (f.isFile && f.absolutePath !in seenPaths) f.delete()
    }
    entries.sortedBy { it.title.lowercase() }
  }

  suspend fun scanSavesFromTree(
    treeUri: Uri,
    folderLabel: String,
    subPath: String? = null,
  ): List<PspSaveEntry> = withContext(Dispatchers.IO) {
    val saves = mutableListOf<PspSaveEntry>()
    val resolver = context.contentResolver
    try {
      val startDocId = resolveSubdirDocIdInTree(treeUri, subPath) ?: return@withContext emptyList()
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, startDocId)
      resolver.query(
        childrenUri,
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
          DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        ),
        null,
        null,
        null,
      )?.use { cursor ->
        while (cursor.moveToNext()) {
          val docId = cursor.getString(0) ?: continue
          val name = cursor.getString(1) ?: continue
          val mime = cursor.getString(2) ?: ""
          val lastMod = cursor.getLong(3)
          if (mime != DocumentsContract.Document.MIME_TYPE_DIR) continue
          var sfoBytes: ByteArray? = null
          var iconBytes: ByteArray? = null
          var hasState = false
          var totalSize = 0L
          val subUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
          resolver.query(
            subUri,
            arrayOf(
              DocumentsContract.Document.COLUMN_DOCUMENT_ID,
              DocumentsContract.Document.COLUMN_DISPLAY_NAME,
              DocumentsContract.Document.COLUMN_SIZE,
            ),
            null,
            null,
            null,
          )?.use { subCursor ->
            while (subCursor.moveToNext()) {
              val sId = subCursor.getString(0) ?: continue
              val sName = subCursor.getString(1) ?: continue
              val sSize = subCursor.getLong(2)
              totalSize += sSize
              val itemUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, sId)
              if (sName.equals("PARAM.SFO", true) && sSize in 1..262144) {
                sfoBytes = resolver.openInputStream(itemUri)?.use { it.readBytes() }
              } else if (sName.equals("ICON0.PNG", true) && sSize in 1..1048576) {
                iconBytes = resolver.openInputStream(itemUri)?.use { it.readBytes() }
              } else if (sName.equals("STATE0.BIN", true)) {
                hasState = true
              }
            }
          }
          val sfo = sfoBytes?.let { SfoParser.parse(it) }
          saves.add(
            PspSaveEntry(
              folderName = name,
              title = sfo?.title ?: name,
              detail = sfo?.savedataDetail?.ifBlank { null } ?: "$folderLabel/$name",
              folderPath = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString(),
              totalBytes = totalSize,
              lastModified = lastMod,
              hasStateSnapshot = hasState,
              iconPng = iconBytes,
              isExternalSynced = true,
              displayLocation = "$folderLabel/$name",
            ),
          )
        }
      }
    } catch (_: Exception) {
    }
    saves.sortedByDescending { it.lastModified }
  }

  suspend fun scanThemeFileCountFromTree(treeUri: Uri, subPath: String? = null): Int = withContext(Dispatchers.IO) {
    val themeExts = setOf("zip", "ptf", "rco", "png", "jpg", "jpeg", "webp", "bmp")
    countFilesInTree(treeUri, themeExts, subPath)
  }

  suspend fun scanFirmwareCountFromTree(treeUri: Uri, subPath: String? = null): Int = withContext(Dispatchers.IO) {
    val fwExts = setOf("pbp", "elf", "prx", "zip")
    countFilesInTree(treeUri, fwExts, subPath)
  }

  suspend fun scanSlotFileCountFromTree(treeUri: Uri, subPath: String? = null): Int = withContext(Dispatchers.IO) {
    countFilesInTree(treeUri, null, subPath)
  }

  private fun countFilesInTree(treeUri: Uri, extensions: Set<String>?, subPath: String? = null): Int {
    val resolver = context.contentResolver
    var count = 0
    try {
      val startDocId = resolveSubdirDocIdInTree(treeUri, subPath) ?: return 0
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, startDocId)
      resolver.query(
        childrenUri,
        arrayOf(
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
        ),
        null,
        null,
        null,
      )?.use { cursor ->
        while (cursor.moveToNext()) {
          val name = cursor.getString(0) ?: continue
          val mime = cursor.getString(1) ?: ""
          if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
          if (extensions != null) {
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext !in extensions) continue
          }
          count++
        }
      }
    } catch (_: Exception) {
    }
    return count
  }

  private fun findOrCreateDirInTree(treeUri: Uri, parentUri: Uri, name: String): Uri? {
    val resolver = context.contentResolver
    val parentDocId = DocumentsContract.getDocumentId(parentUri)
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    return try {
      resolver.query(
        childrenUri,
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
        ),
        null,
        null,
        null,
      )?.use { cursor ->
        while (cursor.moveToNext()) {
          val disp = cursor.getString(1)
          val mime = cursor.getString(2)
          if (disp == name && mime == DocumentsContract.Document.MIME_TYPE_DIR) {
            return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
          }
        }
      }
      DocumentsContract.createDocument(resolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, name)
    } catch (_: Exception) {
      null
    }
  }

  private fun findChildDocUri(treeUri: Uri, parentUri: Uri, name: String): Uri? {
    val resolver = context.contentResolver
    val parentDocId = DocumentsContract.getDocumentId(parentUri)
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    return try {
      resolver.query(
        childrenUri,
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        ),
        null,
        null,
        null,
      )?.use { cursor ->
        while (cursor.moveToNext()) {
          if (cursor.getString(1).equals(name, ignoreCase = false)) {
            return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0))
          }
        }
        null
      }
    } catch (_: Exception) {
      null
    }
  }

  private fun writeBytesToTree(
    treeUri: Uri,
    parentUri: Uri,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
  ): Boolean {
    val resolver = context.contentResolver
    return try {
      val existing = findChildDocUri(treeUri, parentUri, fileName)
      val target = existing ?: DocumentsContract.createDocument(resolver, parentUri, mimeType, fileName)
        ?: return false
      resolver.openOutputStream(target, "wt")?.use { out ->
        out.write(bytes)
        out.flush()
      } ?: return false
      true
    } catch (_: Exception) {
      false
    }
  }

  private fun writeFileToTree(
    treeUri: Uri,
    parentUri: Uri,
    sourceFile: File,
    fileName: String,
  ): Boolean {
    val resolver = context.contentResolver
    return try {
      val existing = findChildDocUri(treeUri, parentUri, fileName)
      val target = existing ?: DocumentsContract.createDocument(
        resolver,
        parentUri,
        "application/octet-stream",
        fileName,
      ) ?: return false
      resolver.openOutputStream(target, "wt")?.use { out ->
        sourceFile.inputStream().use { inp -> inp.copyTo(out, bufferSize = 64 * 1024) }
      } ?: return false
      true
    } catch (_: Exception) {
      false
    }
  }

  private fun ensureSubdirUriInTree(treeUri: Uri, subPath: String?): Uri? {
    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
    var curUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
    if (subPath.isNullOrBlank()) return curUri
    for (seg in subPath.trim('/').split('/').filter { it.isNotBlank() }) {
      curUri = findOrCreateDirInTree(treeUri, curUri, seg) ?: return null
    }
    return curUri
  }

  private fun writeSaveFolderFilesToTree(
    treeUri: Uri,
    folderName: String,
    sfoBytes: ByteArray,
    stateBytes: ByteArray,
    dataBinBytes: ByteArray,
    iconBytes: ByteArray?,
    subPath: String? = null,
  ): Boolean {
    return try {
      val baseUri = ensureSubdirUriInTree(treeUri, subPath) ?: return false
      val saveDirUri = findOrCreateDirInTree(treeUri, baseUri, folderName) ?: return false
      val okSfo = writeBytesToTree(treeUri, saveDirUri, "PARAM.SFO", "application/octet-stream", sfoBytes)
      val okState = writeBytesToTree(treeUri, saveDirUri, "STATE0.BIN", "application/octet-stream", stateBytes)
      writeBytesToTree(treeUri, saveDirUri, "DATA.BIN", "application/octet-stream", dataBinBytes)
      if (iconBytes != null) {
        writeBytesToTree(treeUri, saveDirUri, "ICON0.PNG", "image/png", iconBytes)
      }
      okSfo && okState
    } catch (_: Exception) {
      false
    }
  }

  private fun readSaveStateFromTree(
    treeUri: Uri,
    folderName: String,
    subPath: String? = null,
  ): ByteArray? {
    val resolver = context.contentResolver
    return try {
      val startDocId = resolveSubdirDocIdInTree(treeUri, subPath) ?: return null
      val baseUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, startDocId)
      val folderUri = findChildDocUri(treeUri, baseUri, folderName) ?: return null
      val stateUri = findChildDocUri(treeUri, folderUri, "STATE0.BIN") ?: return null
      resolver.openInputStream(stateUri)?.use { it.readBytes() }
    } catch (_: Exception) {
      null
    }
  }

  private fun deleteChildInTree(
    treeUri: Uri,
    name: String,
    subPath: String? = null,
  ): Boolean {
    return try {
      val startDocId = resolveSubdirDocIdInTree(treeUri, subPath) ?: return false
      val baseUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, startDocId)
      val target = findChildDocUri(treeUri, baseUri, name) ?: return false
      DocumentsContract.deleteDocument(context.contentResolver, target)
    } catch (_: Exception) {
      false
    }
  }

  fun totalMemoryStickBytes(): Long {
    if (!rootDir.exists()) return 0L
    return rootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
  }

  private fun resolveFileName(uri: Uri): String? {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
      if (cursor.moveToFirst()) {
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0) return cursor.getString(idx)
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
  }
}
