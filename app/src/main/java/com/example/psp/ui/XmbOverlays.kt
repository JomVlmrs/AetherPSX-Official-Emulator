package com.example.psp.ui

import android.graphics.BitmapFactory
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.psp.fs.PspMemoryStickManager
import com.example.psp.xmb.ActiveOverlay
import com.example.psp.xmb.FirmwareType
import com.example.psp.xmb.XmbThemePalette
import com.example.psp.xmb.XmbUiState
import java.io.File

@Composable
fun XmbOverlayHost(
  state: XmbUiState,
  onDismiss: () -> Unit,
  onNavigateExplorer: (String) -> Unit,
  onNavigateExplorerUp: () -> Unit,
  onExportPspFolder: () -> Unit,
  onImportGame: () -> Unit,
  onInstallXmbPackage: () -> Unit,
  onSelectTheme: (XmbThemePalette) -> Unit,
  onLaunchGame: (com.example.psp.fs.PspGameEntry) -> Unit,
  onDeleteSave: (String) -> Unit,
  onDownloadSonyUpdate: () -> Unit = {},
  onSelectFirmware: (FirmwareType) -> Unit = {},
  onImportOfficialFirmware: () -> Unit = {},
  onImportCustomFirmware: () -> Unit = {},
  onSaveXmbToFirmware: () -> Unit = {},
  onOpenFirmwareManager: () -> Unit = {},
  onCycleCpuClockXmb: () -> Unit = {},
  onCycleCpuClockGame: () -> Unit = {},
  onCycleUmdIsoMode: () -> Unit = {},
  onCycleUsbDevice: () -> Unit = {},
  onRebootVsh: () -> Unit = {},
  onImportIconPack: () -> Unit = {},
  onClearIconPack: () -> Unit = {},
) {
  val overlay = state.activeOverlay
  if (overlay is ActiveOverlay.None) return

  BackHandler {
    if (overlay is ActiveOverlay.MemoryStickExplorer && state.explorerPath.isNotEmpty()) {
      onNavigateExplorerUp()
    } else {
      onDismiss()
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black.copy(alpha = 0.72f))
      .clickable(onClick = onDismiss)
      .padding(horizontal = 16.dp, vertical = 24.dp),
    contentAlignment = Alignment.Center,
  ) {
    Card(
      modifier = Modifier
        .widthIn(max = 620.dp)
        .fillMaxWidth()
        .clickable(enabled = false, onClick = {}),
      shape = RoundedCornerShape(20.dp),
      colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
      ),
      border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
      when (overlay) {
        ActiveOverlay.SystemUpdateDialog -> SystemUpdateDialogContent(
          state = state,
          onDownloadFromNetwork = onDownloadSonyUpdate,
          onLaunchUpdateGame = {
            val updateGame = state.games.firstOrNull { it.discId == "MSTKUPDATE" || it.relativePath.contains("UPDATE", true) }
            if (updateGame != null) {
              onLaunchGame(updateGame)
            } else {
              onDownloadSonyUpdate()
            }
          },
          onDismiss = onDismiss,
        )
        ActiveOverlay.SystemInformation -> SystemInformationContent(
          state = state,
          onDismiss = onDismiss,
        )
        ActiveOverlay.FirmwareManager -> FirmwareManagerContent(
          state = state,
          onSelectFirmware = onSelectFirmware,
          onImportOfficialFirmware = onImportOfficialFirmware,
          onImportCustomFirmware = onImportCustomFirmware,
          onSaveXmbToFirmware = onSaveXmbToFirmware,
          onDownloadOfficialUpdate = onDownloadSonyUpdate,
          onLaunchFirmware = { folderName ->
            val fwGame = state.games.firstOrNull {
              it.relativePath.contains("/$folderName/", ignoreCase = true) ||
                it.id.equals(folderName, ignoreCase = true)
            }
            if (fwGame != null) onLaunchGame(fwGame)
          },
          onDismiss = onDismiss,
        )
        ActiveOverlay.CfwVshMenu -> CfwVshMenuContent(
          state = state,
          onCycleCpuClockXmb = onCycleCpuClockXmb,
          onCycleCpuClockGame = onCycleCpuClockGame,
          onCycleUmdIsoMode = onCycleUmdIsoMode,
          onCycleUsbDevice = onCycleUsbDevice,
          onOpenRecovery = onOpenFirmwareManager,
          onRebootVsh = onRebootVsh,
          onDismiss = onDismiss,
        )
        ActiveOverlay.MemoryStickExplorer -> MemoryStickExplorerContent(
          state = state,
          onDismiss = onDismiss,
          onOpenFolder = onNavigateExplorer,
          onUp = onNavigateExplorerUp,
          onExport = onExportPspFolder,
          onImportGame = onImportGame,
        )
        ActiveOverlay.XmbPackageInstaller -> XmbPackageInstallerContent(
          state = state,
          onInstall = onInstallXmbPackage,
          onDismiss = onDismiss,
        )
        ActiveOverlay.ThemePicker -> ThemePickerContent(
          state = state,
          activePalette = state.themePalette,
          onSelect = onSelectTheme,
          onImportIconPack = onImportIconPack,
          onClearIconPack = onClearIconPack,
          onDismiss = onDismiss,
        )
        is ActiveOverlay.PhotoPreview -> PhotoPreviewContent(
          filePath = overlay.media.filePath,
          title = overlay.media.name,
          onDismiss = onDismiss,
        )
        is ActiveOverlay.VideoPreview -> VideoPreviewContent(
          filePath = overlay.media.filePath,
          title = overlay.media.name,
          onDismiss = onDismiss,
        )
        is ActiveOverlay.GameInspector -> GameInspectorContent(
          game = overlay.game,
          onLaunch = { onLaunchGame(overlay.game) },
          onDismiss = onDismiss,
        )
        is ActiveOverlay.SaveOptions -> SaveOptionsContent(
          save = overlay.save,
          onDelete = { onDeleteSave(overlay.save.folderName) },
          onDismiss = onDismiss,
        )
        ActiveOverlay.None -> Unit
      }
    }
  }
}

