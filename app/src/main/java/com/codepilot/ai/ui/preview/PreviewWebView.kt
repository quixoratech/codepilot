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
 * Local preview WebView (Phase 3): loads the loopback preview server URL
 * served by `domain/preview/PreviewServer` from the project's own files.
 * (Phase 1 loaded an HTML snapshot with a file:// base; the server approach
 * gives real HTTP semantics — correct MIME types, sibling assets, 404s —
 * and a proper start/stop lifecycle with startup errors.)
 *
 * Security posture: no JavaScript bridges/interfaces, content access off,
 * universal (network) access from file pages off, safe browsing on. The
 * content is the user's own project served from 127.0.0.1.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewWebView(url: String, reloadNonce: Int = 0, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowUniversalAccessFromFileURLs = false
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

    LaunchedEffect(webView, url, reloadNonce) {
        if (url.isNotBlank() && webView.url != url) {
            webView.loadUrl(url)
        } else if (url.isNotBlank() && reloadNonce > 0) {
            webView.reload()
        }
    }

    AndroidView(factory = { webView }, modifier = modifier)
}
