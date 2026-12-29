package com.example.psp.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.psp.emu.EmulatorTelemetry
import com.example.psp.emu.ExternalEmulatorLauncher
import com.example.psp.emu.PspButtons
import com.example.psp.fs.PspGameEntry
import com.example.ui.theme.PspAmberWarn
import com.example.ui.theme.PspCircleRed
import com.example.ui.theme.PspCrossBlue
import com.example.ui.theme.PspSquarePink
import com.example.ui.theme.PspTriangleGreen
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun EmulatorScreen(
  game: PspGameEntry,
  frameBitmap: Bitmap?,
  telemetry: EmulatorTelemetry,
  isPaused: Boolean,
  scanlinesEnabled: Boolean,
  onButtonChange: (Int, Boolean) -> Unit,
  onAnalogChange: (Float, Float) -> Unit,
  onTogglePause: () -> Unit,
  onSaveState: () -> Unit,
  onLoadState: () -> Unit,
  onCaptureScreenshot: () -> Unit,
  onExitToXmb: () -> Unit,
) {
  BackHandler {
    onExitToXmb()
  }

  BoxWithConstraints(
    modifier = Modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          colors = listOf(Color(0xFF0A0E17), Color(0xFF05070C)),
        ),
      )
      .statusBarsPadding()
      .navigationBarsPadding(),
  ) {
    val isLandscape = maxWidth > maxHeight

    if (isLandscape) {
      // Widescreen Handheld PSP Layout
      Box(modifier = Modifier.fillMaxSize()) {
        // Center 16:9 PSP Viewport
        Column(
          modifier = Modifier
            .align(Alignment.Center)
            .fillMaxHeight()
            .padding(vertical = 8.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          EmulatorTopToolbar(
            game = game,
            telemetry = telemetry,
            isPaused = isPaused,
            onTogglePause = onTogglePause,
            onSaveState = onSaveState,
            onLoadState = onLoadState,
            onCaptureScreenshot = onCaptureScreenshot,
            onExitToXmb = onExitToXmb,
            compact = true,
          )
          Spacer(Modifier.height(6.dp))
          PspViewportFrame(
            game = game,
            frameBitmap = frameBitmap,
            telemetry = telemetry,
            scanlinesEnabled = scanlinesEnabled,
            onExitToXmb = onExitToXmb,
            modifier = Modifier
              .weight(1f)
              .aspectRatio(480f / 272f),
          )
        }

        // Left Controls (L Trigger, D-Pad, Analog)
        Column(
          modifier = Modifier
            .align(Alignment.CenterStart)
            .padding(start = 12.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          ShoulderTriggerButton("L", PspButtons.L_TRIGGER, onButtonChange, "emu_btn_l")
          PspDPad(onButtonChange = onButtonChange, size = 112.dp)
          PspAnalogNub(onAnalogChange = onAnalogChange, size = 56.dp)
        }

        // Right Controls (R Trigger, Face Buttons, Start/Select)
        Column(
          modifier = Modifier
            .align(Alignment.CenterEnd)
            .padding(end = 12.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          ShoulderTriggerButton("R", PspButtons.R_TRIGGER, onButtonChange, "emu_btn_r")
          PspFaceButtons(onButtonChange = onButtonChange, size = 116.dp)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillSystemButton("SEL", PspButtons.SELECT, onButtonChange, "emu_btn_select")
            PillSystemButton("START", PspButtons.START, onButtonChange, "emu_btn_start")
          }
        }
      }
    } else {
      // Portrait Handheld PSP Layout
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        EmulatorTopToolbar(
          game = game,
          telemetry = telemetry,
          isPaused = isPaused,
          onTogglePause = onTogglePause,
          onSaveState = onSaveState,
          onLoadState = onLoadState,
          onCaptureScreenshot = onCaptureScreenshot,
          onExitToXmb = onExitToXmb,
          compact = false,
        )

        Spacer(Modifier.height(10.dp))

        // Glossy PSP Screen Bezel
        PspViewportFrame(
          game = game,
          frameBitmap = frameBitmap,
          telemetry = telemetry,
          scanlinesEnabled = scanlinesEnabled,
          onExitToXmb = onExitToXmb,
          modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(480f / 272f),
        )

        Spacer(Modifier.height(12.dp))

        // L & R Shoulder Triggers Row
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          ShoulderTriggerButton("L TRIGGER", PspButtons.L_TRIGGER, onButtonChange, "emu_btn_l")
          ShoulderTriggerButton("R TRIGGER", PspButtons.R_TRIGGER, onButtonChange, "emu_btn_r")
        }

        Spacer(Modifier.weight(1f))

        // Main D-Pad + Analog + Face Buttons Cluster
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            PspDPad(onButtonChange = onButtonChange, size = 132.dp)
            PspAnalogNub(onAnalogChange = onAnalogChange, size = 62.dp)
          }

          PspFaceButtons(onButtonChange = onButtonChange, size = 138.dp)
        }

        Spacer(Modifier.weight(1f))

        // Bottom SELECT / HOME (XMB) / START Row
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          PillSystemButton("SELECT", PspButtons.SELECT, onButtonChange, "emu_btn_select")
          Surface(
            modifier = Modifier
              .height(48.dp)
              .testTag("emu_btn_home")
              .clickable(onClick = onExitToXmb),
            shape = RoundedCornerShape(999.dp),
            color = Color(0xFF1A253D),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 16.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Default.Home, contentDescription = "Return to XMB", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("XMB", style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
          }
          PillSystemButton("START", PspButtons.START, onButtonChange, "emu_btn_start")
        }
      }
    }
  }
}

