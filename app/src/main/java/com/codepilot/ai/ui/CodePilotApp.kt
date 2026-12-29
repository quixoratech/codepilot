package com.codepilot.ai.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.codepilot.ai.di.AppContainer
import com.codepilot.ai.ui.components.shareZip
import com.codepilot.ai.ui.screens.AgentScreen
import com.codepilot.ai.ui.screens.DashboardScreen
import com.codepilot.ai.ui.screens.ProjectsScreen
import com.codepilot.ai.ui.screens.SettingsScreen
import com.codepilot.ai.ui.screens.ToolsScreen
import com.codepilot.ai.ui.screens.WorkspaceScreen
import com.codepilot.ai.ui.theme.CodePilotTheme
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel

private enum class Screen { Dashboard, Projects, Workspace, Agent, Tools, Settings }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodePilotApp(container: AppContainer) {
    val viewModel: CodePilotViewModel = viewModel(
        factory = remember(container) { CodePilotViewModel.Factory(container) }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    var screen by remember { mutableStateOf(Screen.Dashboard) }
    var toolsSection by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    // ZIP export completes -> hand off to the system share sheet exactly once.
    val exportedPath = state.exportedZipPath
    LaunchedEffect(exportedPath) {
        if (exportedPath != null) {
            shareZip(context, exportedPath, state.exportedZipName ?: "codepilot-project.zip")
            viewModel.consumeExportedZip()
        }
    }

    val errorMessage = state.errorMessage
    LaunchedEffect(errorMessage) {
        if (!errorMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(errorMessage, duration = SnackbarDuration.Long)
            viewModel.consumeErrorMessage()
        }
    }
    val statusMessage = state.statusMessage
    LaunchedEffect(statusMessage) {
        if (!statusMessage.isNullOrBlank() && errorMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(statusMessage, duration = SnackbarDuration.Short)
            viewModel.consumeStatusMessage()
        }
    }

    CodePilotTheme(accent = state.settings.accent) {
        Scaffold(
            topBar = {
                if (screen != Screen.Workspace) {
                    TopAppBar(
                        title = {
                            Text(
                                when (screen) {
                                    Screen.Dashboard -> "CodePilot AI"
                                    Screen.Projects -> "Projects"
                                    Screen.Agent -> "Agent"
                                    Screen.Tools -> "Tools"
                                    Screen.Settings -> "Settings"
                                    Screen.Workspace -> "Workspace"
                                }
                            )
                        }
                    )
                }
            },
            bottomBar = {
                if (screen != Screen.Workspace) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = screen == Screen.Dashboard,
                            onClick = { screen = Screen.Dashboard },
                            icon = { Icon(Icons.Filled.Home, contentDescription = "Dashboard") },
                            label = { Text("Home") }
                        )
                        NavigationBarItem(
                            selected = screen == Screen.Projects,
                            onClick = { screen = Screen.Projects },
                            icon = { Icon(Icons.Filled.List, contentDescription = "Projects") },
                            label = { Text("Projects") }
                        )
                        NavigationBarItem(
                            selected = screen == Screen.Agent,
                            onClick = { screen = Screen.Agent },
                            icon = { Icon(Icons.Filled.Person, contentDescription = "Agent") },
                            label = { Text("Agent") }
                        )
                        NavigationBarItem(
                            selected = screen == Screen.Tools,
                            onClick = { screen = Screen.Tools },
                            icon = { Icon(Icons.Filled.Build, contentDescription = "Tools") },
                            label = { Text("Tools") }
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                when {
                    state.isLoading && state.projects.isEmpty() && screen != Screen.Agent && screen != Screen.Settings && screen != Screen.Tools -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    screen == Screen.Dashboard -> DashboardScreen(
                        state = state,
                        onOpenProject = { project ->
                            viewModel.openProject(project.id)
                            screen = Screen.Workspace
                        },
                        onCreateProject = { name, template ->
                            viewModel.createProject(name, template)
                            screen = Screen.Workspace
                        },
                        onOpenAgent = { screen = Screen.Agent },
                        onExportZip = { viewModel.exportCurrentProjectZip() }
                    )
                    screen == Screen.Projects -> ProjectsScreen(
                        state = state,
                        onOpenProject = { project ->
                            viewModel.openProject(project.id)
                            screen = Screen.Workspace
                        },
                        onCreateProject = { name, template -> viewModel.createProject(name, template) },
                        onDeleteProject = { viewModel.deleteProject(it) },
                        onExportZip = { viewModel.exportProjectZip(it) }
                    )
                    screen == Screen.Workspace -> WorkspaceScreen(
                        state = state,
                        viewModel = viewModel,
                        onBack = { screen = Screen.Projects },
                        onExportZip = { viewModel.exportCurrentProjectZip() },
                        onOpenBrowser = {
                            toolsSection = "browser"
                            screen = Screen.Tools
                        }
                    )
                    screen == Screen.Tools -> ToolsScreen(
                        state = state,
                        viewModel = viewModel,
                        section = toolsSection,
                        onSectionChange = { toolsSection = it },
                        onOpenSettings = { screen = Screen.Settings }
                    )
                    screen == Screen.Agent -> AgentScreen(
                        state = state,
                        viewModel = viewModel,
                        onOpenSettings = { screen = Screen.Settings }
                    )
                    else -> SettingsScreen(
                        state = state,
                        viewModel = viewModel,
                        onExportZip = { viewModel.exportCurrentProjectZip() }
                    )
                }
            }
        }
    }
}
