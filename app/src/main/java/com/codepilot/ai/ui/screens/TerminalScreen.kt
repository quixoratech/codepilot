package com.codepilot.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel
import com.codepilot.ai.ui.viewmodel.TerminalLineKind

/**
 * Phase 3 terminal with two strictly separated modes:
 *  - Local: the restricted, project-confined Kotlin interpreter (genuinely
 *    runs on ARM32 Android; no binaries, no shell syntax).
 *  - Remote: user-configured SSH server via JSch (streaming, cancellable,
 *    TOFU-pinned host keys, password in Keystore). Heavy toolchains such as
 *    Python/Node/compilers belong here — never silently, only on explicit
 *    Connect + typed commands.
 */
@Composable
fun TerminalScreen(
    state: CodePilotUiState,
    viewModel: CodePilotViewModel,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null
) {
    var input by remember { mutableStateOf("") }
    val history = remember { mutableStateListOf<String>() }
    var historyIndex by remember { mutableStateOf(-1) }
    val listState = rememberLazyListState()

    fun submit() {
        val text = input.trim()
        if (text.isEmpty()) return
        history.add(0, text)
        historyIndex = -1
        viewModel.terminalSubmit(text)
        input = ""
    }

    LaunchedEffect(state.terminalLines.size) {
        val lastIndex = state.terminalLines.lastIndex
        if (lastIndex >= 0) {
            runCatching { listState.animateScrollToItem(lastIndex) }
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onBack != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back to tools")
                }
                Text("Terminal", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        } else {
            Text("Terminal", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("local" to "Local (this device)", "remote" to "Remote (SSH)").forEach { (mode, label) ->
                val selected = state.terminalMode == mode
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.modeChipClick { viewModel.setTerminalMode(mode) }
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }

        Text(
            if (state.terminalMode == "remote") {
                state.sshStatusText ?: "Remote mode is off until you connect to your own SSH server."
            } else {
                val cwd = state.terminalCwd.ifBlank { "/" }
                "Project-local session · cwd $cwd · confined to the open project (or scratch workspace)"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (state.terminalMode == "remote") {
            RemoteConfigCard(state, viewModel)
        } else {
            SectionCard("Local commands") {
                Text(
                    "pwd · cd · ls · cat · echo · grep · find · wc · head · tail · mkdir · touch · cp · mv · rm --confirm · date · help\n" +
                        "Plus: git status/add/commit -m/log/branch/diff/init/pull/push/fetch (via the built-in Git engine).\n" +
                        "python/node/compilers do NOT exist on stock ARM32 Android and are never faked here — use Remote (SSH) for them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Output transcript
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            if (state.terminalLines.isEmpty()) {
                Text(
                    if (state.terminalMode == "remote") {
                        "No remote output yet. Connect above, then type a command — it runs only on your server."
                    } else {
                        "Type 'help' to see supported local commands."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(10.dp)) {
                    items(state.terminalLines) { line ->
                        Text(
                            line.text.ifEmpty { " " },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = when (line.kind) {
                                TerminalLineKind.INPUT -> MaterialTheme.colorScheme.secondary
                                TerminalLineKind.ERROR -> MaterialTheme.colorScheme.error
                                TerminalLineKind.SYSTEM -> MaterialTheme.colorScheme.onSurfaceVariant
                                TerminalLineKind.OUTPUT -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }
        }

        if (state.terminalBusy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.padding(2.dp))
                Text(
                    if (state.terminalMode == "remote") "Running on server…" else "Running locally…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { viewModel.terminalStop() }) {
                    Text("Stop", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = {
                    if (history.isNotEmpty()) {
                        historyIndex = (historyIndex + 1).coerceAtMost(history.lastIndex)
                        input = history[historyIndex]
                    }
                },
                enabled = history.isNotEmpty()
            ) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Previous command")
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(if (state.terminalMode == "remote") "Command to run on server…" else "Local command…") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() })
            )
            IconButton(onClick = { submit() }, enabled = input.isNotBlank() && !state.terminalBusy) {
                Icon(Icons.Filled.Send, contentDescription = "Run command", tint = MaterialTheme.colorScheme.primary)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { viewModel.clearTerminal() }) { Text("Clear output") }
            Text(
                "Local mode never runs binaries or shell syntax. Remote mode sends only what you type.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }
    }
}

@Composable
private fun RemoteConfigCard(state: CodePilotUiState, viewModel: CodePilotViewModel) {
    var host by remember(state.settings.sshHost) { mutableStateOf(state.settings.sshHost) }
    var port by remember(state.settings.sshPort) { mutableStateOf(state.settings.sshPort.toString()) }
    var username by remember(state.settings.sshUsername) { mutableStateOf(state.settings.sshUsername) }
    var remoteDir by remember(state.settings.sshRemoteDir) { mutableStateOf(state.settings.sshRemoteDir) }
    var password by remember { mutableStateOf("") }
    var previewPort by remember { mutableStateOf("5173") }

    SectionCard("SSH server (your machine)") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = host, onValueChange = { host = it },
                label = { Text("Host") }, singleLine = true, modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = port, onValueChange = { port = it.filter { c -> c.isDigit() } },
                label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(0.45f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = username, onValueChange = { username = it },
                label = { Text("Username") }, singleLine = true, modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = remoteDir, onValueChange = { remoteDir = it },
                label = { Text("Remote dir") }, singleLine = true, modifier = Modifier.weight(1f)
            )
        }
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            label = { Text("Password") },
            placeholder = { Text(if (state.hasSshPassword) "Saved in encrypted storage" else "SSH password") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    viewModel.saveSshConfig(host, port.toIntOrNull() ?: 22, username, remoteDir, password)
                    password = ""
                },
                modifier = Modifier.weight(1f)
            ) { Text("Save") }
            if (state.sshConnected) {
                OutlinedButton(onClick = { viewModel.sshDisconnect() }, modifier = Modifier.weight(1f)) {
                    Text("Disconnect", color = MaterialTheme.colorScheme.error)
                }
            } else {
                Button(
                    onClick = {
                        viewModel.saveSshConfig(host, port.toIntOrNull() ?: 22, username, remoteDir, password)
                        password = ""
                        viewModel.sshConnect()
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Save & connect") }
            }
        }
        if (state.hasSshPassword) {
            TextButton(onClick = { viewModel.clearSshPassword() }) {
                Text("Clear saved password", color = MaterialTheme.colorScheme.error)
            }
        }
        state.sshFingerprint?.let { fingerprint ->
            Text(
                "Pinned host key: $fingerprint",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = { viewModel.sshForgetHost() }) { Text("Forget pinned key (re-pin on next connect)") }
        }
        Text(
            "First connection pins the server key (TOFU); if the key ever changes, connections are refused. " +
                "The password is stored encrypted (Android Keystore) and never logged.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.sshConnected) {
            Text("Remote preview (dev server on the SSH host):", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = previewPort, onValueChange = { previewPort = it.filter { c -> c.isDigit() } },
                    label = { Text("Server port") }, singleLine = true, modifier = Modifier.weight(1f)
                )
                if (state.remotePreviewForwardPort == null) {
                    Button(
                        onClick = { previewPort.toIntOrNull()?.let { viewModel.startRemotePreview(it) } },
                        enabled = previewPort.toIntOrNull() != null
                    ) { Text("Forward") }
                } else {
                    OutlinedButton(onClick = { viewModel.stopRemotePreview() }) { Text("Stop forward") }
                }
            }
            state.remotePreviewForwardPort?.let { local ->
                Text(
                    "Forwarding http://127.0.0.1:$local to the server port (open it in the Browser tab).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Text(
                "Start your dev server on the SSH host first (e.g. in this same terminal), then forward its port.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun Modifier.modeChipClick(onClick: () -> Unit): Modifier =
    this.then(clickable(onClick = onClick))
