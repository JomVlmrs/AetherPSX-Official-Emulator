package com.example.psp.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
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
  onDownloadSonyUpdate: () -> Unit = {},
  onSelectFirmware: (com.example.psp.xmb.FirmwareType) -> Unit = {},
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
  onSelectFolderDir: (com.example.psp.xmb.PspFolderSlot) -> Unit = {},
  onClearFolderDir: (com.example.psp.xmb.PspFolderSlot) -> Unit = {},
  onOpenFolderDirectories: () -> Unit = {},
  onToggleAutoScan: () -> Unit = {},
  onSyncAllFolders: () -> Unit = {},
) {
  val activeCategory = XmbCategory.entries[state.selectedCategoryIndex]
  val items = itemsForCategory(activeCategory)
  val selectedItemIndex = (state.selectedItemIndices[activeCategory] ?: 0)
    .coerceIn(0, (items.size - 1).coerceAtLeast(0))
  val focusedItem = items.getOrNull(selectedItemIndex)
  val focusedGame = (focusedItem as? XmbItem.GameItem)?.game
  val isWirelessConnected = rememberWirelessControllerConnected()

  val isOverlayOpen = state.activeOverlay !is com.example.psp.xmb.ActiveOverlay.None
  var dragXAccumulator by remember { mutableFloatStateOf(0f) }
  var dragYAccumulator by remember { mutableFloatStateOf(0f) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .pointerInput(isOverlayOpen) {
        if (isOverlayOpen) return@pointerInput
        detectHorizontalDragGestures(
          onDragEnd = { dragXAccumulator = 0f },
          onHorizontalDrag = { _, dragAmount ->
            dragXAccumulator += dragAmount
            if (dragXAccumulator > 70f) {
              onMoveHorizontal(-1)
              dragXAccumulator = 0f
            } else if (dragXAccumulator < -70f) {
              onMoveHorizontal(1)
              dragXAccumulator = 0f
            }
          },
        )
      }
      .pointerInput(isOverlayOpen) {
        if (isOverlayOpen) return@pointerInput
        detectVerticalDragGestures(
          onDragEnd = { dragYAccumulator = 0f },
          onVerticalDrag = { _, dragAmount ->
            dragYAccumulator += dragAmount
            if (dragYAccumulator > 60f) {
              onMoveVertical(-1)
              dragYAccumulator = 0f
            } else if (dragYAccumulator < -60f) {
              onMoveVertical(1)
              dragYAccumulator = 0f
            }
          },
        )
      },
  ) {
    // 1. Live PSP XMB Silk Wave Background
    XmbWaveBackground(palette = state.themePalette)

    // 2. PIC1.PNG Wallpaper Crossfade behind the wave (game wallpaper, custom icon pack wallpaper, or active firmware wallpaper)
    val pic1Bytes = focusedGame?.pic1Png ?: state.customWallpaperBytes ?: state.activeFirmwarePic1Png
    if (pic1Bytes != null) {
      val pic1Bmp = remember(pic1Bytes) { BitmapFactory.decodeByteArray(pic1Bytes, 0, pic1Bytes.size) }
      if (pic1Bmp != null) {
        Image(
          bitmap = pic1Bmp.asImageBitmap(),
          contentDescription = null,
          modifier = Modifier
            .fillMaxSize()
            .alpha(0.38f),
          contentScale = ContentScale.Crop,
        )
      }
    }

    // Readability ambient vignette
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors = listOf(
              Color.Black.copy(alpha = 0.40f),
              Color.Transparent,
              Color.Black.copy(alpha = 0.52f),
            ),
          ),
        ),
    )

    // 3. Authentic PSP XMB Shell
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding(),
    ) {
      val isLandscape = maxWidth > maxHeight
      val anchorX = if (isLandscape) 130.dp else 60.dp
      val categoryY = if (isLandscape) (maxHeight * 0.28f) else 100.dp

      // Top Status Bar (Real PSP Date/Time, Battery, Controller Badge, Active Firmware, Category Name)
      PspTopStatusBar(
        categoryTitle = activeCategory.title.uppercase(),
        firmwareVersion = state.xmbFirmwareVersion,
        isWirelessConnected = isWirelessConnected,
        isSyncing = state.isSyncing,
        onOpenMemoryStick = onOpenMemoryStick,
        modifier = Modifier
          .align(Alignment.TopCenter)
          .fillMaxWidth(),
      )

      // The Horizontal Category Ribbon
      PspCategoryHorizontalRibbon(
        categories = XmbCategory.entries,
        selectedIndex = state.selectedCategoryIndex,
        accentColor = state.themePalette.ribbonColor,
        anchorX = anchorX,
        customIcons = state.customCategoryIcons,
        onSelectCategory = onSelectCategory,
        modifier = Modifier
          .align(Alignment.TopStart)
          .offset(y = categoryY)
          .fillMaxWidth(),
      )

      // The Cascading Vertical Item Column
      PspVerticalSubmenuColumn(
        items = items,
        selectedIndex = selectedItemIndex,
        accentColor = state.themePalette.ribbonColor,
        anchorX = anchorX,
        onSelectItem = { idx -> onSelectItem(activeCategory, idx) },
        onActivateItem = onActivateItem,
        onInspectGame = onInspectGame,
        modifier = Modifier
          .align(Alignment.TopStart)
          .offset(y = categoryY + 84.dp)
          .fillMaxWidth()
          .fillMaxHeight(),
      )

      // Bottom PSP Navigation Legend
      PspBottomLegend(
        firmwareLabel = if (state.activeFirmware.isCustom) {
          "AetherPSX ${state.xmbFirmwareVersion} • CFW"
        } else {
          "AetherPSX ${state.xmbFirmwareVersion} • Official Firmware"
        },
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .fillMaxWidth(),
        onConfirm = onActivateCurrent,
        onBack = onDismissOverlay,
        onInspect = { focusedGame?.let(onInspectGame) },
        onMemoryStick = onOpenMemoryStick,
        canInspect = focusedGame != null,
      )

      // Handheld Virtual Controls (Auto-Hidden when physical controller is connected)
      if (!isWirelessConnected) {
        PspHandheldVirtualControls(
          onLeft = { onMoveHorizontal(-1) },
          onRight = { onMoveHorizontal(1) },
          onUp = { onMoveVertical(-1) },
          onDown = { onMoveVertical(1) },
          onConfirm = onActivateCurrent,
          onBack = onDismissOverlay,
          onInspect = { focusedGame?.let(onInspectGame) },
          onMemoryStick = onOpenMemoryStick,
          canInspect = focusedGame != null,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }

    // 4. Overlays (Memory Stick Explorer, Firmware Manager, VSH Menu, System Update, System Info, Theme Picker, Inspector)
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
      onDownloadSonyUpdate = onDownloadSonyUpdate,
      onSelectFirmware = onSelectFirmware,
      onImportOfficialFirmware = onImportOfficialFirmware,
      onImportCustomFirmware = onImportCustomFirmware,
      onSaveXmbToFirmware = onSaveXmbToFirmware,
      onOpenFirmwareManager = onOpenFirmwareManager,
      onCycleCpuClockXmb = onCycleCpuClockXmb,
      onCycleCpuClockGame = onCycleCpuClockGame,
      onCycleUmdIsoMode = onCycleUmdIsoMode,
      onCycleUsbDevice = onCycleUsbDevice,
      onRebootVsh = onRebootVsh,
      onImportIconPack = onImportIconPack,
      onClearIconPack = onClearIconPack,
      onSelectFolderDir = onSelectFolderDir,
      onClearFolderDir = onClearFolderDir,
      onOpenFolderDirectories = onOpenFolderDirectories,
      onToggleAutoScan = onToggleAutoScan,
      onSyncAllFolders = onSyncAllFolders,
    )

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

    // 6. Coldboot Intro Splash
    AnimatedVisibility(
      visible = state.showColdboot,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color(0xFF02050D)),
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
            text = "AetherPSX",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Light,
            color = Color.White,
            letterSpacing = 6.sp,
          )
          Spacer(Modifier.height(8.dp))
          Text(
            text = "PlayStation®Portable 6.61 System",
            style = MaterialTheme.typography.labelMedium,
            color = state.themePalette.ribbonColor,
            letterSpacing = 2.sp,
          )
        }
      }
    }
  }
}