@Composable
private fun OverlayHeader(
  title: String,
  subtitle: String,
  onBack: (() -> Unit)? = null,
  onClose: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 16.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (onBack != null) {
      IconButton(
        onClick = onBack,
        modifier = Modifier.testTag("overlay_back_button"),
      ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
      }
      Spacer(Modifier.width(4.dp))
    }
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
      Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
    IconButton(
      onClick = onClose,
      modifier = Modifier.testTag("overlay_close_button"),
    ) {
      Icon(Icons.Default.Close, contentDescription = "Close")
    }
  }
}

@Composable
private fun MemoryStickExplorerContent(
  state: XmbUiState,
  onDismiss: () -> Unit,
  onOpenFolder: (String) -> Unit,
  onUp: () -> Unit,
  onExport: () -> Unit,
  onImportGame: () -> Unit,
) {
  val displayPath = if (state.explorerPath.isEmpty()) "ms0:/" else "ms0:/${state.explorerPath}/"
  Column(modifier = Modifier.fillMaxWidth()) {
    OverlayHeader(
      title = "Memory Stick™ Directory",
      subtitle = "$displayPath • ${(state.memoryStickUsedBytes / 1024).coerceAtLeast(1)} KB used",
      onBack = if (state.explorerPath.isNotEmpty()) onUp else null,
      onClose = onDismiss,
    )

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Button(
        onClick = onExport,
        modifier = Modifier.weight(1f).testTag("explorer_select_dir_button"),
      ) {
        Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Select Directory", maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      OutlinedButton(
        onClick = onExport,
        modifier = Modifier.weight(1f).testTag("explorer_export_psp_button"),
      ) {
        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Mirror PSP/ Tree", maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }

    Spacer(Modifier.height(12.dp))

    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 220.dp, max = 380.dp)
        .padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      items(state.explorerNodes, key = { it.relativePath }) { node ->
        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("explorer_node_${node.name}")
            .clickable(enabled = node.isDirectory) {
              onOpenFolder(node.relativePath)
            },
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = if (node.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
              contentDescription = null,
              tint = if (node.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                node.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                if (node.isDirectory) "${node.childrenCount} item(s)" else "${node.sizeBytes} bytes",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }

    Spacer(Modifier.height(12.dp))
    Text(
      text = "Standard layout: ${PspMemoryStickManager.STANDARD_PSP_FOLDERS.joinToString(", ")}",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
  }
}

@Composable
private fun XmbPackageInstallerContent(
  state: XmbUiState,
  onInstall: () -> Unit,
  onDismiss: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    OverlayHeader(
      title = "XMB System & Theme Installer",
      subtitle = "XMB Pocket Core 6.61 (Open-Source HLE Shell)",
      onClose = onDismiss,
    )

    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      val components = listOf(
        "Silk Wave XMB Shader & Audio Synth" to "ms0:/PSP/SYSTEM/XMB_SHELL.CFG",
        "Official PSP Memory Stick Hierarchy" to "PSP/GAME, SAVEDATA, COMMON, SYSTEM, THEME, PHOTO, MUSIC, VIDEO, ISO",
        "MIPS R4000 Homebrew Pack (3 EBOOT.PBP titles)" to "Neon Drift, Cyber Paddle DX, WaveBench 64",
        "ISO-9660 / CISO / PBP / PARAM.SFO Parser" to "Extracts real ICON0.PNG, PIC1.PNG & ELF binaries",
      )
      components.forEach { (name, desc) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(10.dp))
          Column {
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(desc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }

      if (state.isBusy) {
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
          progress = { state.installProgress },
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
        )
      }

      Spacer(Modifier.height(6.dp))
      Button(
        onClick = onInstall,
        enabled = !state.isBusy,
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("install_xmb_package_button"),
      ) {
        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (state.xmbPackageInstalled) "Verify / Reinstall XMB & PSP Folders" else "Install XMB & PSP Folders")
      }
      Spacer(Modifier.height(8.dp))
    }
  }
}



