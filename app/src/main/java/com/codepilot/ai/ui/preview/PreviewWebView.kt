package com.codepilot.ai.ui.preview

import android.annotation.SuppressLint
import android.os.Build
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * The single preview WebView instance (created only while the preview pane is
 * shown). Loads the project's own index.html with a file:// base URL so its
 * sibling style.css/script.js resolve locally and offline.
 *
 * Security posture for Phase 1: no JavaScript bridges/interfaces are added,
 * content access is off, universal (network) access from file pages is off,
 * and safe browsing is enabled where available. JavaScript is on because
 * HTML/CSS/JS preview is the feature; the page shown is the user's own
 * project file, opened explicitly. Hardening continues in Phase 4.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewWebView(baseUrl: String, html: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = true
            settings.allowFileAccessFromFileURLs = true
            settings.allowUniversalAccessFromFileURLs = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                settings.safeBrowsingEnabled = true
            }
        }
    }

    DisposableEffect(webView) {
        onDispose { webView.destroy() }
    }

    // Reload only when the project/index.html snapshot actually changes.
    LaunchedEffect(webView, baseUrl, html) {
        webView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)
    }

    AndroidView(factory = { webView }, modifier = modifier)
}
