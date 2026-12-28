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
)

data class PspMediaEntry(
  val name: String,
  val filePath: String,
  val relativePath: String,
  val sizeBytes: Long,
  val lastModified: Long,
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
    val pluginsFile = File(sepluginsDir, "vsh.txt")
    if (!pluginsFile.exists()) {
      pluginsFile.writeText("# ms0:/seplugins/vsh.txt - XMB plugins registry\n")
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

  suspend fun scanGames(): List<PspGameEntry> = withContext(Dispatchers.IO) {
    ensureMemoryStickStructure()
    val results = mutableListOf<PspGameEntry>()

    // 1. Scan ms0:/PSP/GAME/<SUBFOLDER>/EBOOT.PBP or .elf/.pbp
    gameDir.listFiles()?.sortedBy { it.name }?.forEach { entry ->
      if (entry.isDirectory) {
        val eboot = File(entry, "EBOOT.PBP")
        if (eboot.exists() && eboot.isFile) {
          parsePbpEntry(eboot, "ms0:/PSP/GAME/${entry.name}/EBOOT.PBP", entry.name)?.let {
            results.add(it)
          }
        } else {
          entry.listFiles()?.firstOrNull {
            it.isFile && (it.name.endsWith(".pbp", true) || it.name.endsWith(".elf", true) || it.name.endsWith(".exe", true))
          }?.let { binFile ->
            when {
              binFile.name.endsWith(".pbp", true) -> {
                parsePbpEntry(binFile, "ms0:/PSP/GAME/${entry.name}/${binFile.name}", entry.name)?.let {
                  results.add(it)
                }
              }
              binFile.name.endsWith(".exe", true) -> {
                results.add(
                  PspGameEntry(
                    id = entry.name,
                    title = "PS1: ${entry.name.replace('_', ' ')}",
                    discId = "PSX_EXE",
                    version = "1.00",
                    systemVersion = "PS1",
                    format = PspGameFormat.PSX_EXE,
                    filePath = binFile.absolutePath,
                    relativePath = "ms0:/PSP/GAME/${entry.name}/${binFile.name}",
                    sizeBytes = binFile.length(),
                  ),
                )
              }
              else -> {
                results.add(
                  PspGameEntry(
                    id = entry.name,
                    title = entry.name.replace('_', ' '),
                    discId = entry.name.take(9).uppercase(),
                    version = "1.00",
                    systemVersion = "6.61",
                    format = PspGameFormat.ELF,
                    filePath = binFile.absolutePath,
                    relativePath = "ms0:/PSP/GAME/${entry.name}/${binFile.name}",
                    sizeBytes = binFile.length(),
                  ),
                )
              }
            }
          }
        }
      } else if (entry.isFile && entry.name.endsWith(".pbp", true)) {
        parsePbpEntry(entry, "ms0:/PSP/GAME/${entry.name}", entry.nameWithoutExtension)?.let {
          results.add(it)
        }
      }
    }

    // 2. Scan ms0:/ISO/*.iso, *.cso, *.bin, *.img, *.exe (PSP + PS1 images)
    isoDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
      if (!file.isFile) return@forEach
      val lower = file.name.lowercase()
      when {
        lower.endsWith(".iso") || lower.endsWith(".cso") -> {
          val format = if (lower.endsWith(".cso")) PspGameFormat.CSO else PspGameFormat.ISO
          val discInfo = IsoCsoReader.inspectDisc(file)
          val meta = discInfo?.metadata
          if (meta != null || discInfo != null) {
            results.add(
              PspGameEntry(
                id = file.nameWithoutExtension,
                title = meta?.title ?: file.nameWithoutExtension,
                discId = meta?.discId ?: "DISC_IMAGE",
                version = meta?.discVersion ?: "1.00",
                systemVersion = meta?.systemVersion ?: "6.61",
                format = format,
                filePath = file.absolutePath,
                relativePath = "ms0:/ISO/${file.name}",
                sizeBytes = file.length(),
                iconPng = discInfo.icon0Png,
                pic1Png = discInfo.pic1Png,
                isEncryptedPrx = discInfo.isEncryptedPrx,
                isoEntries = discInfo.rootEntries,
              ),
            )
          } else {
            val psxInfo = PsxDiscReader.inspectBinOrImg(file)
            results.add(
              PspGameEntry(
                id = file.nameWithoutExtension,
                title = psxInfo.title,
                discId = psxInfo.discId,
                version = "1.00",
                systemVersion = "PS1",
                format = PspGameFormat.PS1_BIN,
                filePath = file.absolutePath,
                relativePath = "ms0:/ISO/${file.name}",
                sizeBytes = file.length(),
                isoEntries = listOfNotNull(psxInfo.bootExePath, psxInfo.systemCnfText),
              ),
            )
          }
        }
        lower.endsWith(".bin") || lower.endsWith(".img") || lower.endsWith(".exe") -> {
          val psxInfo = PsxDiscReader.inspectBinOrImg(file)
          results.add(
            PspGameEntry(
              id = file.nameWithoutExtension,
              title = psxInfo.title,
              discId = psxInfo.discId,
              version = "1.00",
              systemVersion = "PS1",
              format = if (psxInfo.isPsxExeDirect) PspGameFormat.PSX_EXE else PspGameFormat.PS1_BIN,
              filePath = file.absolutePath,
              relativePath = "ms0:/ISO/${file.name}",
              sizeBytes = file.length(),
              isoEntries = listOfNotNull(psxInfo.bootExePath, psxInfo.systemCnfText),
            ),
          )
        }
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

  suspend fun importGameFromUri(uri: Uri): Result<PspGameEntry> = withContext(Dispatchers.IO) {
    runCatching {
      ensureMemoryStickStructure()
      val fileName = resolveFileName(uri) ?: "imported_game.iso"
      val lower = fileName.lowercase()
      val targetFile: File
      when {
        lower.endsWith(".iso") || lower.endsWith(".cso") || lower.endsWith(".bin") || lower.endsWith(".img") || lower.endsWith(".cue") -> {
          targetFile = File(isoDir, fileName)
        }
        lower.endsWith(".pbp") -> {
          val folderName = fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifBlank { "HOMEBREW" }
          val subDir = File(gameDir, folderName)
          subDir.mkdirs()
          targetFile = File(subDir, "EBOOT.PBP")
        }
        lower.endsWith(".elf") || lower.endsWith(".exe") -> {
          val folderName = fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifBlank { "MIPS_APP" }
          val subDir = File(gameDir, folderName)
          subDir.mkdirs()
          targetFile = File(subDir, fileName)
        }
        else -> {
          // Inspect magic header if extension wasn't preserved
          val magic = ByteArray(8)
          context.contentResolver.openInputStream(uri)?.use { it.read(magic) }
          val isPbp = magic[0] == 0.toByte() && magic[1] == 'P'.code.toByte() && magic[2] == 'B'.code.toByte() && magic[3] == 'P'.code.toByte()
          val isElf = magic[0] == 0x7F.toByte() && magic[1] == 'E'.code.toByte() && magic[2] == 'L'.code.toByte() && magic[3] == 'F'.code.toByte()
          val isPsxExe = String(magic).startsWith("PS-X EXE")
          if (isPbp || isElf || isPsxExe) {
            val folderName = fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifBlank { "HOMEBREW" }
            val subDir = File(gameDir, folderName)
            subDir.mkdirs()
            val extName = when {
              isPbp -> "EBOOT.PBP"
              isPsxExe -> "$folderName.exe"
              else -> "$folderName.elf"
            }
            targetFile = File(subDir, extName)
          } else {
            targetFile = File(isoDir, if (lower.endsWith(".cso")) fileName else "$fileName.iso")
          }
        }
      }

      context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(targetFile).use { output ->
          input.copyTo(output, bufferSize = 64 * 1024)
        }
      } ?: error("Could not open selected file")

      val scanned = scanGames()
      scanned.firstOrNull { it.filePath == targetFile.absolutePath }
        ?: PspGameEntry(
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
          relativePath = targetFile.relativeTo(rootDir).path,
          sizeBytes = targetFile.length(),
        )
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

  suspend fun saveStateSnapshot(game: PspGameEntry, stateBytes: ByteArray, screenshotPng: ByteArray?): PspSaveEntry =
    withContext(Dispatchers.IO) {
      ensureMemoryStickStructure()
      val folderName = "${game.discId}_STATE0".replace(Regex("[^A-Za-z0-9_-]"), "_")
      val saveFolder = File(savedataDir, folderName)
      saveFolder.mkdirs()

      val sfoBytes = SfoParser.build(
        mapOf(
          "TITLE" to game.title,
          "SAVEDATA_DIRECTORY" to folderName,
          "SAVEDATA_DETAIL" to "Emulator Snapshot • ${game.discId}",
          "CATEGORY" to "MS",
        ),
      )
      File(saveFolder, "PARAM.SFO").writeBytes(sfoBytes)
      File(saveFolder, "STATE0.BIN").writeBytes(stateBytes)
      val iconBytes = screenshotPng ?: game.iconPng
      if (iconBytes != null) {
        File(saveFolder, "ICON0.PNG").writeBytes(iconBytes)
      }
      PspSaveEntry(
        folderName = folderName,
        title = game.title,
        detail = "Emulator Snapshot • ${game.discId}",
        folderPath = saveFolder.absolutePath,
        totalBytes = saveFolder.walkTopDown().filter { it.isFile }.sumOf { it.length() },
        lastModified = System.currentTimeMillis(),
        hasStateSnapshot = true,
        iconPng = iconBytes,
      )
    }

  suspend fun loadStateSnapshot(discId: String): ByteArray? = withContext(Dispatchers.IO) {
    val folderName = "${discId}_STATE0".replace(Regex("[^A-Za-z0-9_-]"), "_")
    val stateFile = File(File(savedataDir, folderName), "STATE0.BIN")
    if (stateFile.exists()) stateFile.readBytes() else null
  }

  suspend fun deleteSave(folderName: String): Boolean = withContext(Dispatchers.IO) {
    val target = File(savedataDir, folderName)
    if (target.exists() && target.parentFile == savedataDir) {
      target.deleteRecursively()
    } else {
      false
    }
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
