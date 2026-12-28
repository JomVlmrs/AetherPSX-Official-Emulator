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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.psp.fs.PspMemoryStickManager
import com.example.psp.xmb.ActiveOverlay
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
          activePalette = state.themePalette,
          onSelect = onSelectTheme,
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
  activePalette: XmbThemePalette,
  onSelect: (XmbThemePalette) -> Unit,
  onDismiss: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    OverlayHeader(
      title = "XMB Wave Theme Settings",
      subtitle = "ms0:/PSP/THEME • Select background wave palette",
      onClose = onDismiss,
    )
    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(max = 360.dp)
        .padding(horizontal = 16.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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
