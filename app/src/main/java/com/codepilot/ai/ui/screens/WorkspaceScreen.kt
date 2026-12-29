package com.codepilot.ai.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.codepilot.ai.core.DiffLineKind
import com.codepilot.ai.core.TextDiff
import com.codepilot.ai.core.TextSearch
import com.codepilot.ai.domain.model.FileEntry
import com.codepilot.ai.ui.components.ConfirmDialog
import com.codepilot.ai.ui.components.EmptyState
import com.codepilot.ai.ui.components.NameInputDialog
import com.codepilot.ai.ui.components.formatBytes
import com.codepilot.ai.ui.editor.CodeEditor
import com.codepilot.ai.ui.preview.PreviewWebView
import com.codepilot.ai.ui.theme.Cosmic
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel

@Composable
fun WorkspaceScreen(
    state: CodePilotUiState,
    viewModel: CodePilotViewModel,
    onBack: () -> Unit,
    onExportZip: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenBrowser: () -> Unit = {}
) {
    BackHandler { onBack() }

    val project = state.selectedProject
    var showFiles by remember { mutableStateOf(true) }
    var showSearch by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var showDiff by remember { mutableStateOf(false) }
    // Find/replace + project search state lives in the ViewModel (Phase 3).
    var moveTarget by remember { mutableStateOf<FileEntry?>(null) }
    var moveDest by remember { mutableStateOf("") }

    // Dialog targets. Null = closed; "" = project root for create dialogs.
    var createFileParent by remember { mutableStateOf<String?>(null) }
    var createFolderParent by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<FileEntry?>(null) }
    var menuPath by remember { mutableStateOf<String?>(null) }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back to projects")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    project?.name ?: "Workspace",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    if (project == null) "No project selected" else "Local IDE · offline",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            IconButton(onClick = { viewModel.refreshTree() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh files")
            }
            TextButton(onClick = { viewModel.saveAllTabs() }) { Text("Save all") }
        }

        if (project == null) {
            EmptyState(
                title = "No project open",
                body = "Go back to Projects and open one, or create a new project.",
                modifier = Modifier.padding(16.dp)
            )
            return@Column
        }

        // Editor tab bar
        if (state.tabs.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                state.tabs.forEach { tab ->
                    val selected = tab.id == state.selectedTabId
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.clickable { viewModel.selectTab(tab.id) }
                    ) {
                        Row(
                            Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                tab.fileName + if (tab.isDirty) " ●" else "",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                            IconButton(onClick = { viewModel.closeTab(tab.id) }, modifier = Modifier.width(28.dp).height(28.dp)) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Close ${tab.fileName}",
                                    tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // Toolbar
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = { showFiles = !showFiles }) { Text(if (showFiles) "Hide files" else "Files") }
            OutlinedButton(onClick = { showSearch = !showSearch }) { Text("Search") }
            OutlinedButton(onClick = { showDiff = true }, enabled = state.selectedTab != null) { Text("Diff") }
            OutlinedButton(
                onClick = {
                    showPreview = !showPreview
                    if (showPreview && !state.previewRunning) viewModel.startPreview()
                }
            ) { Text(if (showPreview) "Editor" else "Preview") }
            if (showPreview && state.previewRunning) {
                OutlinedButton(onClick = { viewModel.stopPreview(); viewModel.startPreview() }) { Text("Reload") }
                OutlinedButton(onClick = { viewModel.stopPreview() }) { Text("Stop preview") }
                OutlinedButton(onClick = { state.previewUrl?.let { viewModel.openUrlInBrowser(it) }; onOpenBrowser() }) {
                    Text("Open in browser")
                }
            }
            OutlinedButton(onClick = onExportZip) { Text("Export ZIP") }
        }

        if (showFiles) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Project files", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { createFileParent = "" }) {
                            Icon(Icons.Filled.Create, contentDescription = "New file in root")
                        }
                        IconButton(onClick = { createFolderParent = "" }) {
                            Icon(Icons.Filled.Add, contentDescription = "New folder in root")
                        }
                    }
                    val visible = flattenVisible(state.fileTree, state.expandedPaths)
                    Box(Modifier.height(230.dp)) {
                        if (visible.isEmpty()) {
                            Text(
                                "This project is empty. Use + above to add a file or folder.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        } else {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(visible, key = { it.first.relativePath }) { (entry, depth) ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (entry.isDirectory) viewModel.toggleExpanded(entry.relativePath)
                                                else viewModel.openFile(entry.relativePath)
                                            }
                                            .padding(start = (12 + depth * 18).dp, end = 4.dp, top = 7.dp, bottom = 7.dp)
                                    ) {
                                        Text(if (entry.isDirectory) "📁" else "📄", style = MaterialTheme.typography.bodyMedium)
                                        Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                entry.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1
                                            )
                                            if (!entry.isDirectory) {
                                                Text(
                                                    formatBytes(entry.sizeBytes),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Box {
                                            IconButton(onClick = { menuPath = entry.relativePath }) {
                                                Icon(Icons.Filled.MoreVert, contentDescription = "Actions for ${entry.name}")
                                            }
                                            DropdownMenu(
                                                expanded = menuPath == entry.relativePath,
                                                onDismissRequest = { menuPath = null }
                                            ) {
                                                if (entry.isDirectory) {
                                                    DropdownMenuItem(
                                                        text = { Text("New file here") },
                                                        onClick = { menuPath = null; createFileParent = entry.relativePath }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text("New folder here") },
                                                        onClick = { menuPath = null; createFolderParent = entry.relativePath }
                                                    )
                                                }
                                                DropdownMenuItem(
                                                    text = { Text("Rename") },
                                                    onClick = { menuPath = null; renameTarget = entry }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Move…") },
                                                    onClick = {
                                                        menuPath = null
                                                        moveDest = entry.relativePath
                                                        moveTarget = entry
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                                    onClick = {
                                                        menuPath = null
                                                        if (state.settings.confirmBeforeDelete) deleteTarget = entry
                                                        else viewModel.deleteEntry(entry.relativePath)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val selectedTab = state.selectedTab
        if (showSearch) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Find in file", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = state.editorFindQuery,
                            onValueChange = { viewModel.setFindQuery(it) },
                            label = { Text("Find") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        val count = if (state.editorFindQuery.isEmpty()) 0
                            else TextSearch.countMatches(selectedTab?.text.orEmpty(), state.editorFindQuery, state.editorFindCaseSensitive)
                        Text(
                            if (state.editorFindQuery.isEmpty()) "" else "$count match(es)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = state.editorReplaceQuery,
                            onValueChange = { viewModel.setReplaceQuery(it) },
                            label = { Text("Replace with") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { viewModel.replaceCurrentInEditor() }, enabled = selectedTab != null) { Text("Replace") }
                        Button(
                            onClick = { viewModel.replaceAllInEditor() },
                            enabled = state.editorFindQuery.isNotEmpty() && selectedTab != null
                        ) { Text("Replace all") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { viewModel.findPrevious() }, enabled = selectedTab != null) { Text("Previous") }
                        OutlinedButton(onClick = { viewModel.findNext() }, enabled = selectedTab != null) { Text("Next") }
                        Checkbox(checked = state.editorFindCaseSensitive, onCheckedChange = { viewModel.setFindCaseSensitive(it) })
                        Text("Case sensitive", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    state.editorFindStatus?.let { status ->
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    Text("Search project", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = state.projectSearchQuery,
                            onValueChange = { viewModel.setProjectSearchQuery(it) },
                            label = { Text("Search all files") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { viewModel.runProjectSearch() },
                            enabled = state.projectSearchQuery.isNotBlank() && !state.projectSearchBusy
                        ) { Text(if (state.projectSearchBusy) "Searching…" else "Search") }
                    }
                    if (state.projectSearchResults.isNotEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().height(170.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            state.projectSearchResults.take(100).forEach { hit ->
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                        .clickable { viewModel.openSearchHit(hit) }
                                        .padding(8.dp)
                                ) {
                                    Text(
                                        "${hit.relativePath}:${hit.line}:${hit.column}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(
                                        hit.snippet,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                showPreview -> {
                    val url = state.previewUrl
                    if (!state.previewRunning || url == null) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            EmptyState(
                                title = "Local preview is stopped",
                                body = "Start the built-in loopback server to preview this project's index.html. It serves your files on this device only — no Node.js needed. Framework dev servers need the remote (SSH) terminal instead."
                            )
                            Button(onClick = { viewModel.startPreview() }) { Text("Start preview") }
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            Surface(color = Cosmic.SurfaceHigh, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "Preview · $url (loopback, offline)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Cosmic.OnBackground,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    maxLines = 1
                                )
                            }
                            PreviewWebView(url = url, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
                selectedTab == null -> {
                    EmptyState(
                        title = "No file open",
                        body = if (showFiles) "Tap a file above to start editing." else "Tap Files, then choose a file to edit.",
                        modifier = Modifier.padding(16.dp)
                    )
                }
                else -> CodeEditor(
                    tab = selectedTab,
                    onValueChange = { viewModel.onEditorChange(selectedTab.id, it) },
                    onSave = { viewModel.saveTab(selectedTab.id) },
                    onUndo = { viewModel.undo(selectedTab.id) },
                    onRedo = { viewModel.redo(selectedTab.id) },
                    modifier = Modifier.fillMaxSize(),
                    fontSizeSp = state.settings.editorFontSize,
                    editorTheme = state.settings.editorTheme,
                    diagnostics = state.tabDiagnostics,
                    foldedStarts = state.foldedStarts,
                    onToggleFold = { viewModel.toggleFold(it) },
                    onToggleFind = { showSearch = !showSearch }
                )
            }
        }
    }

    createFileParent?.let { parent ->
        NameInputDialog(
            title = "New file",
            confirmLabel = "Create file",
            onDismiss = { createFileParent = null },
            onConfirm = { name -> viewModel.createFile(parent, name) }
        )
    }
    createFolderParent?.let { parent ->
        NameInputDialog(
            title = "New folder",
            confirmLabel = "Create folder",
            onDismiss = { createFolderParent = null },
            onConfirm = { name -> viewModel.createFolder(parent, name) }
        )
    }
    renameTarget?.let { entry ->
        NameInputDialog(
            title = "Rename",
            initialValue = entry.name,
            confirmLabel = "Rename",
            onDismiss = { renameTarget = null },
            onConfirm = { name -> viewModel.renameEntry(entry.relativePath, name) }
        )
    }
    moveTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text("Move “${entry.name}”") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Destination path inside this project (folders are created as needed; existing destinations are refused):",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = moveDest,
                        onValueChange = { moveDest = it },
                        label = { Text("Destination path") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.moveEntry(entry.relativePath, moveDest.trim())
                        moveTarget = null
                    },
                    enabled = moveDest.isNotBlank()
                ) { Text("Move") }
            },
            dismissButton = { TextButton(onClick = { moveTarget = null }) { Text("Cancel") } }
        )
    }
    deleteTarget?.let { entry ->
        ConfirmDialog(
            title = "Delete?",
            body = if (entry.isDirectory) {
                "“${entry.name}” and everything inside it will be permanently deleted."
            } else {
                "“${entry.name}” will be permanently deleted."
            },
            onDismiss = { deleteTarget = null },
            onConfirm = { viewModel.deleteEntry(entry.relativePath) }
        )
    }
    val selectedTab = state.selectedTab
    if (showDiff && selectedTab != null) {
        val lines = TextDiff.diffLines(selectedTab.savedText, selectedTab.text)
        AlertDialog(
            onDismissRequest = { showDiff = false },
            title = { Text("Unsaved changes · ${selectedTab.fileName}") },
            text = {
                if (lines.all { it.kind == DiffLineKind.CONTEXT }) {
                    Text("No unsaved changes in this file.")
                } else {
                    LazyColumn(Modifier.height(380.dp).fillMaxWidth()) {
                        items(lines) { line ->
                            val (prefix, color) = when (line.kind) {
                                DiffLineKind.ADDED -> "+" to Cosmic.Emerald
                                DiffLineKind.REMOVED -> "−" to Cosmic.Error
                                DiffLineKind.CONTEXT -> " " to MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                "$prefix ${line.text}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = color,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).padding(vertical = 1.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDiff = false }) { Text("Close") } }
        )
    }
}

private fun flattenVisible(
    entries: List<FileEntry>,
    expanded: Set<String>
): List<Pair<FileEntry, Int>> {
    val out = mutableListOf<Pair<FileEntry, Int>>()
    fun walk(list: List<FileEntry>, depth: Int) {
        for (entry in list) {
            out.add(entry to depth)
            if (entry.isDirectory && entry.relativePath in expanded) {
                walk(entry.children, depth + 1)
            }
        }
    }
    walk(entries, 0)
    return out
}