/**
 * Top Status Bar matching the real PSP:
 * Category name on the left, Date & Time + 3-bar Battery on the right.
 */
@Composable
private fun PspTopStatusBar(
  categoryTitle: String,
  firmwareVersion: String,
  isWirelessConnected: Boolean,
  isSyncing: Boolean,
  onOpenMemoryStick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var timeText by remember { mutableStateOf("") }
  val batteryPct = remember { readBatteryPct(context) }

  LaunchedEffect(Unit) {
    val fmt = SimpleDateFormat("M/d  h:mm a", Locale.US)
    while (true) {
      timeText = fmt.format(Date())
      delay(10_000L)
    }
  }

  Row(
    modifier = modifier
      .padding(horizontal = 24.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    // Left: Current Category Name
    Text(
      text = categoryTitle,
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.SemiBold,
      color = Color.White,
      letterSpacing = 2.5.sp,
    )

    // Right: Sync indicator + Wireless Controller indicator + Date & Time + Battery Icon with 3 segments
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (isSyncing) {
        Icon(
          imageVector = Icons.Default.Sync,
          contentDescription = "Syncing folders",
          tint = Color(0xFF64F4FF),
          modifier = Modifier.size(16.dp),
        )
      }
      if (isWirelessConnected) {
        Icon(
          imageVector = Icons.Default.Gamepad,
          contentDescription = "Wireless controller connected",
          tint = Color(0xFF64F4FF),
          modifier = Modifier.size(18.dp),
        )
      }
      Text(
        text = timeText,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Normal,
        color = Color.White.copy(alpha = 0.90f),
      )
      PspBatteryIndicator(pct = batteryPct)
    }
  }
}

