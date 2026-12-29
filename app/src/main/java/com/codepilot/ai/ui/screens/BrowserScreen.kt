package com.codepilot.ai.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.codepilot.ai.ui.components.SectionCard
import com.codepilot.ai.ui.viewmodel.CodePilotUiState
import com.codepilot.ai.ui.viewmodel.CodePilotViewModel

/**
 * Phase 3 integrated browser: multiple tabs, back/forward/reload/home,
 * loading indicator, honest error page (certificate errors are refused,
 * never proceeded past), and "open in external browser". Local preview is
 * reached by opening the loopback preview URL here (or via remote SSH
 * port-forwarding) — the same WebView, no Node assumption anywhere.
 */
@Composable
fun BrowserScreen(
    state: CodePilotUiState,
    viewModel: CodePilotViewModel,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val webViews = remember { mutableStateMapOf<String, WebView>() }
    val activeTab = state.browserTabs.firstOrNull { it.id == state.activeBrowserTabId }
    var urlText by remember(activeTab?.id) { mutableStateOf(activeTab?.url.orEmpty()) }

    // Sync the URL bar when the active tab's URL changes programmatically
    // (e.g. user tapped a link inside the page).
    LaunchedEffect(activeTab?.url) {
        if (activeTab != null && urlText != activeTab.url && activeTab.url.isNotBlank()) {
            // Only adopt page-driven changes, not the user's in-progress typing:
            // page URL updates come with loading=false transitions; keep simple:
            // adopt when the field does not currently have focus text differing
            // by navigation. We adopt always on finished loads (see below guard).
            urlText = activeTab.url
        }
    }

    // Destroy WebViews for closed tabs, and cap live renderers (Phase 4
    // perf: each WebView is a Chromium renderer — on low-end devices keep at
    // most 3 alive; evicted tabs reload fresh when revisited).
    LaunchedEffect(state.browserTabs, state.activeBrowserTabId) {
        val ids = state.browserTabs.map { it.id }.toSet()
        webViews.keys.filter { it !in ids }.forEach { id ->
            webViews.remove(id)?.destroy()
        }
        while (webViews.size > 3) {
            val eldest = webViews.keys.firstOrNull { it != state.activeBrowserTabId } ?: break
            webViews.remove(eldest)?.destroy()
        }
    }

    val activeWebView = remember(activeTab?.id) {
        activeTab?.let { tab ->
            webViews.getOrPut(tab.id) { createBrowserWebView(context, viewModel) }
        }
    }

    LaunchedEffect(activeTab?.id, activeTab?.url, state.browserReloadNonce) {
        val tab = activeTab ?: return@LaunchedEffect
        val wv = activeWebView ?: return@LaunchedEffect
        if (tab.url.isNotBlank() && wv.url != tab.url) {
            wv.loadUrl(tab.url)
        }
    }

    fun goSubmit() {
        val target = urlText.trim()
        if (target.isEmpty()) {
            viewModel.openUrlInBrowser(viewModel.browserHomeUrl())
        } else {
            viewModel.openUrlInBrowser(target)
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back to tools")
                }
            }
            Text("Browser", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        }

        // Tabs strip
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            state.browserTabs.forEach { tab ->
                val selected = tab.id == state.activeBrowserTabId
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clickable { viewModel.browserSelectTab(tab.id) }
                ) {
                    Row(
                        Modifier.padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            tab.title.ifBlank { "New tab" },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Spacer(Modifier.width(4.dp))
                        IconButton(onClick = { viewModel.browserCloseTab(tab.id) }, modifier = Modifier.width(28.dp).height(28.dp)) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Close tab",
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            IconButton(onClick = { viewModel.browserNewTab() }) {
                Icon(Icons.Filled.Add, contentDescription = "New tab")
            }
        }

        // URL bar + navigation
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { activeWebView?.let { if (it.canGoBack()) it.goBack() } },
                enabled = state.browserCanBack
            ) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back") }
            IconButton(
                onClick = { activeWebView?.let { if (it.canGoForward()) it.goForward() } },
                enabled = state.browserCanForward
            ) { Icon(Icons.Filled.ArrowForward, contentDescription = "Forward") }
            IconButton(onClick = { viewModel.browserReload() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Reload")
            }
            IconButton(onClick = { viewModel.openUrlInBrowser(viewModel.browserHomeUrl()) }) {
                Icon(Icons.Filled.Home, contentDescription = "Home")
            }
            OutlinedTextField(
                value = urlText,
                onValueChange = { urlText = it },
                placeholder = { Text("Enter URL or host") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { goSubmit() })
            )
            IconButton(
                onClick = {
                    val url = activeTab?.url.orEmpty()
                    if (url.isNotBlank()) {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        } catch (e: Exception) {
                            Toast.makeText(context, "No external browser available", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                enabled = !activeTab?.url.isNullOrBlank()
            ) {
                Icon(Icons.Filled.Share, contentDescription = "Open in external browser")
            }
        }

        if (state.browserLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                activeTab == null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("No browser tabs yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        Button(onClick = { viewModel.browserNewTab() }) { Text("Open a new tab") }
                    }
                }
                activeTab.url.isBlank() -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionCard("Start page") {
                            Text(
                                "Type an address above, or jump to one of these. Local previews appear here too when running.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { viewModel.openUrlInBrowser("https://duckduckgo.com") }) { Text("DuckDuckGo") }
                                OutlinedButton(onClick = { viewModel.openUrlInBrowser("https://developer.mozilla.org") }) { Text("MDN Web Docs") }
                            }
                            if (state.previewRunning && state.previewUrl != null) {
                                OutlinedButton(onClick = { viewModel.openUrlInBrowser(state.previewUrl!!) }) {
                                    Text("Open local preview")
                                }
                            }
                            if (state.remotePreviewForwardPort != null) {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.openUrlInBrowser("http://127.0.0.1:${state.remotePreviewForwardPort}/")
                                    }
                                ) { Text("Open remote preview") }
                            }
                        }
                    }
                }
                activeWebView != null -> {
                    AndroidView(factory = { activeWebView }, modifier = Modifier.fillMaxSize())
                }
            }

            // Error overlay (page failed or certificate refused)
            state.browserError?.let { error ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(20.dp)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Page could not be loaded", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                        Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { viewModel.browserReload(); activeWebView?.reload() }) { Text("Retry") }
                            TextButton(onClick = { viewModel.openUrlInBrowser(viewModel.browserHomeUrl()) }) { Text("Go home") }
                        }
                    }
                }
            }
        }

        Text(
            "HTTPS pages only by default (mixed content blocked). Certificate errors are refused — CodePilot never proceeds past them. " +
                "The local preview server binds 127.0.0.1 only.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createBrowserWebView(context: Context, viewModel: CodePilotViewModel): WebView {
    return WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.allowUniversalAccessFromFileURLs = false
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.safeBrowsingEnabled = true
        }
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                viewModel.browserPageStarted()
                if (view != null) {
                    viewModel.browserPageStateChanged(
                        loading = true,
                        canBack = view.canGoBack(),
                        canForward = view.canGoForward(),
                        title = view.title,
                        url = url
                    )
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (view != null) {
                    viewModel.browserPageStateChanged(
                        loading = false,
                        canBack = view.canGoBack(),
                        canForward = view.canGoForward(),
                        title = view.title,
                        url = view.url
                    )
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val host = request.url?.host ?: request.url?.toString() ?: "page"
                    viewModel.browserPageError(
                        "Could not load $host (${error?.description ?: "network error"}). " +
                            "Check the address and your connection."
                    )
                }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: android.net.http.SslError?) {
                // Refuse insecure certificates outright — never proceed.
                handler?.cancel()
                viewModel.browserPageStateChanged(
                    loading = false,
                    canBack = view?.canGoBack() ?: false,
                    canForward = view?.canGoForward() ?: false,
                    title = null,
                    url = null
                )
                viewModel.browserPageError(
                    "Insecure connection blocked: the site's certificate could not be verified " +
                        "(${error?.url ?: view?.url ?: "unknown host"}). CodePilot never proceeds past certificate errors."
                )
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (view != null && newProgress >= 100 && !viewModel.state.value.browserLoading) return
                viewModel.browserPageStateChanged(
                    loading = newProgress < 100,
                    canBack = view?.canGoBack() ?: false,
                    canForward = view?.canGoForward() ?: false,
                    title = null,
                    url = null
                )
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                viewModel.browserPageStateChanged(
                    loading = viewModel.state.value.browserLoading,
                    canBack = view?.canGoBack() ?: false,
                    canForward = view?.canGoForward() ?: false,
                    title = title,
                    url = null
                )
            }
        }
    }
}
