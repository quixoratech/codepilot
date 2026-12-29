package com.codepilot.ai.ui.viewmodel

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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
import com.codepilot.ai.domain.provider.AiChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    val toolActivity: List<ToolActivityUi> = emptyList(),
    val isAgentWorking: Boolean = false,
    val isLoading: Boolean = true,
    val settings: UserSettings = UserSettings(),
    val previewHtml: String? = null,
    val previewBaseUrl: String? = null,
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
    private val autosaveJobs = mutableMapOf<String, Job>()

    private val db get() = container.database

    init {
        viewModelScope.launch {
            container.preferences.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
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
        _state.update { it.copy(selectedTabId = tabId) }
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
        _state.update { current ->
            current.copy(
                tabs = current.tabs.map { tab ->
                    if (tab.id != tabId) tab
                    else if (tab.text == newValue.text) tab.copy(value = newValue)
                    else tab.copy(
                        value = newValue,
                        undoStack = (tab.undoStack + tab.text).takeLast(100),
                        redoStack = emptyList()
                    )
                },
                selectedTabId = tabId
            )
        }
        if (_state.value.settings.autosave) scheduleAutosave(tabId)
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
        if (_state.value.settings.autosave) scheduleAutosave(tabId)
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
        if (_state.value.settings.autosave) scheduleAutosave(tabId)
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
        if (_state.value.settings.autosave) scheduleAutosave(tabId)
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
        _state.update { it.copy(selectedProfileId = profileId) }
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

    private fun loadMessages(sessionId: String) {
        messagesJob?.cancel()
        messagesJob = viewModelScope.launch {
            db.chatMessageDao().observeForSession(sessionId).collect { entities ->
                // Ignore stale emissions after switching sessions mid-flight.
                if (_state.value.selectedSessionId == sessionId) {
                    _state.update { it.copy(messages = entities.map { msg -> msg.toUi() }) }
                }
            }
        }
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isBlank()) return
        sendJob?.cancel()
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
                    ChatSessionEntity(sessionId, _state.value.selectedProjectId, profile.id, text.take(48), now, now)
                )
                _state.update { it.copy(selectedSessionId = sessionId) }
                loadMessages(sessionId)
            }
            db.chatMessageDao().insert(
                ChatMessageEntity("msg-${UUID.randomUUID()}", sessionId, MessageRole.USER.name, text, createdAt = now)
            )
            db.chatSessionDao().getById(sessionId)?.let { session ->
                db.chatSessionDao().upsert(
                    session.copy(
                        title = if (session.title == "New chat") text.take(48) else session.title,
                        updatedAt = now,
                        agentProfileId = profile.id
                    )
                )
            }
            addToolActivity("agent.send", "running (Phase 1 shell)", "kind=${profile.kind.name}, model=${profile.model.ifBlank { "(not set)" }}")
            _state.update { it.copy(isAgentWorking = true) }

            var assistantDraftId: String? = null
            val assistantText = StringBuilder()
            try {
                val handle = container.agentBackend.startSession(profile, sessionId, _state.value.selectedProjectId)
                handle.send(text).collect { chunk ->
                    when (chunk) {
                        is AiChunk.Text -> {
                            assistantText.append(chunk.text)
                            val draftId = assistantDraftId ?: "msg-${UUID.randomUUID()}".also { assistantDraftId = it }
                            db.chatMessageDao().insert(
                                ChatMessageEntity(draftId, sessionId, MessageRole.ASSISTANT.name, assistantText.toString(), createdAt = System.currentTimeMillis())
                            )
                        }
                        is AiChunk.ToolCall -> {
                            addToolActivity(chunk.name, "reported", chunk.argumentsJson.take(160))
                            db.chatMessageDao().insert(
                                ChatMessageEntity("msg-${UUID.randomUUID()}", sessionId, MessageRole.TOOL.name, chunk.argumentsJson, toolName = chunk.name, createdAt = System.currentTimeMillis())
                            )
                        }
                        is AiChunk.Error -> {
                            addToolActivity("provider.check", "unavailable", chunk.message.take(160))
                            db.chatMessageDao().insert(
                                ChatMessageEntity("msg-${UUID.randomUUID()}", sessionId, MessageRole.ASSISTANT.name, chunk.message, createdAt = System.currentTimeMillis())
                            )
                        }
                        AiChunk.Done -> Unit
                    }
                }
            } catch (e: CancellationException) {
                addToolActivity("agent.send", "stopped", "Stopped by user")
                _state.update { it.copy(isAgentWorking = false) }
                throw e
            } catch (e: Exception) {
                db.chatMessageDao().insert(
                    ChatMessageEntity("msg-${UUID.randomUUID()}", sessionId, MessageRole.ASSISTANT.name, "Agent error: ${e.message ?: e.javaClass.simpleName}", createdAt = System.currentTimeMillis())
                )
            } finally {
                _state.update { it.copy(isAgentWorking = false) }
            }
        }
    }

    fun stopAgent() {
        sendJob?.cancel()
        sendJob = null
        _state.update { it.copy(isAgentWorking = false) }
        addToolActivity("agent.send", "stopped", "Stop requested")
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

    private fun fail(error: Exception) {
        _state.update { it.copy(errorMessage = error.message ?: error.javaClass.simpleName, isLoading = false) }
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