@Composable
private fun ThemePickerContent(
  state: XmbUiState,
  activePalette: XmbThemePalette,
  onSelect: (XmbThemePalette) -> Unit,
  onImportIconPack: () -> Unit,
  onClearIconPack: () -> Unit,
  onDismiss: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    OverlayHeader(
      title = "XMB Theme & Icon Pack",
      subtitle = "ms0:/PSP/THEME • Wave colors & custom icon ZIP packs",
      onClose = onDismiss,
    )
    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(max = 420.dp)
        .padding(horizontal = 16.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      item {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
          border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "XMB Icon Pack: ${state.customIconPackName ?: "Original XMB+ (White)"}",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
              color = Color.White,
            )
            Text(
              text = "Supports Original_XMB_by_innercy_white.zip or any PSP icon pack ZIP containing PNG/JPG/BMP icons or topmenu_plugin.rco.",
              style = MaterialTheme.typography.labelSmall,
              color = Color.White.copy(alpha = 0.72f),
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = onImportIconPack,
                enabled = !state.isBusy,
                modifier = Modifier
                  .weight(1f)
                  .height(48.dp)
                  .testTag("import_icon_pack_button"),
              ) {
                Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import Icon ZIP", maxLines = 1)
              }
              if (state.customIconPackName != null) {
                OutlinedButton(
                  onClick = onClearIconPack,
                  enabled = !state.isBusy,
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("reset_icon_pack_button"),
                ) {
                  Text("Reset")
                }
              }
            }
          }
        }
      }
      items(XmbThemePalette.entries) { palette ->
        val selected = palette == activePalette
        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("theme_option_${palette.id}")
            .clickable { onSelect(palette) },
          shape = RoundedCornerShape(12.dp),
          color = if (selected) palette.midColor else MaterialTheme.colorScheme.surfaceVariant,
          border = if (selected) androidx.compose.foundation.BorderStroke(1.5.dp, palette.ribbonColor) else null,
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(palette.ribbonColor)
                .border(2.dp, Color.White.copy(alpha = 0.6f), CircleShape),
            )
            Spacer(Modifier.width(12.dp))
            Text(palette.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (selected) {
              Icon(Icons.Default.CheckCircle, contentDescription = "Active", tint = palette.ribbonColor)
            }
          }
        }
      }
    }
    Spacer(Modifier.height(12.dp))
  }
}

