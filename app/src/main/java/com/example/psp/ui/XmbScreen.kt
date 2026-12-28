package com.example.psp.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.psp.fs.PspGameEntry
import com.example.psp.xmb.XmbActionType
import com.example.psp.xmb.XmbCategory
import com.example.psp.xmb.XmbItem
import com.example.psp.xmb.XmbUiState
import com.example.psp.xmb.XmbWaveBackground
import com.example.ui.theme.PspCircleRed
import com.example.ui.theme.PspCrossBlue
import com.example.ui.theme.PspSquarePink
import com.example.ui.theme.PspTriangleGreen
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun XmbScreen(
  state: XmbUiState,
  itemsForCategory: (XmbCategory) -> List<XmbItem>,
  onSelectCategory: (Int) -> Unit,
  onMoveHorizontal: (Int) -> Unit,
  onSelectItem: (XmbCategory, Int) -> Unit,
  onMoveVertical: (Int) -> Unit,
  onActivateItem: (XmbItem) -> Unit,
  onActivateCurrent: () -> Unit,
  onInspectGame: (PspGameEntry) -> Unit,
  onOpenMemoryStick: () -> Unit,
  onToggleMusic: (com.example.psp.fs.PspMediaEntry) -> Unit,
  onStopMusic: () -> Unit,
  onDismissOverlay: () -> Unit,
  onNavigateExplorer: (String) -> Unit,
  onNavigateExplorerUp: () -> Unit,
  onExportPspFolder: () -> Unit,
  onImportGame: () -> Unit,
  onInstallXmbPackage: () -> Unit,
  onSelectTheme: (com.example.psp.xmb.XmbThemePalette) -> Unit,
  onLaunchGame: (PspGameEntry) -> Unit,
  onDeleteSave: (String) -> Unit,
) {
  val activeCategory = XmbCategory.entries[state.selectedCategoryIndex]
  val items = itemsForCategory(activeCategory)
  val selectedItemIndex = (state.selectedItemIndices[activeCategory] ?: 0)
    .coerceIn(0, (items.size - 1).coerceAtLeast(0))
  val focusedItem = items.getOrNull(selectedItemIndex)
  val focusedGame = (focusedItem as? XmbItem.GameItem)?.game

  var dragAccumulator by remember { mutableFloatStateOf(0f) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .pointerInput(Unit) {
        detectHorizontalDragGestures(
          onDragEnd = { dragAccumulator = 0f },
          onHorizontalDrag = { _, dragAmount ->
            dragAccumulator += dragAmount
            if (dragAccumulator > 90f) {
              onMoveHorizontal(-1)
              dragAccumulator = 0f
            } else if (dragAccumulator < -90f) {
              onMoveHorizontal(1)
              dragAccumulator = 0f
            }
          },
        )
      },
  ) {
    // 1. Live PSP XMB Silk Wave Background
    XmbWaveBackground(palette = state.themePalette)

    // 2. Game PIC1.PNG Wallpaper Crossfade when a game is focused
    val pic1Bytes = focusedGame?.pic1Png
    if (pic1Bytes != null) {
      val pic1Bmp = remember(pic1Bytes) { BitmapFactory.decodeByteArray(pic1Bytes, 0, pic1Bytes.size) }
      if (pic1Bmp != null) {
        Image(
          bitmap = pic1Bmp.asImageBitmap(),
          contentDescription = null,
          modifier = Modifier
            .fillMaxSize()
            .alpha(0.32f),
          contentScale = ContentScale.Crop,
        )
      }
    }

    // Readability scrim
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors = listOf(
              Color.Black.copy(alpha = 0.42f),
              Color.Black.copy(alpha = 0.14f),
              Color.Black.copy(alpha = 0.56f),
            ),
          ),
        ),
    )

    // 3. Main XMB Shell Layout
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding(),
    ) {
      // Top Status Bar (Clock, Battery, Memory Stick Pill)
      XmbStatusBar(
        firmwareVersion = state.xmbFirmwareVersion,
        usedKb = (state.memoryStickUsedBytes / 1024).coerceAtLeast(1),
        playingAudio = state.playingAudio,
        isAudioPlaying = state.isAudioPlaying,
        onToggleAudio = { state.playingAudio?.let(onToggleMusic) },
        onStopAudio = onStopMusic,
        onOpenMemoryStick = onOpenMemoryStick,
      )

      // Horizontal XMB Category Crossbar
      XmbCategoryBar(
        selectedIndex = state.selectedCategoryIndex,
        accentColor = state.themePalette.ribbonColor,
        onSelectCategory = onSelectCategory,
      )

      // Vertical XMB Sub-menu List
      val listState = rememberLazyListState()
      LaunchedEffect(activeCategory, selectedItemIndex) {
        if (items.isNotEmpty()) {
          listState.animateScrollToItem(selectedItemIndex.coerceAtMost(items.lastIndex))
        }
      }

      LazyColumn(
        state = listState,
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        itemsIndexed(items, key = { _, item -> item.id }) { idx, item ->
          val isSelected = idx == selectedItemIndex
          XmbVerticalRow(
            item = item,
            isSelected = isSelected,
            accentColor = state.themePalette.ribbonColor,
            onClick = {
              if (isSelected) {
                onActivateItem(item)
              } else {
                onSelectItem(activeCategory, idx)
                onActivateItem(item)
              }
            },
            onInspectGame = {
              if (item is XmbItem.GameItem) onInspectGame(item.game)
            },
          )
        }
      }

      // Bottom Handheld XMB Control Strip (D-Pad nav + PSP Action Hints)
      XmbBottomNavBar(
        canInspect = focusedGame != null,
        onLeft = { onMoveHorizontal(-1) },
        onRight = { onMoveHorizontal(1) },
        onUp = { onMoveVertical(-1) },
        onDown = { onMoveVertical(1) },
        onConfirm = onActivateCurrent,
        onInspect = { focusedGame?.let(onInspectGame) },
        onMemoryStick = onOpenMemoryStick,
      )
    }

    // 4. Overlays (Memory Stick Explorer, Package Installer, Theme Picker, Inspector, Media)
    XmbOverlayHost(
      state = state,
      onDismiss = onDismissOverlay,
      onNavigateExplorer = onNavigateExplorer,
      onNavigateExplorerUp = onNavigateExplorerUp,
      onExportPspFolder = onExportPspFolder,
      onImportGame = onImportGame,
      onInstallXmbPackage = onInstallXmbPackage,
      onSelectTheme = onSelectTheme,
      onLaunchGame = onLaunchGame,
      onDeleteSave = onDeleteSave,
    )

    // 5. PSP Gameboot Splash Banner
    // 5. Authentic PSP Gameboot Splash Sequence
    AnimatedVisibility(
      visible = state.showGamebootBanner != null,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      val bootGame = state.showGamebootBanner
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black),
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
            text = "PSP™",
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            letterSpacing = 8.sp,
          )
          Spacer(Modifier.height(6.dp))
          Text(
            text = "Sony Computer Entertainment Inc.",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.65f),
            letterSpacing = 2.sp,
          )
          Spacer(Modifier.height(20.dp))
          Text(
            text = bootGame?.title ?: "Booting Software...",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = state.themePalette.ribbonColor,
          )
          Spacer(Modifier.height(4.dp))
          Text(
            text = "${bootGame?.discId ?: ""} • ${bootGame?.relativePath ?: ""}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.5f),
          )
        }
      }
    }

    // 6. Coldboot XMB Intro Splash
    AnimatedVisibility(
      visible = state.showColdboot,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color(0xFF040814)),
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
            text = "XMB POCKET",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Light,
            color = Color.White,
            letterSpacing = 5.sp,
          )
          Spacer(Modifier.height(8.dp))
          Text(
            text = "6.61 HLE • Memory Stick™ Ready",
            style = MaterialTheme.typography.labelMedium,
            color = state.themePalette.ribbonColor,
          )
        }
      }
    }
  }
}