/**
 * Authentic PSP Battery Icon with 3 visual charging bars
 */
@Composable
private fun PspBatteryIndicator(pct: Int) {
  val bars = when {
    pct >= 70 -> 3
    pct >= 35 -> 2
    pct >= 15 -> 1
    else -> 0
  }
  Row(verticalAlignment = Alignment.CenterVertically) {
    Canvas(modifier = Modifier.size(width = 24.dp, height = 13.dp)) {
      val w = size.width
      val h = size.height
      // Outline
      drawRoundRect(
        color = Color.White,
        topLeft = Offset(0f, 0f),
        size = Size(w - 3f, h),
        cornerRadius = CornerRadius(2.dp.toPx()),
        style = Stroke(width = 1.2.dp.toPx()),
      )
      // Positive terminal tip
      drawRect(
        color = Color.White,
        topLeft = Offset(w - 2.5f, h * 0.28f),
        size = Size(2.5f, h * 0.44f),
      )
      // Bars inside
      val barWidth = (w - 7f) / 3f
      for (i in 0 until bars) {
        val bx = 2f + i * (barWidth + 1f)
        drawRect(
          color = Color.White,
          topLeft = Offset(bx, 2f),
          size = Size(barWidth, h - 4f),
        )
      }
    }
  }
}

/**
 * The Horizontal Category Ribbon of the Cross-Media Bar:
 * Scrolls horizontally so the selected category is anchored at anchorX!
 */
