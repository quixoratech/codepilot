# Browser & Preview (Phase 3)

## Integrated browser (`ui/screens/BrowserScreen.kt`)
- Multiple tabs (chips with close buttons; WebViews kept per-tab in a map and
  destroyed when their tab closes), URL bar (hostnames get `https://`),
  back/forward (enabled from WebView history state), reload, home
  (DuckDuckGo start page), loading indicator, page titles into tab chips.
- **Error page**: main-frame load failures render an in-app error card with the
  host + reason and Retry/Home actions — never a blank WebView silently.
- **HTTPS discipline**: `MIXED_CONTENT_NEVER_ALLOW`, safe browsing on where
  available, file/content access off. **Certificate errors are refused**
  (`SslErrorHandler.cancel()` + explicit message) — CodePilot never proceeds
  past a certificate error, and there is no "continue anyway" button.
- **External open**: share-arrows button hands the URL to the system browser
  via `ACTION_VIEW` (with a toast if no handler exists).
- Start page (blank tab) offers DuckDuckGo / MDN shortcuts, plus one-tap entry
  to the local preview or the SSH-forwarded remote preview when those run.

## Local project preview (`domain/preview/PreviewServer.kt`)
Workflow required by the spec, implemented without Node/toolchains:
1. **Detect**: previewable iff `<project>/index.html` exists; otherwise the
   start action fails with a plain-language explanation (framework projects
   are pointed at Remote mode instead of being faked).
2. **Start**: pure-Kotlin loopback HTTP server (`ServerSocket` on 127.0.0.1,
   ephemeral port, daemon threads) serving the project root, confined via
   `PathSafety` (traversal → 403), directory → `index.html`, MIME map for
   html/css/js/json/images/fonts/wasm, `Cache-Control: no-store`, GET-only.
3. **Display**: Workspace preview pane (and optionally Browser) loads the URL
   in the hardened preview WebView (`allowFileAccess=false` now — content
   arrives over HTTP like a real site).
4. **Errors**: startup failures (missing index, bind errors) surface as
   snackbar messages with the actual reason; 404s render a small HTML page.
5. **Stop**: explicit Stop buttons close the socket; state cleared.

Honest limits: static sites only. No HMR, no SPA history-API fallback (unknown
paths 404), no POST/proxying, single range-less GET responses. That covers the
templates CodePilot generates and typical hand-written HTML/CSS/JS projects.

## Remote preview
With SSH connected, the Terminal screen forwards a local loopback port through
the tunnel (`SshRemoteEngine.startPortForward`) to a dev-server port on your
host; the Browser then loads `http://127.0.0.1:<local>/`. The dev server itself
runs on your machine (started by you, e.g. from the same terminal) — CodePilot
never assumes Node tooling locally or remotely.
