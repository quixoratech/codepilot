package com.codepilot.ai.di

import android.content.Context
import com.codepilot.ai.data.db.CodePilotDatabase
import com.codepilot.ai.data.preferences.PreferencesRepository
import com.codepilot.ai.data.security.ApiKeyStore
import com.codepilot.ai.domain.provider.AgentBackend
import com.codepilot.ai.domain.provider.ProviderHttp
import com.codepilot.ai.domain.provider.ExecutionProvider
import com.codepilot.ai.domain.provider.GitProvider
import com.codepilot.ai.domain.provider.NotYetConnectedAgentBackend
import com.codepilot.ai.domain.provider.PluginProvider
import com.codepilot.ai.domain.provider.RestrictedLocalExecutionProvider
import com.codepilot.ai.domain.provider.UnavailableGitProvider
import com.codepilot.ai.domain.provider.UnavailablePluginProvider
import com.codepilot.ai.domain.provider.UnavailableWorkspaceProvider
import com.codepilot.ai.domain.provider.WorkspaceProvider
import com.codepilot.ai.domain.git.GitEngine
import com.codepilot.ai.domain.plugin.PluginManager
import com.codepilot.ai.domain.preview.PreviewServer
import com.codepilot.ai.domain.service.ProjectFileService
import com.codepilot.ai.domain.terminal.SshRemoteEngine
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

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

    /** Encrypted (Android Keystore) API-key storage — keys never touch Room/DataStore. */
    val apiKeys: ApiKeyStore = ApiKeyStore(appContext)

    /** Rollback backups for agent file tools (<patchId>/files/... + manifest.json). */
    val backupsRoot: File = File(appContext.filesDir, "codepilot_backups").apply { mkdirs() }

    /** Scratch workspace root for agent runs with no project open (tools stay confined here). */
    val agentScratchDir: File = File(appContext.filesDir, "agent_scratch").apply { mkdirs() }

    val providerHttp: ProviderHttp = ProviderHttp(
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            // Socket read timeout = idle gap between streamed chunks, not total time.
            .readTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    )

    // Phase 3 engines (all pure JVM/Kotlin — no native binaries anywhere).
    val gitEngine: GitEngine = GitEngine()
    val previewServer: PreviewServer = PreviewServer()
    val sshEngine: SshRemoteEngine = SshRemoteEngine(File(appContext.filesDir, "known_hosts"))
    val pluginsRoot: File = File(appContext.filesDir, "plugins").apply { mkdirs() }
    val pluginManager: PluginManager = PluginManager(pluginsRoot)
    val mcpHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Phase 1 shell backend; Phase 2 registers real HTTPS adapters here. */
    val agentBackend: AgentBackend = NotYetConnectedAgentBackend()
    val executionProvider: ExecutionProvider = RestrictedLocalExecutionProvider()
    val workspaceProvider: WorkspaceProvider = UnavailableWorkspaceProvider()
    val gitProvider: GitProvider = UnavailableGitProvider()
    val pluginProvider: PluginProvider = UnavailablePluginProvider()
}
