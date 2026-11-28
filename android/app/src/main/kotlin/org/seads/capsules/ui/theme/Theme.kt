package org.seads.capsules.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SeadsDarkColors = darkColorScheme(
  primary = WitnessEmerald,
  onPrimary = Color(0xFF04130D),
  primaryContainer = WitnessEmeraldDim,
  onPrimaryContainer = Color(0xFFD1FAE5),
  secondary = NpuCyan,
  onSecondary = Color(0xFF041926),
  tertiary = SovereignGold,
  background = ObsidianBg,
  onBackground = TextPrimary,
  surface = SlateSurface,
  onSurface = TextPrimary,
  surfaceVariant = SlateElevated,
  onSurfaceVariant = TextSecondary,
  outline = SlateBorder,
  error = QuarantineCrimson,
)

@Composable
fun SEADsHybridCapsulesTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = SeadsDarkColors,
    typography = Typography,
    content = content,
  )
}