@Composable
private fun PhotoPreviewContent(
  filePath: String,
  title: String,
  onDismiss: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    OverlayHeader(title = title, subtitle = "ms0:/PSP/PHOTO", onClose = onDismiss)
    AsyncImage(
      model = File(filePath),
      contentDescription = title,
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(16f / 9f)
        .padding(horizontal = 16.dp)
        .clip(RoundedCornerShape(12.dp)),
      contentScale = ContentScale.Fit,
    )
    Spacer(Modifier.height(16.dp))
  }
}

@Composable
private fun VideoPreviewContent(
  filePath: String,
  title: String,
  onDismiss: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    OverlayHeader(title = title, subtitle = "ms0:/PSP/VIDEO", onClose = onDismiss)
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(16f / 9f)
        .padding(horizontal = 16.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(Color.Black),
    ) {
      AndroidView(
        factory = { ctx ->
          VideoView(ctx).apply {
            setVideoPath(filePath)
            val ctrl = MediaController(ctx)
            ctrl.setAnchorView(this)
            setMediaController(ctrl)
            start()
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    }
    Spacer(Modifier.height(16.dp))
  }
}

@Composable
private fun GameInspectorContent(
  game: com.example.psp.fs.PspGameEntry,
  onLaunch: () -> Unit,
  onDismiss: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    OverlayHeader(
      title = game.title,
      subtitle = "${game.discId} • ${game.format.name} • v${game.version}",
      onClose = onDismiss,
    )
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (game.iconPng != null) {
        val bmp = remember(game.iconPng) { BitmapFactory.decodeByteArray(game.iconPng, 0, game.iconPng.size) }
        if (bmp != null) {
          Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = game.title,
            modifier = Modifier
              .size(width = 160.dp, height = 88.dp)
              .clip(RoundedCornerShape(10.dp)),
            contentScale = ContentScale.Crop,
          )
        }
      }
      Text("Path: ${game.relativePath}", style = MaterialTheme.typography.labelMedium)
      Text("Size: ${(game.sizeBytes / 1024).coerceAtLeast(1)} KB • Firmware Req: ${game.systemVersion}", style = MaterialTheme.typography.bodyMedium)
      if (game.isEncryptedPrx) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = Color(0x33FFB84D),
        ) {
          Text(
            text = "Notice: This disc image contains an encrypted ~PSP PRX binary. Our pure-Kotlin MIPS HLE interpreter runs unencrypted ELF/PBP homebrew and unencrypted MIPS binaries directly, and displays full ISO/SFO diagnostics for encrypted commercial UMDs.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFFFD488),
            modifier = Modifier.padding(10.dp),
          )
        }
      }
      if (game.isoEntries.isNotEmpty()) {
        Text(
          text = "ISO-9660 Tree: ${game.isoEntries.take(8).joinToString(", ")}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Spacer(Modifier.height(4.dp))
      Button(
        onClick = onLaunch,
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("inspector_launch_button"),
      ) {
        Icon(Icons.Default.PlayArrow, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Boot in Emulator")
      }
      Spacer(Modifier.height(12.dp))
    }
  }
}

@Composable
private fun SaveOptionsContent(
  save: com.example.psp.fs.PspSaveEntry,
  onDelete: () -> Unit,
  onDismiss: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    OverlayHeader(
      title = save.title,
      subtitle = "ms0:/PSP/SAVEDATA/${save.folderName}",
      onClose = onDismiss,
    )
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Save, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Column {
          Text(save.detail, style = MaterialTheme.typography.bodyLarge)
          Text(
            "Size: ${(save.totalBytes / 1024).coerceAtLeast(1)} KB • State Snapshot: ${if (save.hasStateSnapshot) "Available" else "PARAM.SFO only"}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      Button(
        onClick = onDelete,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("delete_save_button"),
      ) {
        Icon(Icons.Default.Delete, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Delete Save Data")
      }
      Spacer(Modifier.height(12.dp))
    }
  }
}