@Composable
private fun EmulatorTopToolbar(
  game: PspGameEntry,
  telemetry: EmulatorTelemetry,
  isPaused: Boolean,
  onTogglePause: () -> Unit,
  onSaveState: () -> Unit,
  onLoadState: () -> Unit,
  onCaptureScreenshot: () -> Unit,
  onExitToXmb: () -> Unit,
  compact: Boolean,
) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    color = Color(0xFF121B2E),
    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 10.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = game.title,
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = if (compact) {
            "${telemetry.engineCore} • ${telemetry.fps} FPS • ${game.discId}"
          } else {
            "${telemetry.engineCore} • ${telemetry.fps} FPS • ${telemetry.pcHex} • ${game.discId}"
          },
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      IconButton(onClick = onSaveState, modifier = Modifier.testTag("emu_save_state_btn")) {
        Icon(Icons.Default.Save, contentDescription = "Save State", tint = Color.White)
      }
      IconButton(onClick = onLoadState, modifier = Modifier.testTag("emu_load_state_btn")) {
        Icon(Icons.Default.FolderOpen, contentDescription = "Load State", tint = Color.White)
      }
      IconButton(onClick = onCaptureScreenshot, modifier = Modifier.testTag("emu_screenshot_btn")) {
        Icon(Icons.Default.CameraAlt, contentDescription = "Screenshot to PSP/PHOTO", tint = Color.White)
      }
      IconButton(onClick = onTogglePause, modifier = Modifier.testTag("emu_pause_btn")) {
        Icon(
          if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
          contentDescription = if (isPaused) "Resume" else "Pause",
          tint = Color.White,
        )
      }
      IconButton(onClick = onExitToXmb, modifier = Modifier.testTag("emu_exit_btn")) {
        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = "Exit to XMB", tint = PspCircleRed)
      }
    }
  }
}

