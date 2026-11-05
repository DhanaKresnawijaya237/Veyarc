package com.veyarc.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

enum class ThemePalette(val title: String, val lightAccent: Color, val darkAccent: Color, val companion: Color) {
    VEYARC("Veyarc", Color(0xFF713AA7), Color(0xFFD5B9FF), Color(0xFFCDBBE0)),
    GRAPHITE("Graphite", Color(0xFF435267), Color(0xFFB7C9E2), Color(0xFFCFD3DA)),
    BLOOM("Bloom", Color(0xFF983B65), Color(0xFFFFB0CE), Color(0xFFDAC1F5)),
    FERN("Fern", Color(0xFF306745), Color(0xFFA1D8AE), Color(0xFFC3D6A3)),
    HARBOR("Harbor", Color(0xFF23618C), Color(0xFF9DCEFF), Color(0xFF9BDAD8)),
    TERRACOTTA("Terracotta", Color(0xFF984C2D), Color(0xFFFFB697), Color(0xFFE5C38C)),
    TWILIGHT("Twilight", Color(0xFF5849A4), Color(0xFFC6B9FF), Color(0xFFFFB8D4)),
    DUNE("Dune", Color(0xFF795D27), Color(0xFFE8CB94), Color(0xFFD2C4AC)),
    LAGOON("Lagoon", Color(0xFF006B68), Color(0xFF85D8CF), Color(0xFFB7CDF6)),
    ORCHID("Orchid", Color(0xFF873E89), Color(0xFFF0AFF0), Color(0xFFBABEFF)),
    CITRINE("Citrine", Color(0xFF62651D), Color(0xFFD1D88C), Color(0xFF9FD8B6)),
    CRIMSON("Crimson", Color(0xFFA0304B), Color(0xFFFFB1BD), Color(0xFFE8BDAB)),
}

data class ThemeSettings(
    val lightPalette: ThemePalette = ThemePalette.VEYARC,
    val darkPalette: ThemePalette = ThemePalette.VEYARC,
    val lightIntensity: Float = 0.5f,
    val darkIntensity: Float = 0.5f,
)

internal fun normalizedIntensity(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 0.5f

internal fun themeColors(palette: ThemePalette, dark: Boolean, intensity: Float): ColorScheme {
    val base = if (dark) DarkColors else LightColors
    val amount = normalizedIntensity(intensity)
    // Shift surfaces together, keeping the hierarchy of cards and nested controls intact.
    val shift = if (dark) (0.5f - amount) * 0.14f else (amount - 0.5f) * if (amount < 0.5f) 0.2f else 0.04f
    fun surface(color: Color): Color {
        val tinted = if (palette == ThemePalette.VEYARC) {
            color
        } else {
            val gray = (color.red + color.green + color.blue) / 3f
            lerp(Color(gray, gray, gray), palette.darkAccent, if (dark) 0.025f else 0.04f)
        }
        return Color((tinted.red + shift).coerceIn(0f, 1f), (tinted.green + shift).coerceIn(0f, 1f), (tinted.blue + shift).coerceIn(0f, 1f))
    }
    val background = surface(base.background)
    val highest = surface(base.surfaceContainerHighest)
    val variant = surface(base.surfaceVariant)
    val textSurfaces = listOf(background, highest, variant, surface(base.surfaceDim), surface(base.surfaceBright))
    val primary = readable(if (dark) palette.darkAccent else palette.lightAccent, textSurfaces, dark)
    val secondary = readable(
        if (palette == ThemePalette.VEYARC) {
            base.secondary
        } else if (dark) {
            palette.companion
        } else {
            lerp(palette.lightAccent, Color.Black, 0.15f)
        },
        textSurfaces,
        dark,
    )
    val tertiary = readable(
        if (palette == ThemePalette.VEYARC) {
            base.tertiary
        } else if (dark) {
            lerp(palette.darkAccent, palette.companion, 0.5f)
        } else {
            palette.lightAccent
        },
        textSurfaces,
        dark,
    )
    val primaryContainer = if (palette == ThemePalette.VEYARC) base.primaryContainer else lerp(background, primary, if (dark) 0.25f else 0.12f)
    val secondaryContainer = if (palette == ThemePalette.VEYARC) base.secondaryContainer else lerp(background, secondary, if (dark) 0.22f else 0.12f)
    val tertiaryContainer = if (palette == ThemePalette.VEYARC) base.tertiaryContainer else lerp(background, tertiary, if (dark) 0.22f else 0.12f)
    return base.copy(
        primary = primary,
        onPrimary = readable(base.onPrimary, listOf(primary), !dark),
        primaryContainer = primaryContainer,
        onPrimaryContainer = readable(base.onPrimaryContainer, listOf(primaryContainer), dark),
        secondary = secondary,
        onSecondary = readable(base.onSecondary, listOf(secondary), !dark),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = readable(base.onSecondaryContainer, listOf(secondaryContainer), dark),
        tertiary = tertiary,
        onTertiary = readable(base.onTertiary, listOf(tertiary), !dark),
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = readable(base.onTertiaryContainer, listOf(tertiaryContainer), dark),
        inversePrimary = if (dark) palette.lightAccent else palette.darkAccent,
        surfaceTint = primary,
        background = background,
        onBackground = readable(base.onBackground, textSurfaces, dark),
        surface = background,
        onSurface = readable(base.onSurface, textSurfaces, dark),
        surfaceDim = surface(base.surfaceDim),
        surfaceBright = surface(base.surfaceBright),
        surfaceContainerLowest = surface(base.surfaceContainerLowest),
        surfaceContainerLow = surface(base.surfaceContainerLow),
        surfaceContainer = surface(base.surfaceContainer),
        surfaceContainerHigh = surface(base.surfaceContainerHigh),
        surfaceContainerHighest = highest,
        surfaceVariant = variant,
        onSurfaceVariant = readable(base.onSurfaceVariant, textSurfaces, dark),
        outline = readable(base.outline, listOf(background, highest), dark, 3f),
        outlineVariant = surface(base.outlineVariant),
    )
}

private fun readable(color: Color, surfaces: List<Color>, lighten: Boolean, minimum: Float = 4.5f): Color {
    fun contrast(candidate: Color): Float = surfaces.minOf { surface ->
        val first = candidate.luminance()
        val second = surface.luminance()
        (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
    }
    if (contrast(color) >= minimum) return color
    val target = if (lighten) Color.White else Color.Black
    var low = 0f
    var high = 1f
    repeat(12) {
        val middle = (low + high) / 2f
        if (contrast(lerp(color, target, middle)) >= minimum) high = middle else low = middle
    }
    return lerp(color, target, high)
}
