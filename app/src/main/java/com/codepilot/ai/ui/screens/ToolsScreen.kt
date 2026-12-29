package com.codepilot.ai.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel

/**
 * Phase 3 hub: keeps the bottom bar at five destinations while exposing the
 * terminal, Git, browser, MCP and plugin systems with honest one-line
 * summaries of what each can (and cannot) do. Section state is lifted to
 * CodePilotApp so the Workspace "Open in browser" action can deep-link here.
 */
@Composable
fun ToolsScreen(
    state: CodePilotUiState,
    viewModel: CodePilotViewModel,
    section: String?,
    onSectionChange: (String?) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (section) {
        "terminal" -> TerminalScreen(state, viewModel, modifier) { onSectionChange(null) }
        "git" -> GitScreen(state, viewModel, modifier) { onSectionChange(null) }
        "browser" -> BrowserScreen(state, viewModel, modifier) { onSectionChange(null) }
        "mcp" -> McpScreen(state, viewModel, modifier) { onSectionChange(null) }
        "plugins" -> PluginsScreen(state, viewModel, modifier) { onSectionChange(null) }
        else -> {
            Column(
                modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Tools", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    "Phase 3 systems. Everything here is optional and user-controlled — nothing runs until you open it and act.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                ToolRow(
                    title = "Terminal",
                    body = "Local project-confined commands on this ARM32 device, or your own SSH server for Python/Node/compilers."
                ) { onSectionChange("terminal") }
                ToolRow(
                    title = "Git",
                    body = "Status, diffs, staging, commits, branches, history, fetch/pull/push via the built-in pure-Java engine. Tokens stay encrypted."
                ) { onSectionChange("git") }
                ToolRow(
                    title = "Browser",
                    body = "Tabbed browsing with HTTPS-only defaults, plus the local preview server and remote-preview forwarding."
                ) { onSectionChange("browser") }
                ToolRow(
                    title = "MCP servers",
                    body = "Connect Model Context Protocol servers over HTTP, discover their tools, call them only with your confirmation."
                ) { onSectionChange("mcp") }
                ToolRow(
                    title = "Plugins & mini-apps",
                    body = "Built-in JSON/regex/text tools and your own imported web plugins, permission-gated and isolated."
                ) { onSectionChange("plugins") }
                ToolRow(
                    title = "Settings",
                    body = "Editor font/theme, autosave modes, provider endpoints and encrypted API keys."
                ) { onOpenSettings() }

                Spacer(Modifier.padding(4.dp))
                Text(
                    "ARM32 note: no Linux binaries, Node or Python are packaged. Heavy workloads belong to your SSH server; " +
                        "this app stays fully functional offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ToolRow(title: String, body: String, onClick: () -> Unit) {
    SectionCard(title) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
        ) {
            Column(Modifier.weight(1f)) {
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = "Open $title",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}