@Composable
private fun XmbStatusBar(
  firmwareVersion: String,
  usedKb: Long,
  playingAudio: com.example.psp.fs.PspMediaEntry?,
  isAudioPlaying: Boolean,
  onToggleAudio: () -> Unit,
  onStopAudio: () -> Unit,
  onOpenMemoryStick: () -> Unit,
) {
  val context = LocalContext.current
  var timeText by remember { mutableStateOf("") }
  val batteryPct = remember { readBatteryPct(context) }

  LaunchedEffect(Unit) {
    val fmt = SimpleDateFormat("M/d  HH:mm", Locale.getDefault())
    while (true) {
      timeText = fmt.format(Date())
      delay(10_000L)
    }
  }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 16.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Surface(
      shape = RoundedCornerShape(999.dp),
      color = Color.White.copy(alpha = 0.10f),
      modifier = Modifier
        .testTag("status_ms_button")
        .clickable(onClick = onOpenMemoryStick),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(Icons.Default.SdStorage, contentDescription = "Memory Stick", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
          text = "ms0:/  ${usedKb}KB",
          style = MaterialTheme.typography.labelMedium,
          color = Color.White,
        )
      }
    }

    Spacer(Modifier.weight(1f))

    if (playingAudio != null) {
      Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
        modifier = Modifier.padding(end = 8.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp)) {
          Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(14.dp))
          Spacer(Modifier.width(4.dp))
          Text(
            playingAudio.name.take(12),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
          )
          IconButton(onClick = onToggleAudio) {
            Icon(
              if (isAudioPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
              contentDescription = "Toggle audio",
              modifier = Modifier.size(16.dp),
            )
          }
          IconButton(onClick = onStopAudio) {
            Icon(Icons.Default.Stop, contentDescription = "Stop audio", modifier = Modifier.size(16.dp))
          }
        }
      }
    }

    Text(
      text = "$firmwareVersion  $timeText",
      style = MaterialTheme.typography.labelMedium,
      color = Color.White.copy(alpha = 0.90f),
    )
    Spacer(Modifier.width(8.dp))
    Icon(
      Icons.Default.BatteryChargingFull,
      contentDescription = "Battery $batteryPct%",
      tint = Color.White.copy(alpha = 0.85f),
      modifier = Modifier.size(18.dp),
    )
    Text(
      text = "$batteryPct%",
      style = MaterialTheme.typography.labelSmall,
      color = Color.White.copy(alpha = 0.85f),
    )
  }
}