@Composable
private fun SystemUpdateDialogContent(
  state: XmbUiState,
  onDownloadFromNetwork: () -> Unit,
  onLaunchUpdateGame: () -> Unit,
  onDismiss: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
    OverlayHeader(
      title = "System Update",
      subtitle = "System Software Version 6.61 • Sony Computer Entertainment Inc.",
      onClose = onDismiss,
    )
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Text(
        text = "Select how you would like to update your PSP system software:",
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White.copy(alpha = 0.85f),
      )

      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .clickable(onClick = onLaunchUpdateGame),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
      ) {
        Row(
          modifier = Modifier.padding(14.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text("Update via Storage Media", style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text("Launch ms0:/PSP/GAME/UPDATE/EBOOT.PBP in official updater mode", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f))
          }
        }
      }

      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .clickable(enabled = !state.isBusy, onClick = onDownloadFromNetwork),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Row(
          modifier = Modifier.padding(14.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.Default.Download, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
          Spacer(Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text("Update via Internet (Official 32.5MB)", style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text("du01.psp.update.playstation.org/update/psp/.../EBOOT.PBP", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f))
          }
        }
      }

      if (state.isBusy) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Downloading official update from playstation.org...", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
          LinearProgressIndicator(progress = { state.installProgress }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)))
        }
      }
    }
  }
}

@Composable
private fun SystemInformationContent(
  state: XmbUiState,
  onDismiss: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
    OverlayHeader(
      title = "System Information",
      subtitle = "PlayStation®Portable System Software Settings",
      onClose = onDismiss,
    )
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp, vertical = 6.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      InfoRow(
        label = "System Software",
        value = if (state.activeFirmware.isCustom) {
          "${state.xmbFirmwareVersion} (CFW)"
        } else {
          "Version ${state.xmbFirmwareVersion}"
        },
      )
      InfoRow(label = "Firmware Mode", value = if (state.activeFirmware.isCustom) "Custom Firmware" else "Official Sony")
      InfoRow(label = "XMB Theme Profile", value = state.themePalette.displayName)
      InfoRow(label = "Nickname", value = "PSP-3000")
      InfoRow(label = "MAC Address", value = "00:01:4A:8D:2E:6B")
      InfoRow(label = "Memory Stick™ Free Space", value = "${(state.memoryStickUsedBytes / 1024).coerceAtLeast(1)} KB used • 28 GB free")
      InfoRow(label = "Model", value = "PSP-3001 Piano Black / Ice Silver")
    }
  }
}

@Composable
private fun InfoRow(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.65f))
    Text(value, style = MaterialTheme.typography.titleSmall, color = Color.White)
  }
}

