package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val PspDarkColorScheme = darkColorScheme(
  primary = PspCyanGlow,
  onPrimary = PspMidnightBg,
  primaryContainer = PspCobaltPrimary,
  onPrimaryContainer = PspIceText,
  secondary = PspCrossBlue,
  onSecondary = PspMidnightBg,
  secondaryContainer = PspSurfaceElevated,
  onSecondaryContainer = PspIceText,
  tertiary = PspTriangleGreen,
  background = PspMidnightBg,
  onBackground = PspIceText,
  surface = PspSurfaceDark,
  onSurface = PspIceText,
  surfaceVariant = PspSurfaceElevated,
  onSurfaceVariant = PspMutedText,
  outline = PspOutline,
  error = PspCircleRed,
)

@Composable
fun XmbPocketTheme(
  content: @Composable () -> Unit,
) {
  MaterialTheme(
    colorScheme = PspDarkColorScheme,
    typography = Typography,
    content = content,
  )
}