@Composable
private fun XmbCategoryBar(
  selectedIndex: Int,
  accentColor: Color,
  onSelectCategory: (Int) -> Unit,
) {
  val listState = rememberLazyListState()
  LaunchedEffect(selectedIndex) {
    listState.animateScrollToItem(selectedIndex)
  }

  LazyRow(
    state = listState,
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 8.dp),
    contentPadding = PaddingValues(horizontal = 24.dp),
    horizontalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    itemsIndexed(XmbCategory.entries) { idx, category ->
      val selected = idx == selectedIndex
      val scale by animateFloatAsState(
        targetValue = if (selected) 1.12f else 0.90f,
        animationSpec = spring(),
        label = "xmb_cat_scale",
      )
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
          .scale(scale)
          .clip(RoundedCornerShape(14.dp))
          .testTag("xmb_category_${category.name.lowercase()}")
          .clickable { onSelectCategory(idx) }
          .padding(horizontal = 12.dp, vertical = 8.dp),
      ) {
        Box(
          modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(
              if (selected) accentColor.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f),
            )
            .border(
              width = if (selected) 1.5.dp else 0.8.dp,
              color = if (selected) accentColor else Color.White.copy(alpha = 0.18f),
              shape = CircleShape,
            ),
          contentAlignment = Alignment.Center,
        ) {
          PspXmbCategoryVectorIcon(
            category = category,
            tint = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
            iconSize = 24.dp,
          )
        }
        Spacer(Modifier.height(6.dp))
        Text(
          text = category.title,
          style = MaterialTheme.typography.labelLarge,
          color = if (selected) Color.White else Color.White.copy(alpha = 0.60f),
        )
      }
    }
  }
}

