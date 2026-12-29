package com.codepilot.ai.ui.viewmodel

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.codepilot.ai.core.EditorLogic
import com.codepilot.ai.core.PathSafety
import com.codepilot.ai.core.RestrictedShell
import com.codepilot.ai.core.TextSearch
import com.codepilot.ai.data.db.AgentProfileEntity
import com.codepilot.ai.data.db.ChatMessageEntity
import com.codepilot.ai.data.db.ChatSessionEntity
import com.codepilot.ai.data.db.EditorTabEntity
import com.codepilot.ai.data.preferences.UserSettings
import com.codepilot.ai.di.AppContainer
import com.codepilot.ai.domain.model.AgentKind
import com.codepilot.ai.domain.model.AgentProfileUi
import com.codepilot.ai.domain.model.ChatMessageUi
import com.codepilot.ai.domain.model.ChatSessionUi
import com.codepilot.ai.domain.model.FileEntry
import com.codepilot.ai.domain.model.MessageRole
import com.codepilot.ai.domain.model.ProjectInfo
import com.codepilot.ai.domain.model.ProjectTemplate
import com.codepilot.ai.domain.model.ToolActivityUi
import com.codepilot.ai.domain.provider.ProviderUrls
import com.codepilot.ai.domain.service.ProjectSearchHit
import com.codepilot.ai.domain.terminal.SshConfig
import com.codepilot.ai.data.db.AgentRunEntity
import com.codepilot.ai.data.db.McpServerEntity
import com.codepilot.ai.domain.agent.AgentEvent
import com.codepilot.ai.domain.agent.AgentOrchestrator
import com.codepilot.ai.domain.agent.AgentPlan
import com.codepilot.ai.domain.agent.AgentRunStatus
import com.codepilot.ai.domain.agent.ApprovalRequest
import com.codepilot.ai.domain.agent.FileToolEngine
import com.codepilot.ai.domain.agent.OrchestratorConfig
import com.codepilot.ai.domain.agent.PlanStep
import com.codepilot.ai.domain.agent.ToolRegistry
import com.codepilot.ai.domain.git.GitEngine
import com.codepilot.ai.domain.mcp.McpClient
import com.codepilot.ai.domain.mcp.McpServerConfig
import com.codepilot.ai.domain.mcp.McpToolInfo
import com.codepilot.ai.domain.plugin.BuiltinPlugins
import com.codepilot.ai.domain.plugin.PluginInfo
import com.codepilot.ai.domain.provider.AiChunk
import com.codepilot.ai.domain.provider.ProviderFactory
import com.codepilot.ai.domain.provider.UnifiedMessage
import com.codepilot.ai.domain.provider.UnifiedRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class EditorTabUi(
    val id: String,
    val projectId: String,
    val relativePath: String,
    val fileName: String,
    val value: TextFieldValue,
    val savedText: String,
    val undoStack: List<String> = emptyList(),
    val redoStack: List<String> = emptyList()
) {
    val text: String get() = value.text
    val isDirty: Boolean get() = text != savedText
}

enum class TerminalLineKind { INPUT, OUTPUT, ERROR, SYSTEM }

data class TerminalLineUi(val kind: TerminalLineKind, val text: String)

data class BrowserTabUi(val id: String, val title: String, val url: String)

data class McpServerUi(
    val id: String, val name: String, val url: String, val enabled: Boolean,
    val lastError: String, val lastConnectedAt: Long, val hasToken: Boolean
)

data class PendingMcpCall(
    val serverId: String, val serverName: String, val toolName: String, val argumentsJson: String
)

data class PluginUi(val info: PluginInfo, val enabled: Boolean)

data class AgentTimelineEntry(
    val label: String,
    val detail: String,
    val kind: String,
    val at: Long
)

data class CodePilotUiState(
    val projects: List<ProjectInfo> = emptyList(),
    val selectedProjectId: String? = null,
    val fileTree: List<FileEntry> = emptyList(),
    val expandedPaths: Set<String> = emptySet(),
    val tabs: List<EditorTabUi> = emptyList(),
    val selectedTabId: String? = null,
    val profiles: List<AgentProfileUi> = emptyList(),
    val selectedProfileId: String? = null,
    val sessions: List<ChatSessionUi> = emptyList(),
    val selectedSessionId: String? = null,
    val messages: List<ChatMessageUi> = emptyList(),
    /** True when the session has more history than the loaded window (Phase 4). */
    val messagesHasMore: Boolean = false,
    val toolActivity: List<ToolActivityUi> = emptyList(),
    val isAgentWorking: Boolean = false,
    val isLoading: Boolean = true,
    val settings: UserSettings = UserSettings(),
    val previewHtml: String? = null,
    val previewBaseUrl: String? = null,
    val agentStatus: AgentRunStatus = AgentRunStatus.IDLE,
    val currentTask: String? = null,
    val planSteps: List<PlanStep> = AgentPlan.initial(),
    val thinkingText: String = "",
    val draftAssistantText: String = "",
    val pendingApproval: ApprovalRequest? = null,
    val timeline: List<AgentTimelineEntry> = emptyList(),
    val connectionTestResult: String? = null,
    val connectionTestBusy: Boolean = false,
    val hasApiKey: Boolean = false,
    // ---- Phase 3: editor ----
    val editorFindQuery: String = "",
    val editorReplaceQuery: String = "",
    val editorFindCaseSensitive: Boolean = true,
    val editorFindStatus: String? = null,
    val tabDiagnostics: List<EditorLogic.Diagnostic> = emptyList(),
    val foldedStarts: Set<Int> = emptySet(),
    val projectSearchQuery: String = "",
    val projectSearchResults: List<ProjectSearchHit> = emptyList(),
    val projectSearchBusy: Boolean = false,
    // ---- Phase 3: terminal ----
    val terminalMode: String = "local",
    val terminalLines: List<TerminalLineUi> = emptyList(),
    val terminalCwd: String = "",
    val terminalBusy: Boolean = false,
    val sshConnected: Boolean = false,
    val sshStatusText: String? = null,
    val sshFingerprint: String? = null,
    val hasSshPassword: Boolean = false,
    // ---- Phase 3: git ----
    val gitStatus: GitEngine.StatusInfo? = null,
    val gitBusy: Boolean = false,
    val gitBranches: List<GitEngine.BranchInfo> = emptyList(),
    val gitLog: List<GitEngine.CommitInfo> = emptyList(),
    val gitDiffText: String? = null,
    val gitDiffPath: String? = null,
    val gitDiffStaged: Boolean = false,
    val hasGitToken: Boolean = false,
    // ---- Phase 3: browser + preview ----
    val browserTabs: List<BrowserTabUi> = emptyList(),
    val activeBrowserTabId: String? = null,
    val browserLoading: Boolean = false,
    val browserError: String? = null,
    val browserCanBack: Boolean = false,
    val browserCanForward: Boolean = false,
    val browserReloadNonce: Int = 0,
    val previewRunning: Boolean = false,
    val previewUrl: String? = null,
    val remotePreviewForwardPort: Int? = null,
    // ---- Phase 3: MCP ----
    val mcpServers: List<McpServerUi> = emptyList(),
    val mcpTools: Map<String, List<McpToolInfo>> = emptyMap(),
    val mcpBusyServerId: String? = null,
    val mcpDiagnostics: Map<String, String> = emptyMap(),
    val mcpPendingCall: PendingMcpCall? = null,
    val mcpCallResult: String? = null,
    // ---- Phase 3: plugins ----
    val plugins: List<PluginUi> = emptyList(),
    val exportedZipPath: String? = null,
    val exportedZipName: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val selectedProject: ProjectInfo? get() = projects.firstOrNull { it.id == selectedProjectId }
    val selectedTab: EditorTabUi? get() = tabs.firstOrNull { it.id == selectedTabId }
    val selectedProfile: AgentProfileUi? get() = profiles.firstOrNull { it.id == selectedProfileId }
}

/**
 * Single-screen-state ViewModel (manual DI via [AppContainer]). Room is the
 * source of truth for metadata/chat/profiles; the filesystem (via
 * ProjectFileService) is the source of truth for file contents. Every
 * operation is guarded so failures surface as messages, never crashes.
 */
class CodePilotViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = kotlinx.coroutines.flow.MutableStateFlow(CodePilotUiState())
    val state: kotlinx.coroutines.flow.StateFlow<CodePilotUiState> = _state

    private var selectJob: Job? = null
    private var sessionsJob: Job? = null
    private var messagesJob: Job? = null
    private var sendJob: Job? = null
    private var messagesLimit: Int = 200
    private val runChangedFiles = mutableListOf<String>()
    private var approvalDeferred: CompletableDeferred<Boolean>? = null
    private val autosaveJobs = mutableMapOf<String, Job>()
    private var terminalJob: Job? = null
    private val mcpClients = mutableMapOf<String, McpClient>()
    private val gitTokenKey = "git:credentials"

    private fun sshPasswordKey(): String {
        val s = _state.value.settings
        return "ssh:${s.sshUsername}@${s.sshHost}"
    }

    private val db get() = container.database

    init {
        // Interrupted-session recovery: runs left RUNNING by process death are
        // marked INTERRUPTED and noted in their chat (nothing auto-rolled-back).
        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                db.agentRunDao().runningRuns().forEach { run ->
                    db.agentRunDao().upsert(
                        run.copy(
                            status = AgentRunStatus.INTERRUPTED.name,
                            summary = "Interrupted by process death (recovered on launch)",
                            finishedAt = now
                        )
                    )
                    db.chatMessageDao().insert(
                        ChatMessageEntity(
                            id = "msg-${UUID.randomUUID()}",
                            sessionId = run.sessionId,
                            role = MessageRole.SYSTEM.name,
                            content = "Previous agent run was interrupted before finishing. " +
                                "Changes made before the interruption are still on disk (with backups); " +
                                "use Resume to continue the task from here.",
                            createdAt = now
                        )
                    )
                }
            }
        }

        viewModelScope.launch {
            container.preferences.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
                val hasPw = withContext(Dispatchers.IO) {
                    container.apiKeys.has("ssh:${settings.sshUsername}@${settings.sshHost}")
                }
                _state.update { if (it.hasSshPassword == hasPw) it else it.copy(hasSshPassword = hasPw) }
            }
        }

        // Phase 3: MCP servers (Room) + plugin catalog refresh on settings change.
        viewModelScope.launch {
            db.mcpServerDao().observeAll().collect { entities ->
                val uis = entities.map { e ->
                    McpServerUi(e.id, e.name, e.url, e.isEnabled, e.lastError, e.lastConnectedAt, hasToken = false)
                }
                _state.update { it.copy(mcpServers = uis) }
                uis.forEach { server ->
                    viewModelScope.launch {
                        val has = withContext(Dispatchers.IO) { container.apiKeys.has("mcp:${server.id}") }
                        _state.update { current ->
                            current.copy(mcpServers = current.mcpServers.map {
                                if (it.id == server.id) it.copy(hasToken = has) else it
                            })
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            val hasToken = withContext(Dispatchers.IO) { container.apiKeys.has(gitTokenKey) }
            _state.update { it.copy(hasGitToken = hasToken) }
            refreshPlugins()
        }

        viewModelScope.launch {
            seedProfilesIfNeeded()
            db.agentProfileDao().observeAll().collect { entities ->
                val profiles = entities.map { it.toUi() }
                _state.update { current ->
                    val selected = profiles.firstOrNull { it.id == current.selectedProfileId }?.id
                        ?: profiles.firstOrNull { it.isEnabled }?.id
                        ?: profiles.firstOrNull()?.id
                    current.copy(profiles = profiles, selectedProfileId = selected)
                }
                selected?.let { pid ->
                    viewModelScope.launch {
                        val hasKey = withContext(Dispatchers.IO) { container.apiKeys.has(pid) }
                        _state.update { current ->
                            if (current.selectedProfileId == pid) current.copy(hasApiKey = hasKey) else current
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            db.projectDao().observeAll().collect { entities ->
                // Reconcile projects that exist on disk but not yet in Room
                // (e.g. after a database clear). Upserts trigger one more
                // emission, after which the disk set is fully known.
                val disk = container.projectFiles.listProjectsOnDisk()
                val knownIds = entities.map { it.id }.toSet()
                disk.filter { it.id !in knownIds }.forEach { diskProject ->
                    db.projectDao().upsert(diskProject.toEntity())
                }
                val projects = entities.map { entity ->
                    val diskProject = disk.firstOrNull { it.id == entity.id }
                    ProjectInfo(
                        id = entity.id,
                        name = entity.name,
                        directoryName = entity.directoryName,
                        rootPath = diskProject?.rootPath ?: container.projectFiles.projectRootFile(entity.directoryName).absolutePath,
                        description = entity.description,
                        createdAt = entity.createdAt,
                        lastOpenedAt = maxOf(entity.lastOpenedAt, diskProject?.lastOpenedAt ?: 0L),
                        fileCount = diskProject?.fileCount ?: container.projectFiles.countFiles(container.projectFiles.projectRootFile(entity.directoryName))
                    )
                }.sortedByDescending { it.lastOpenedAt }

                val current = _state.value
                if (current.isLoading) {
                    _state.update { it.copy(projects = projects, isLoading = false) }
                } else {
                    _state.update { it.copy(projects = projects) }
                }
                if (projects.isNotEmpty() && _state.value.selectedProjectId == null) {
                    val preferred = _state.value.settings.lastOpenedProjectId
                    val target = projects.firstOrNull { it.id == preferred } ?: projects.first()
                    selectProject(target.id)
                }
            }
        }
    }

    // ---------- Projects ----------

    fun createProject(name: String, template: ProjectTemplate) {
        viewModelScope.launch {
            try {
                val created = container.projectFiles.createProject(name, template)
                db.projectDao().upsert(created.toEntity())
                container.preferences.setLastOpenedProjectId(created.id)
                // Publish the project into state immediately: the Room collector
                // may not have emitted yet, and openFile() resolves the target
                // project from state (otherwise it could open a file in the
                // previously selected project).
                _state.update { current ->
                    if (current.projects.any { it.id == created.id }) current
                    else current.copy(projects = listOf(created) + current.projects)
                }
                _state.update { it.copy(statusMessage = "Project “${created.name}” created") }
                selectProject(created.id, restoreTabs = false)
                // Open a sensible first file for the chosen template.
                val firstFile = when (template) {
                    ProjectTemplate.WEB -> "index.html"
                    else -> "README.md"
                }
                openFile(firstFile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun openProject(projectId: String) {
        viewModelScope.launch {
            container.preferences.setLastOpenedProjectId(projectId)
            _state.value.projects.firstOrNull { it.id == projectId }?.let { project ->
                db.projectDao().upsert(project.copy(lastOpenedAt = System.currentTimeMillis()).toEntity())
                container.projectFiles.touchProject(project.directoryName)
            }
        }
        selectProject(projectId)
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            try {
                val project = _state.value.projects.firstOrNull { it.id == projectId } ?: return@launch
                db.editorTabDao().deleteForProject(projectId)
                val sessions = db.chatSessionDao().observeForProject(projectId).first()
                sessions.forEach { session ->
                    db.chatMessageDao().deleteForSession(session.id)
                    db.chatSessionDao().deleteById(session.id)
                }
                db.projectDao().deleteById(projectId)
                container.projectFiles.deleteProject(project.directoryName)
                autosaveJobs.values.forEach { it.cancel() }
                autosaveJobs.clear()
                _state.update { current ->
                    current.copy(
                        projects = current.projects.filterNot { it.id == projectId },
                        selectedProjectId = if (current.selectedProjectId == projectId) null else current.selectedProjectId,
                        tabs = emptyList(),
                        selectedTabId = null,
                        fileTree = emptyList(),
                        sessions = emptyList(),
                        selectedSessionId = null,
                        messages = emptyList(),
                        previewHtml = null,
                        previewBaseUrl = null,
                        statusMessage = "Project deleted"
                    )
                }
                _state.value.projects.firstOrNull()?.let { selectProject(it.id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    private fun selectProject(projectId: String) = selectProject(projectId, restoreTabs = true)

    private fun selectProject(projectId: String, restoreTabs: Boolean) {
        // Re-opening the already-selected project must not discard unsaved
        // editor changes: keep its tabs and just refresh disk state.
        if (restoreTabs && _state.value.selectedProjectId == projectId && _state.value.tabs.isNotEmpty()) {
            refreshTree()
            refreshSessions()
            return
        }
        selectJob?.cancel()
        _state.update {
            it.copy(
                selectedProjectId = projectId,
                tabs = emptyList(),
                selectedTabId = null,
                fileTree = emptyList(),
                expandedPaths = emptySet(),
                sessions = emptyList(),
                selectedSessionId = null,
                messages = emptyList(),
                toolActivity = emptyList(),
                previewHtml = null,
                previewBaseUrl = null,
                exportedZipPath = null
            )
        }
        selectJob = viewModelScope.launch {
            try {
                val project = _state.value.projects.firstOrNull { it.id == projectId }
                    ?: db.projectDao().getById(projectId)?.let { entity ->
                        val dir = container.projectFiles.projectRootFile(entity.directoryName)
                        ProjectInfo(entity.id, entity.name, entity.directoryName, dir.absolutePath, entity.description, entity.createdAt, entity.lastOpenedAt)
                    }
                    ?: return@launch
                val tree = container.projectFiles.loadTree(project.directoryName)
                val restoredTabs = mutableListOf<EditorTabUi>()
                if (restoreTabs) {
                    val savedTabs = db.editorTabDao().observeForProject(projectId).first()
                    for (saved in savedTabs.take(10)) {
                        try {
                            val text = container.projectFiles.readText(project.directoryName, saved.relativePath)
                            restoredTabs.add(saved.toTab(projectId, text))
                        } catch (_: Exception) {
                            // File was moved/deleted externally; drop its stale tab row.
                            db.editorTabDao().delete(projectId, saved.relativePath)
                        }
                    }
                }
                _state.update {
                    it.copy(
                        fileTree = tree,
                        tabs = restoredTabs,
                        selectedTabId = restoredTabs.firstOrNull()?.id,
                        expandedPaths = defaultExpanded(tree)
                    )
                }
                refreshSessions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    private fun defaultExpanded(tree: List<FileEntry>): Set<String> =
        tree.filter { it.isDirectory }.take(3).map { it.relativePath }.toSet()

    // ---------- File explorer ----------

    fun refreshTree() {
        val project = _state.value.selectedProject ?: return
        viewModelScope.launch {
            try {
                val tree = container.projectFiles.loadTree(project.directoryName)
                _state.update { it.copy(fileTree = tree) }
                refreshProjectCounts()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun toggleExpanded(relativePath: String) {
        _state.update { current ->
            val next = current.expandedPaths.toMutableSet()
            if (relativePath in next) next.remove(relativePath) else next.add(relativePath)
            current.copy(expandedPaths = next)
        }
    }

    fun createFile(parentRelative: String, name: String) {
        val project = _state.value.selectedProject ?: return
        viewModelScope.launch {
            try {
                val entry = container.projectFiles.createFile(project.directoryName, parentRelative, name)
                _state.update { it.copy(statusMessage = "Created ${entry.relativePath}") }
                refreshTree()
                openFile(entry.relativePath)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun createFolder(parentRelative: String, name: String) {
        val project = _state.value.selectedProject ?: return
        viewModelScope.launch {
            try {
                val entry = container.projectFiles.createFolder(project.directoryName, parentRelative, name)
                _state.update {
                    it.copy(
                        expandedPaths = it.expandedPaths + parentRelative.ifBlank { entry.relativePath },
                        statusMessage = "Created folder ${entry.relativePath}"
                    )
                }
                refreshTree()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun renameEntry(relativePath: String, newName: String) {
        val project = _state.value.selectedProject ?: return
        viewModelScope.launch {
            try {
                container.projectFiles.rename(project.directoryName, relativePath, newName)
                val affected = _state.value.tabs.filter { it.relativePath == relativePath || it.relativePath.startsWith("$relativePath/") }
                for (tab in affected) {
                    val newPath = newName + tab.relativePath.removePrefix(relativePath)
                    db.editorTabDao().delete(tab.projectId, tab.relativePath)
                    db.editorTabDao().upsert(EditorTabEntity(tab.projectId, newPath, lastOpenedAt = System.currentTimeMillis()))
                }
                _state.update { current ->
                    current.copy(
                        tabs = current.tabs.map { tab ->
                            if (tab.relativePath == relativePath || tab.relativePath.startsWith("$relativePath/")) {
                                val newPath = newName + tab.relativePath.removePrefix(relativePath)
                                tab.copy(
                                    id = "${tab.projectId}::$newPath",
                                    relativePath = newPath,
                                    fileName = newPath.substringAfterLast('/')
                                )
                            } else tab
                        },
                        selectedTabId = current.selectedTabId?.let { oldId ->
                            val oldTab = current.tabs.firstOrNull { it.id == oldId }
                            if (oldTab != null && (oldTab.relativePath == relativePath || oldTab.relativePath.startsWith("$relativePath/"))) {
                                "${oldTab.projectId}::${newName + oldTab.relativePath.removePrefix(relativePath)}"
                            } else {
                                oldId
                            }
                        },
                        statusMessage = "Renamed to $newName"
                    )
                }
                refreshTree()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun deleteEntry(relativePath: String) {
        val project = _state.value.selectedProject ?: return
        viewModelScope.launch {
            try {
                container.projectFiles.deleteEntry(project.directoryName, relativePath)
                val removedTabs = _state.value.tabs.filter { it.relativePath == relativePath || it.relativePath.startsWith("$relativePath/") }
                removedTabs.forEach { tab ->
                    autosaveJobs.remove(tab.id)?.cancel()
                    db.editorTabDao().delete(tab.projectId, tab.relativePath)
                }
                _state.update { current ->
                    val remaining = current.tabs.filterNot { it.id in removedTabs.map { t -> t.id } }
                    current.copy(
                        tabs = remaining,
                        selectedTabId = remaining.firstOrNull()?.id,
                        statusMessage = "Deleted $relativePath"
                    )
                }
                refreshTree()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    // ---------- Editor tabs ----------

    fun openFile(relativePath: String) {
        val project = _state.value.selectedProject ?: return
        val tabId = "${project.id}::$relativePath"
        if (_state.value.tabs.any { it.id == tabId }) {
            selectTab(tabId)
            return
        }
        viewModelScope.launch {
            try {
                val text = container.projectFiles.readText(project.directoryName, relativePath)
                val now = System.currentTimeMillis()
                db.editorTabDao().upsert(EditorTabEntity(project.id, relativePath, lastOpenedAt = now))
                _state.update { current ->
                    if (current.tabs.any { it.id == tabId }) {
                        current.copy(selectedTabId = tabId)
                    } else {
                        val tab = EditorTabUi(
                            id = tabId,
                            projectId = project.id,
                            relativePath = relativePath,
                            fileName = relativePath.substringAfterLast('/'),
                            value = TextFieldValue(text, TextRange(text.length)),
                            savedText = text
                        )
                        current.copy(tabs = current.tabs + tab, selectedTabId = tabId)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun selectTab(tabId: String) {
        _state.update { it.copy(selectedTabId = tabId, foldedStarts = emptySet()) }
        recomputeDiagnostics()
        _state.value.tabs.firstOrNull { it.id == tabId }?.let { tab ->
            viewModelScope.launch {
                db.editorTabDao().upsert(EditorTabEntity(tab.projectId, tab.relativePath, lastOpenedAt = System.currentTimeMillis()))
            }
        }
    }

    fun closeTab(tabId: String) {
        autosaveJobs.remove(tabId)?.cancel()
        val tab = _state.value.tabs.firstOrNull { it.id == tabId }
        _state.update { current ->
            val remaining = current.tabs.filterNot { it.id == tabId }
            current.copy(
                tabs = remaining,
                selectedTabId = if (current.selectedTabId == tabId) remaining.firstOrNull()?.id else current.selectedTabId
            )
        }
        if (tab != null) {
            viewModelScope.launch { db.editorTabDao().delete(tab.projectId, tab.relativePath) }
        }
    }

    fun onEditorChange(tabId: String, newValue: TextFieldValue) {
        // Phase 3 smart typing: auto-close brackets/quotes, type-over closers,
        // auto-indent on Enter — computed on plain strings by EditorLogic.
        val currentTab = _state.value.tabs.firstOrNull { it.id == tabId }
        val effective = if (currentTab != null && currentTab.text != newValue.text) {
            val result = EditorLogic.applyChange(
                currentTab.text, newValue.text, newValue.selection.start
            )
            if (result.text == newValue.text && result.cursor == newValue.selection.start) {
                newValue
            } else {
                TextFieldValue(result.text, TextRange(result.cursor))
            }
        } else {
            newValue
        }
        _state.update { current ->
            current.copy(
                tabs = current.tabs.map { tab ->
                    if (tab.id != tabId) tab
                    else if (tab.text == effective.text) tab.copy(value = effective)
                    else tab.copy(
                        value = effective,
                        undoStack = (tab.undoStack + tab.text).takeLast(100),
                        redoStack = emptyList()
                    )
                },
                selectedTabId = tabId
            )
        }
        recomputeDiagnostics()
        if (_state.value.settings.autosaveEnabled) scheduleAutosave(tabId)
    }

    fun undo(tabId: String) {
        _state.update { current ->
            current.copy(tabs = current.tabs.map { tab ->
                if (tab.id != tabId || tab.undoStack.isEmpty()) tab
                else {
                    val previous = tab.undoStack.last()
                    tab.copy(
                        value = TextFieldValue(previous, TextRange(previous.length)),
                        undoStack = tab.undoStack.dropLast(1),
                        redoStack = tab.redoStack + tab.text
                    )
                }
            })
        }
        if (_state.value.settings.autosaveEnabled) scheduleAutosave(tabId)
    }

    fun redo(tabId: String) {
        _state.update { current ->
            current.copy(tabs = current.tabs.map { tab ->
                if (tab.id != tabId || tab.redoStack.isEmpty()) tab
                else {
                    val next = tab.redoStack.last()
                    tab.copy(
                        value = TextFieldValue(next, TextRange(next.length)),
                        redoStack = tab.redoStack.dropLast(1),
                        undoStack = tab.undoStack + tab.text
                    )
                }
            })
        }
        if (_state.value.settings.autosaveEnabled) scheduleAutosave(tabId)
    }

    fun replaceAll(tabId: String, query: String, replacement: String, caseSensitive: Boolean) {
        val tab = _state.value.tabs.firstOrNull { it.id == tabId } ?: return
        val (result, count) = TextSearch.replaceAll(tab.text, query, replacement, caseSensitive)
        if (count == 0) {
            _state.update { it.copy(statusMessage = "No matches for “$query”") }
            return
        }
        _state.update { current ->
            current.copy(
                tabs = current.tabs.map { t ->
                    if (t.id != tabId) t
                    else t.copy(
                        value = TextFieldValue(result, TextRange(result.length)),
                        undoStack = (t.undoStack + t.text).takeLast(100),
                        redoStack = emptyList()
                    )
                },
                statusMessage = "Replaced $count occurrence(s) of “$query”"
            )
        }
        if (_state.value.settings.autosaveEnabled) scheduleAutosave(tabId)
    }

    fun saveTab(tabId: String) = saveTabInternal(tabId, quiet = false)

    fun saveAllTabs() {
        _state.value.tabs.filter { it.isDirty }.forEach { saveTabInternal(it.id, quiet = true) }
        _state.update { it.copy(statusMessage = "All tabs saved") }
    }

    private fun saveTabInternal(tabId: String, quiet: Boolean) {
        val tab = _state.value.tabs.firstOrNull { it.id == tabId } ?: return
        // Resolve the project from the TAB, not from the current selection:
        // an autosave firing after a project switch must never write one
        // project's content into another project's file.
        val project = _state.value.projects.firstOrNull { it.id == tab.projectId } ?: return
        val snapshot = tab.text
        viewModelScope.launch {
            try {
                container.projectFiles.writeText(project.directoryName, tab.relativePath, snapshot)
                _state.update { current ->
                    current.copy(
                        tabs = current.tabs.map { t -> if (t.id == tabId) t.copy(savedText = snapshot) else t },
                        statusMessage = if (quiet) current.statusMessage else "Saved ${tab.fileName}"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    private fun scheduleAutosave(tabId: String) {
        autosaveJobs.remove(tabId)?.cancel()
        autosaveJobs[tabId] = viewModelScope.launch {
            delay(900)
            saveTabInternal(tabId, quiet = true)
        }
    }

    // ---------- Phase 3: editor intelligence ----------

    /** Recompute diagnostics for the SELECTED tab (bounded work: skipped over 128 KiB). */
    private fun recomputeDiagnostics() {
        val tab = _state.value.selectedTab ?: run {
            _state.update { it.copy(tabDiagnostics = emptyList()) }
            return
        }
        val diagnostics = if (tab.text.length <= 64 * 1024) {
            EditorLogic.diagnose(tab.text, tab.fileName)
        } else {
            listOf(EditorLogic.Diagnostic(1, EditorLogic.Severity.INFO, "Diagnostics paused for very large files"))
        }
        _state.update { it.copy(tabDiagnostics = diagnostics) }
    }

    fun toggleFold(startOffset: Int) {
        _state.update { current ->
            val next = current.foldedStarts.toMutableSet()
            if (startOffset in next) next.remove(startOffset) else next.add(startOffset)
            current.copy(foldedStarts = next)
        }
    }

    fun setFindQuery(value: String) = _state.update { it.copy(editorFindQuery = value, editorFindStatus = null) }
    fun setReplaceQuery(value: String) = _state.update { it.copy(editorReplaceQuery = value) }
    fun setFindCaseSensitive(value: Boolean) =
        _state.update { it.copy(editorFindCaseSensitive = value, editorFindStatus = null) }

    private fun findMatchesFrom(text: String, query: String, caseSensitive: Boolean, from: Int, wrap: Boolean): IntRange? {
        if (query.isEmpty()) return null
        val haystack = if (caseSensitive) text else text.lowercase()
        val needle = if (caseSensitive) query else query.lowercase()
        var at = haystack.indexOf(needle, from.coerceIn(0, text.length))
        if (at < 0 && wrap) at = haystack.indexOf(needle, 0)
        if (at < 0) return null
        return at until (at + needle.length)
    }

    fun findNext() = findInEditor(forward = true)
    fun findPrevious() = findInEditor(forward = false)

    private fun findInEditor(forward: Boolean) {
        val tab = _state.value.selectedTab ?: return
        val query = _state.value.editorFindQuery
        val caseSensitive = _state.value.editorFindCaseSensitive
        val total = TextSearch.countMatches(tab.text, query, caseSensitive)
        if (query.isEmpty() || total == 0) {
            _state.update { it.copy(editorFindStatus = if (query.isEmpty()) "Type a search term" else "No matches for “$query”") }
            return
        }
        val selection = tab.value.selection
        val range = if (forward) {
            findMatchesFrom(tab.text, query, caseSensitive, selection.end, wrap = true)
        } else {
            // Search backwards: find last match starting before selection.start.
            val haystack = if (caseSensitive) tab.text else tab.text.lowercase()
            val needle = if (caseSensitive) query else query.lowercase()
            val before = haystack.substring(0, selection.start.coerceIn(0, tab.text.length))
                .lastIndexOf(needle)
            val at = if (before >= 0) before else haystack.lastIndexOf(needle)
            if (at >= 0) at until (at + needle.length) else null
        }
        if (range == null) {
            _state.update { it.copy(editorFindStatus = "No more matches") }
            return
        }
        val line = tab.text.substring(0, range.first).count { it == '\n' } + 1
        _state.update { current ->
            current.copy(
                tabs = current.tabs.map { t ->
                    if (t.id == tab.id) t.copy(value = TextFieldValue(tab.text, TextRange(range.first, range.last + 1))) else t
                },
                editorFindStatus = "Line $line · $total match(es) in file"
            )
        }
    }

    fun replaceCurrentInEditor() {
        val tab = _state.value.selectedTab ?: return
        val query = _state.value.editorFindQuery
        val replacement = _state.value.editorReplaceQuery
        if (query.isEmpty()) return
        val selection = tab.value.selection
        val selectedText = tab.text.substring(selection.start.coerceIn(0, tab.text.length), selection.end.coerceIn(0, tab.text.length))
        val matchesQuery = if (_state.value.editorFindCaseSensitive) selectedText == query
            else selectedText.equals(query, ignoreCase = true)
        if (!matchesQuery) {
            findNext()
            return
        }
        val newText = tab.text.replaceRange(selection.start, selection.end, replacement)
        _state.update { current ->
            current.copy(
                tabs = current.tabs.map { t ->
                    if (t.id != tab.id) t
                    else t.copy(
                        value = TextFieldValue(newText, TextRange(selection.start, selection.start + replacement.length)),
                        undoStack = (t.undoStack + t.text).takeLast(100),
                        redoStack = emptyList()
                    )
                }
            )
        }
        recomputeDiagnostics()
        if (_state.value.settings.autosaveEnabled) scheduleAutosave(tab.id)
        findNext()
    }

    fun replaceAllInEditor() {
        val tab = _state.value.selectedTab ?: return
        replaceAll(tab.id, _state.value.editorFindQuery, _state.value.editorReplaceQuery, _state.value.editorFindCaseSensitive)
        recomputeDiagnostics()
    }

    fun setProjectSearchQuery(value: String) = _state.update { it.copy(projectSearchQuery = value) }

    fun runProjectSearch() {
        val project = _state.value.selectedProject ?: run {
            _state.update { it.copy(errorMessage = "Open a project to search its files") }
            return
        }
        val query = _state.value.projectSearchQuery
        if (query.isBlank()) {
            _state.update { it.copy(projectSearchResults = emptyList()) }
            return
        }
        _state.update { it.copy(projectSearchBusy = true) }
        viewModelScope.launch {
            try {
                val hits = container.projectFiles.searchText(
                    project.directoryName, query, caseSensitive = _state.value.editorFindCaseSensitive
                )
                _state.update {
                    it.copy(
                        projectSearchBusy = false,
                        projectSearchResults = hits,
                        statusMessage = "${hits.size} match(es) for “$query”"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(projectSearchBusy = false) }
                fail(e)
            }
        }
    }

    fun openSearchHit(hit: ProjectSearchHit) {
        openFile(hit.relativePath)
        viewModelScope.launch {
            // openFile loads asynchronously; wait briefly for the tab to appear, then place the cursor.
            repeat(40) {
                val tab = _state.value.tabs.firstOrNull { it.relativePath == hit.relativePath }
                if (tab != null) {
                    val lines = tab.text.split("\n")
                    var offset = 0
                    for (i in 0 until (hit.line - 1).coerceAtMost(lines.lastIndex)) offset += lines[i].length + 1
                    val cursor = (offset + (hit.column - 1)).coerceIn(0, tab.text.length)
                    _state.update { current ->
                        current.copy(
                            selectedTabId = tab.id,
                            tabs = current.tabs.map { t ->
                                if (t.id == tab.id) t.copy(value = TextFieldValue(t.text, TextRange(cursor))) else t
                            }
                        )
                    }
                    return@launch
                }
                delay(100)
            }
        }
    }

    fun moveEntry(relativePath: String, destRelative: String) {
        val project = _state.value.selectedProject ?: return
        viewModelScope.launch {
            try {
                val entry = container.projectFiles.move(project.directoryName, relativePath, destRelative)
                // Remap any open tabs under the moved path and persist the new paths.
                val remapped = _state.value.tabs.filter {
                    it.relativePath == relativePath || it.relativePath.startsWith("$relativePath/")
                }
                _state.update { current ->
                    current.copy(
                        tabs = current.tabs.map { tab ->
                            when {
                                tab.relativePath == relativePath -> tab.copy(
                                    relativePath = entry.relativePath,
                                    fileName = entry.name
                                )
                                tab.relativePath.startsWith("$relativePath/") -> tab.copy(
                                    relativePath = entry.relativePath + tab.relativePath.removePrefix(relativePath),
                                    fileName = tab.fileName
                                )
                                else -> tab
                            }
                        }
                    )
                }
                remapped.forEach { old ->
                    db.editorTabDao().delete(old.projectId, old.relativePath)
                    val updated = _state.value.tabs.firstOrNull { it.id == old.id }
                    if (updated != null) {
                        db.editorTabDao().upsert(
                            EditorTabEntity(updated.projectId, updated.relativePath, lastOpenedAt = System.currentTimeMillis())
                        )
                    }
                }
                _state.update { it.copy(statusMessage = "Moved to ${entry.relativePath}") }
                refreshTree()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun setEditorFontSize(value: Int) = viewModelScope.launch { container.preferences.setEditorFontSize(value) }
    fun setEditorTheme(value: String) = viewModelScope.launch { container.preferences.setEditorTheme(value) }
    fun setAutosaveMode(value: String) = viewModelScope.launch { container.preferences.setAutosaveMode(value) }
    fun setGitIdentity(name: String, email: String) =
        viewModelScope.launch { container.preferences.setGitIdentity(name.trim(), email.trim()) }

    // ---------- Preview & export ----------

    fun refreshPreview() {
        val project = _state.value.selectedProject ?: return
        viewModelScope.launch {
            try {
                val preview = container.projectFiles.readPreview(project.directoryName)
                if (preview == null) {
                    _state.update {
                        it.copy(
                            previewHtml = null,
                            previewBaseUrl = null,
                            errorMessage = "No index.html in this project yet — create one to use the preview."
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            previewBaseUrl = preview.first,
                            previewHtml = preview.second,
                            errorMessage = null
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun exportCurrentProjectZip() {
        _state.value.selectedProject?.let { exportProjectZip(it.id) }
    }

    fun exportProjectZip(projectId: String) {
        val project = _state.value.projects.firstOrNull { it.id == projectId } ?: return
        viewModelScope.launch {
            try {
                val zip = container.projectFiles.exportZip(project)
                _state.update {
                    it.copy(
                        exportedZipPath = zip.absolutePath,
                        exportedZipName = zip.name,
                        statusMessage = "ZIP ready: ${zip.name}"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun consumeExportedZip() {
        _state.update { it.copy(exportedZipPath = null, exportedZipName = null) }
    }

    // ---------- Agent: profiles, sessions, chat shell ----------

    fun selectProfile(profileId: String) {
        _state.update { it.copy(selectedProfileId = profileId, connectionTestResult = null) }
        viewModelScope.launch {
            val hasKey = withContext(Dispatchers.IO) { container.apiKeys.has(profileId) }
            _state.update { current ->
                if (current.selectedProfileId == profileId) current.copy(hasApiKey = hasKey) else current
            }
        }
    }

    fun saveProfile(profileId: String, displayName: String, baseUrl: String, model: String, enabled: Boolean) {
        val existing = _state.value.profiles.firstOrNull { it.id == profileId } ?: return
        viewModelScope.launch {
            db.agentProfileDao().upsert(
                AgentProfileEntity(
                    id = existing.id,
                    kind = existing.kind.name,
                    displayName = displayName.trim().ifBlank { existing.kind.label },
                    baseUrl = baseUrl.trim(),
                    model = model.trim(),
                    isEnabled = enabled,
                    createdAt = existing.createdAt
                )
            )
            _state.update { it.copy(statusMessage = "Provider “${existing.kind.label}” saved (no API key is stored in Phase 1)") }
        }
    }

    fun createSession() {
        val profile = _state.value.selectedProfile ?: _state.value.profiles.firstOrNull() ?: run {
            _state.update { it.copy(errorMessage = "No agent profile available") }
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val session = ChatSessionEntity(
                id = "session-${UUID.randomUUID()}",
                projectId = _state.value.selectedProjectId,
                agentProfileId = profile.id,
                title = "New chat",
                createdAt = now,
                updatedAt = now
            )
            db.chatSessionDao().upsert(session)
            _state.update { it.copy(selectedSessionId = session.id, messages = emptyList()) }
            loadMessages(session.id)
        }
    }

    fun selectSession(sessionId: String) {
        _state.update { it.copy(selectedSessionId = sessionId) }
        loadMessages(sessionId)
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            db.chatMessageDao().deleteForSession(sessionId)
            db.chatSessionDao().deleteById(sessionId)
            _state.update { current ->
                current.copy(
                    selectedSessionId = if (current.selectedSessionId == sessionId) null else current.selectedSessionId,
                    messages = if (current.selectedSessionId == sessionId) emptyList() else current.messages,
                    statusMessage = "Chat deleted"
                )
            }
            refreshSessions()
        }
    }

    private fun refreshSessions() {
        val projectId = _state.value.selectedProjectId
        sessionsJob?.cancel()
        sessionsJob = viewModelScope.launch {
            db.chatSessionDao().observeForProject(projectId).collect { entities ->
                val sessions = entities.map { it.toUi() }
                val selected = _state.value.selectedSessionId?.takeIf { id -> sessions.any { it.id == id } }
                    ?: sessions.firstOrNull()?.id
                _state.update { it.copy(sessions = sessions, selectedSessionId = selected) }
                if (selected != null && _state.value.messages.isEmpty()) {
                    loadMessages(selected)
                }
            }
        }
    }

    private fun loadMessages(sessionId: String, resetWindow: Boolean = true) {
        if (resetWindow) messagesLimit = 200
        val limit = messagesLimit
        messagesJob?.cancel()
        messagesJob = viewModelScope.launch {
            db.chatMessageDao().observeRecentForSession(sessionId, limit).collect { entities ->
                // Ignore stale emissions after switching sessions mid-flight.
                if (_state.value.selectedSessionId == sessionId) {
                    _state.update {
                        it.copy(
                            messages = entities.map { msg -> msg.toUi() },
                            messagesHasMore = entities.size >= limit
                        )
                    }
                }
            }
        }
    }

    /** Load the next older window of chat history (Phase 4 pagination). */
    fun loadOlderMessages() {
        val sessionId = _state.value.selectedSessionId ?: return
        messagesLimit += 200
        loadMessages(sessionId, resetWindow = false)
    }

    fun sendMessage(rawText: String) {
        startAgentRun(rawText.trim(), insertUserMessage = true)
    }

    /** Re-run the last user task of the current chat from persisted history. */
    fun resumeLastTask() {
        val lastUser = _state.value.messages.lastOrNull { it.role == MessageRole.USER }
        if (lastUser == null) {
            _state.update { it.copy(errorMessage = "Nothing to resume yet — send a task first.") }
            return
        }
        startAgentRun(lastUser.content, insertUserMessage = false)
    }

    fun decideApproval(approved: Boolean) {
        approvalDeferred?.complete(approved)
    }

    fun saveApiKey(profileId: String, apiKey: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.apiKeys.put(profileId, apiKey) }
            val hasKey = apiKey.isNotBlank()
            _state.update { current ->
                if (current.selectedProfileId == profileId) current.copy(hasApiKey = hasKey) else current
            }
            _state.update { it.copy(statusMessage = if (hasKey) "API key saved (encrypted on this device)" else "API key cleared") }
        }
    }

    fun clearApiKey(profileId: String) = saveApiKey(profileId, "")

    /** Real probe of the selected provider endpoint (HTTP request, honest result). */
    fun testConnection() {
        val profile = _state.value.selectedProfile ?: run {
            _state.update { it.copy(connectionTestResult = "Select a provider profile first.") }
            return
        }
        _state.update { it.copy(connectionTestBusy = true, connectionTestResult = null) }
        viewModelScope.launch {
            val apiKey = withContext(Dispatchers.IO) { container.apiKeys.get(profile.id) }.orEmpty()
            val provider = ProviderFactory.create(profile, apiKey, container.providerHttp)
            val result = provider.testConnection()
            _state.update {
                it.copy(
                    connectionTestBusy = false,
                    connectionTestResult = (if (result.success) "OK — " else "FAILED — ") + result.message +
                        (result.httpCode?.let { code -> " (HTTP $code)" } ?: "")
                )
            }
        }
    }

    private fun startAgentRun(taskText: String, insertUserMessage: Boolean) {
        if (taskText.isBlank()) return
        runChangedFiles.clear()
        sendJob?.cancel()
        approvalDeferred?.cancel()
        sendJob = viewModelScope.launch {
            val profile = _state.value.selectedProfile
                ?: _state.value.profiles.firstOrNull { it.isEnabled }
                ?: _state.value.profiles.firstOrNull()
            if (profile == null) {
                _state.update { it.copy(errorMessage = "Add an agent provider in Settings first") }
                return@launch
            }
            val now = System.currentTimeMillis()
            val existingSessionId = _state.value.selectedSessionId
            val sessionId = existingSessionId ?: "session-${UUID.randomUUID()}"
            if (existingSessionId == null) {
                db.chatSessionDao().upsert(
                    ChatSessionEntity(sessionId, _state.value.selectedProjectId, profile.id, taskText.take(48), now, now)
                )
                _state.update { it.copy(selectedSessionId = sessionId) }
                loadMessages(sessionId)
            }
            if (insertUserMessage) {
                db.chatMessageDao().insert(
                    ChatMessageEntity("msg-${UUID.randomUUID()}", sessionId, MessageRole.USER.name, taskText, createdAt = now)
                )
            }
            db.chatSessionDao().getById(sessionId)?.let { session ->
                db.chatSessionDao().upsert(
                    session.copy(
                        title = if (session.title == "New chat") taskText.take(48) else session.title,
                        updatedAt = now,
                        agentProfileId = profile.id
                    )
                )
            }
            val history = db.chatMessageDao().observeForSession(sessionId).first().map { entity ->
                val ui = entity.toUi()
                when (ui.role) {
                    MessageRole.USER -> UnifiedMessage(UnifiedRole.USER, content = ui.content)
                    MessageRole.ASSISTANT -> UnifiedMessage(UnifiedRole.ASSISTANT, content = ui.content)
                    MessageRole.TOOL -> UnifiedMessage(
                        UnifiedRole.USER,
                        content = "[tool result: ${ui.toolName.orEmpty()}] ${ui.content}"
                    )
                    MessageRole.SYSTEM -> UnifiedMessage(UnifiedRole.USER, content = "[system] ${ui.content}")
                }
            }

            val project = _state.value.selectedProject
            val engineRoot = project?.let {
                container.projectFiles.projectRootFile(it.directoryName)
            } ?: container.agentScratchDir
            val engine = FileToolEngine(engineRoot, container.backupsRoot)
            val registry = ToolRegistry(engine)
            val apiKey = withContext(Dispatchers.IO) { container.apiKeys.get(profile.id) }.orEmpty()
            val provider = ProviderFactory.create(profile, apiKey, container.providerHttp)

            val settings = _state.value.settings
            val orchestrator = AgentOrchestrator(
                config = OrchestratorConfig(
                    maxToolRounds = settings.agentMaxSteps,
                    requireApprovalForWrites = settings.agentApprovalRequired
                )
            ) { approval ->
                val deferred = CompletableDeferred<Boolean>()
                approvalDeferred = deferred
                _state.update { it.copy(pendingApproval = approval) }
                try {
                    deferred.await()
                } finally {
                    approvalDeferred = null
                    _state.update { it.copy(pendingApproval = null) }
                }
            }

            val runId = "run-${UUID.randomUUID()}"
            val startedAt = System.currentTimeMillis()
            db.agentRunDao().upsert(
                AgentRunEntity(
                    id = runId,
                    sessionId = sessionId,
                    projectId = project?.id,
                    agentProfileId = profile.id,
                    task = taskText,
                    status = AgentRunStatus.RUNNING.name,
                    startedAt = startedAt
                )
            )
            _state.update {
                it.copy(
                    currentTask = taskText,
                    agentStatus = AgentRunStatus.RUNNING,
                    thinkingText = "",
                    draftAssistantText = "",
                    pendingApproval = null,
                    planSteps = AgentPlan.initial(),
                    timeline = emptyList(),
                    isAgentWorking = true
                )
            }
            addTimeline("run", "Started with ${profile.kind.label} in ${project?.name ?: "scratch workspace"}", "run")
            addToolActivity("agent.send", "running", "kind=${profile.kind.name}, model=${profile.model.ifBlank { "(not set)" }}, project=${project?.name ?: "(scratch)"}")

            var completedFinalText: String? = null
            try {
                orchestrator.runTask(taskText, history, provider, registry).collect { event ->
                    when (event) {
                        is AgentEvent.StatusChanged -> _state.update { it.copy(agentStatus = event.status) }
                        is AgentEvent.Thinking -> _state.update {
                            it.copy(thinkingText = (it.thinkingText + event.text).takeLast(4_000))
                        }
                        is AgentEvent.TextDelta -> _state.update {
                            it.copy(draftAssistantText = it.draftAssistantText + event.text)
                        }
                        is AgentEvent.PlanUpdated -> _state.update { it.copy(planSteps = event.steps) }
                        is AgentEvent.ToolStarted -> {
                            addTimeline(event.name, event.detail, "tool-running")
                            addToolActivity(event.name, "running", event.detail)
                        }
                        is AgentEvent.ToolFinished -> {
                            val kind = if (event.success) "tool-ok" else "tool-failed"
                            val patchNote = event.patchId?.let { " · patch $it" } ?: ""
                            addTimeline(event.name, "${event.detail}$patchNote", kind)
                            addToolActivity(event.name, if (event.success) "ok" else "failed", event.detail)
                            if (event.success && event.changedFiles.isNotEmpty()) {
                                runChangedFiles.addAll(event.changedFiles)
                                refreshTree()
                                reloadOpenTabsAfterAgentChange(event.changedFiles)
                                // Keep an open Git tab honest about agent edits.
                                if (_state.value.gitStatus?.isRepository == true) refreshGit()
                            }
                        }
                        is AgentEvent.ApprovalRequested -> {
                            addTimeline("approval", event.request.detail, "approval")
                            addToolActivity("approval", "waiting", event.request.detail)
                        }
                        is AgentEvent.DiffProduced -> {
                            addTimeline("diff", "${event.files.joinToString(", ")} · patch ${event.patchId}", "diff")
                            addToolActivity("diff", "produced", event.files.joinToString(", "))
                        }
                        is AgentEvent.Completed -> {
                            completedFinalText = event.finalText
                            // Phase 4: the persisted assistant reply always names
                            // what actually changed on disk in this run.
                            val changedNote = runChangedFiles.distinct().sorted()
                                .takeIf { it.isNotEmpty() }?.joinToString(", ")
                            val persistedText = if (changedNote.isNullOrBlank()) {
                                event.finalText
                            } else {
                                event.finalText.trimEnd() + "\n\nFiles changed: $changedNote"
                            }
                            db.chatMessageDao().insert(
                                ChatMessageEntity(
                                    "msg-${UUID.randomUUID()}", sessionId, MessageRole.ASSISTANT.name,
                                    persistedText, createdAt = System.currentTimeMillis()
                                )
                            )
                            db.agentRunDao().upsert(
                                AgentRunEntity(
                                    runId, sessionId, project?.id, profile.id, taskText,
                                    AgentRunStatus.COMPLETED.name, event.summary, startedAt, System.currentTimeMillis()
                                )
                            )
                            addTimeline("completed", event.summary, "completed")
                        }
                        is AgentEvent.Failed -> {
                            db.chatMessageDao().insert(
                                ChatMessageEntity(
                                    "msg-${UUID.randomUUID()}", sessionId, MessageRole.ASSISTANT.name,
                                    "Agent run failed: ${event.message}" +
                                        runChangedFiles.distinct().sorted()
                                            .takeIf { it.isNotEmpty() }
                                            ?.let { "\n\nFiles changed before the failure: ${it.joinToString(", ")}" }
                                            .orEmpty(),
                                    createdAt = System.currentTimeMillis()
                                )
                            )
                            db.agentRunDao().upsert(
                                AgentRunEntity(
                                    runId, sessionId, project?.id, profile.id, taskText,
                                    AgentRunStatus.FAILED.name, event.message, startedAt, System.currentTimeMillis()
                                )
                            )
                            addTimeline("failed", event.message, "failed")
                        }
                        AgentEvent.Cancelled -> addTimeline("cancelled", "Run cancelled", "cancelled")
                    }
                }
                if (completedFinalText != null) refreshTree()
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    runCatching {
                        db.agentRunDao().upsert(
                            AgentRunEntity(
                                runId, sessionId, project?.id, profile.id, taskText,
                                AgentRunStatus.CANCELLED.name, "Cancelled by user", startedAt, System.currentTimeMillis()
                            )
                        )
                        db.chatMessageDao().insert(
                            ChatMessageEntity(
                                "msg-${UUID.randomUUID()}", sessionId, MessageRole.SYSTEM.name,
                                "Agent run cancelled by user. Any changes already applied stay on disk " +
                                    "and can be rolled back from the tool log patch ids.",
                                createdAt = System.currentTimeMillis()
                            )
                        )
                    }
                }
                addTimeline("cancelled", "Run cancelled by user", "cancelled")
                _state.update {
                    it.copy(
                        isAgentWorking = false,
                        pendingApproval = null,
                        agentStatus = AgentRunStatus.CANCELLED
                    )
                }
                throw e
            } catch (e: Exception) {
                db.chatMessageDao().insert(
                    ChatMessageEntity(
                        "msg-${UUID.randomUUID()}", sessionId, MessageRole.ASSISTANT.name,
                        "Agent error: ${e.message ?: e.javaClass.simpleName}", createdAt = System.currentTimeMillis()
                    )
                )
                db.agentRunDao().upsert(
                    AgentRunEntity(
                        runId, sessionId, project?.id, profile.id, taskText,
                        AgentRunStatus.FAILED.name, e.message.orEmpty(), startedAt, System.currentTimeMillis()
                    )
                )
                addTimeline("failed", e.message ?: e.javaClass.simpleName, "failed")
            } finally {
                approvalDeferred = null
                _state.update {
                    it.copy(
                        isAgentWorking = false,
                        pendingApproval = null,
                        draftAssistantText = if (completedFinalText != null) "" else it.draftAssistantText
                    )
                }
            }
        }
    }

    fun stopAgent() {
        approvalDeferred?.cancel()
        sendJob?.cancel()
        sendJob = null
        _state.update {
            it.copy(
                isAgentWorking = false,
                pendingApproval = null,
                agentStatus = AgentRunStatus.CANCELLED
            )
        }
        addToolActivity("agent.send", "stopped", "Stop requested")
    }

    /**
     * Agent edits land on disk while the editor may hold the same file open.
     * Non-dirty tabs reload silently; dirty tabs are kept and the user is
     * warned, so an autosave can never silently clobber agent changes.
     */
    private fun reloadOpenTabsAfterAgentChange(changedFiles: List<String>) {
        val project = _state.value.selectedProject ?: return
        for (changed in changedFiles) {
            val tab = _state.value.tabs.firstOrNull { it.relativePath == changed } ?: continue
            if (tab.isDirty) {
                _state.update {
                    it.copy(statusMessage = "Agent changed ${tab.fileName}, which you have unsaved edits in — review before saving")
                }
                continue
            }
            viewModelScope.launch {
                try {
                    val text = container.projectFiles.readText(project.directoryName, changed)
                    _state.update { current ->
                        current.copy(tabs = current.tabs.map { open ->
                            if (open.id == tab.id && !open.isDirty) {
                                open.copy(value = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length)), savedText = text)
                            } else open
                        })
                    }
                } catch (_: Exception) {
                    // File deleted/binary by agent: leave the tab as-is; the explorer refresh shows reality.
                }
            }
        }
    }

    private fun addTimeline(label: String, detail: String, kind: String) {
        val entry = AgentTimelineEntry(label, detail, kind, System.currentTimeMillis())
        _state.update { it.copy(timeline = (it.timeline + entry).takeLast(60)) }
    }

    private fun addToolActivity(name: String, status: String, detail: String) {
        val activity = ToolActivityUi(name, status, detail, System.currentTimeMillis())
        _state.update { it.copy(toolActivity = (it.toolActivity + activity).takeLast(30)) }
    }

    // ---------- Settings ----------

    fun setAccent(value: String) = viewModelScope.launch { container.preferences.setAccent(value) }
    fun setReducedMotion(value: Boolean) = viewModelScope.launch { container.preferences.setReducedMotion(value) }
    fun setAutosave(value: Boolean) = viewModelScope.launch { container.preferences.setAutosave(value) }
    fun setConfirmBeforeDelete(value: Boolean) = viewModelScope.launch { container.preferences.setConfirmBeforeDelete(value) }
    fun setAgentApprovalRequired(value: Boolean) = viewModelScope.launch { container.preferences.setAgentApprovalRequired(value) }
    fun setAgentMaxSteps(value: Int) = viewModelScope.launch { container.preferences.setAgentMaxSteps(value) }

    fun consumeStatusMessage() = _state.update { it.copy(statusMessage = null) }
    fun consumeErrorMessage() = _state.update { it.copy(errorMessage = null) }

    // ---------- Internals ----------

    private suspend fun seedProfilesIfNeeded() {
        if (db.agentProfileDao().count() > 0) return
        val now = System.currentTimeMillis()
        AgentKind.entries.forEachIndexed { index, kind ->
            db.agentProfileDao().upsert(
                AgentProfileEntity(
                    id = "profile-${kind.name.lowercase()}",
                    kind = kind.name,
                    displayName = kind.label,
                    baseUrl = "",
                    model = "",
                    isEnabled = false,
                    createdAt = now + index
                )
            )
        }
    }

    private suspend fun refreshProjectCounts() {
        val disk = container.projectFiles.listProjectsOnDisk()
        val counts = disk.associate { it.id to it.fileCount }
        _state.update { current ->
            current.copy(projects = current.projects.map { p -> p.copy(fileCount = counts[p.id] ?: p.fileCount) })
        }
    }

    private fun fail(error: Exception, prefix: String? = null) {
        val message = error.message ?: error.javaClass.simpleName
        _state.update {
            it.copy(errorMessage = if (prefix.isNullOrBlank()) message else "$prefix: $message", isLoading = false)
        }
    }

    private fun ProjectInfo.toEntity() = com.codepilot.ai.data.db.ProjectEntity(
        id = id,
        name = name,
        directoryName = directoryName,
        description = description,
        createdAt = createdAt,
        lastOpenedAt = lastOpenedAt
    )

    private fun AgentProfileEntity.toUi() = AgentProfileUi(
        id = id,
        kind = runCatching { AgentKind.valueOf(kind) }.getOrDefault(AgentKind.OPENAI_COMPATIBLE),
        displayName = displayName,
        baseUrl = baseUrl,
        model = model,
        isEnabled = isEnabled,
        createdAt = createdAt
    )

    private fun ChatSessionEntity.toUi() = ChatSessionUi(id, projectId, agentProfileId, title, createdAt, updatedAt)

    private fun ChatMessageEntity.toUi() = ChatMessageUi(
        id = id,
        role = runCatching { MessageRole.valueOf(role) }.getOrDefault(MessageRole.SYSTEM),
        content = content,
        toolName = toolName,
        createdAt = createdAt
    )

    private fun EditorTabEntity.toTab(projectId: String, text: String) = EditorTabUi(
        id = "$projectId::$relativePath",
        projectId = projectId,
        relativePath = relativePath,
        fileName = relativePath.substringAfterLast('/'),
        value = TextFieldValue(text, TextRange(text.length)),
        savedText = text
    )


    // ---------- Phase 3: terminal (local + remote SSH) ----------

    fun setTerminalMode(mode: String) = _state.update { it.copy(terminalMode = mode) }

    private fun appendTerminal(kind: TerminalLineKind, text: String) {
        if (text.isEmpty()) return
        val newLines = text.split("\n").map { TerminalLineUi(kind, it) }
        _state.update { current ->
            val merged = (current.terminalLines + newLines).takeLast(600)
            current.copy(terminalLines = merged)
        }
    }

    fun clearTerminal() = _state.update { it.copy(terminalLines = emptyList()) }

    private fun tokenizeShell(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        for (c in line) {
            when {
                quote != null -> if (c == quote) quote = null else cur.append(c)
                c == '"' || c == '\'' -> quote = c
                c == ' ' || c == '\t' -> {
                    if (cur.isNotEmpty()) {
                        out.add(cur.toString())
                        cur.clear()
                    }
                }
                else -> cur.append(c)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    fun terminalSubmit(rawInput: String) {
        val input = rawInput.trim()
        if (input.isEmpty()) return
        appendTerminal(TerminalLineKind.INPUT, "$ $input")
        if (_state.value.terminalMode == "remote") {
            runRemoteCommand(input)
            return
        }
        if (input == "clear") {
            clearTerminal()
            return
        }
        val root = _state.value.selectedProject?.let {
            container.projectFiles.projectRootFile(it.directoryName)
        } ?: container.agentScratchDir
        if (input == "git" || input.startsWith("git ")) {
            _state.update { it.copy(terminalBusy = true) }
            viewModelScope.launch {
                try {
                    val output = runLocalGitCommand(root, tokenizeShell(input).drop(1))
                    appendTerminal(TerminalLineKind.OUTPUT, output)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    appendTerminal(TerminalLineKind.ERROR, e.message ?: "git command failed")
                } finally {
                    _state.update { it.copy(terminalBusy = false) }
                }
            }
            return
        }
        _state.update { it.copy(terminalBusy = true) }
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    RestrictedShell.executeSession(root, _state.value.terminalCwd, input)
                }
                _state.update { it.copy(terminalCwd = result.cwdRelative) }
                val kind = if (result.exitCode == 0) TerminalLineKind.OUTPUT else TerminalLineKind.ERROR
                appendTerminal(kind, result.output)
                if (result.output.isNotEmpty() && result.exitCode != 0 && !result.output.startsWith("Error")) {
                    // exit code already conveyed by styling; no extra noise
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                appendTerminal(TerminalLineKind.ERROR, e.message ?: "Command failed")
            } finally {
                _state.update { it.copy(terminalBusy = false) }
            }
        }
    }

    private suspend fun runLocalGitCommand(root: java.io.File, args: List<String>): String {
        val engine = container.gitEngine
        val settings = _state.value.settings
        val token = withContext(Dispatchers.IO) { container.apiKeys.get(gitTokenKey) }
        if (args.isEmpty()) return "Usage: git status | git add <path...> | git commit -m \"msg\" | git log | git branch | git diff [path] | git pull | git push | git fetch | git init"
        return when (args[0].lowercase()) {
            "status" -> {
                val s = engine.status(root)
                if (!s.isRepository) "Not a Git repository (no .git at or above ${root.name}). Run 'git init'."
                else buildString {
                    appendLine("On branch ${s.currentBranch ?: "(detached)"}")
                    val staged = s.stagedPaths
                    val unstaged = s.unstagedPaths
                    if (staged.isNotEmpty()) { appendLine("Staged:"); staged.forEach { appendLine("  $it") } }
                    if (unstaged.isNotEmpty()) { appendLine("Unstaged:"); unstaged.forEach { appendLine("  $it") } }
                    if (s.untracked.isNotEmpty()) { appendLine("Untracked:"); s.untracked.forEach { appendLine("  $it") } }
                    if (s.conflicting.isNotEmpty()) { appendLine("Conflicts:"); s.conflicting.forEach { appendLine("  $it") } }
                    if (s.isClean) appendLine("Working tree clean.")
                }.trimEnd()
            }
            "add" -> {
                val targets = args.drop(1)
                if (targets.isEmpty()) return "Usage: git add <path...>  (or git add . for everything)"
                if (targets == listOf(".")) {
                    val s = engine.status(root)
                    val all = (s.unstagedPaths + s.untracked).distinct()
                    if (all.isEmpty()) "Nothing to stage." else engine.stage(root, all)
                } else engine.stage(root, targets)
            }
            "commit" -> {
                val message = if (args.size >= 3 && args[1] == "-m") args.drop(2).joinToString(" ")
                    else return "Usage: git commit -m \"message\""
                engine.commit(root, message, settings.gitAuthorName, settings.gitAuthorEmail)
            }
            "log" -> engine.log(root, 10).joinToString("\n") { "${it.shortHash} ${it.message}" }
                .ifEmpty { "(no commits yet)" }
            "branch" -> {
                if (args.size >= 3 && args[1] == "-m") return "Branch creation in terminal: use the Git tab (safer preview)."
                engine.branches(root).joinToString("\n") { "${if (it.isCurrent) "* " else "  "}${it.name}" }
            }
            "diff" -> {
                val path = args.getOrNull(1)
                if (path != null) engine.diffFile(root, path, staged = false)
                else {
                    val s = engine.status(root)
                    val files = (s.stagedPaths + s.unstagedPaths).distinct()
                    if (files.isEmpty()) "(no changes)" else "Changed files:\n" + files.joinToString("\n")
                }
            }
            "init" -> engine.init(root)
            "pull" -> engine.pull(root, token)
            "push" -> engine.push(root, token)
            "fetch" -> engine.fetch(root, token)
            else -> "Unsupported in the local terminal: git ${args[0]}. " +
                "Supported: status, add, commit -m, log, branch (list), diff, init, pull, push, fetch. " +
                "Use the Git tab for clone/branches/conflicts."
        }
    }

    private fun runRemoteCommand(input: String) {
        if (!container.sshEngine.isConnected) {
            appendTerminal(
                TerminalLineKind.ERROR,
                "Not connected. Fill in the SSH settings below and tap Connect first. " +
                    "Nothing runs remotely until you connect and type a command."
            )
            return
        }
        _state.update { it.copy(terminalBusy = true) }
        terminalJob?.cancel()
        terminalJob = viewModelScope.launch {
            try {
                val remoteDir = _state.value.settings.sshRemoteDir.ifBlank { "." }
                val code = container.sshEngine.exec(input, remoteDir) { line ->
                    appendTerminal(TerminalLineKind.OUTPUT, line)
                }
                if (code != 0) appendTerminal(TerminalLineKind.SYSTEM, "[exit $code]")
            } catch (e: CancellationException) {
                appendTerminal(TerminalLineKind.SYSTEM, "[cancelled]")
                throw e
            } catch (e: Exception) {
                appendTerminal(TerminalLineKind.ERROR, e.message ?: "Remote command failed")
            } finally {
                _state.update { it.copy(terminalBusy = false) }
            }
        }
    }

    fun terminalStop() {
        terminalJob?.cancel()
        terminalJob = null
        container.sshEngine.cancelActive()
        _state.update { it.copy(terminalBusy = false) }
    }

    fun saveSshConfig(host: String, port: Int, username: String, remoteDir: String, password: String) {
        viewModelScope.launch {
            container.preferences.setSshConfig(host.trim(), port, username.trim(), remoteDir)
            if (password.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    container.apiKeys.put("ssh:${username.trim()}@${host.trim()}", password)
                }
            }
            val has = withContext(Dispatchers.IO) { container.apiKeys.has("ssh:${username.trim()}@${host.trim()}") }
            _state.update { it.copy(hasSshPassword = has) }
        }
    }

    fun clearSshPassword() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.apiKeys.remove(sshPasswordKey()) }
            _state.update { it.copy(hasSshPassword = false, statusMessage = "SSH password cleared from secure storage") }
        }
    }

    fun sshConnect() {
        val s = _state.value.settings
        if (s.sshHost.isBlank() || s.sshUsername.isBlank()) {
            _state.update { it.copy(errorMessage = "Enter SSH host and username first") }
            return
        }
        appendTerminal(TerminalLineKind.SYSTEM, "Connecting to ${s.sshUsername}@${s.sshHost}:${s.sshPort} …")
        viewModelScope.launch {
            try {
                val password = withContext(Dispatchers.IO) { container.apiKeys.get(sshPasswordKey()) }
                val fingerprint = container.sshEngine.connect(
                    SshConfig(s.sshHost.trim(), s.sshPort, s.sshUsername.trim(), s.sshRemoteDir), password
                )
                _state.update {
                    it.copy(
                        sshConnected = true,
                        sshFingerprint = fingerprint,
                        sshStatusText = "Connected to ${s.sshHost}:${s.sshPort}"
                    )
                }
                appendTerminal(TerminalLineKind.SYSTEM, "Connected. Host key: $fingerprint")
                appendTerminal(TerminalLineKind.SYSTEM, "Commands run on the server in ${s.sshRemoteDir}. Nothing runs until you type one.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(sshConnected = false, sshStatusText = e.message) }
                appendTerminal(TerminalLineKind.ERROR, e.message ?: "SSH connection failed")
            }
        }
    }

    fun sshDisconnect() {
        container.sshEngine.disconnect()
        _state.update { it.copy(sshConnected = false, sshStatusText = "Disconnected", remotePreviewForwardPort = null) }
        appendTerminal(TerminalLineKind.SYSTEM, "Disconnected from SSH server.")
    }

    fun sshForgetHost() {
        val s = _state.value.settings
        val forgotten = container.sshEngine.forgetHost(s.sshHost.trim(), s.sshPort)
        _state.update { it.copy(sshFingerprint = null, statusMessage = if (forgotten) "Pinned host key forgotten — next connect will re-pin (TOFU)" else "No pinned key for this host") }
    }

    // ---------- Phase 3: git ----------

    private fun gitProjectRoot(): java.io.File? =
        _state.value.selectedProject?.let { container.projectFiles.projectRootFile(it.directoryName) }

    fun refreshGit() {
        val root = gitProjectRoot() ?: run {
            _state.update { it.copy(gitStatus = null, gitBranches = emptyList(), gitLog = emptyList()) }
            return
        }
        _state.update { it.copy(gitBusy = true) }
        viewModelScope.launch {
            try {
                val status = container.gitEngine.status(root)
                val branches = if (status.isRepository) runCatching { container.gitEngine.branches(root) }.getOrDefault(emptyList()) else emptyList()
                val log = if (status.isRepository) runCatching { container.gitEngine.log(root, 30) }.getOrDefault(emptyList()) else emptyList()
                _state.update { it.copy(gitStatus = status, gitBranches = branches, gitLog = log, gitBusy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(gitBusy = false) }
                fail(e)
            }
        }
    }

    private fun gitAction(block: suspend () -> String) {
        _state.update { it.copy(gitBusy = true) }
        viewModelScope.launch {
            try {
                val message = block()
                _state.update { it.copy(gitBusy = false, statusMessage = message, gitDiffText = null, gitDiffPath = null) }
                refreshGit()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(gitBusy = false) }
                fail(e)
            }
        }
    }

    fun gitInit() {
        val root = gitProjectRoot() ?: return failMissingProject()
        gitAction { container.gitEngine.init(root) }
    }

    fun gitClone(url: String, folderName: String) {
        val project = _state.value.selectedProject
        val baseDir = project?.let { container.projectFiles.projectRootFile(it.directoryName) }
            ?: container.agentScratchDir
        val name = folderName.trim().ifBlank { url.substringAfterLast('/').removeSuffix(".git") }
        if (name.isBlank() || name.contains('/') || name.contains('\\')) {
            _state.update { it.copy(errorMessage = "Choose a simple folder name for the clone") }
            return
        }
        val dest = java.io.File(baseDir, name)
        _state.update { it.copy(gitBusy = true) }
        viewModelScope.launch {
            try {
                val token = withContext(Dispatchers.IO) { container.apiKeys.get(gitTokenKey) }
                val message = container.gitEngine.clone(url.trim(), dest, token)
                _state.update { it.copy(gitBusy = false, statusMessage = message) }
                refreshTree()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(gitBusy = false) }
                fail(e, prefix = "Clone failed")
            }
        }
    }

    fun gitStage(path: String) {
        val root = gitProjectRoot() ?: return failMissingProject()
        gitAction { container.gitEngine.stage(root, listOf(path)) }
    }

    fun gitStageAll() {
        val root = gitProjectRoot() ?: return failMissingProject()
        val status = _state.value.gitStatus ?: return
        val all = (status.unstagedPaths + status.untracked).distinct()
        if (all.isEmpty()) {
            _state.update { it.copy(statusMessage = "Nothing to stage") }
            return
        }
        gitAction { container.gitEngine.stage(root, all) }
    }

    fun gitUnstage(path: String) {
        val root = gitProjectRoot() ?: return failMissingProject()
        gitAction { container.gitEngine.unstage(root, listOf(path)) }
    }

    fun gitCommit(message: String) {
        val root = gitProjectRoot() ?: return failMissingProject()
        val settings = _state.value.settings
        gitAction {
            container.gitEngine.commit(root, message, settings.gitAuthorName, settings.gitAuthorEmail)
        }
    }

    fun gitPull() {
        val root = gitProjectRoot() ?: return failMissingProject()
        gitAction {
            val token = withContext(Dispatchers.IO) { container.apiKeys.get(gitTokenKey) }
            container.gitEngine.pull(root, token)
        }
    }

    fun gitPush() {
        val root = gitProjectRoot() ?: return failMissingProject()
        gitAction {
            val token = withContext(Dispatchers.IO) { container.apiKeys.get(gitTokenKey) }
            container.gitEngine.push(root, token)
        }
    }

    fun gitFetch() {
        val root = gitProjectRoot() ?: return failMissingProject()
        gitAction {
            val token = withContext(Dispatchers.IO) { container.apiKeys.get(gitTokenKey) }
            container.gitEngine.fetch(root, token)
        }
    }

    fun gitCheckout(branch: String) {
        val root = gitProjectRoot() ?: return failMissingProject()
        gitAction { container.gitEngine.checkout(root, branch) }
    }

    fun gitCreateBranch(name: String, checkout: Boolean) {
        val root = gitProjectRoot() ?: return failMissingProject()
        gitAction { container.gitEngine.createBranch(root, name, checkout) }
    }

    fun gitLoadDiff(path: String, staged: Boolean) {
        val root = gitProjectRoot() ?: return
        _state.update { it.copy(gitDiffPath = path, gitDiffStaged = staged, gitDiffText = "Loading diff…") }
        viewModelScope.launch {
            try {
                val text = container.gitEngine.diffFile(root, path, staged)
                _state.update { current ->
                    if (current.gitDiffPath == path) current.copy(gitDiffText = text) else current
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(gitDiffText = "Error: ${e.message}") }
            }
        }
    }

    fun saveGitToken(token: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.apiKeys.put(gitTokenKey, token.trim()) }
            _state.update {
                it.copy(
                    hasGitToken = token.isNotBlank(),
                    statusMessage = if (token.isNotBlank()) "Git token saved (encrypted on this device)" else "Git token cleared"
                )
            }
        }
    }

    fun clearGitToken() = saveGitToken("")

    private fun failMissingProject() {
        _state.update { it.copy(errorMessage = "Open a project first — Git and the local terminal operate inside a project") }
    }

    // ---------- Phase 3: browser & preview ----------

    fun browserHomeUrl(): String = "https://duckduckgo.com"

    fun normalizeBrowserUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
    }

    private fun ensureBrowserTab(url: String, title: String = "New tab"): BrowserTabUi {
        val existing = _state.value.browserTabs
        val tab = if (existing.isEmpty()) {
            BrowserTabUi("tab-${UUID.randomUUID()}", title, url)
        } else {
            existing.firstOrNull { it.id == _state.value.activeBrowserTabId } ?: existing.first()
        }
        _state.update { current ->
            val tabs = if (current.browserTabs.isEmpty()) listOf(tab) else current.browserTabs
            current.copy(browserTabs = tabs, activeBrowserTabId = tab.id)
        }
        return tab
    }

    fun openUrlInBrowser(rawUrl: String, newTab: Boolean = false) {
        val url = normalizeBrowserUrl(rawUrl)
        if (newTab || _state.value.browserTabs.isEmpty()) {
            val tab = BrowserTabUi("tab-${UUID.randomUUID()}", "New tab", url)
            _state.update { current ->
                current.copy(
                    browserTabs = current.browserTabs + tab,
                    activeBrowserTabId = tab.id,
                    browserError = null
                )
            }
        } else {
            val activeId = _state.value.activeBrowserTabId
            _state.update { current ->
                current.copy(
                    browserTabs = current.browserTabs.map { if (it.id == activeId) it.copy(url = url) else it },
                    browserError = null
                )
            }
        }
    }

    fun browserNewTab() {
        val tab = BrowserTabUi("tab-${UUID.randomUUID()}", "New tab", "")
        _state.update { current ->
            current.copy(browserTabs = current.browserTabs + tab, activeBrowserTabId = tab.id, browserError = null)
        }
    }

    fun browserSelectTab(id: String) =
        _state.update { it.copy(activeBrowserTabId = id, browserError = null) }

    fun browserCloseTab(id: String) {
        _state.update { current ->
            val remaining = current.browserTabs.filterNot { it.id == id }
            current.copy(
                browserTabs = remaining,
                activeBrowserTabId = if (current.activeBrowserTabId == id) {
                    remaining.lastOrNull()?.id
                } else current.activeBrowserTabId
            )
        }
    }

    fun browserReload() = _state.update { it.copy(browserReloadNonce = it.browserReloadNonce + 1, browserError = null) }

    fun browserPageStateChanged(
        loading: Boolean, canBack: Boolean, canForward: Boolean, title: String?, url: String? = null
    ) {
        val activeId = _state.value.activeBrowserTabId
        _state.update { current ->
            current.copy(
                browserLoading = loading,
                browserCanBack = canBack,
                browserCanForward = canForward,
                browserTabs = current.browserTabs.map { tab ->
                    if (tab.id != activeId) tab else tab.copy(
                        title = if (title.isNullOrBlank()) tab.title else title.take(60),
                        url = if (url.isNullOrBlank() || url == tab.url) tab.url else url
                    )
                }
            )
        }
    }

    fun browserPageStarted() {
        _state.update { it.copy(browserError = null) }
    }

    fun browserPageError(message: String) {
        _state.update { it.copy(browserLoading = false, browserError = message) }
    }

    fun startPreview() {
        val project = _state.value.selectedProject ?: run {
            _state.update { it.copy(errorMessage = "Open a project to preview it") }
            return
        }
        val root = container.projectFiles.projectRootFile(project.directoryName)
        viewModelScope.launch {
            try {
                val url = withContext(Dispatchers.IO) { container.previewServer.start(root) }
                _state.update {
                    it.copy(
                        previewRunning = true,
                        previewUrl = url,
                        statusMessage = "Local preview running at $url (loopback only)"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(previewRunning = false, previewUrl = null) }
                fail(e, prefix = "Preview failed to start")
            }
        }
    }

    fun stopPreview() {
        container.previewServer.stop()
        _state.update { it.copy(previewRunning = false, previewUrl = null, statusMessage = "Local preview stopped") }
    }

    fun startRemotePreview(remotePort: Int) {
        viewModelScope.launch {
            try {
                val localPort = container.sshEngine.startPortForward(remotePort)
                val url = "http://127.0.0.1:$localPort/"
                _state.update {
                    it.copy(
                        remotePreviewForwardPort = localPort,
                        statusMessage = "Remote preview forwarded: $url → server port $remotePort"
                    )
                }
                openUrlInBrowser(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e, prefix = "Remote preview failed")
            }
        }
    }

    fun stopRemotePreview() {
        val port = _state.value.remotePreviewForwardPort ?: return
        viewModelScope.launch {
            container.sshEngine.stopPortForward(port)
            _state.update { it.copy(remotePreviewForwardPort = null, statusMessage = "Remote preview forward stopped") }
        }
    }

    // ---------- Phase 3: MCP ----------

    private fun mcpConfigFor(server: McpServerUi, token: String?): McpServerConfig =
        McpServerConfig(server.id, server.name, server.url, token)

    fun saveMcpServer(existingId: String?, name: String, url: String, enabled: Boolean, token: String) {
        val trimmedUrl = url.trim()
        try {
            ProviderUrls.requireSecure(trimmedUrl)
        } catch (e: Exception) {
            _state.update { it.copy(errorMessage = e.message ?: "Invalid MCP server URL") }
            return
        }
        if (name.isBlank()) {
            _state.update { it.copy(errorMessage = "Give the MCP server a name") }
            return
        }
        val id = existingId ?: "mcp-${UUID.randomUUID()}"
        viewModelScope.launch {
            db.mcpServerDao().upsert(
                McpServerEntity(
                    id = id, name = name.trim(), url = trimmedUrl, isEnabled = enabled,
                    createdAt = System.currentTimeMillis(),
                    lastConnectedAt = _state.value.mcpServers.firstOrNull { it.id == id }?.lastConnectedAt ?: 0L,
                    lastError = ""
                )
            )
            if (token.isNotBlank()) {
                withContext(Dispatchers.IO) { container.apiKeys.put("mcp:$id", token.trim()) }
            }
            _state.update { it.copy(statusMessage = "MCP server saved") }
        }
    }

    fun clearMcpToken(serverId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.apiKeys.remove("mcp:$serverId") }
            _state.update { current ->
                current.copy(mcpServers = current.mcpServers.map {
                    if (it.id == serverId) it.copy(hasToken = false) else it
                })
            }
        }
    }

    fun deleteMcpServer(serverId: String) {
        mcpClients.remove(serverId)
        viewModelScope.launch {
            db.mcpServerDao().deleteById(serverId)
            withContext(Dispatchers.IO) { container.apiKeys.remove("mcp:$serverId") }
            _state.update { current ->
                current.copy(
                    mcpServers = current.mcpServers.filterNot { it.id == serverId },
                    mcpTools = current.mcpTools - serverId,
                    mcpDiagnostics = current.mcpDiagnostics - serverId
                )
            }
        }
    }

    fun setMcpServerEnabled(serverId: String, enabled: Boolean) {
        val server = _state.value.mcpServers.firstOrNull { it.id == serverId } ?: return
        viewModelScope.launch {
            db.mcpServerDao().upsert(
                McpServerEntity(
                    server.id, server.name, server.url, enabled,
                    System.currentTimeMillis(), server.lastConnectedAt, server.lastError
                )
            )
        }
    }

    fun mcpConnect(serverId: String) {
        val server = _state.value.mcpServers.firstOrNull { it.id == serverId } ?: return
        _state.update { it.copy(mcpBusyServerId = serverId) }
        viewModelScope.launch {
            try {
                val token = withContext(Dispatchers.IO) { container.apiKeys.get("mcp:$serverId") }
                val config = mcpConfigFor(server, token)
                val client = McpClient(container.mcpHttpClient)
                val info = client.initialize(config)
                val tools = client.listTools(config)
                mcpClients[serverId] = client
                val now = System.currentTimeMillis()
                db.mcpServerDao().upsert(
                    McpServerEntity(server.id, server.name, server.url, server.enabled, now, now, "")
                )
                _state.update { current ->
                    current.copy(
                        mcpBusyServerId = null,
                        mcpTools = current.mcpTools + (serverId to tools),
                        mcpDiagnostics = current.mcpDiagnostics + (serverId to "Connected: $info · ${tools.size} tool(s)"),
                        mcpCallResult = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: "MCP connection failed"
                db.mcpServerDao().upsert(
                    McpServerEntity(server.id, server.name, server.url, server.enabled, 0L, 0L, message)
                )
                _state.update { current ->
                    current.copy(
                        mcpBusyServerId = null,
                        mcpDiagnostics = current.mcpDiagnostics + (serverId to "Connection failed: $message")
                    )
                }
            }
        }
    }

    fun mcpRequestCall(serverId: String, toolName: String, argumentsJson: String) {
        val server = _state.value.mcpServers.firstOrNull { it.id == serverId } ?: return
        _state.update {
            it.copy(mcpPendingCall = PendingMcpCall(serverId, server.name, toolName, argumentsJson.ifBlank { "{}" }))
        }
    }

    fun mcpCancelCall() = _state.update { it.copy(mcpPendingCall = null) }

    fun mcpConfirmCall() {
        val pending = _state.value.mcpPendingCall ?: return
        val server = _state.value.mcpServers.firstOrNull { it.id == pending.serverId } ?: run {
            mcpCancelCall()
            return
        }
        _state.update { it.copy(mcpBusyServerId = pending.serverId, mcpPendingCall = null) }
        viewModelScope.launch {
            try {
                val token = withContext(Dispatchers.IO) { container.apiKeys.get("mcp:${pending.serverId}") }
                val config = mcpConfigFor(server, token)
                val client = mcpClients.getOrPut(pending.serverId) { McpClient(container.mcpHttpClient) }
                val result = client.callTool(config, pending.toolName, pending.argumentsJson)
                _state.update { current ->
                    current.copy(
                        mcpBusyServerId = null,
                        mcpCallResult = "${pending.toolName} → " + if (result.isError) "ERROR: ${result.text}" else result.text
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { current ->
                    current.copy(
                        mcpBusyServerId = null,
                        mcpCallResult = "Call to ${pending.toolName} failed: ${e.message}"
                    )
                }
            }
        }
    }

    fun mcpPing(serverId: String) {
        val server = _state.value.mcpServers.firstOrNull { it.id == serverId } ?: return
        _state.update { it.copy(mcpBusyServerId = serverId) }
        viewModelScope.launch {
            try {
                val token = withContext(Dispatchers.IO) { container.apiKeys.get("mcp:$serverId") }
                val config = mcpConfigFor(server, token)
                val client = mcpClients.getOrPut(serverId) { McpClient(container.mcpHttpClient) }
                client.ping(config)
                _state.update { current ->
                    current.copy(
                        mcpBusyServerId = null,
                        mcpDiagnostics = current.mcpDiagnostics + (serverId to "Ping OK (server responds over Streamable HTTP)")
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { current ->
                    current.copy(
                        mcpBusyServerId = null,
                        mcpDiagnostics = current.mcpDiagnostics + (serverId to "Ping failed: ${e.message}")
                    )
                }
            }
        }
    }

    // ---------- Phase 3: plugins ----------

    /** Project root on disk (used by the plugin host's confined reads). */
    fun projectRootFileForPlugins(directoryName: String): java.io.File =
        container.projectFiles.projectRootFile(directoryName)

    fun refreshPlugins() {
        viewModelScope.launch {
            val imported = withContext(Dispatchers.IO) { container.pluginManager.scan() }
            val disabled = _state.value.settings.disabledPlugins
            val all = imported + BuiltinPlugins.all
            _state.update { current ->
                current.copy(plugins = all.map { PluginUi(it, enabled = it.id !in disabled) })
            }
        }
    }

    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        viewModelScope.launch { container.preferences.setPluginEnabled(pluginId, enabled) }
        _state.update { current ->
            current.copy(plugins = current.plugins.map {
                if (it.info.id == pluginId) it.copy(enabled = enabled) else it
            })
        }
    }

    fun importPluginFromProject(relativePath: String) {
        val project = _state.value.selectedProject ?: run {
            _state.update { it.copy(errorMessage = "Open a project first — plugins import from a project folder") }
            return
        }
        val root = container.projectFiles.projectRootFile(project.directoryName)
        viewModelScope.launch {
            try {
                val source = withContext(Dispatchers.IO) { PathSafety.resolveWithin(root, relativePath) }
                val info = withContext(Dispatchers.IO) { container.pluginManager.importFrom(source) }
                _state.update {
                    it.copy(statusMessage = "Imported plugin ${info.manifest.name} (${info.manifest.id})")
                }
                refreshPlugins()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e, prefix = "Plugin import failed")
            }
        }
    }

    fun uninstallPlugin(pluginId: String) {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) { container.pluginManager.uninstall(pluginId) }
            _state.update {
                it.copy(statusMessage = if (removed) "Plugin uninstalled" else "Plugin folder not found")
            }
            refreshPlugins()
        }
    }


    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(CodePilotViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return CodePilotViewModel(container) as T
        }
    }
}
