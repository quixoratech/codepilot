package com.codepilot.ai.di

import android.content.Context
import com.codepilot.ai.data.db.CodePilotDatabase
import com.codepilot.ai.data.preferences.PreferencesRepository
import com.codepilot.ai.domain.provider.AgentBackend
import com.codepilot.ai.domain.provider.ExecutionProvider
import com.codepilot.ai.domain.provider.GitProvider
import com.codepilot.ai.domain.provider.NotYetConnectedAgentBackend
import com.codepilot.ai.domain.provider.PluginProvider
import com.codepilot.ai.domain.provider.RestrictedLocalExecutionProvider
import com.codepilot.ai.domain.provider.UnavailableGitProvider
import com.codepilot.ai.domain.provider.UnavailablePluginProvider
import com.codepilot.ai.domain.provider.UnavailableWorkspaceProvider
import com.codepilot.ai.domain.provider.WorkspaceProvider
import com.codepilot.ai.domain.service.ProjectFileService

/**
 * Manual dependency injection (no Hilt): one container created by
 * [com.codepilot.ai.CodePilotApplication], passed to the ViewModel factory.
 * Keeps startup light and wiring inspectable on low-end ARM32 devices.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: CodePilotDatabase = CodePilotDatabase.getInstance(appContext)
    val preferences: PreferencesRepository = PreferencesRepository(appContext)
    val projectFiles: ProjectFileService = ProjectFileService(appContext)

    /** Phase 1 shell backend; Phase 2 registers real HTTPS adapters here. */
    val agentBackend: AgentBackend = NotYetConnectedAgentBackend()
    val executionProvider: ExecutionProvider = RestrictedLocalExecutionProvider()
    val workspaceProvider: WorkspaceProvider = UnavailableWorkspaceProvider()
    val gitProvider: GitProvider = UnavailableGitProvider()
    val pluginProvider: PluginProvider = UnavailablePluginProvider()
}
