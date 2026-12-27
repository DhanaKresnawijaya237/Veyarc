package com.veyarc.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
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

    // Keep background tint subtle so each mode retains its neutral base.
    fun tint(color: Color, seed: Color, strength: Float): Color {
        val lightness = color.convert(ColorSpaces.Oklab).red
        val hue = seed.convert(ColorSpaces.Oklab)
        return Color(lightness, hue.green * amount * strength, hue.blue * amount * strength, color.alpha, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
    }
    fun accent(color: Color): Color = tint(color, color, if (dark) 2f else 1f)
    fun surface(color: Color): Color {
        val lightness = color.convert(ColorSpaces.Oklab).red
        val strength = if (dark) 0.1f + lightness * 0.3f else 0.18f + (1f - lightness) * 0.4f
        return tint(color, palette.lightAccent, strength)
    }
    val background = surface(base.background)
    val highest = surface(base.surfaceContainerHighest)
    val variant = surface(base.surfaceVariant)
    val textSurfaces = listOf(background, highest, variant, surface(base.surfaceDim), surface(base.surfaceBright))
    val primary = readable(accent(if (dark) palette.darkAccent else palette.lightAccent), textSurfaces, dark)
    val secondary = readable(
        accent(
            if (palette == ThemePalette.VEYARC) {
                base.secondary
            } else if (dark) {
                palette.companion
            } else {
                lerp(palette.lightAccent, Color.Black, 0.15f)
            },
        ),
        textSurfaces,
        dark,
    )
    val tertiary = readable(
        accent(
            if (palette == ThemePalette.VEYARC) {
                base.tertiary
            } else if (dark) {
                lerp(palette.darkAccent, palette.companion, 0.5f)
            } else {
                palette.lightAccent
            },
        ),
        textSurfaces,
        dark,
    )
    val primaryContainer = tint(base.primaryContainer, palette.lightAccent, if (dark) 1.4f else 0.45f)
    val secondaryContainer = tint(base.secondaryContainer, if (dark) palette.companion else palette.lightAccent, if (dark) 1.8f else 0.6f)
    val tertiaryContainer = tint(base.tertiaryContainer, palette.lightAccent, if (dark) 1.2f else 0.4f)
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
        inversePrimary = accent(if (dark) palette.lightAccent else palette.darkAccent),
        surfaceTint = primary,
        background = background,
        onBackground = readable(tint(base.onBackground, palette.lightAccent, 0.12f), textSurfaces, dark),
        surface = background,
        onSurface = readable(tint(base.onSurface, palette.lightAccent, 0.12f), textSurfaces, dark),
        surfaceDim = surface(base.surfaceDim),
        surfaceBright = surface(base.surfaceBright),
        surfaceContainerLowest = surface(base.surfaceContainerLowest),
        surfaceContainerLow = surface(base.surfaceContainerLow),
        surfaceContainer = surface(base.surfaceContainer),
        surfaceContainerHigh = surface(base.surfaceContainerHigh),
        surfaceContainerHighest = highest,
        surfaceVariant = variant,
        onSurfaceVariant = readable(tint(base.onSurfaceVariant, palette.lightAccent, 0.12f), textSurfaces, dark),
        outline = readable(tint(base.outline, palette.lightAccent, 0.2f), listOf(background, highest), dark, 3f),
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