@Composable
private fun XmbVerticalRow(
  item: XmbItem,
  isSelected: Boolean,
  accentColor: Color,
  onClick: () -> Unit,
  onInspectGame: () -> Unit,
) {
  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("xmb_item_${item.id}")
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(16.dp),
    color = if (isSelected) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.28f),
    border = if (isSelected) androidx.compose.foundation.BorderStroke(1.2.dp, accentColor.copy(alpha = 0.85f)) else null,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      // Icon / ICON0.PNG Thumbnail
      when (item) {
        is XmbItem.GameItem -> {
          val iconPng = item.game.iconPng
          val bmp = remember(iconPng) {
            iconPng?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
          }
          if (bmp != null) {
            Image(
              bitmap = bmp.asImageBitmap(),
              contentDescription = item.title,
              modifier = Modifier
                .size(width = 86.dp, height = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp)),
              contentScale = ContentScale.Crop,
            )
          } else {
            Box(
              modifier = Modifier
                .size(width = 86.dp, height = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(accentColor.copy(alpha = 0.22f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(Icons.Default.Gamepad, contentDescription = null, tint = Color.White)
            }
          }
        }
        is XmbItem.SaveItem -> {
          Box(
            modifier = Modifier
              .size(48.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(Icons.Default.Save, contentDescription = null, tint = accentColor)
          }
        }
        is XmbItem.MediaItem -> {
          Box(
            modifier = Modifier
              .size(48.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
          ) {
            val ico = when (item.mediaKind) {
              com.example.psp.xmb.XmbMediaKind.PHOTO -> Icons.Default.Photo
              com.example.psp.xmb.XmbMediaKind.MUSIC -> Icons.Default.MusicNote
              com.example.psp.xmb.XmbMediaKind.VIDEO -> Icons.Default.Movie
            }
            Icon(ico, contentDescription = null, tint = accentColor)
          }
        }
        is XmbItem.ActionItem -> {
          Box(
            modifier = Modifier
              .size(48.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(actionIcon(item.actionType), contentDescription = null, tint = accentColor)
          }
        }
      }

      Spacer(Modifier.width(14.dp))

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = item.title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
          text = item.subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = Color.White.copy(alpha = 0.72f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (item is XmbItem.GameItem) {
        IconButton(
          onClick = onInspectGame,
          modifier = Modifier.testTag("inspect_game_${item.game.discId}"),
        ) {
          Icon(
            Icons.Default.Info,
            contentDescription = "Inspect ${item.title}",
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(20.dp),
          )
        }
      } else if (item is XmbItem.ActionItem && item.badge != null) {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = accentColor.copy(alpha = 0.24f),
        ) {
          Text(
            text = item.badge,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun XmbBottomNavBar(
  canInspect: Boolean,
  onLeft: () -> Unit,
  onRight: () -> Unit,
  onUp: () -> Unit,
  onDown: () -> Unit,
  onConfirm: () -> Unit,
  onInspect: () -> Unit,
  onMemoryStick: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    color = Color.Black.copy(alpha = 0.45f),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      // Quick XMB D-Pad Stepper
      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onLeft, modifier = Modifier.testTag("xmb_nav_left")) {
          Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous category", tint = Color.White)
        }
        IconButton(onClick = onUp, modifier = Modifier.testTag("xmb_nav_up")) {
          Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up", tint = Color.White)
        }
        IconButton(onClick = onDown, modifier = Modifier.testTag("xmb_nav_down")) {
          Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down", tint = Color.White)
        }
        IconButton(onClick = onRight, modifier = Modifier.testTag("xmb_nav_right")) {
          Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next category", tint = Color.White)
        }
      }

      // PSP Button Legend / Action Pills
      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (canInspect) {
          XmbHintPill(
            symbol = "△",
            label = "Info",
            symbolColor = PspTriangleGreen,
            onClick = onInspect,
            tag = "xmb_hint_inspect",
          )
        }
        XmbHintPill(
          symbol = "□",
          label = "PSP/",
          symbolColor = PspSquarePink,
          onClick = onMemoryStick,
          tag = "xmb_hint_psp_folder",
        )
        XmbHintPill(
          symbol = "✕",
          label = "Enter",
          symbolColor = PspCrossBlue,
          onClick = onConfirm,
          tag = "xmb_hint_enter",
        )
      }
    }
  }
}

@Composable
private fun XmbHintPill(
  symbol: String,
  label: String,
  symbolColor: Color,
  onClick: () -> Unit,
  tag: String,
) {
  Surface(
    modifier = Modifier
      .height(48.dp)
      .testTag(tag)
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(12.dp),
    color = Color.White.copy(alpha = 0.08f),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(symbol, color = symbolColor, fontWeight = FontWeight.Bold, fontSize = 15.sp)
      Spacer(Modifier.width(5.dp))
      Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
  }
}

private fun categoryIcon(category: XmbCategory): ImageVector = when (category) {
  XmbCategory.SETTINGS -> Icons.Default.Settings
  XmbCategory.PHOTO -> Icons.Default.Photo
  XmbCategory.MUSIC -> Icons.Default.MusicNote
  XmbCategory.VIDEO -> Icons.Default.Movie
  XmbCategory.GAME -> Icons.Default.SportsEsports
  XmbCategory.NETWORK -> Icons.Default.Language
}

private fun actionIcon(type: XmbActionType): ImageVector = when (type) {
  XmbActionType.MEMORY_STICK_EXPLORER, XmbActionType.EXPORT_PSP_FOLDER -> Icons.Default.Folder
  XmbActionType.SAVED_DATA_UTILITY_HEADER -> Icons.Default.Save
  XmbActionType.IMPORT_GAME_ROM -> Icons.Default.SportsEsports
  XmbActionType.IMPORT_PHOTO -> Icons.Default.Photo
  XmbActionType.IMPORT_MUSIC -> Icons.Default.MusicNote
  XmbActionType.IMPORT_VIDEO -> Icons.Default.Movie
  else -> Icons.Default.Settings
}

private fun readBatteryPct(context: Context): Int {
  val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
  val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 85
  return if (pct in 1..100) pct else 85
}