@Composable
private fun PspViewportFrame(
  game: PspGameEntry,
  frameBitmap: Bitmap?,
  telemetry: EmulatorTelemetry,
  scanlinesEnabled: Boolean,
  onExitToXmb: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier
      .clip(RoundedCornerShape(14.dp))
      .background(Color.Black)
      .border(2.dp, Color(0xFF283754), RoundedCornerShape(14.dp)),
    contentAlignment = Alignment.Center,
  ) {
    if (telemetry.isEncryptedPrxNotice) {
      val context = LocalContext.current
      val extLabel = remember(game.filePath, game.format) {
        ExternalEmulatorLauncher.recommendedLabel(context, game)
      }
      Column(
        modifier = Modifier
          .fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(14.dp),
        verticalArrangement = Arrangement.Center,
      ) {
        Text(
          text = "${telemetry.engineCore} BOOT INSPECTOR • ${game.discId}",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = PspAmberWarn,
        )
        Spacer(Modifier.height(6.dp))
        Text(
          text = telemetry.statusMessage,
          style = MaterialTheme.typography.bodySmall,
          color = Color.White,
        )
        if (telemetry.discDetail.isNotEmpty()) {
          Spacer(Modifier.height(4.dp))
          Text(
            text = telemetry.discDetail,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.78f),
          )
        }
        if (telemetry.bootHeaderHex.isNotEmpty()) {
          Spacer(Modifier.height(4.dp))
          Text(
            text = telemetry.bootHeaderHex,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        Spacer(Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = {
              val msg = ExternalEmulatorLauncher.launchRecommended(context, game)
              Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("diag_open_external_btn"),
          ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(extLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          OutlinedButton(
            onClick = onExitToXmb,
            modifier = Modifier
              .height(48.dp)
              .testTag("diag_return_xmb_btn"),
          ) {
            Text("XMB", maxLines = 1)
          }
        }
      }
    } else if (frameBitmap != null) {
      Image(
        bitmap = frameBitmap.asImageBitmap(),
        contentDescription = "PSP Display Framebuffer",
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.FillBounds,
        filterQuality = FilterQuality.None,
      )
      if (scanlinesEnabled) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          var y = 0f
          while (y < size.height) {
            drawLine(
              color = Color.Black.copy(alpha = 0.24f),
              start = Offset(0f, y),
              end = Offset(size.width, y),
              strokeWidth = 1.5f,
            )
            y += 4f
          }
        }
      }
    } else {
      Text(
        text = telemetry.statusMessage,
        style = MaterialTheme.typography.labelMedium,
        color = Color.White.copy(alpha = 0.7f),
      )
    }
  }
}

@Composable
private fun PspDPad(
  onButtonChange: (Int, Boolean) -> Unit,
  size: Dp,
) {
  Box(
    modifier = Modifier.size(size),
    contentAlignment = Alignment.Center,
  ) {
    val btnSize = 48.dp
    HoldablePadButton(
      symbol = "▲",
      mask = PspButtons.UP,
      onButtonChange = onButtonChange,
      modifier = Modifier.align(Alignment.TopCenter).size(btnSize).testTag("emu_dpad_up"),
    )
    HoldablePadButton(
      symbol = "▼",
      mask = PspButtons.DOWN,
      onButtonChange = onButtonChange,
      modifier = Modifier.align(Alignment.BottomCenter).size(btnSize).testTag("emu_dpad_down"),
    )
    HoldablePadButton(
      symbol = "◀",
      mask = PspButtons.LEFT,
      onButtonChange = onButtonChange,
      modifier = Modifier.align(Alignment.CenterStart).size(btnSize).testTag("emu_dpad_left"),
    )
    HoldablePadButton(
      symbol = "▶",
      mask = PspButtons.RIGHT,
      onButtonChange = onButtonChange,
      modifier = Modifier.align(Alignment.CenterEnd).size(btnSize).testTag("emu_dpad_right"),
    )
  }
}

@Composable
private fun PspFaceButtons(
  onButtonChange: (Int, Boolean) -> Unit,
  size: Dp,
) {
  Box(
    modifier = Modifier.size(size),
    contentAlignment = Alignment.Center,
  ) {
    val btnSize = 48.dp
    HoldableFaceButton("△", PspTriangleGreen, PspButtons.TRIANGLE, onButtonChange, Modifier.align(Alignment.TopCenter).size(btnSize).testTag("emu_btn_triangle"))
    HoldableFaceButton("○", PspCircleRed, PspButtons.CIRCLE, onButtonChange, Modifier.align(Alignment.CenterEnd).size(btnSize).testTag("emu_btn_circle"))
    HoldableFaceButton("✕", PspCrossBlue, PspButtons.CROSS, onButtonChange, Modifier.align(Alignment.BottomCenter).size(btnSize).testTag("emu_btn_cross"))
    HoldableFaceButton("□", PspSquarePink, PspButtons.SQUARE, onButtonChange, Modifier.align(Alignment.CenterStart).size(btnSize).testTag("emu_btn_square"))
  }
}

