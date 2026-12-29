package com.codepilot.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.codepilot.ai.domain.mcp.McpToolInfo
import com.codepilot.ai.ui.components.EmptyState
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.components.formatProjectDate
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel
import com.codepilot.ai.ui.viewmodel.McpServerUi

/**
 * Phase 3 MCP manager: Streamable-HTTP server configs, connect/ping,
 * tool discovery, and tool calls that ALWAYS pass through an explicit
 * confirmation dialog showing server, tool and arguments first.
 * The stdio transport is not offered (stock Android cannot spawn local
 * server processes) — running servers remotely is the supported path.
 */
@Composable
fun McpScreen(
    state: CodePilotUiState,
    viewModel: CodePilotViewModel,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null
) {
    var editing by remember { mutableStateOf<McpServerUi?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<McpServerUi?>(null) }
    var callTarget by remember { mutableStateOf<Pair<McpServerUi, McpToolInfo>?>(null) }
    var callArgs by remember { mutableStateOf("{}") }
    var dismissedResult by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back to tools")
                }
            }
            Text("MCP servers", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            Button(onClick = { editing = null; showEditor = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.padding(horizontal = 2.dp))
                Text("Add server")
            }
        }

        SectionCard("How MCP works here") {
            Text(
                "Model Context Protocol over Streamable HTTP: CodePilot connects to an MCP server you run " +
                    "(HTTPS, or loopback/LAN HTTP you configure yourself), discovers its tools, and lets you " +
                    "call them — every call needs your confirmation with the exact arguments first.\n" +
                    "The stdio transport is not supported on stock Android (local server binaries cannot run), " +
                    "and no compatibility is claimed beyond servers that answer this protocol.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        state.mcpCallResult?.let { result ->
            if (result != dismissedResult) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Last tool result", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Box(
                            Modifier.fillMaxWidth().heightIn(max = 200.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.background)
                                .horizontalScroll(rememberScrollState())
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Text(result, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
                        }
                        TextButton(onClick = { dismissedResult = result }) { Text("Dismiss") }
                    }
                }
            }
        }

        if (state.mcpServers.isEmpty()) {
            EmptyState(
                title = "No MCP servers yet",
                body = "Add one with the MCP endpoint URL of a server you run (for example http://127.0.0.1:8080/mcp on your PC via USB/LAN tunnel, or an https://…/mcp URL), then tap Connect to discover its tools."
            )
        }

        state.mcpServers.forEach { server ->
            val busy = state.mcpBusyServerId == server.id
            val tools = state.mcpTools[server.id]
            SectionCard("Server") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(server.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(server.url, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (server.hasToken) {
                            Text("Auth token saved (encrypted)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        if (server.lastConnectedAt > 0) {
                            Text("Last connected ${formatProjectDate(server.lastConnectedAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (server.lastError.isNotBlank()) {
                            Text(server.lastError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        state.mcpDiagnostics[server.id]?.let { diag ->
                            Text(diag, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (busy) {
                        CircularProgressIndicator(Modifier.padding(horizontal = 6.dp))
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Enabled", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Checkbox(
                            checked = server.enabled,
                            onCheckedChange = { viewModel.setMcpServerEnabled(server.id, it) }
                        )
                    }
                    IconButton(onClick = { deleteTarget = server }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete ${server.name}", tint = MaterialTheme.colorScheme.error)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.mcpConnect(server.id) },
                        enabled = server.enabled && !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("Connect + list tools") }
                    OutlinedButton(
                        onClick = { viewModel.mcpPing(server.id) },
                        enabled = server.enabled && !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("Ping") }
                    OutlinedButton(
                        onClick = { editing = server; showEditor = true },
                        modifier = Modifier.weight(1f)
                    ) { Text("Edit") }
                }
                if (!server.enabled) {
                    Text("Disabled — enable it to connect (config is kept).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (tools != null) {
                    Text("Tools (${tools.size})", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    if (tools.isEmpty()) {
                        Text("Server connected but reported no tools.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    tools.forEach { tool ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(tool.name, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.secondary)
                                if (tool.description.isNotBlank()) {
                                    Text(tool.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Box(
                                    Modifier.fillMaxWidth().heightIn(max = 110.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .horizontalScroll(rememberScrollState())
                                        .verticalScroll(rememberScrollState())
                                        .padding(8.dp)
                                ) {
                                    Text(tool.inputSchemaJson, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
                                }
                                OutlinedButton(
                                    onClick = {
                                        callTarget = server to tool
                                        callArgs = "{}"
                                    },
                                    enabled = !busy
                                ) { Text("Call tool…") }
                            }
                        }
                    }
                } else if (server.enabled) {
                    Text("Not connected yet — tap Connect + list tools.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (showEditor) {
        McpServerEditorDialog(
            existing = editing,
            onDismiss = { showEditor = false },
            onSave = { name, url, enabled, token ->
                viewModel.saveMcpServer(editing?.id, name, url, enabled, token)
                showEditor = false
            },
            onClearToken = {
                editing?.let { viewModel.clearMcpToken(it.id) }
            }
        )
    }

    deleteTarget?.let { server ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete MCP server?") },
            text = { Text("“${server.name}” and its saved token will be removed from this device. The server itself is unaffected.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteMcpServer(server.id)
                    deleteTarget = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }

    callTarget?.let { (server, tool) ->
        AlertDialog(
            onDismissRequest = { callTarget = null },
            title = { Text("Call ${tool.name}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Server: ${server.name}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (tool.description.isNotBlank()) {
                        Text(tool.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                    OutlinedTextField(
                        value = callArgs,
                        onValueChange = { callArgs = it },
                        label = { Text("Arguments (JSON object)") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 70.dp, max = 160.dp)
                    )
                    Text(
                        "Next step is a final confirmation showing exactly these arguments before anything is sent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.mcpRequestCall(server.id, tool.name, callArgs)
                    callTarget = null
                }) { Text("Review call") }
            },
            dismissButton = { TextButton(onClick = { callTarget = null }) { Text("Cancel") } }
        )
    }

    state.mcpPendingCall?.let { pending ->
        AlertDialog(
            onDismissRequest = { viewModel.mcpCancelCall() },
            title = { Text("Confirm MCP tool call") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Server: ${pending.serverName}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("Tool: ${pending.toolName}", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
                    Box(
                        Modifier.fillMaxWidth().heightIn(max = 160.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.background)
                            .horizontalScroll(rememberScrollState())
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp)
                    ) {
                        Text(pending.argumentsJson, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Text(
                        "Only this exact call will be sent. If you don't recognize the arguments, cancel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.mcpConfirmCall() }) { Text("Send call") } },
            dismissButton = { TextButton(onClick = { viewModel.mcpCancelCall() }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun McpServerEditorDialog(
    existing: McpServerUi?,
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, enabled: Boolean, token: String) -> Unit,
    onClearToken: () -> Unit
) {
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var url by remember(existing?.id) { mutableStateOf(existing?.url.orEmpty()) }
    var enabled by remember(existing?.id) { mutableStateOf(existing?.enabled ?: true) }
    var token by remember(existing?.id) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add MCP server" else "Edit MCP server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text("Endpoint URL") },
                    placeholder = { Text("https://…/mcp or http://127.0.0.1:8080/mcp") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = token, onValueChange = { token = it },
                    label = { Text("Bearer token (optional)") },
                    placeholder = {
                        Text(
                            if (existing?.hasToken == true) "Saved (encrypted) — blank keeps it"
                            else "Sent as Authorization: Bearer …"
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                    Text("Enabled", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
                Text(
                    "HTTPS is required for public endpoints; plain HTTP is accepted only for loopback/LAN addresses you enter yourself. " +
                        "The token is stored encrypted (Android Keystore), never logged.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, url, enabled, token) },
                enabled = name.isNotBlank() && url.isNotBlank()
            ) { Text("Save server") }
        },
        dismissButton = {
            Row {
                if (existing?.hasToken == true) {
                    TextButton(onClick = { onClearToken() }) { Text("Clear token", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
