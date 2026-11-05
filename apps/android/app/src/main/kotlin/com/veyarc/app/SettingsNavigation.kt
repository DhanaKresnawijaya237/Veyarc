package com.veyarc.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

internal enum class SettingsSection(val id: String, val title: String, val icon: ImageVector) {
    ASSISTANT("assistant", "AI connection", Icons.Outlined.AutoAwesome),
    CONNECTIONS("connections", "Connections and permissions", Icons.Outlined.Security),
    LATCH("latch", "Edge latch", Icons.Outlined.TouchApp),
    APPEARANCE("appearance", "Appearance", Icons.Outlined.Palette),
    DATA("data", "Local data", Icons.Outlined.Storage),
    GUIDE("guide", "Guide", Icons.Outlined.MenuBook),
    ABOUT("about", "About", Icons.Outlined.Info),
}

@Composable
internal fun SettingsPageHeader(title: String, controls: (@Composable () -> Unit)? = null, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        controls?.invoke()
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.Outlined.Close, "Close settings section") }
    }
}

@Composable
internal fun SettingsRoot(
    onOpen: (String) -> Unit,
    aiControls: @Composable () -> Unit,
    latchControls: @Composable () -> Unit,
    ready: Boolean,
    theme: String,
    dataSummary: String,
    version: String?,
) {
    Column(Modifier.fillMaxSize()) {
        SettingsPageHeader("Settings")
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            val groups = listOf(
                "Automation" to listOf(SettingsSection.ASSISTANT, SettingsSection.CONNECTIONS, SettingsSection.LATCH),
                "App" to listOf(SettingsSection.APPEARANCE, SettingsSection.DATA),
                "Help" to listOf(SettingsSection.GUIDE, SettingsSection.ABOUT),
            )
            groups.forEach { (title, sections) ->
                item(key = title) {
                    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(title, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column {
                                sections.forEach { section ->
                                    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).testTag("settings-header-${section.title}").clickable { onOpen(section.id) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(section.icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(section.title, style = MaterialTheme.typography.titleMedium)
                                            val detail = when (section) {
                                                SettingsSection.CONNECTIONS -> if (ready) "Ready" else "Needs setup"
                                                SettingsSection.APPEARANCE -> theme
                                                SettingsSection.DATA -> dataSummary
                                                SettingsSection.ABOUT -> version
                                                else -> null
                                            }
                                            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        }
                                        when (section) {
                                            SettingsSection.ASSISTANT -> aiControls()
                                            SettingsSection.LATCH -> latchControls()
                                            else -> Unit
                                        }
                                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
