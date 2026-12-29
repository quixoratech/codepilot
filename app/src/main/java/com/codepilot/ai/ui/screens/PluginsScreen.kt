package com.codepilot.ai.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.codepilot.ai.core.PathSafety
import com.codepilot.ai.domain.plugin.PluginBridgePolicy
import com.codepilot.ai.domain.plugin.PluginInfo
import com.codepilot.ai.domain.plugin.PluginManifest
import com.codepilot.ai.domain.plugin.PluginPermissions
import com.codepilot.ai.domain.plugin.PluginSource
import com.codepilot.ai.ui.components.EmptyState
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel
import java.io.File

/**
 * Phase 3 plugin catalog: built-in mini-apps plus user-imported local web
 * plugins. Imported plugins run in an isolated WebView whose ONLY bridge to
 * the app (`CodePilotBridge`) is permission-gated per manifest declaration;
 * project.write is not granted to web plugins at all in this version.
 * There is no remote catalog and no claim that imported code is trusted —
 * the permissions are shown before you enable/launch anything.
 */
@Composable
fun PluginsScreen(
    state: CodePilotUiState,
    viewModel: CodePilotViewModel,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null
) {
    var launchedId by remember { mutableStateOf<String?>(null) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var uninstallTarget by remember { mutableStateOf<PluginInfo?>(null) }
    var importPath by remember { mutableStateOf("plugins/my-plugin") }

    LaunchedEffect(Unit) { viewModel.refreshPlugins() }

    val launched = state.plugins.firstOrNull { it.info.id == launchedId }
    if (launched != null) {
        when {
            launched.info.source == PluginSource.BUILTIN && launched.info.id == "builtin.json-tool" ->
                JsonToolScreen(onBack = { launchedId = null }, modifier = modifier)
            launched.info.source == PluginSource.BUILTIN && launched.info.id == "builtin.regex-tester" ->
                RegexTesterScreen(onBack = { launchedId = null }, modifier = modifier)
            launched.info.source == PluginSource.BUILTIN && launched.info.id == "builtin.text-tools" ->
                TextToolsScreen(onBack = { launchedId = null }, modifier = modifier)
            else -> PluginHostScreen(
                info = launched.info,
                projectRoot = state.selectedProject?.let {
                    viewModel.projectRootFileForPlugins(it.directoryName)
                },
                onBack = { launchedId = null },
                modifier = modifier
            )
        }
        return
    }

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
            Text("Plugins & mini-apps", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        }

        SectionCard("Catalog (local only)") {
            Text(
                "Built-in mini-apps ship with CodePilot. Imported web plugins come from folders inside your projects " +
                    "(manifest.json + entry HTML) — there is no remote marketplace, and imported code is only as " +
                    "trustworthy as its source: check the declared permissions before enabling one.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.plugins.isEmpty()) {
            EmptyState(
                title = "No plugins found",
                body = "Built-in mini-apps should appear here. If not, tap Refresh — otherwise check storage."
            )
            Button(onClick = { viewModel.refreshPlugins() }) { Text("Refresh catalog") }
        }

        state.plugins.forEach { plugin ->
            val info = plugin.info
            SectionCard(info.manifest.name) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (info.source == PluginSource.BUILTIN) "Built-in mini-app" else "Imported web plugin",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            "v${info.manifest.version} · API ${info.manifest.apiVersion} · ${info.id}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Enabled", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Checkbox(
                            checked = plugin.enabled,
                            onCheckedChange = { viewModel.setPluginEnabled(info.id, it) }
                        )
                    }
                }
                if (info.manifest.description.isNotBlank()) {
                    Text(info.manifest.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (info.manifest.permissions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        info.manifest.permissions.forEach { permission ->
                            Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                Text(
                                    permission,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
                info.loadError?.let { error ->
                    Text(
                        "Problems: $error",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { launchedId = info.id },
                        enabled = plugin.enabled && info.isUsable
                    ) { Text("Launch") }
                    OutlinedButton(onClick = { expandedId = if (expandedId == info.id) null else info.id }) {
                        Text(if (expandedId == info.id) "Hide details" else "Details")
                    }
                    if (info.source == PluginSource.IMPORTED) {
                        IconButton(onClick = { uninstallTarget = info }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Uninstall ${info.manifest.name}", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                if (!plugin.enabled) {
                    Text("Disabled — enable to launch.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (expandedId == info.id) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("id: ${info.manifest.id}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("entry: ${info.manifest.entry}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("permissions: ${info.manifest.permissions.joinToString(", ").ifBlank { "(none)" }}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        info.directory?.let { dir ->
                            Text("folder: ${dir.name}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            "Bridge API (web plugins): CodePilotBridge.notify(msg), .clipboardSet(t), .clipboardGet(), " +
                                ".readProjectFile(path) — each requires its declared permission; writes to project files are never granted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        SectionCard("Import a plugin") {
            val selectedProject = state.selectedProject
            Text(
                if (selectedProject == null) {
                    "Open a project first: plugins import from a folder inside the open project (default: plugins/my-plugin)."
                } else {
                    "Import from a folder inside “${selectedProject.name}” (project-relative path). The folder must contain manifest.json."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = importPath, onValueChange = { importPath = it },
                label = { Text("Project-relative plugin folder") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { viewModel.importPluginFromProject(importPath) },
                enabled = importPath.isNotBlank() && state.selectedProject != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Import plugin") }
            OutlinedButton(onClick = { viewModel.refreshPlugins() }, modifier = Modifier.fillMaxWidth()) {
                Text("Refresh catalog from disk")
            }
        }
    }

    uninstallTarget?.let { info ->
        AlertDialog(
            onDismissRequest = { uninstallTarget = null },
            title = { Text("Uninstall plugin?") },
            text = { Text("“${info.manifest.name}” will be removed from CodePilot's plugin folder. Your project files are not touched.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.uninstallPlugin(info.id)
                    uninstallTarget = null
                }) { Text("Uninstall", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { uninstallTarget = null }) { Text("Cancel") } }
        )
    }
}

/**
 * Sandboxed host for an imported web plugin. The page comes from the plugin's
 * own folder (file://), scripts are on (that's the point of a web plugin),
 * but there is no network-file universal access, no content access, and the
 * single JavaScript bridge is permission-checked on every call.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PluginHostScreen(
    info: PluginInfo,
    projectRoot: File?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val manifest = info.manifest
    val entryFile = remember(info) {
        val dir = info.directory ?: return@remember null
        try {
            PathSafety.resolveWithin(dir, manifest.entry)
        } catch (_: Exception) {
            null
        }
    }
    val bridge = remember(manifest, projectRoot) {
        PluginBridge(context, manifest, projectRoot)
    }
    val pluginDir = info.directory
    val webView = remember(info.id) {
        WebView(context).apply {
            // Phase 4 hardening: a plugin page may only load resources from
            // its own folder over file://. Navigation to any other URL
            // (file paths elsewhere, http/https pages or scripts) is blocked,
            // so a plugin cannot escape its sandbox via a remote script or
            // an out-of-folder file read.
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val url = request?.url?.toString().orEmpty()
                    val dir = pluginDir
                    return dir == null || !isPluginHostUrlAllowed(url, dir)
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val url = request?.url?.toString().orEmpty()
                    val dir = pluginDir
                    return if (dir != null && isPluginHostUrlAllowed(url, dir)) {
                        null // let WebView load it normally
                    } else {
                        WebResourceResponse("text/plain", "UTF-8", "".byteInputStream())
                    }
                }
            }
            settings.javaScriptEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.domStorageEnabled = false
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            addJavascriptInterface(bridge, "CodePilotBridge")
        }
    }

    DisposableEffect(webView) {
        onDispose { webView.destroy() }
    }

    LaunchedEffect(entryFile) {
        entryFile?.let { file -> webView.loadUrl(file.toURI().toString()) }
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back to plugins")
            }
            Column(Modifier.weight(1f)) {
                Text(manifest.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    "Web plugin · permissions: ${manifest.permissions.joinToString(", ").ifBlank { "(none)" }}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        if (entryFile == null) {
            EmptyState(
                title = "Plugin entry missing",
                body = "The entry file (${manifest.entry}) could not be found inside the plugin folder. Check the import."
            )
        } else {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
            }
        }
        Text(
            "Isolated web view: the plugin can only reach the app through the permission-gated CodePilotBridge (notify, clipboard, confined project reads).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** True only for file:// URLs inside the plugin's own folder. */
private fun isPluginHostUrlAllowed(url: String, pluginDir: File): Boolean {
    val uri = try {
        Uri.parse(url)
    } catch (_: Exception) {
        return false
    }
    if (uri.scheme != "file") return false
    val path = uri.path ?: return false
    val base = pluginDir.canonicalFile.path
    return path == base || path.startsWith("$base/")
}

/**
 * The one and only bridge surface. Every method checks the manifest's
 * declared permissions via [PluginBridgePolicy]; denied calls return an
 * explicit error string to JS instead of failing silently.
 * Methods run on the WebView's Java thread — clipboard access is fine there;
 * project reads are synchronous small-file reads (≤256 KiB, text only).
 */
class PluginBridge(
    private val context: Context,
    private val manifest: PluginManifest,
    private val projectRoot: File?
) {
    private fun denied(permission: String): String =
        "ERROR: permission '$permission' was not declared in this plugin's manifest"

    @JavascriptInterface
    fun notify(message: String): String {
        if (!PluginBridgePolicy.isAllowed(manifest, PluginPermissions.NOTIFY)) return denied(PluginPermissions.NOTIFY)
        Toast.makeText(context, message.take(200), Toast.LENGTH_LONG).show()
        return "ok"
    }

    @JavascriptInterface
    fun clipboardSet(text: String): String {
        if (!PluginBridgePolicy.isAllowed(manifest, PluginPermissions.CLIPBOARD_WRITE)) {
            return denied(PluginPermissions.CLIPBOARD_WRITE)
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(manifest.name, text))
        return "ok"
    }

    @JavascriptInterface
    fun clipboardGet(): String {
        if (!PluginBridgePolicy.isAllowed(manifest, PluginPermissions.CLIPBOARD_READ)) {
            return denied(PluginPermissions.CLIPBOARD_READ)
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
    }

    @JavascriptInterface
    fun readProjectFile(relativePath: String): String {
        if (!PluginBridgePolicy.isAllowed(manifest, PluginPermissions.PROJECT_READ)) {
            return denied(PluginPermissions.PROJECT_READ)
        }
        val root = projectRoot ?: return "ERROR: no project is open"
        return try {
            val file = PathSafety.resolveWithin(root, relativePath)
            when {
                !file.isFile -> "ERROR: not a file: $relativePath"
                PathSafety.isBinaryFile(file) -> "ERROR: binary files cannot be read: $relativePath"
                file.length() > 256 * 1024 -> "ERROR: file too large (>256 KiB): $relativePath"
                else -> file.readText(Charsets.UTF_8)
            }
        } catch (e: Exception) {
            "ERROR: ${e.message ?: "could not read file"}"
        }
    }
}