@Composable
private fun PspCategoryHorizontalRibbon(
  categories: List<XmbCategory>,
  selectedIndex: Int,
  accentColor: Color,
  anchorX: Dp,
  customIcons: Map<XmbCategory, ByteArray>,
  onSelectCategory: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val step = 76.dp
  Box(modifier = modifier) {
    categories.forEachIndexed { idx, category ->
      val distance = idx - selectedIndex
      val isSelected = distance == 0
      val targetOffset = anchorX + (step * distance)

      val animatedOffset by animateDpAsState(
        targetValue = targetOffset,
        animationSpec = spring(stiffness = 450f),
        label = "cat_ribbon_x",
      )
      val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.2f else 0.85f,
        animationSpec = spring(stiffness = 500f),
        label = "cat_ribbon_scale",
      )
      val alpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0.45f,
        animationSpec = spring(stiffness = 500f),
        label = "cat_ribbon_alpha",
      )

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
          .offset(x = animatedOffset)
          .scale(scale)
          .alpha(alpha)
          .minimumInteractiveComponentSize()
          .clickable { onSelectCategory(idx) }
          .testTag("xmb_category_${category.name.lowercase()}"),
      ) {
        Box(
          modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(
              if (isSelected) Color.White.copy(alpha = 0.18f) else Color.Transparent,
            )
            .border(
              width = if (isSelected) 1.2.dp else 0.dp,
              color = if (isSelected) Color.White.copy(alpha = 0.6f) else Color.Transparent,
              shape = CircleShape,
            ),
          contentAlignment = Alignment.Center,
        ) {
          PspXmbCategoryVectorIcon(
            category = category,
            tint = Color.White,
            iconSize = if (isSelected) 28.dp else 24.dp,
            customIconBytes = customIcons[category],
          )
        }
        Spacer(Modifier.height(4.dp))
        if (isSelected) {
          Text(
            text = category.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
          )
        }
      }
    }
  }
}

/**
 * The Cascading Vertical Item Column intersecting directly under the active category!
 */
@Composable
private fun PspVerticalSubmenuColumn(
  items: List<XmbItem>,
  selectedIndex: Int,
  accentColor: Color,
  anchorX: Dp,
  onSelectItem: (Int) -> Unit,
  onActivateItem: (XmbItem) -> Unit,
  onInspectGame: (PspGameEntry) -> Unit,
  modifier: Modifier = Modifier,
) {
  val listState = rememberLazyListState()

  LaunchedEffect(selectedIndex) {
    if (items.isNotEmpty()) {
      listState.animateScrollToItem(selectedIndex.coerceIn(0, items.lastIndex))
    }
  }

  LazyColumn(
    state = listState,
    modifier = modifier.padding(bottom = 60.dp),
    contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    itemsIndexed(items, key = { _, item -> item.id }) { idx, item ->
      val isSelected = idx == selectedIndex

      PspSubmenuRow(
        item = item,
        isSelected = isSelected,
        accentColor = accentColor,
        anchorX = anchorX,
        onClick = {
          if (isSelected) {
            onActivateItem(item)
          } else {
            onSelectItem(idx)
          }
        },
        onInspectGame = onInspectGame,
      )
    }
  }
}

/**
 * Single item row in the cascading vertical column:
 * Highlights with the glowing horizontal selection pill when active!
 */