@Composable
private fun FirmwareManagerContent(
  state: XmbUiState,
  onSelectFirmware: (FirmwareType) -> Unit,
  onImportOfficialFirmware: () -> Unit,
  onImportCustomFirmware: () -> Unit,
  onSaveXmbToFirmware: () -> Unit,
  onDownloadOfficialUpdate: () -> Unit,
  onLaunchFirmware: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(max = 560.dp)
      .padding(bottom = 12.dp),
  ) {
    OverlayHeader(
      title = "Firmware Manager (OFW / CFW)",
      subtitle = "Active: ${state.xmbFirmwareVersion} • Import & embed current XMB",
      onClose = onDismiss,
    )

    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      item {
        // Active firmware summary banner with icon
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = if (state.activeFirmware.isCustom) {
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
          } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
          },
          border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (state.activeFirmware.isCustom) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
          ),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val fwIcon = state.activeFirmwareIconPng?.let { bytes ->
              remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            }
            if (fwIcon != null) {
              Image(
                bitmap = fwIcon.asImageBitmap(),
                contentDescription = "Active firmware icon",
                modifier = Modifier
                  .width(64.dp)
                  .height(36.dp)
                  .clip(RoundedCornerShape(6.dp)),
                contentScale = ContentScale.Crop,
              )
            } else {
              Box(
                modifier = Modifier
                  .size(44.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = if (state.activeFirmware.isCustom) Icons.Default.Memory else Icons.Default.SystemUpdate,
                  contentDescription = null,
                  tint = Color.White,
                )
              }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (state.activeFirmware.isCustom) "CUSTOM FIRMWARE ACTIVE" else "OFFICIAL FIRMWARE ACTIVE",
                style = MaterialTheme.typography.labelSmall,
                color = if (state.activeFirmware.isCustom) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = state.xmbFirmwareVersion,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "XMB Theme: ${state.themePalette.displayName} • ms0:/PSP/GAME/${state.activeFirmware.folderName}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }

      item {
        Text(
          text = "Import Firmware (bundles current XMB into firmware file)",
          style = MaterialTheme.typography.labelLarge,
          color = Color.White.copy(alpha = 0.9f),
          modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(6.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = onImportOfficialFirmware,
            enabled = !state.isBusy,
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("import_official_fw_button"),
          ) {
            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Import OFW", maxLines = 1)
          }
          Button(
            onClick = onImportCustomFirmware,
            enabled = !state.isBusy,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("import_custom_fw_button"),
          ) {
            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Import CFW", maxLines = 1)
          }
        }
        Spacer(Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = onSaveXmbToFirmware,
            enabled = !state.isBusy,
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("save_xmb_to_fw_button"),
          ) {
            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Save XMB to FW", maxLines = 1)
          }
          OutlinedButton(
            onClick = onDownloadOfficialUpdate,
            enabled = !state.isBusy,
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("download_ofw_661_button"),
          ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Get 6.61 OFW", maxLines = 1)
          }
        }
      }

      if (state.isBusy) {
        item {
          LinearProgressIndicator(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(6.dp)),
          )
        }
      }

      item {
        HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 4.dp))
        Text(
          text = "Switch Official / Custom Firmware",
          style = MaterialTheme.typography.labelLarge,
          color = Color.White.copy(alpha = 0.9f),
        )
      }

      items(FirmwareType.entries.filter { it != FirmwareType.CUSTOM_IMPORTED }) { fw ->
        val isActive = state.activeFirmware == fw
        val installedRecord = state.importedFirmwares.firstOrNull {
          it.id == fw.id || it.folderName.equals(fw.folderName, ignoreCase = true)
        }
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = if (isActive) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
          } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
          },
          border = androidx.compose.foundation.BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
          ),
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(enabled = !state.isBusy) { onSelectFirmware(fw) }
            .testTag("fw_option_${fw.id}"),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(fw.displayName, style = MaterialTheme.typography.titleSmall, color = Color.White, fontWeight = FontWeight.SemiBold)
                Surface(
                  shape = RoundedCornerShape(4.dp),
                  color = if (fw.isCustom) Color(0xFF00B894).copy(alpha = 0.25f) else Color(0xFF0984E3).copy(alpha = 0.25f),
                ) {
                  Text(
                    text = if (fw.isCustom) "CFW" else "OFW",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (fw.isCustom) Color(0xFF55EFC4) else Color(0xFF74B9FF),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                  )
                }
              }
              Text(
                text = fw.description,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.68f),
                maxLines = 2,
              )
              if (installedRecord != null) {
                Text(
                  text = "${installedRecord.relativePath} • ${(installedRecord.sizeBytes / 1024).coerceAtLeast(1)} KB" +
                    if (installedRecord.hasEmbeddedXmb) " • XMB Embedded" else "",
                  style = MaterialTheme.typography.labelSmall,
                  color = Color(0xFF64F4FF),
                )
              }
            }
            if (isActive) {
              Icon(Icons.Default.CheckCircle, contentDescription = "Active", tint = MaterialTheme.colorScheme.tertiary)
            }
          }
        }
      }

      if (state.importedFirmwares.isNotEmpty()) {
        item {
          HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 4.dp))
          Text(
            text = "Installed Firmware Files (ms0:/PSP/GAME)",
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = 0.9f),
          )
        }
        items(state.importedFirmwares) { rec ->
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier
              .fillMaxWidth()
              .clickable { onLaunchFirmware(rec.folderName) },
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(rec.title, style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                  text = "${rec.relativePath} • ${if (rec.isCustom) "CFW" else "OFW"} • ${if (rec.hasEmbeddedXmb) "XMB: ${rec.xmbThemeName ?: "Synced"}" else "No XMB profile"}",
                  style = MaterialTheme.typography.labelSmall,
                  color = Color.White.copy(alpha = 0.65f),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Icon(Icons.Default.PlayArrow, contentDescription = "Launch updater", tint = MaterialTheme.colorScheme.primary)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CfwVshMenuContent(
  state: XmbUiState,
  onCycleCpuClockXmb: () -> Unit,
  onCycleCpuClockGame: () -> Unit,
  onCycleUmdIsoMode: () -> Unit,
  onCycleUsbDevice: () -> Unit,
  onOpenRecovery: () -> Unit,
  onRebootVsh: () -> Unit,
  onDismiss: () -> Unit,
) {
  // Authentic translucent black/blue PSP PRO/LME/ARK VSH Menu
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .background(Color(0xFF0A1931).copy(alpha = 0.94f))
      .border(1.5.dp, Color(0xFF4FD1FF).copy(alpha = 0.7f), RoundedCornerShape(20.dp))
      .padding(horizontal = 20.dp, vertical = 18.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(
      text = "${state.xmbFirmwareVersion.uppercase()} VSH MENU",
      style = MaterialTheme.typography.titleMedium,
      fontFamily = FontFamily.Monospace,
      fontWeight = FontWeight.Bold,
      color = Color(0xFF4FD1FF),
      letterSpacing = 1.sp,
    )
    Text(
      text = "Tap any row to cycle value • SELECT opens VSH on CFW",
      style = MaterialTheme.typography.labelSmall,
      color = Color.White.copy(alpha = 0.65f),
    )
    Spacer(Modifier.height(4.dp))
    VshMenuRow(label = "CPU CLOCK XMB", value = state.cpuClockXmb, testTag = "vsh_cpu_xmb", onClick = onCycleCpuClockXmb)
    VshMenuRow(label = "CPU CLOCK GAME", value = state.cpuClockGame, testTag = "vsh_cpu_game", onClick = onCycleCpuClockGame)
    VshMenuRow(label = "USB DEVICE", value = state.usbDevice, testTag = "vsh_usb_dev", onClick = onCycleUsbDevice)
    VshMenuRow(label = "UMD ISO MODE", value = state.umdIsoMode, testTag = "vsh_umd_mode", onClick = onCycleUmdIsoMode)
    HorizontalDivider(color = Color.White.copy(alpha = 0.14f), modifier = Modifier.padding(vertical = 4.dp))
    VshMenuRow(label = "RECOVERY MENU ->", value = "Firmware Mgr", testTag = "vsh_recovery", onClick = onOpenRecovery)
    VshMenuRow(label = "RESET VSH", value = "Reboot XMB", testTag = "vsh_reset", onClick = onRebootVsh)
    VshMenuRow(label = "EXIT", value = "Close", testTag = "vsh_exit", onClick = onDismiss)
  }
}

@Composable
private fun VshMenuRow(
  label: String,
  value: String,
  testTag: String,
  onClick: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(8.dp),
    color = Color.White.copy(alpha = 0.08f),
    modifier = Modifier
      .fillMaxWidth()
      .minimumInteractiveComponentSize()
      .clickable(onClick = onClick)
      .testTag(testTag),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = label,
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = Color.White,
      )
      Text(
        text = value,
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        color = Color(0xFF64F4FF),
      )
    }
  }
}
