package com.codepilot.ai.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.codepilot.ai.domain.model.ProjectInfo
import com.codepilot.ai.domain.model.ProjectTemplate
import com.codepilot.ai.ui.components.ConfirmDialog
import com.codepilot.ai.ui.components.CosmicHeader
import com.codepilot.ai.ui.components.EmptyState
import com.codepilot.ai.ui.components.formatProjectDate
import com.codepilot.ai.ui.viewmodel.CodePilotUiState

@Composable
fun ProjectsScreen(
    state: CodePilotUiState,
    onOpenProject: (ProjectInfo) -> Unit,
    onCreateProject: (String, ProjectTemplate) -> Unit,
    onDeleteProject: (String) -> Unit,
    onExportZip: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreate by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ProjectInfo?>(null) }

    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CosmicHeader(
            title = "Projects",
            subtitle = "Stored on-device under the app's private files. Everything here works offline.",
            reducedMotion = state.settings.reducedMotion
        )
        Button(onClick = { showCreate = true }, modifier = Modifier.fillMaxWidth()) {
            Text("New project")
        }
        if (state.isLoading) {
            Text("Loading projects…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.projects.isEmpty() && !state.isLoading) {
            EmptyState(
                title = "No projects yet",
                body = "Create your first project — a web template with an offline preview, plain notes, or an empty folder."
            )
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            items(state.projects, key = { it.id }) { project ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenProject(project) }
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(project.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            "${project.fileCount} file(s) · opened ${formatProjectDate(project.lastOpenedAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { onOpenProject(project) }) { Text("Open in editor") }
                            TextButton(onClick = { onExportZip(project.id) }) { Text("Export ZIP") }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { deleteTarget = project }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        NewProjectDialog(
            onDismiss = { showCreate = false },
            onConfirm = { name, template -> onCreateProject(name, template) }
        )
    }
    deleteTarget?.let { project ->
        ConfirmDialog(
            title = "Delete project?",
            body = "“${project.name}” and all its files, chat history and open tabs will be permanently deleted from this device.",
            confirmLabel = "Delete project",
            onDismiss = { deleteTarget = null },
            onConfirm = { onDeleteProject(project.id) }
        )
    }
}

@Composable
fun NewProjectDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, ProjectTemplate) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var template by remember { mutableStateOf(ProjectTemplate.WEB) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New project") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Project name") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Template", style = MaterialTheme.typography.labelLarge)
                ProjectTemplate.entries.forEach { option ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { template = option }.padding(vertical = 2.dp)
                    ) {
                        RadioButton(selected = template == option, onClick = { template = option })
                        Column(Modifier.padding(start = 4.dp)) {
                            Text(option.label, style = MaterialTheme.typography.bodyMedium)
                            Text(option.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "Templates are created locally in Kotlin — no network, no Termux, no Linux needed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name.trim(), template); onDismiss() }
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