@Composable
private fun PspSubmenuRow(
  item: XmbItem,
  isSelected: Boolean,
  accentColor: Color,
  anchorX: Dp,
  onClick: () -> Unit,
  onInspectGame: (PspGameEntry) -> Unit,
) {
  val alpha by animateFloatAsState(
    targetValue = if (isSelected) 1f else 0.55f,
    label = "row_alpha",
  )

  Box(
    modifier = Modifier
      .fillMaxWidth()
      .alpha(alpha)
      .clickable(onClick = onClick)
      .testTag("xmb_item_${item.id}"),
  ) {
    // Authentic Glowing Selection Pill when highlighted
    if (isSelected) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(64.dp)
          .offset(x = anchorX - 16.dp)
          .background(
            Brush.horizontalGradient(
              colors = listOf(
                accentColor.copy(alpha = 0.38f),
                Color.White.copy(alpha = 0.16f),
                Color.Transparent,
              ),
            ),
          )
          .border(
            width = 1.dp,
            brush = Brush.horizontalGradient(
              colors = listOf(
                Color.White.copy(alpha = 0.65f),
                Color.White.copy(alpha = 0.20f),
                Color.Transparent,
              ),
            ),
            shape = RoundedCornerShape(4.dp),
          ),
      )
    }

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(64.dp)
        .offset(x = anchorX)
        .padding(end = 24.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      // Thumbnail / Icon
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
                .size(width = 96.dp, height = 54.dp)
                .clip(RoundedCornerShape(6.dp))
                .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(6.dp)),
              contentScale = ContentScale.Fit,
            )
          } else if (item.game.discId == "MSTKUPDATE" || item.game.relativePath.contains("UPDATE", true)) {
            Image(
              painter = painterResource(R.drawable.psp_update_icon0),
              contentDescription = item.title,
              modifier = Modifier
                .size(width = 96.dp, height = 54.dp)
                .clip(RoundedCornerShape(6.dp)),
              contentScale = ContentScale.Fit,
            )
          } else {
            Box(
              modifier = Modifier
                .size(width = 96.dp, height = 54.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.12f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(Icons.Default.SportsEsports, contentDescription = null, tint = Color.White)
            }
          }
        }
        is XmbItem.ActionItem -> {
          Box(
            modifier = Modifier
              .size(44.dp)
              .clip(RoundedCornerShape(8.dp))
              .background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              actionVectorIcon(item.actionType),
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.size(24.dp),
            )
          }
        }
        is XmbItem.SaveItem -> {
          Box(
            modifier = Modifier
              .size(44.dp)
              .clip(RoundedCornerShape(8.dp))
              .background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(Icons.Default.Save, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
          }
        }
        is XmbItem.MediaItem -> {
          Box(
            modifier = Modifier
              .size(44.dp)
              .clip(RoundedCornerShape(8.dp))
              .background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
          ) {
            val ico = when (item.mediaKind) {
              com.example.psp.xmb.XmbMediaKind.PHOTO -> Icons.Default.Photo
              com.example.psp.xmb.XmbMediaKind.MUSIC -> Icons.Default.MusicNote
              com.example.psp.xmb.XmbMediaKind.VIDEO -> Icons.Default.Movie
            }
            Icon(ico, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
          }
        }
      }

      Spacer(Modifier.width(16.dp))

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = item.title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = item.subtitle,
          style = MaterialTheme.typography.labelSmall,
          color = if (isSelected) Color(0xFF64F4FF) else Color.White.copy(alpha = 0.70f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (isSelected && item is XmbItem.GameItem) {
        IconButton(
          onClick = { onInspectGame(item.game) },
          modifier = Modifier.testTag("inspect_game_${item.game.discId}"),
        ) {
          Icon(
            Icons.Default.Info,
            contentDescription = "Details",
            tint = Color.White,
            modifier = Modifier.size(20.dp),
          )
        }
      }
    }
  }
}

/**
 * Bottom Legend with PlayStation controller glyph hints
 */
@Composable
private fun PspBottomLegend(
  firmwareLabel: String,
  canInspect: Boolean,
  onConfirm: () -> Unit,
  onBack: () -> Unit,
  onInspect: () -> Unit,
  onMemoryStick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .padding(horizontal = 24.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = firmwareLabel,
      style = MaterialTheme.typography.labelSmall,
      color = Color.White.copy(alpha = 0.55f),
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f, fill = false),
    )

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      PspGlyphPrompt(symbol = "✕", label = "Enter", color = PspCrossBlue, onClick = onConfirm)
      PspGlyphPrompt(symbol = "○", label = "Back", color = PspCircleRed, onClick = onBack)
      if (canInspect) {
        PspGlyphPrompt(symbol = "△", label = "Options", color = PspTriangleGreen, onClick = onInspect)
      }
      PspGlyphPrompt(symbol = "□", label = "Folder", color = PspSquarePink, onClick = onMemoryStick)
    }
  }
}

@Composable
private fun PspGlyphPrompt(
  symbol: String,
  label: String,
  color: Color,
  onClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .minimumInteractiveComponentSize()
      .clickable(onClick = onClick)
      .padding(horizontal = 4.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = symbol,
      color = color,
      fontWeight = FontWeight.Bold,
      fontSize = 15.sp,
    )
    Spacer(Modifier.width(4.dp))
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = Color.White.copy(alpha = 0.85f),
    )
  }
}

/**
 * Handheld Touch Virtual Controls (auto-hidden when Bluetooth wireless gamepad is active)
 */
