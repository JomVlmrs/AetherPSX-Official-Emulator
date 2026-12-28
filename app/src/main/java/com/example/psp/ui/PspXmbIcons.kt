package com.example.psp.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.psp.xmb.XmbCategory

/**
 * Renders an XMB category icon:
 * - Uses the extracted image from an imported ZIP icon pack (e.g., Original_XMB_by_innercy_white.zip) if available.
 * - Otherwise renders the classic Original XMB+ (White) glowing silhouette vectors.
 */
@Composable
fun PspXmbCategoryVectorIcon(
  category: XmbCategory,
  tint: Color,
  modifier: Modifier = Modifier,
  iconSize: Dp = 26.dp,
  customIconBytes: ByteArray? = null,
) {
  if (customIconBytes != null) {
    val bmp = remember(customIconBytes) {
      BitmapFactory.decodeByteArray(customIconBytes, 0, customIconBytes.size)
    }
    if (bmp != null) {
      Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = category.title,
        modifier = modifier.size(iconSize),
        contentScale = ContentScale.Fit,
      )
      return
    }
  }

  // Built-in Original XMB+ (White) silhouette style
  Canvas(modifier = modifier.size(iconSize)) {
    val w = size.width
    val h = size.height
    val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val glow = tint.copy(alpha = 0.28f)
    val cut = Color.Black.copy(alpha = 0.22f)

    when (category) {
      XmbCategory.SETTINGS -> {
        // Original XMB+ White Toolbox / Briefcase
        drawRoundRect(
          color = glow,
          topLeft = Offset(w * 0.10f, h * 0.26f),
          size = Size(w * 0.80f, h * 0.60f),
          cornerRadius = CornerRadius(w * 0.11f),
        )
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.14f, h * 0.30f),
          size = Size(w * 0.72f, h * 0.52f),
          cornerRadius = CornerRadius(w * 0.09f),
        )
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.34f, h * 0.16f),
          size = Size(w * 0.32f, h * 0.18f),
          cornerRadius = CornerRadius(w * 0.05f),
          style = stroke,
        )
        // Latch detail
        drawLine(
          color = cut,
          start = Offset(w * 0.14f, h * 0.50f),
          end = Offset(w * 0.86f, h * 0.50f),
          strokeWidth = w * 0.055f,
        )
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.43f, h * 0.44f),
          size = Size(w * 0.14f, h * 0.14f),
          cornerRadius = CornerRadius(w * 0.03f),
        )
      }
      XmbCategory.PHOTO -> {
        // Original XMB+ White Digital Camera
        drawRoundRect(
          color = glow,
          topLeft = Offset(w * 0.09f, h * 0.23f),
          size = Size(w * 0.82f, h * 0.60f),
          cornerRadius = CornerRadius(w * 0.11f),
        )
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.12f, h * 0.26f),
          size = Size(w * 0.76f, h * 0.54f),
          cornerRadius = CornerRadius(w * 0.09f),
        )
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.30f, h * 0.16f),
          size = Size(w * 0.28f, h * 0.14f),
          cornerRadius = CornerRadius(w * 0.04f),
        )
        drawCircle(
          color = cut,
          radius = w * 0.18f,
          center = Offset(w * 0.50f, h * 0.53f),
        )
        drawCircle(
          color = tint,
          radius = w * 0.11f,
          center = Offset(w * 0.50f, h * 0.53f),
        )
        drawCircle(
          color = cut,
          radius = w * 0.05f,
          center = Offset(w * 0.74f, h * 0.38f),
        )
      }
      XmbCategory.MUSIC -> {
        // Original XMB+ White Beamed Musical Note
        drawOval(
          color = glow,
          topLeft = Offset(w * 0.13f, h * 0.59f),
          size = Size(w * 0.30f, h * 0.25f),
        )
        drawOval(
          color = glow,
          topLeft = Offset(w * 0.55f, h * 0.53f),
          size = Size(w * 0.30f, h * 0.25f),
        )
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
          strokeWidth = w * 0.09f,
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.79f, h * 0.62f),
          end = Offset(w * 0.79f, h * 0.16f),
          strokeWidth = w * 0.09f,
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.37f, h * 0.22f),
          end = Offset(w * 0.79f, h * 0.16f),
          strokeWidth = w * 0.14f,
          cap = StrokeCap.Round,
        )
      }
      XmbCategory.VIDEO -> {
        // Original XMB+ White Filmstrip with sprockets & play notch
        drawRoundRect(
          color = glow,
          topLeft = Offset(w * 0.11f, h * 0.17f),
          size = Size(w * 0.78f, h * 0.66f),
          cornerRadius = CornerRadius(w * 0.09f),
        )
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.14f, h * 0.20f),
          size = Size(w * 0.72f, h * 0.60f),
          cornerRadius = CornerRadius(w * 0.07f),
        )
        for (i in 0..2) {
          val y = h * (0.28f + i * 0.18f)
          drawRect(color = cut, topLeft = Offset(w * 0.19f, y), size = Size(w * 0.09f, h * 0.10f))
          drawRect(color = cut, topLeft = Offset(w * 0.72f, y), size = Size(w * 0.09f, h * 0.10f))
        }
        val playPath = Path().apply {
          moveTo(w * 0.43f, h * 0.37f)
          lineTo(w * 0.63f, h * 0.50f)
          lineTo(w * 0.43f, h * 0.63f)
          close()
        }
        drawPath(playPath, color = cut)
      }
      XmbCategory.GAME -> {
        // Original XMB+ White Classic Controller silhouette
        drawRoundRect(
          color = glow,
          topLeft = Offset(w * 0.07f, h * 0.25f),
          size = Size(w * 0.86f, h * 0.50f),
          cornerRadius = CornerRadius(w * 0.25f),
        )
        drawRoundRect(
          color = tint,
          topLeft = Offset(w * 0.10f, h * 0.28f),
          size = Size(w * 0.80f, h * 0.44f),
          cornerRadius = CornerRadius(w * 0.22f),
        )
        // Cutout D-pad cross
        drawLine(cut, Offset(w * 0.29f, h * 0.40f), Offset(w * 0.29f, h * 0.60f), strokeWidth = w * 0.075f)
        drawLine(cut, Offset(w * 0.19f, h * 0.50f), Offset(w * 0.39f, h * 0.50f), strokeWidth = w * 0.075f)
        // Cutout action dots
        drawCircle(cut, radius = w * 0.048f, center = Offset(w * 0.70f, h * 0.41f))
        drawCircle(cut, radius = w * 0.048f, center = Offset(w * 0.79f, h * 0.50f))
        drawCircle(cut, radius = w * 0.048f, center = Offset(w * 0.70f, h * 0.59f))
        drawCircle(cut, radius = w * 0.048f, center = Offset(w * 0.61f, h * 0.50f))
      }
      XmbCategory.NETWORK -> {
        // Original XMB+ White Network Globe
        drawCircle(
          color = glow,
          radius = w * 0.36f,
          center = Offset(w * 0.50f, h * 0.50f),
        )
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
          style = Stroke(width = w * 0.065f),
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.18f, h * 0.50f),
          end = Offset(w * 0.82f, h * 0.50f),
          strokeWidth = w * 0.065f,
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.24f, h * 0.33f),
          end = Offset(w * 0.76f, h * 0.33f),
          strokeWidth = w * 0.05f,
        )
        drawLine(
          color = tint,
          start = Offset(w * 0.24f, h * 0.67f),
          end = Offset(w * 0.76f, h * 0.67f),
          strokeWidth = w * 0.05f,
        )
      }
    }
  }
}
