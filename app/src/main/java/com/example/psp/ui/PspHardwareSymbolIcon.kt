package com.example.psp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.PspCircleRed
import com.example.ui.theme.PspCrossBlue
import com.example.ui.theme.PspSquarePink
import com.example.ui.theme.PspTriangleGreen

/**
 * Authentic PSP handheld hardware control icons (D-pad arrows, PlayStation face symbols △ ○ ✕ □,
 * analog thumbstick cap, L/R shoulder triggers) matching real life handheld PSP architecture.
 */
@Composable
fun PspHardwareSymbolIcon(
  symbol: String,
  tint: Color,
  modifier: Modifier = Modifier,
  sizeDp: Dp = 24.dp,
) {
  Canvas(modifier = modifier.size(sizeDp)) {
    val w = size.width
    val h = size.height
    val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)

    when (symbol) {
      "▲" -> {
        val path = Path().apply {
          moveTo(w * 0.5f, h * 0.18f)
          lineTo(w * 0.85f, h * 0.78f)
          lineTo(w * 0.15f, h * 0.78f)
          close()
        }
        drawPath(path, color = tint)
      }
      "▼" -> {
        val path = Path().apply {
          moveTo(w * 0.5f, h * 0.82f)
          lineTo(w * 0.85f, h * 0.22f)
          lineTo(w * 0.15f, h * 0.22f)
          close()
        }
        drawPath(path, color = tint)
      }
      "◀" -> {
        val path = Path().apply {
          moveTo(w * 0.18f, h * 0.5f)
          lineTo(w * 0.82f, h * 0.15f)
          lineTo(w * 0.82f, h * 0.85f)
          close()
        }
        drawPath(path, color = tint)
      }
      "▶" -> {
        val path = Path().apply {
          moveTo(w * 0.82f, h * 0.5f)
          lineTo(w * 0.18f, h * 0.15f)
          lineTo(w * 0.18f, h * 0.85f)
          close()
        }
        drawPath(path, color = tint)
      }
      "△" -> {
        val path = Path().apply {
          moveTo(w * 0.5f, h * 0.15f)
          lineTo(w * 0.88f, h * 0.82f)
          lineTo(w * 0.12f, h * 0.82f)
          close()
        }
        drawPath(path, color = tint, style = stroke)
      }
      "○" -> {
        drawCircle(color = tint, radius = w * 0.36f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
      }
      "✕" -> {
        drawLine(tint, Offset(w * 0.2f, h * 0.2f), Offset(w * 0.8f, h * 0.8f), strokeWidth = w * 0.14f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.8f, h * 0.2f), Offset(w * 0.2f, h * 0.8f), strokeWidth = w * 0.14f, cap = StrokeCap.Round)
      }
      "□" -> {
        drawRect(
          color = tint,
          topLeft = Offset(w * 0.22f, h * 0.22f),
          size = Size(w * 0.56f, h * 0.56f),
          style = stroke,
        )
      }
    }
  }
}
