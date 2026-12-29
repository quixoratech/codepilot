package com.codepilot.ai.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.runtime.LaunchedEffect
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
import com.codepilot.ai.ui.components.EmptyState
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.components.formatProjectDate
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel

/**
 * Phase 3 Git tab (JGit-backed, pure Java — no git binary on device).
 * Shows exactly what is staged before committing, refuses secret-looking
 * files at commit time (engine-side), requires confirmation for push/pull/
 * checkout-with-dirty-tree, and never displays the saved token again.
 */
@Composable
fun GitScreen(
    state: CodePilotUiState,
    viewModel: CodePilotViewModel,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null
) {
    var showDiff by remember { mutableStateOf(false) }
    var confirmCommit by remember { mutableStateOf(false) }
    var confirmPush by remember { mutableStateOf(false) }
    var confirmPull by remember { mutableStateOf(false) }
    var pendingCheckout by remember { mutableStateOf<String?>(null) }
    var commitMessage by remember { mutableStateOf("") }
    var authorName by remember(state.settings.gitAuthorName) { mutableStateOf(state.settings.gitAuthorName) }
    var authorEmail by remember(state.settings.gitAuthorEmail) { mutableStateOf(state.settings.gitAuthorEmail) }
    var newBranch by remember { mutableStateOf("") }
    var checkoutNew by remember { mutableStateOf(true) }
    var cloneUrl by remember { mutableStateOf("") }
    var cloneFolder by remember { mutableStateOf("") }
    var tokenInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { viewModel.refreshGit() }

    val status = state.gitStatus
    val project = state.selectedProject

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
            Text("Git", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            if (state.gitBusy) {
                CircularProgressIndicator(Modifier.padding(end = 8.dp))
            }
            IconButton(onClick = { viewModel.refreshGit() }, enabled = !state.gitBusy) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh Git status")
            }
        }

        if (project == null) {
            EmptyState(
                title = "No project open",
                body = "Git operates inside a project. Open one from Projects, then return here."
            )
            return@Column
        }

        if (status == null || !status.isRepository) {
            SectionCard("Not a Git repository") {
                Text(
                    "This project has no .git folder yet. Initialize one to start tracking changes, or clone a remote repository into this project.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = { viewModel.gitInit() }, enabled = !state.gitBusy, modifier = Modifier.fillMaxWidth()) {
                    Text("Initialize repository")
                }
            }
            SectionCard("Clone repository") {
                OutlinedTextField(
                    value = cloneUrl, onValueChange = { cloneUrl = it },
                    label = { Text("Remote URL (https)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cloneFolder, onValueChange = { cloneFolder = it },
                    label = { Text("Folder name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { viewModel.gitClone(cloneUrl, cloneFolder) },
                    enabled = !state.gitBusy && cloneUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Clone") }
                Text(
                    "Uses the saved Git token below for private HTTPS repositories. Public URLs work without one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            SectionCard("Repository — ${project.name}") {
                Text(
                    "Branch: ${status.currentBranch ?: "(detached HEAD)"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                status.remoteUrl?.let { url ->
                    Text(
                        "Remote: ${maskRemoteUrl(url)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    when {
                        status.isClean -> "Working tree clean — nothing to commit."
                        status.hasConflicts -> "Merge conflicts need attention (see below)."
                        else -> "${status.stagedPaths.size} staged · ${status.unstagedPaths.size} modified · ${status.untracked.size} untracked"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (status.hasConflicts) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Merge conflicts", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                        Text(
                            "Files: ${status.conflicting.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "How to resolve: open each file in the editor, find the <<<<<<< / ======= / >>>>>>> markers, " +
                                "keep the correct code and delete the markers, then tap Stage on the file and commit. " +
                                "CodePilot never resolves conflicts automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (status.conflicting.isNotEmpty() || status.stagedPaths.isNotEmpty() || status.unstagedPaths.isNotEmpty() || status.untracked.isNotEmpty()) {
                SectionCard("Changes") {
                    GitFileGroup(
                        title = "Conflicting",
                        paths = status.conflicting,
                        actionLabel = "Diff",
                        onAction = { path -> viewModel.gitLoadDiff(path, staged = false); showDiff = true }
                    )
                    GitFileGroup(
                        title = "Staged (will be committed)",
                        paths = status.stagedPaths,
                        actionLabel = "Unstage",
                        onAction = { viewModel.gitUnstage(it) },
                        secondaryLabel = "Diff",
                        onSecondary = { path -> viewModel.gitLoadDiff(path, staged = true); showDiff = true }
                    )
                    GitFileGroup(
                        title = "Modified / deleted (unstaged)",
                        paths = (status.modified + status.missing).sorted(),
                        actionLabel = "Stage",
                        onAction = { viewModel.gitStage(it) },
                        secondaryLabel = "Diff",
                        onSecondary = { path -> viewModel.gitLoadDiff(path, staged = false); showDiff = true }
                    )
                    GitFileGroup(
                        title = "Untracked (new files)",
                        paths = status.untracked,
                        actionLabel = "Stage",
                        onAction = { viewModel.gitStage(it) },
                        secondaryLabel = "Diff",
                        onSecondary = { path -> viewModel.gitLoadDiff(path, staged = false); showDiff = true }
                    )
                    if (status.unstagedPaths.isNotEmpty() || status.untracked.isNotEmpty()) {
                        OutlinedButton(onClick = { viewModel.gitStageAll() }, enabled = !state.gitBusy, modifier = Modifier.fillMaxWidth()) {
                            Text("Stage all unstaged + untracked")
                        }
                    }
                }
            }

            SectionCard("Commit") {
                OutlinedTextField(
                    value = commitMessage, onValueChange = { commitMessage = it },
                    label = { Text("Commit message") }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                )
                if (status.stagedPaths.isNotEmpty()) {
                    Text(
                        "Will commit: ${status.stagedPaths.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "Nothing staged — stage some files first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = authorName, onValueChange = { authorName = it },
                        label = { Text("Author name") }, singleLine = true, modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = authorEmail, onValueChange = { authorEmail = it },
                        label = { Text("Author email") }, singleLine = true, modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { viewModel.setGitIdentity(authorName, authorEmail) }) { Text("Save identity") }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { confirmCommit = true },
                        enabled = !state.gitBusy && commitMessage.isNotBlank() && status.stagedPaths.isNotEmpty()
                    ) { Text("Commit…") }
                }
            }

            SectionCard("Branches") {
                state.gitBranches.forEach { branch ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            (if (branch.isCurrent) "● " else "○ ") + branch.name + if (branch.isRemote) " (remote)" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (branch.isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (!branch.isCurrent && !branch.isRemote) {
                            TextButton(onClick = {
                                if (status.unstagedPaths.isNotEmpty()) pendingCheckout = branch.name else viewModel.gitCheckout(branch.name)
                            }) { Text("Switch") }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newBranch, onValueChange = { newBranch = it },
                        label = { Text("New branch name") }, singleLine = true, modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            viewModel.gitCreateBranch(newBranch, checkoutNew)
                            newBranch = ""
                        },
                        enabled = !state.gitBusy && newBranch.isNotBlank()
                    ) { Text("Create") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checkoutNew, onCheckedChange = { checkoutNew = it })
                    Text("Switch to it after creating", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            SectionCard("Remote (origin)") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { viewModel.gitFetch() }, enabled = !state.gitBusy, modifier = Modifier.weight(1f)) {
                        Text("Fetch")
                    }
                    OutlinedButton(onClick = { confirmPull = true }, enabled = !state.gitBusy, modifier = Modifier.weight(1f)) {
                        Text("Pull…")
                    }
                    Button(onClick = { confirmPush = true }, enabled = !state.gitBusy, modifier = Modifier.weight(1f)) {
                        Text("Push…")
                    }
                }
                Text(
                    "Pull/push use HTTPS with your saved token. Nothing is pushed without your confirmation here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (state.gitLog.isNotEmpty()) {
                SectionCard("History") {
                    state.gitLog.forEach { commit ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    commit.message.ifBlank { "(no message)" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2
                                )
                                Text(
                                    "${commit.shortHash} · ${commit.authorName} · ${formatProjectDate(commit.timeMillis)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        SectionCard("Git token (HTTPS)") {
            OutlinedTextField(
                value = tokenInput, onValueChange = { tokenInput = it },
                label = { Text("Personal access token") },
                placeholder = { Text(if (state.hasGitToken) "Saved (encrypted) — enter to replace" else "Paste token (never shown again)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        viewModel.saveGitToken(tokenInput)
                        tokenInput = ""
                    },
                    enabled = tokenInput.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) { Text("Save token") }
                TextButton(onClick = { viewModel.clearGitToken() }, enabled = state.hasGitToken) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            }
            Text(
                "Stored encrypted with the Android Keystore; used only as the HTTPS credential for fetch/pull/push/clone. " +
                    "It is never logged or shown in commit history.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showDiff) {
        AlertDialog(
            onDismissRequest = { showDiff = false },
            title = { Text("${if (state.gitDiffStaged) "Staged" else "Working tree"} diff · ${state.gitDiffPath ?: ""}") },
            text = {
                Box(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .horizontalScroll(rememberScrollState())
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    Text(
                        state.gitDiffText ?: "Loading…",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showDiff = false }) { Text("Close") } }
        )
    }

    if (confirmCommit) {
        AlertDialog(
            onDismissRequest = { confirmCommit = false },
            title = { Text("Commit these files?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("“$commitMessage”", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        status?.stagedPaths?.joinToString("\n").orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Secret-looking files (.env, *.key, …) are refused by the commit guard even after you confirm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCommit = false
                    viewModel.gitCommit(commitMessage)
                    commitMessage = ""
                }) { Text("Commit") }
            },
            dismissButton = { TextButton(onClick = { confirmCommit = false }) { Text("Cancel") } }
        )
    }

    if (confirmPush) {
        AlertDialog(
            onDismissRequest = { confirmPush = false },
            title = { Text("Push to origin?") },
            text = { Text("Your committed history will be sent to the origin remote over HTTPS. This cannot be undone remotely except with a force-push (which CodePilot never does).") },
            confirmButton = { TextButton(onClick = { confirmPush = false; viewModel.gitPush() }) { Text("Push") } },
            dismissButton = { TextButton(onClick = { confirmPush = false }) { Text("Cancel") } }
        )
    }

    if (confirmPull) {
        AlertDialog(
            onDismissRequest = { confirmPull = false },
            title = { Text("Pull from origin?") },
            text = { Text("Remote changes will be merged into your working tree. Uncommitted local changes can conflict — commit or stage them first. Conflicts, if any, are listed for manual resolution.") },
            confirmButton = { TextButton(onClick = { confirmPull = false; viewModel.gitPull() }) { Text("Pull") } },
            dismissButton = { TextButton(onClick = { confirmPull = false }) { Text("Cancel") } }
        )
    }

    pendingCheckout?.let { branch ->
        AlertDialog(
            onDismissRequest = { pendingCheckout = null },
            title = { Text("Switch branch with unsaved changes?") },
            text = { Text("You have unstaged or untracked changes. Switching to “$branch” may be blocked or carry changes across. Commit or stage first for safety.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = branch
                    pendingCheckout = null
                    viewModel.gitCheckout(target)
                }) { Text("Switch anyway") }
            },
            dismissButton = { TextButton(onClick = { pendingCheckout = null }) { Text("Stay") } }
        )
    }
}

@Composable
private fun GitFileGroup(
    title: String,
    paths: List<String>,
    actionLabel: String?,
    onAction: ((String) -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: ((String) -> Unit)? = null
) {
    if (paths.isEmpty()) return
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        paths.forEach { path ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.background).padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    path,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                if (onAction != null && actionLabel != null) {
                    TextButton(onClick = { onAction(path) }) { Text(actionLabel) }
                }
                if (onSecondary != null && secondaryLabel != null) {
                    TextButton(onClick = { onSecondary(path) }) { Text(secondaryLabel) }
                }
            }
        }
    }
}

/** Strip any embedded password from a remote URL before display. */
private fun maskRemoteUrl(url: String): String {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd < 0) return url
    val rest = url.substring(schemeEnd + 3)
    val at = rest.indexOf('@')
    if (at < 0) return url
    val userInfo = rest.substring(0, at)
    val masked = if (':' in userInfo) userInfo.substringBefore(':') + ":***" else "***"
    return url.substring(0, schemeEnd + 3) + masked + rest.substring(at)
}
