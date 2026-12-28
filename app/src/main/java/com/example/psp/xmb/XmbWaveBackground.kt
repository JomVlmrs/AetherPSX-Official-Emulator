package com.example.psp.xmb

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class XmbThemePalette(
  val id: String,
  val displayName: String,
  val topColor: Color,
  val midColor: Color,
  val bottomColor: Color,
  val ribbonColor: Color,
  val accentColor: Color,
) {
  CLASSIC_BLUE(
    id = "CLASSIC_BLUE",
    displayName = "Original Cobalt",
    topColor = Color(0xFF040B1A),
    midColor = Color(0xFF0C234B),
    bottomColor = Color(0xFF071329),
    ribbonColor = Color(0xFF4FD1FF),
    accentColor = Color(0xFF56A8FF),
  ),
  GLACIER_CYAN(
    id = "GLACIER_CYAN",
    displayName = "Glacier Cyan",
    topColor = Color(0xFF03141B),
    midColor = Color(0xFF0A394A),
    bottomColor = Color(0xFF051C24),
    ribbonColor = Color(0xFF64F4FF),
    accentColor = Color(0xFF4FD1FF),
  ),
  EMERALD_SILK(
    id = "EMERALD_SILK",
    displayName = "Emerald Silk",
    topColor = Color(0xFF04140F),
    midColor = Color(0xFF0A3D2E),
    bottomColor = Color(0xFF051D15),
    ribbonColor = Color(0xFF47F0A5),
    accentColor = Color(0xFF39D98A),
  ),
  CRIMSON_VELVET(
    id = "CRIMSON_VELVET",
    displayName = "Crimson Velvet",
    topColor = Color(0xFF19050B),
    midColor = Color(0xFF470D1D),
    bottomColor = Color(0xFF1F070E),
    ribbonColor = Color(0xFFFF6D8A),
    accentColor = Color(0xFFFF5C77),
  ),
  VIOLET_DUSK(
    id = "VIOLET_DUSK",
    displayName = "Violet Dusk",
    topColor = Color(0xFF100720),
    midColor = Color(0xFF2D1454),
    bottomColor = Color(0xFF15092B),
    ribbonColor = Color(0xFFD972FF),
    accentColor = Color(0xFFC56BFF),
  ),
  SOLAR_AMBER(
    id = "SOLAR_AMBER",
    displayName = "Solar Amber",
    topColor = Color(0xFF191004),
    midColor = Color(0xFF4A2C0A),
    bottomColor = Color(0xFF211406),
    ribbonColor = Color(0xFFFFC15E),
    accentColor = Color(0xFFFFB84D),
  ),
  OBSIDIAN_CARBON(
    id = "OBSIDIAN_CARBON",
    displayName = "Obsidian Carbon",
    topColor = Color(0xFF07090D),
    midColor = Color(0xFF181E29),
    bottomColor = Color(0xFF0A0D12),
    ribbonColor = Color(0xFFC9D8F0),
    accentColor = Color(0xFF90B4E8),
  ),
}

@Composable
fun XmbWaveBackground(
  palette: XmbThemePalette,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "xmb_wave")
  val phase by transition.animateFloat(
    initialValue = 0f,
    targetValue = (2f * PI).toFloat(),
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 14_000, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "wave_phase",
  )

  Canvas(modifier = modifier.fillMaxSize()) {
    val w = size.width
    val h = size.height

    // Deep vertical PSP gradient backdrop
    drawRect(
      brush = Brush.verticalGradient(
        colors = listOf(palette.topColor, palette.midColor, palette.bottomColor),
      ),
    )

    // Diagonal soft atmospheric glow
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(
          palette.ribbonColor.copy(alpha = 0.22f),
          Color.Transparent,
        ),
        center = Offset(w * 0.72f, h * 0.36f),
        radius = w * 0.65f,
      ),
      center = Offset(w * 0.72f, h * 0.36f),
      radius = w * 0.65f,
    )

    // Translucent silk ribbons (3 layered PSP XMB waves)
    val layers = 3
    for (layer in 0 until layers) {
      val path = Path()
      val fillPath = Path()
      val baseY = h * (0.50f + layer * 0.045f)
      val amp1 = h * (0.065f - layer * 0.012f)
      val amp2 = h * 0.032f
      val speedMult = 1f + layer * 0.35f
      val phaseShift = phase * speedMult + layer * 1.15f

      val step = (w / 48f).coerceAtLeast(12f)
      var x = 0f
      var started = false
      while (x <= w + step) {
        val nx = x / w
        val y = baseY +
          sin((nx * 2.2f * PI + phaseShift).toDouble()).toFloat() * amp1 +
          cos((nx * 3.7f * PI - phaseShift * 0.7f).toDouble()).toFloat() * amp2
        if (!started) {
          path.moveTo(x, y)
          fillPath.moveTo(x, y)
          started = true
        } else {
          path.lineTo(x, y)
          fillPath.lineTo(x, y)
        }
        x += step
      }

      fillPath.lineTo(w, h)
      fillPath.lineTo(0f, h)
      fillPath.close()

      drawPath(
        path = fillPath,
        brush = Brush.verticalGradient(
          colors = listOf(
            palette.ribbonColor.copy(alpha = 0.14f - layer * 0.03f),
            palette.ribbonColor.copy(alpha = 0.01f),
          ),
          startY = baseY - amp1,
          endY = h,
        ),
      )

      drawPath(
        path = path,
        color = Color.White.copy(alpha = 0.32f - layer * 0.08f),
        style = Stroke(width = 2.4f - layer * 0.5f),
      )
    }

    // Subtle floating XMB bokeh particles
    for (i in 0 until 16) {
      val seed = i * 1.73f
      val px = ((sin(phase * 0.3f + seed) * 0.45f + 0.5f) * w)
      val py = ((cos(phase * 0.25f + seed * 1.4f) * 0.32f + 0.48f) * h)
      val radius = 2.5f + (i % 4) * 1.6f
      drawCircle(
        color = Color.White.copy(alpha = 0.14f + (i % 3) * 0.06f),
        radius = radius,
        center = Offset(px, py),
      )
    }
  }
}
