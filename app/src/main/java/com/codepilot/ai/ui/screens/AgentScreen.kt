package com.codepilot.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.codepilot.ai.domain.model.MessageRole
import com.codepilot.ai.ui.components.EmptyState
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.components.formatProjectDate
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel

/**
 * Phase 1 agent UI shell: real profile/session/message data model, composer,
 * tool-activity visibility and stop control — backed by an honest
 * NotYetConnectedAgentBackend. No AI request is made and no fake answer is
 * generated; live adapters arrive in Phase 2 behind the same interfaces.
 */
@Composable
fun AgentScreen(
    state: CodePilotUiState,
    viewModel: CodePilotViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var input by remember { mutableStateOf("") }
    var showSessions by remember { mutableStateOf(false) }
    var showTools by remember { mutableStateOf(false) }
    val profile = state.selectedProfile

    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Agent", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(
            "Unified chat shell for all future providers. Phase 1 executes no AI requests.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Profile selector
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.profiles.forEach { option ->
                val selected = option.id == state.selectedProfileId
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clickable { viewModel.selectProfile(option.id) }
                ) {
                    Text(
                        option.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }

        if (profile != null) {
            SectionCard("Selected provider — ${profile.kind.label}") {
                Text(profile.kind.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (profile.isConfigured) "Endpoint: ${profile.baseUrl} · Model: ${profile.model}"
                    else "Not configured yet — add a base URL and model in Settings. No API key is stored in Phase 1.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Capabilities today: local session storage, no streaming, no tool execution. " +
                        "Live streaming/tool-calling are declared per provider in Phase 2 only after an adapter is tested.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { viewModel.createSession() }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("New chat")
            }
            OutlinedButton(onClick = { showSessions = !showSessions }) {
                Text(if (showSessions) "Hide chats" else "Chats (${state.sessions.size})")
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onOpenSettings) { Text("Provider settings") }
        }

        if (showSessions) {
            SectionCard("Chat history") {
                if (state.sessions.isEmpty()) {
                    Text("No chats yet for this project.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.sessions.forEach { session ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    Modifier.weight(1f).clickable { viewModel.selectSession(session.id) }.padding(vertical = 6.dp)
                                ) {
                                    Text(
                                        session.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (session.id == state.selectedSessionId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                    Text(
                                        formatProjectDate(session.updatedAt),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { viewModel.deleteSession(session.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete chat", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Messages
        if (state.messages.isEmpty()) {
            EmptyState(
                title = "Start a chat (Phase 1 shell)",
                body = "Send a message to see an honest status reply. Configure a provider in Settings; live AI execution arrives in Phase 2 — nothing is uploaded in Phase 1."
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.messages, key = { it.id }) { message ->
                    val isUser = message.role == MessageRole.USER
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            shape = RoundedCornerShape(
                                topStart = 18.dp, topEnd = 18.dp,
                                bottomStart = if (isUser) 18.dp else 4.dp,
                                bottomEnd = if (isUser) 4.dp else 18.dp
                            ),
                            color = when (message.role) {
                                MessageRole.USER -> MaterialTheme.colorScheme.primary
                                MessageRole.TOOL -> MaterialTheme.colorScheme.surfaceVariant
                                else -> MaterialTheme.colorScheme.surface
                            },
                            modifier = Modifier.fillMaxWidth(if (isUser) 0.85f else 0.95f)
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    when (message.role) {
                                        MessageRole.USER -> "You"
                                        MessageRole.TOOL -> "Tool · ${message.toolName ?: "tool"}"
                                        MessageRole.SYSTEM -> "System"
                                        MessageRole.ASSISTANT -> "Assistant"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    message.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = if (message.role == MessageRole.TOOL) FontFamily.Monospace else FontFamily.Default,
                                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        if (state.toolActivity.isNotEmpty()) {
            SectionCard("Tool activity") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${state.toolActivity.size} event(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { showTools = !showTools }) { Text(if (showTools) "Collapse" else "Expand") }
                }
                if (showTools) {
                    state.toolActivity.takeLast(6).forEach { activity ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.background).padding(8.dp)) {
                            Column {
                                Text(
                                    "${activity.name} · ${activity.status}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    activity.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        if (state.isAgentWorking) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)).padding(10.dp)
            ) {
                CircularProgressIndicator(Modifier.width(18.dp))
                Text("Working…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                TextButton(onClick = { viewModel.stopAgent() }) { Text("Stop", color = MaterialTheme.colorScheme.error) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Message the agent (nothing is sent in Phase 1)") },
                modifier = Modifier.weight(1f),
                maxLines = 4
            )
            IconButton(
                onClick = {
                    viewModel.sendMessage(input)
                    input = ""
                },
                enabled = input.isNotBlank() && !state.isAgentWorking
            ) {
                Icon(Icons.Filled.Send, contentDescription = "Send message", tint = MaterialTheme.colorScheme.primary)
            }
        }
        Text(
            "Project: ${state.selectedProject?.name ?: "none selected"} · Chats are stored locally on this device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
