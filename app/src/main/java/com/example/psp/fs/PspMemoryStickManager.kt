package com.example.psp.fs

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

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

class PspMemoryStickManager(private val context: Context) {

  val rootDir: File by lazy { File(context.filesDir, "MemoryStick") }
  val pspDir: File by lazy { File(rootDir, "PSP") }
  val gameDir: File by lazy { File(pspDir, "GAME") }
  val savedataDir: File by lazy { File(pspDir, "SAVEDATA") }
  val commonDir: File by lazy { File(pspDir, "COMMON") }
  val systemDir: File by lazy { File(pspDir, "SYSTEM") }
  val themeDir: File by lazy { File(pspDir, "THEME") }
  val photoDir: File by lazy { File(pspDir, "PHOTO") }
  val musicDir: File by lazy { File(pspDir, "MUSIC") }
  val videoDir: File by lazy { File(pspDir, "VIDEO") }
  val isoDir: File by lazy { File(rootDir, "ISO") }
  val sepluginsDir: File by lazy { File(rootDir, "seplugins") }

  companion object {
    val STANDARD_PSP_FOLDERS = listOf(
      "PSP",
      "PSP/GAME",
      "PSP/SAVEDATA",
      "PSP/COMMON",
      "PSP/SYSTEM",
      "PSP/THEME",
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
        # XMB Pocket Shell Configuration
        XMB_VERSION=6.61-HLE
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
    return PspGameEntry(
      id = folderId,
      title = sfo?.title ?: folderId,
      discId = sfo?.discId ?: folderId.take(9).uppercase(),
      version = sfo?.discVersion ?: "1.00",
      systemVersion = if (isPs1) "PS1" else (sfo?.systemVersion ?: "6.61"),
      format = if (isPs1) PspGameFormat.PS1_PBP else PspGameFormat.PBP,
      filePath = file.absolutePath,
      relativePath = relPath,
      sizeBytes = file.length(),
      iconPng = parsed?.icon0Png,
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
