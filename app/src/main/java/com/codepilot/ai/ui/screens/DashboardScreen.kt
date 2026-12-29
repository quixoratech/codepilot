package com.codepilot.ai.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.codepilot.ai.domain.model.ProjectInfo
import com.codepilot.ai.ui.components.CosmicHeader
import com.codepilot.ai.ui.components.EmptyState
import com.codepilot.ai.ui.components.InfoRow
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.components.formatProjectDate
import com.codepilot.ai.ui.viewmodel.CodePilotUiState

@Composable
fun DashboardScreen(
    state: CodePilotUiState,
    onOpenProject: (ProjectInfo) -> Unit,
    onCreateProject: (String, com.codepilot.ai.domain.model.ProjectTemplate) -> Unit,
    onOpenAgent: () -> Unit,
    onExportZip: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreate by remember { mutableStateOf(false) }
    val totalFiles = state.projects.sumOf { it.fileCount }
    val enabledProfiles = state.profiles.count { it.isEnabled }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            CosmicHeader(
                title = "CodePilot AI",
                subtitle = "An autonomous-coding IDE built for ARM32 phones. Phase 1: the local IDE, fully offline.",
                reducedMotion = state.settings.reducedMotion
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StatCard("Projects", state.projects.size.toString(), Modifier.weight(1f))
                StatCard("Files", totalFiles.toString(), Modifier.weight(1f))
                StatCard("Open tabs", state.tabs.size.toString(), Modifier.weight(1f))
            }
        }
        item {
            SectionCard("Get started") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { showCreate = true }, modifier = Modifier.weight(1f)) { Text("New project") }
                    OutlinedButton(onClick = onOpenAgent, modifier = Modifier.weight(1f)) { Text("Agent shell") }
                }
                state.selectedProject?.let { project ->
                    OutlinedButton(
                        onClick = { onOpenProject(project) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Continue: ${project.name}") }
                }
                OutlinedButton(
                    onClick = onExportZip,
                    enabled = state.selectedProject != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Export current project as ZIP") }
            }
        }
        if (state.projects.isEmpty() && !state.isLoading) {
            item {
                EmptyState(
                    title = "Create your first project",
                    body = "Try the Web app template: edit index.html, style.css and script.js, then use the built-in preview — no server required."
                )
            }
        }
        items(state.projects.take(5), key = { it.id }) { project ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth().clickable { onOpenProject(project) }
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(project.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "${project.fileCount} file(s) · last opened ${formatProjectDate(project.lastOpenedAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item {
            SectionCard("Phase 1 scope — honest status") {
                InfoRow("Local IDE (editor, preview, ZIP)", "Ready, offline")
                InfoRow("Agent profiles configured", "$enabledProfiles enabled of ${state.profiles.size}")
                InfoRow("AI agent engine", "Phase 2 (bounded, approval-gated)")
                InfoRow("Git / plugins / remote Linux", "Phase 3")
                Text(
                    "Phase 2 adds a bounded autonomous agent (inspect → plan → tools → diff → validate) " +
                        "with approval prompts and rollback. Live providers need your own endpoint/API key " +
                        "configured in Settings; nothing is sent anywhere until you run a task.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            SectionCard("Device fit") {
                InfoRow("Primary ABI", "armeabi-v7a (ARM32)")
                InfoRow("Secondary ABI", "arm64-v8a")
                InfoRow("Android minimum", "API 24 (Android 7.0)")
                InfoRow("Root / Termux required", "No")
                InfoRow("Network required", "No — only for optional providers")
            }
        }
    }

    if (showCreate) {
        NewProjectDialog(
            onDismiss = { showCreate = false },
            onConfirm = { name, template -> onCreateProject(name, template) }
        )
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
