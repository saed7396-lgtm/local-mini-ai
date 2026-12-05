package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.core.model.AccentColorOption
import com.example.core.model.TextSizeOption
import com.example.core.model.ThemeMode

private val AppShapes =
  Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
  )

@Composable
fun OfflineChatTheme(
  themeMode: ThemeMode = ThemeMode.SYSTEM,
  accentColor: AccentColorOption = AccentColorOption.EMERALD,
  textSize: TextSizeOption = TextSizeOption.STANDARD,
  content: @Composable () -> Unit,
) {
  val isDark =
    when (themeMode) {
      ThemeMode.SYSTEM -> isSystemInDarkTheme()
      ThemeMode.DARK -> true
      ThemeMode.LIGHT -> false
    }

  val primary =
    when (accentColor) {
      AccentColorOption.EMERALD -> if (isDark) EmeraldAccentDark else EmeraldAccentLight
      AccentColorOption.OCEAN -> if (isDark) OceanAccentDark else OceanAccentLight
      AccentColorOption.AMBER -> if (isDark) AmberAccentDark else AmberAccentLight
      AccentColorOption.VIOLET -> if (isDark) VioletAccentDark else VioletAccentLight
      AccentColorOption.CORAL -> if (isDark) CoralAccentDark else CoralAccentLight
    }

  val colorScheme =
    if (isDark) {
      darkColorScheme(
        primary = primary,
        onPrimary = Color(0xFF0A0F0D),
        primaryContainer = primary.copy(alpha = 0.18f),
        onPrimaryContainer = primary,
        secondary = primary,
        background = DarkBackground,
        onBackground = DarkOnBackground,
        surface = DarkSurface,
        onSurface = DarkOnBackground,
        surfaceVariant = DarkSurfaceVariant,
        onSurfaceVariant = DarkOnSurfaceVariant,
        surfaceContainer = DarkSurfaceContainer,
        surfaceContainerLow = DarkSurface,
        surfaceContainerHigh = DarkSurfaceVariant,
        outline = DarkOutline,
        outlineVariant = DarkOutline.copy(alpha = 0.6f),
      )
    } else {
      lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = primary.copy(alpha = 0.12f),
        onPrimaryContainer = primary,
        secondary = primary,
        background = LightBackground,
        onBackground = LightOnBackground,
        surface = LightSurface,
        onSurface = LightOnBackground,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = LightOnSurfaceVariant,
        surfaceContainer = LightSurfaceContainer,
        surfaceContainerLow = LightSurface,
        surfaceContainerHigh = LightSurfaceVariant,
        outline = LightOutline,
        outlineVariant = LightOutline.copy(alpha = 0.6f),
      )
    }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = buildAppTypography(textSize.scale),
    shapes = AppShapes,
    content = content,
  )
}
