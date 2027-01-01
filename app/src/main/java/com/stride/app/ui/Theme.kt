package com.stride.app.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stride.app.data.ThemeMode

val accentPresets = listOf(
    0xFF3D6B5C, 0xFF3B5BA9, 0xFF7A4FA3, 0xFFB4552D, 0xFFB23A5B, 0xFF3F3F46,
).map { it.toInt() }

@Composable
fun StrideTheme(model: MainViewModel, content: @Composable () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val seed = Color(settings.accent)
    // Lift dark accents on dark backgrounds so they stay readable.
    val primary = if (dark) lerp(seed, Color.White, 0.45f) else seed
    val onPrimary = if (primary.luminance() > 0.35f) Color(0xFF111111) else Color.White
    val background = if (dark) Color(0xFF0F1011) else Color(0xFFF7F7F5)
    val surface = if (dark) Color(0xFF1A1B1D) else Color.White
    val text = if (dark) Color(0xFFECECEA) else Color(0xFF1B1C1E)
    val muted = if (dark) Color(0xFFA2A4A8) else Color(0xFF65676C)
    val tint = lerp(surface, primary, if (dark) 0.22f else 0.12f)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colors = base.copy(
        primary = primary, onPrimary = onPrimary,
        primaryContainer = tint, onPrimaryContainer = text,
        secondaryContainer = tint, onSecondaryContainer = text,
        tertiary = primary, background = background, onBackground = text,
        surface = background, onSurface = text,
        surfaceVariant = lerp(surface, text, 0.06f), onSurfaceVariant = muted,
        surfaceContainerLowest = surface, surfaceContainerLow = surface, surfaceContainer = surface,
        surfaceContainerHigh = surface, surfaceContainerHighest = lerp(surface, text, 0.07f),
        outline = lerp(surface, text, 0.28f), outlineVariant = lerp(surface, text, 0.10f),
    )
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let {
            val bars = WindowCompat.getInsetsController(it, view)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
    }
    val type = Typography().let {
        it.copy(
            headlineLarge = it.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
            headlineMedium = it.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
            titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        )
    }
    MaterialTheme(
        colorScheme = colors,
        typography = type,
        shapes = Shapes(medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp)),
        content = content,
    )
}