@Composable
private fun PspHandheldVirtualControls(
  onLeft: () -> Unit,
  onRight: () -> Unit,
  onUp: () -> Unit,
  onDown: () -> Unit,
  onConfirm: () -> Unit,
  onBack: () -> Unit,
  onInspect: () -> Unit,
  onMemoryStick: () -> Unit,
  canInspect: Boolean,
  modifier: Modifier = Modifier,
) {
  Box(modifier = modifier) {
    // Left D-Pad Stepper
    Row(
      modifier = Modifier
        .align(Alignment.BottomStart)
        .padding(start = 16.dp, bottom = 48.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      IconButton(onClick = onLeft, modifier = Modifier.size(48.dp).testTag("xmb_touch_left")) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Left", tint = Color.White)
      }
      IconButton(onClick = onUp, modifier = Modifier.size(48.dp).testTag("xmb_touch_up")) {
        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Up", tint = Color.White)
      }
      IconButton(onClick = onDown, modifier = Modifier.size(48.dp).testTag("xmb_touch_down")) {
        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Down", tint = Color.White)
      }
      IconButton(onClick = onRight, modifier = Modifier.size(48.dp).testTag("xmb_touch_right")) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Right", tint = Color.White)
      }
    }

    // Right Action Buttons
    Row(
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .padding(end = 16.dp, bottom = 48.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Surface(
        shape = CircleShape,
        color = Color.White.copy(alpha = 0.12f),
        modifier = Modifier.size(48.dp).clickable(onClick = onConfirm).testTag("xmb_touch_cross"),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Text("✕", color = PspCrossBlue, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
      }
      Surface(
        shape = CircleShape,
        color = Color.White.copy(alpha = 0.12f),
        modifier = Modifier.size(48.dp).clickable(onClick = onBack).testTag("xmb_touch_circle"),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Text("○", color = PspCircleRed, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
      }
      if (canInspect) {
        Surface(
          shape = CircleShape,
          color = Color.White.copy(alpha = 0.12f),
          modifier = Modifier.size(48.dp).clickable(onClick = onInspect).testTag("xmb_touch_triangle"),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text("△", color = PspTriangleGreen, fontWeight = FontWeight.Bold, fontSize = 18.sp)
          }
        }
      }
      Surface(
        shape = CircleShape,
        color = Color.White.copy(alpha = 0.12f),
        modifier = Modifier.size(48.dp).clickable(onClick = onMemoryStick).testTag("xmb_touch_square"),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Text("□", color = PspSquarePink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
      }
    }
  }
}

private fun actionVectorIcon(type: XmbActionType): ImageVector = when (type) {
  XmbActionType.FIRMWARE_MANAGER -> Icons.Default.SystemUpdate
  XmbActionType.CFW_VSH_MENU -> Icons.Default.Settings
  XmbActionType.SYSTEM_UPDATE -> Icons.Default.SystemUpdate
  XmbActionType.SYSTEM_INFORMATION -> Icons.Default.Info
  XmbActionType.THEME_SETTINGS -> Icons.Default.Photo
  XmbActionType.SOUND_SETTINGS -> Icons.Default.MusicNote
  XmbActionType.DISPLAY_SCANLINES -> Icons.Default.Movie
  XmbActionType.MEMORY_STICK_EXPLORER,
  XmbActionType.FOLDER_DIRECTORIES,
  XmbActionType.SELECT_FOLDER_DIR,
  XmbActionType.EXPORT_PSP_FOLDER,
  -> Icons.Default.Folder
  XmbActionType.SYNC_ALL_FOLDERS,
  XmbActionType.TOGGLE_AUTO_SCAN,
  -> Icons.Default.Sync
  XmbActionType.SAVED_DATA_UTILITY_HEADER -> Icons.Default.Save
  XmbActionType.INSTALL_XMB_PACKAGE -> Icons.Default.Language
  else -> Icons.Default.Settings
}

private fun readBatteryPct(context: Context): Int {
  val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
  val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 85
  return if (pct in 1..100) pct else 85
}
