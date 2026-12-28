package com.example.psp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.psp.xmb.XmbCategory

/**
 * Authentic monochrome/glowing PSP XrossMediaBar vector silhouettes
 * matching the classic PSP handheld XMB iconography when no custom PTF/ZIP pack overrides them.
 */
@Composable
fun PspXmbCategoryVectorIcon(
  category: XmbCategory,
  tint: Color,
  modifier: Modifier = Modifier,
  iconSize: Dp = 26.dp,
) {
  Canvas(modifier = modifier.size(iconSize)) {
    val w = size.width
    val h = size.height
    val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)

    when (category) {
      XmbCategory.SETTINGS -> {
        // PSP Toolbox / Briefcase Settings silhouette
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.14f, h * 0.30f),
          size = Size(w * 0.72f, h * 0.52f),
          cornerRadius = CornerRadius(w * 0.08f),
          style = stroke,
        )
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.34f, h * 0.16f),
          size = Size(w * 0.32f, h * 0.14f),
          cornerRadius = CornerRadius(w * 0.04f),
          style = stroke,
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.14f, h * 0.50f),
          end = Offset(w * 0.86f, h * 0.50f),
          strokeWidth = w * 0.07f,
        )
        drawRect(
          color = tint,
          topLeft = Offset(w * 0.44f, h * 0.45f),
          size = Size(w * 0.12f, h * 0.14f),
        )
      }
      XmbCategory.PHOTO -> {
        // PSP Digital Camera / Photo Frame icon
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.12f, h * 0.26f),
          size = Size(w * 0.76f, h * 0.54f),
          cornerRadius = CornerRadius(w * 0.08f),
          style = stroke,
        )
        drawRect(
          color = tint,
          topLeft = Offset(w * 0.32f, h * 0.16f),
          size = Size(w * 0.24f, h * 0.10f),
        )
        drawCircle(
          color = tint,
          radius = w * 0.15f,
          center = Offset(w * 0.50f, h * 0.53f),
          style = stroke,
        )
        drawCircle(
          color = tint,
          radius = w * 0.05f,
          center = Offset(w * 0.74f, h * 0.38f),
        )
      }
      XmbCategory.MUSIC -> {
        // PSP Beamed Musical Note icon
        drawOval(
          color = tint,
          topLeft = Offset(w * 0.16f, h * 0.62f),
          size = Size(w * 0.24f, h * 0.19f),
        )
        drawOval(
          color = tint,
          topLeft = Offset(w * 0.58f, h * 0.56f),
          size = Size(w * 0.24f, h * 0.19f),
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.37f, h * 0.68f),
          end = Offset(w * 0.37f, h * 0.22f),
          strokeWidth = w * 0.08f,
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.79f, h * 0.62f),
          end = Offset(w * 0.79f, h * 0.16f),
          strokeWidth = w * 0.08f,
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.37f, h * 0.22f),
          end = Offset(w * 0.79f, h * 0.16f),
          strokeWidth = w * 0.11f,
          cap = StrokeCap.Round,
        )
      }
      XmbCategory.VIDEO -> {
        // PSP Filmstrip / Clapper Video icon
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.14f, h * 0.20f),
          size = Size(w * 0.72f, h * 0.60f),
          cornerRadius = CornerRadius(w * 0.06f),
          style = stroke,
        )
        for (i in 0..2) {
          val y = h * (0.28f + i * 0.18f)
          drawRect(color = tint, topLeft = Offset(w * 0.20f, y), size = Size(w * 0.09f, h * 0.09f))
          drawRect(color = tint, topLeft = Offset(w * 0.71f, y), size = Size(w * 0.09f, h * 0.09f))
        }
        val playPath = Path().apply {
          moveTo(w * 0.44f, h * 0.38f)
          lineTo(w * 0.62f, h * 0.50f)
          lineTo(w * 0.44f, h * 0.62f)
          close()
        }
        drawPath(playPath, color = tint)
      }
      XmbCategory.GAME -> {
        // PSP Classic Controller / Handheld Gamepad silhouette
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.10f, h * 0.28f),
          size = Size(w * 0.80f, h * 0.44f),
          cornerRadius = CornerRadius(w * 0.22f),
          style = stroke,
        )
        // Left D-pad cross
        drawLine(tint, Offset(w * 0.28f, h * 0.42f), Offset(w * 0.28f, h * 0.58f), strokeWidth = w * 0.07f)
        drawLine(tint, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.36f, h * 0.50f), strokeWidth = w * 0.07f)
        // Right action dots
        drawCircle(tint, radius = w * 0.042f, center = Offset(w * 0.70f, h * 0.42f))
        drawCircle(tint, radius = w * 0.042f, center = Offset(w * 0.78f, h * 0.50f))
        drawCircle(tint, radius = w * 0.042f, center = Offset(w * 0.70f, h * 0.58f))
        drawCircle(tint, radius = w * 0.042f, center = Offset(w * 0.62f, h * 0.50f))
      }
      XmbCategory.NETWORK -> {
        // PSP Network Globe + Orbit Wave icon
        drawCircle(
          color = tint,
          radius = w * 0.32f,
          center = Offset(w * 0.50f, h * 0.50f),
          style = stroke,
        )
        drawOval(
          color = tint,
          topLeft = Offset(w * 0.33f, h * 0.18f),
          size = Size(w * 0.34f, h * 0.64f),
          style = Stroke(width = w * 0.06f),
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.18f, h * 0.50f),
          end = Offset(w * 0.82f, h * 0.50f),
          strokeWidth = w * 0.06f,
        )
      }
    }
  }
}