@Composable
private fun HoldablePadButton(
  symbol: String,
  mask: Int,
  onButtonChange: (Int, Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  var pressed by remember { mutableStateOf(false) }
  Box(
    modifier = modifier
      .clip(RoundedCornerShape(10.dp))
      .background(if (pressed) Color(0xFF2D4670) else Color(0xFF172136))
      .border(1.dp, Color.White.copy(alpha = if (pressed) 0.55f else 0.16f), RoundedCornerShape(10.dp))
      .pointerInput(mask) {
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          pressed = true
          onButtonChange(mask, true)
          do {
            val event = awaitPointerEvent()
          } while (event.changes.any { it.pressed })
          pressed = false
          onButtonChange(mask, false)
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    PspHardwareSymbolIcon(symbol = symbol, tint = Color.White, sizeDp = 22.dp)
  }
}

@Composable
private fun HoldableFaceButton(
  symbol: String,
  tint: Color,
  mask: Int,
  onButtonChange: (Int, Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  var pressed by remember { mutableStateOf(false) }
  Box(
    modifier = modifier
      .clip(CircleShape)
      .background(if (pressed) tint.copy(alpha = 0.35f) else Color(0xFF162033))
      .border(1.5.dp, if (pressed) tint else tint.copy(alpha = 0.55f), CircleShape)
      .pointerInput(mask) {
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          pressed = true
          onButtonChange(mask, true)
          do {
            val event = awaitPointerEvent()
          } while (event.changes.any { it.pressed })
          pressed = false
          onButtonChange(mask, false)
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    PspHardwareSymbolIcon(symbol = symbol, tint = tint, sizeDp = 24.dp)
  }
}

@Composable
private fun ShoulderTriggerButton(
  label: String,
  mask: Int,
  onButtonChange: (Int, Boolean) -> Unit,
  tag: String,
) {
  var pressed by remember { mutableStateOf(false) }
  Box(
    modifier = Modifier
      .height(48.dp)
      .clip(RoundedCornerShape(12.dp))
      .background(if (pressed) Color(0xFF28426B) else Color(0xFF141D2F))
      .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
      .testTag(tag)
      .pointerInput(mask) {
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          pressed = true
          onButtonChange(mask, true)
          do {
            val event = awaitPointerEvent()
          } while (event.changes.any { it.pressed })
          pressed = false
          onButtonChange(mask, false)
        }
      }
      .padding(horizontal = 18.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
  }
}

@Composable
private fun PillSystemButton(
  label: String,
  mask: Int,
  onButtonChange: (Int, Boolean) -> Unit,
  tag: String,
) {
  var pressed by remember { mutableStateOf(false) }
  Box(
    modifier = Modifier
      .height(48.dp)
      .clip(RoundedCornerShape(999.dp))
      .background(if (pressed) Color(0xFF2A3B5E) else Color(0xFF141C2E))
      .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
      .testTag(tag)
      .pointerInput(mask) {
        awaitEachGesture {
          awaitFirstDown(requireUnconsumed = false)
          pressed = true
          onButtonChange(mask, true)
          do {
            val event = awaitPointerEvent()
          } while (event.changes.any { it.pressed })
          pressed = false
          onButtonChange(mask, false)
        }
      }
      .padding(horizontal = 16.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
  }
}

@Composable
private fun PspAnalogNub(
  onAnalogChange: (Float, Float) -> Unit,
  size: Dp,
) {
  var knobOffset by remember { mutableStateOf(Offset.Zero) }
  val maxRadiusPx = 42f

  Box(
    modifier = Modifier
      .size(size)
      .clip(CircleShape)
      .background(Color(0xFF0E1524))
      .border(1.5.dp, Color.White.copy(alpha = 0.22f), CircleShape)
      .testTag("emu_analog_nub")
      .pointerInput(Unit) {
        detectDragGestures(
          onDragEnd = {
            knobOffset = Offset.Zero
            onAnalogChange(0f, 0f)
          },
          onDragCancel = {
            knobOffset = Offset.Zero
            onAnalogChange(0f, 0f)
          },
          onDrag = { change, dragAmount ->
            change.consume()
            val candidate = knobOffset + dragAmount
            val dist = hypot(candidate.x, candidate.y)
            val clamped = if (dist > maxRadiusPx) {
              Offset(candidate.x * (maxRadiusPx / dist), candidate.y * (maxRadiusPx / dist))
            } else {
              candidate
            }
            knobOffset = clamped
            onAnalogChange(clamped.x / maxRadiusPx, clamped.y / maxRadiusPx)
          },
        )
      },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier
        .offset { IntOffset(knobOffset.x.roundToInt(), knobOffset.y.roundToInt()) }
        .size(size * 0.54f)
        .clip(CircleShape)
        .background(Color(0xFF283752))
        .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape),
    )
  }
}
