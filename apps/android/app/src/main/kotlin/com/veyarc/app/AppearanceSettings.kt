package com.veyarc.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.veyarc.app.ui.theme.ThemePalette
import com.veyarc.app.ui.theme.ThemeSettings
import com.veyarc.app.ui.theme.VeyarcTheme
import com.veyarc.app.ui.theme.themeColors
import kotlin.math.roundToInt

@Composable
internal fun AppearanceThemeSettings(
    mode: ThemePreference,
    settings: ThemeSettings,
    onModeChange: (ThemePreference) -> Unit,
    onPreview: (ThemeSettings) -> Unit,
    onSave: (ThemeSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Color mode", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemePreference.entries.forEach { option ->
                val selected = mode == option
                Surface(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).selectable(selected = selected, interactionSource = null, indication = null, role = Role.RadioButton, onClick = { onModeChange(option) }),
                    shape = RoundedCornerShape(22.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                ) {
                    Column(Modifier.padding(vertical = 14.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ModePreview(option, settings)
                        Text(option.name.lowercase().replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IntensitySlider("Light colors", settings.lightIntensity, settings.lightPalette, false, { onPreview(settings.copy(lightIntensity = it)) }, { onSave(settings.copy(lightIntensity = it)) })
                IntensitySlider("Dark colors", settings.darkIntensity, settings.darkPalette, true, { onPreview(settings.copy(darkIntensity = it)) }, { onSave(settings.copy(darkIntensity = it)) })
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Themes", style = MaterialTheme.typography.titleMedium)
            Text("Pick a pair, or choose each mode separately.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        BoxWithConstraints {
            val columns = when {
                maxWidth >= 540.dp -> 3
                maxWidth < 284.dp -> 1
                else -> 2
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ThemePalette.entries.chunked(columns).forEach { palettes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        palettes.forEach { palette ->
                            Surface(
                                Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = "Use ${palette.title} for both modes") { onSave(settings.copy(lightPalette = palette, darkPalette = palette)) },
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Column(Modifier.padding(horizontal = 8.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        ThemeSwatch(palette, false, settings.lightIntensity, settings.lightPalette == palette) { onSave(settings.copy(lightPalette = palette)) }
                                        ThemeSwatch(palette, true, settings.darkIntensity, settings.darkPalette == palette) { onSave(settings.copy(darkPalette = palette)) }
                                    }
                                    Text(palette.title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                                }
                            }
                        }
                        repeat(columns - palettes.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
private fun IntensitySlider(title: String, value: Float, palette: ThemePalette, dark: Boolean, onChange: (Float) -> Unit, onFinished: (Float) -> Unit) {
    var current by remember(value) { mutableFloatStateOf(value) }
    val gradient = remember(palette, dark) { Brush.horizontalGradient(listOf(themeColors(palette, dark, 0f).primaryContainer, themeColors(palette, dark, 1f).primaryContainer)) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text("${(value * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = current, onValueChange = {
            current = it
            onChange(it)
        }, onValueChangeFinished = { onFinished(current) }, modifier = Modifier.semantics { contentDescription = title }, track = {
            Box(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(gradient))
        })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Muted", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Vivid", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ThemeSwatch(palette: ThemePalette, dark: Boolean, intensity: Float, selected: Boolean, onSelect: () -> Unit) {
    val colors = remember(palette, dark, intensity) { themeColors(palette, dark, intensity) }
    val label = "${palette.title} ${if (dark) "dark" else "light"} theme"
    Box(
        Modifier.size(58.dp).clip(CircleShape).selectable(selected = selected, interactionSource = null, indication = null, role = Role.Button, onClick = onSelect).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Surface(Modifier.size(54.dp), shape = CircleShape, color = colors.background, border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Brush.radialGradient(listOf(colors.secondary.copy(alpha = 0.9f), Color.Transparent), Offset(size.width * 0.8f, size.height * 0.8f), size.width))
                drawCircle(Brush.radialGradient(listOf(colors.primary, Color.Transparent), Offset(size.width * 0.15f, size.height * 0.2f), size.width * 0.9f))
            }
        }
        if (selected) {
            Box(Modifier.align(Alignment.BottomEnd).size(20.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (dark) Icons.Outlined.DarkMode else Icons.Outlined.LightMode, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
private fun ModePreview(mode: ThemePreference, settings: ThemeSettings) {
    val light = remember(settings.lightPalette, settings.lightIntensity) { themeColors(settings.lightPalette, false, settings.lightIntensity) }
    val dark = remember(settings.darkPalette, settings.darkIntensity) { themeColors(settings.darkPalette, true, settings.darkIntensity) }
    Canvas(Modifier.size(width = 46.dp, height = 76.dp).clip(RoundedCornerShape(12.dp))) {
        val panels = if (mode == ThemePreference.SYSTEM) listOf(light, dark) else listOf(if (mode == ThemePreference.DARK) dark else light)
        val width = size.width / panels.size
        panels.forEachIndexed { index, colors ->
            val x = index * width
            drawRect(colors.background, Offset(x, 0f), Size(width, size.height))
            drawRect(colors.surfaceContainerHigh, Offset(x, 0f), Size(width, size.height * 0.2f))
            drawRoundRect(colors.onSurfaceVariant.copy(alpha = 0.5f), Offset(x + width * 0.12f, size.height * 0.32f), Size(width * 0.65f, size.height * 0.04f), CornerRadius(2.dp.toPx()))
            drawRoundRect(colors.onSurfaceVariant.copy(alpha = 0.3f), Offset(x + width * 0.12f, size.height * 0.41f), Size(width * 0.45f, size.height * 0.04f), CornerRadius(2.dp.toPx()))
            drawRoundRect(colors.primaryContainer, Offset(x + width * 0.26f, size.height * 0.6f), Size(width * 0.64f, size.height * 0.17f), CornerRadius(4.dp.toPx()))
            drawRoundRect(colors.primary, Offset(x + width * 0.32f, size.height * 0.91f), Size(width * 0.36f, size.height * 0.025f), CornerRadius(2.dp.toPx()))
        }
    }
}

@Preview(name = "Appearance · portrait", widthDp = 400, heightDp = 900)
@Preview(name = "Appearance · landscape", widthDp = 800, heightDp = 400)
@Composable
private fun AppearancePreview() {
    var settings by remember { mutableStateOf(ThemeSettings()) }
    var mode by remember { mutableStateOf(ThemePreference.DARK) }
    VeyarcTheme(darkTheme = mode != ThemePreference.LIGHT, appearance = settings, particlesEnabled = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AppearanceThemeSettings(mode, settings, { mode = it }, { settings = it }, { settings = it }, Modifier.verticalScroll(rememberScrollState()).padding(20.dp))
        }
    }
}
