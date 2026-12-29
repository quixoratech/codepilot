package com.codepilot.ai.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.codepilot.ai.ui.components.CosmicHeader
import com.codepilot.ai.ui.components.InfoRow
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel

@Composable
fun SettingsScreen(
    state: CodePilotUiState,
    viewModel: CodePilotViewModel,
    onExportZip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val profile = state.selectedProfile
    var displayName by remember(profile?.id) { mutableStateOf(profile?.displayName.orEmpty()) }
    var baseUrl by remember(profile?.id) { mutableStateOf(profile?.baseUrl.orEmpty()) }
    var model by remember(profile?.id) { mutableStateOf(profile?.model.orEmpty()) }
    var enabled by remember(profile?.id) { mutableStateOf(profile?.isEnabled ?: false) }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            CosmicHeader(
                title = "Settings",
                subtitle = "Appearance, editor behaviour and your (optional) AI provider — stored on this device only.",
                reducedMotion = state.settings.reducedMotion
            )
        }
        item {
            SectionCard("Appearance — Deep Cosmic") {
                listOf(
                    "violet" to "Violet (default)",
                    "cyan" to "Cyan",
                    "rose" to "Rose",
                    "emerald" to "Emerald"
                ).forEach { (value, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { viewModel.setAccent(value) }.padding(vertical = 2.dp)
                    ) {
                        RadioButton(selected = state.settings.accent == value, onClick = { viewModel.setAccent(value) })
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                SettingSwitchRow(
                    title = "Reduced motion",
                    body = "Uses static gradients instead of animated transitions.",
                    checked = state.settings.reducedMotion,
                    onCheckedChange = { viewModel.setReducedMotion(it) }
                )
            }
        }
        item {
            SectionCard("Editor") {
                SettingSwitchRow(
                    title = "Autosave",
                    body = "Saves open tabs automatically about a second after you stop typing.",
                    checked = state.settings.autosave,
                    onCheckedChange = { viewModel.setAutosave(it) }
                )
                SettingSwitchRow(
                    title = "Confirm before deleting files",
                    body = "Ask for confirmation before deleting a file or folder in the explorer.",
                    checked = state.settings.confirmBeforeDelete,
                    onCheckedChange = { viewModel.setConfirmBeforeDelete(it) }
                )
            }
        }
        item {
            SectionCard("Agent provider") {
                if (state.profiles.isEmpty()) {
                    Text("Loading provider profiles…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        state.profiles.forEach { option ->
                            val selected = option.id == state.selectedProfileId
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable { viewModel.selectProfile(option.id) }
                            ) {
                                Text(
                                    option.kind.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                    if (profile != null) {
                        Text(
                            profile.kind.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it },
                            label = { Text("Display name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("Base URL (https, Phase 2)") },
                            placeholder = { Text("https://api.example.com/v1") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = model,
                            onValueChange = { model = it },
                            label = { Text("Model") },
                            placeholder = { Text("model-name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SettingSwitchRow(
                            title = "Enabled",
                            body = "Preferred profile when you open the agent screen.",
                            checked = enabled,
                            onCheckedChange = { enabled = it }
                        )
                        Button(
                            onClick = { profile.let { viewModel.saveProfile(it.id, displayName, baseUrl, model, enabled) } },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save provider") }
                        Text(
                            "Phase 1 stores only the endpoint and model name. API keys are never embedded in the app " +
                                "and will use encrypted storage with the Phase 2 adapters. Cleartext (http://) traffic " +
                                "is disabled in the manifest, so Phase 2 endpoints must be https.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item {
            SectionCard("Data & storage") {
                InfoRow("Projects", "App-private files (projects/)")
                InfoRow("Database", "Room (codepilot.db) + DataStore")
                InfoRow("Network in Phase 1", "None — fully offline")
                Spacer(Modifier.padding(2.dp))
                Button(
                    onClick = onExportZip,
                    enabled = state.selectedProject != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Export current project as ZIP") }
                Text(
                    "Export creates a ZIP in the app cache and opens the system share sheet. " +
                        "Ignored folders (.git, node_modules, build) are excluded. No project file is uploaded anywhere by CodePilot AI itself.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            SectionCard("About") {
                InfoRow("Version", "0.1.0 (Phase 1)")
                InfoRow("Primary ABI", "armeabi-v7a (ARM32)")
                InfoRow("License", "MIT — original implementation")
                InfoRow("Upstream inspiration", "AntiGem (GPL-3.0); no AntiGem code or branding is included")
                Text(
                    "See docs/ARCHITECTURE.md, docs/ARM32_COMPATIBILITY.md and docs/LICENSING.md in the repository. " +
                        "The floating companion (“pets”) is a later-phase customization and is not in Phase 1.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    body: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
