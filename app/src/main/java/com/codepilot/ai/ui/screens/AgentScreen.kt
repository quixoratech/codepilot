package com.codepilot.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.codepilot.ai.domain.agent.AgentRunStatus
import com.codepilot.ai.domain.agent.PlanStepStatus
import com.codepilot.ai.domain.model.MessageRole
import com.codepilot.ai.domain.provider.ProviderFactory
import com.codepilot.ai.ui.components.EmptyState
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.components.formatProjectDate
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel

/**
 * Phase 2 unified agent screen: provider profiles, project chats with
 * streaming output, task plan + execution timeline, tool activity, and a
 * first-class approval card (diff preview → approve/reject) for mutations.
 * The orchestrator behind it is bounded and cancellable (Stop).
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
    var showTimeline by remember { mutableStateOf(true) }
    val profile = state.selectedProfile
    val canResume = !state.isAgentWorking && state.messages.any { it.role == MessageRole.USER }

    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Agent", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)

        // --- status + current task ---
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(statusColor(state.agentStatus))
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        state.agentStatus.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        state.currentTask ?: "No task running. Describe what to build or fix.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
                if (state.isAgentWorking) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    TextButton(onClick = { viewModel.stopAgent() }) {
                        Text("Stop", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // --- plan pipeline ---
        if (state.currentTask != null) {
            SectionCard("Task plan") {
                state.planSteps.forEach { step ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            when (step.status) {
                                PlanStepStatus.DONE -> "✓"
                                PlanStepStatus.ACTIVE -> "●"
                                PlanStepStatus.PENDING -> "○"
                                PlanStepStatus.SKIPPED -> "—"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = when (step.status) {
                                PlanStepStatus.DONE -> Color(0xFF34D399)
                                PlanStepStatus.ACTIVE -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            step.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (step.status == PlanStepStatus.ACTIVE) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
                if (state.thinkingText.isNotBlank()) {
                    Text(
                        "Thinking: ${state.thinkingText.takeLast(400)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3
                    )
                }
            }
        }

        // --- approval card (the safety gate) ---
        state.pendingApproval?.let { approval ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(16.dp))
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Approval needed — ${approval.toolName}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        approval.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    approval.diffPreview?.let { diff ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 170.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.background)
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Text(
                                diff,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.decideApproval(false) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Reject", color = MaterialTheme.colorScheme.error) }
                        Button(
                            onClick = { viewModel.decideApproval(true) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Approve") }
                    }
                    Text(
                        "Nothing runs until you approve. Rejecting tells the agent to choose a safer approach.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // --- profile selector ---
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
                Text(ProviderFactory.capabilitySummary(profile.kind), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (profile.isConfigured) {
                        "Endpoint: ${profile.baseUrl}\nModel: ${profile.model}\n" +
                            if (state.hasApiKey) "API key: saved (encrypted)" else "API key: not saved"
                    } else {
                        "Not configured yet — add a base URL, model and API key in Settings."
                    },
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
            OutlinedButton(onClick = { viewModel.resumeLastTask() }, enabled = canResume) {
                Text("Resume")
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onOpenSettings) { Text("Settings") }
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

        // --- messages (+ live draft) ---
        if (state.messages.isEmpty() && state.draftAssistantText.isBlank()) {
            EmptyState(
                title = "Give the agent a task",
                body = "Configure a provider in Settings, then describe a change — e.g. “Add a dark-mode toggle to index.html and use it”. File changes pause for your approval with a diff."
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.messagesHasMore) {
                    item(key = "load-older-messages") {
                        OutlinedButton(onClick = { viewModel.loadOlderMessages() }) {
                            Text("Load older messages")
                        }
                    }
                }
                items(state.messages, key = { it.id }) { message ->
                    MessageBubble(
                        roleLabel = when (message.role) {
                            MessageRole.USER -> "You"
                            MessageRole.TOOL -> "Tool · ${message.toolName ?: "tool"}"
                            MessageRole.SYSTEM -> "System"
                            MessageRole.ASSISTANT -> "Assistant"
                        },
                        content = message.content,
                        isUser = message.role == MessageRole.USER,
                        isTool = message.role == MessageRole.TOOL
                    )
                }
                if (state.draftAssistantText.isNotBlank()) {
                    item {
                        MessageBubble(
                            roleLabel = "Assistant (streaming)",
                            content = state.draftAssistantText + " ▍",
                            isUser = false,
                            isTool = false
                        )
                    }
                }
            }
        }

        // --- execution timeline ---
        if (state.timeline.isNotEmpty()) {
            SectionCard("Execution timeline") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${state.timeline.size} event(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { showTimeline = !showTimeline }) { Text(if (showTimeline) "Collapse" else "Expand") }
                }
                if (showTimeline) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.timeline.takeLast(10).forEach { entry ->
                            Text(
                                "${timelineGlyph(entry.kind)} ${entry.label} — ${entry.detail}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = timelineColor(entry.kind),
                                maxLines = 2
                            )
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

        // --- composer ---
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Describe a coding task…") },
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
                Icon(Icons.Filled.Send, contentDescription = "Send task", tint = MaterialTheme.colorScheme.primary)
            }
        }
        Text(
            "Project: ${state.selectedProject?.name ?: "none selected (scratch workspace)"} · " +
                "Bounded runs (max ${state.settings.agentMaxSteps} tool rounds) · Stop cancels · chats stored locally.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MessageBubble(roleLabel: String, content: String, isUser: Boolean, isTool: Boolean) {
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
            color = when {
                isUser -> MaterialTheme.colorScheme.primary
                isTool -> MaterialTheme.colorScheme.surfaceVariant
                else -> MaterialTheme.colorScheme.surface
            },
            modifier = Modifier.fillMaxWidth(if (isUser) 0.85f else 0.95f)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    roleLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    content,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = if (isTool) FontFamily.Monospace else FontFamily.Default,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private fun statusColor(status: AgentRunStatus): Color = when (status) {
    AgentRunStatus.COMPLETED -> Color(0xFF34D399)
    AgentRunStatus.FAILED, AgentRunStatus.CANCELLED -> Color(0xFFF87171)
    AgentRunStatus.WAITING_APPROVAL -> Color(0xFFFBBF24)
    AgentRunStatus.RUNNING -> Color(0xFF22D3EE)
    AgentRunStatus.INTERRUPTED -> Color(0xFFFB7185)
    AgentRunStatus.IDLE -> Color(0xFF8B87A3)
}

private fun timelineGlyph(kind: String): String = when {
    kind.contains("failed") -> "✗"
    kind.contains("approval") -> "?"
    kind.contains("diff") -> "±"
    kind.contains("running") -> "●"
    kind.contains("cancelled") -> "■"
    kind.contains("completed") -> "✓"
    kind.contains("ok") -> "✓"
    else -> "•"
}

@Composable
private fun timelineColor(kind: String): Color = when {
    kind.contains("failed") || kind.contains("cancelled") -> MaterialTheme.colorScheme.error
    kind.contains("approval") -> Color(0xFFFBBF24)
    kind.contains("diff") -> MaterialTheme.colorScheme.secondary
    kind.contains("ok") || kind.contains("completed") -> Color(0xFF34D399)
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
