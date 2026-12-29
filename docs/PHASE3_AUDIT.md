# CODEPILOT AI — Phase 3 Audit (state before Phase 3 changes)

**Date:** 2026-12-29 · **Base:** Phase 2 tip `0367396` (restored locally from
`origin/arena/b04a15b8-codepilot`; the sandbox had reset HEAD to the base commit
while keeping the Phase 2 working tree — `git reset --mixed` to the remote tip
reconciled it with a clean status).

## Environment / build reality (rechecked)

- Toolchain: **still no `java`/`javac`/`gradle`/`kotlinc`**, `ANDROID_HOME` unset.
  Nothing can be compiled or unit-tested in this sandbox (unchanged from Phases 1–2).
- Baseline verification re-run before any Phase 3 edit:
  `python3 scripts/verify_static.py` → **exit 0, 381 PASS / 0 FAIL**.
- Existing tests: 41 JUnit tests across 7 files (written, never executed here).

## What exists (implemented in source, from Phases 1–2)

### Editor (Compose `BasicTextField`, no WebView)
- ✅ File tabs + switching, close, dirty indicator (●), Ln/Col readout.
- ✅ Line numbers (separate scrolling column sharing one `ScrollState`).
- ✅ Undo/redo (ViewModel-owned per-tab stacks), Save / Save-all buttons.
- ✅ Offline regex syntax highlighting for Kotlin/Java/JS-TS/Python/HTML/CSS
  (span-only, identity offset mapping — cursor-safe).
- ✅ Autosave (boolean setting, 800 ms debounce per tab) — but a single on/off
  behaviour, no mode choice, no font-size setting.
- ✅ Language detection by extension (inside the highlighter).
- ✅ Explorer: create file/folder, rename, delete (with `confirmBeforeDelete`),
  recursive tree, ignored-dir pruning (.git, node_modules, build…).
- ✅ Encoding: files read/written as UTF-8 — but via lenient `readText(UTF_8)`
  (malformed bytes silently replaced with U+FFFD rather than diagnosed).
- ❌ Missing: editor find & replace UI, project-wide search UI, code folding,
  auto-indent, auto-close brackets/quotes, bracket-match feedback, diagnostics
  panel, configurable font size, light editor theme, explorer **move** operation,
  explicit encoding error reporting.
  (Core helpers already exist unused by the UI: `core.TextSearch` find/replace,
  `core.TextDiff` line diff.)

### Terminal / execution
- ✅ `core.RestrictedShell`: whitelist interpreter (pwd/ls/cat/grep/find/help),
  metacharacter rejection, `PathSafety` confinement. Stateless (no `cd`),
  no echo/wc/head/tail/mkdir/cp/mv/rm, no exit codes.
- ✅ `ExecutionProvider` interface + restricted local impl (Phase 1); the agent
  orchestrator deliberately has **no shell tool**.
- ❌ Missing: terminal UI, command history, cwd state, remote execution
  (SSH/HTTP), streaming output, cancellation UI, python/git command handling
  (currently generic "unsupported" — honest but unhelpful).

### Git
- ✅ `GitProvider` interface + `UnavailableGitProvider` stub (honest "not
  available" answers), `.git` excluded from explorer/ZIP.
- ❌ Missing: everything operational — init/clone/status/diff/stage/commit/
  branches/log/pull/push/fetch/conflicts. No Git binary can be assumed on
  stock ARM32 Android; a pure-JVM implementation (JGit) is the genuine route.

### Browser / preview
- ✅ Single preview `WebView` (user's own `index.html`, `loadDataWithBaseURL`,
  JS on, file-access hardening, safe browsing). Toggle Editor/Preview in Workspace.
- ❌ Missing: browser (URL bar, back/forward/reload/home, tabs, error page,
  external-open), preview server process (currently snapshot-based; no start/stop,
  no startup-error surface, no remote preview), Node-based dev servers correctly
  **not** assumed (nothing runs them).

### MCP
- ❌ Nothing. No config, client, discovery or diagnostics existed.

### Plugins / mini-apps
- ✅ `PluginProvider` interface + unavailable stub.
- ❌ Missing: catalog, manifest/install/enable/disable/permissions/settings,
  any mini-app. (Agent provider kinds exist; no plugin system.)

### Platform
- Room v2 (projects, chats, profiles, tabs, agent_runs) with
  `fallbackToDestructiveMigration()`; DataStore settings (accent, autosave bool,
  confirm-before-delete, agent bounds); `ApiKeyStore` (Keystore AES-GCM) reusable
  for Git/MCP/SSH secrets.
- Navigation: 4 bottom tabs (Home/Projects/Agent/Settings) + full-screen
  Workspace. Room for one more tab.

## Phase 3 plan of record (this implementation)

1. **Editor**: pure `EditorLogic` (auto-indent, auto-close, bracket matching,
   fold-region detection + elision mapping, diagnostics); find/replace + project
   search UI; font-size + editor-theme (cosmic/light) settings; autosave modes;
   strict UTF-8 decoding with honest errors; explorer move.
2. **Terminal**: cwd-aware local engine extending `RestrictedShell` with safe
   Kotlin-implemented commands (echo/wc/head/tail/mkdir/touch/cp/mv/rm guarded);
   `python`/`node` → honest unavailable-locally messages; remote SSH via JSch
   (pure Java, ARM32-safe) with TOFU host-key pinning, streaming output,
   cancellation; password in Keystore. No binaries packaged.
3. **Git**: JGit-backed `GitEngine` (init/clone/status/diff/stage/commit/log/
   branches/fetch/pull/push/conflict flags), token via Keystore, pre-commit
   preview, destructive-op confirmations. Flagged experimental until a build runs.
4. **Browser/preview**: tabbed browser with error/SSL handling and external-open;
   loopback Kotlin HTTP `PreviewServer` for local projects (start/stop/errors);
   optional SSH port-forward remote preview when connected.
5. **MCP**: Streamable-HTTP JSON-RPC client (initialize/tools-list/tools-call/ping),
   Room-stored server configs, enable/disable, diagnostics, per-call user confirm.
   Stdio transport explicitly unsupported on stock Android (documented).
6. **Plugins/mini-apps**: local manifest-based catalog (import from project dir,
   enable/disable, permissions, compatibility/version checks, uninstall),
   sandboxed WebView host with permission-gated bridge, three genuinely
   functional built-in mini-apps (JSON tool, regex tester, text tools).
7. **Tests**: pure-logic unit tests for each new engine (written; execution still
   blocked by the missing JDK — stated everywhere, never claimed green).
8. **Docs**: this audit + TERMINAL_ARCHITECTURE, GIT_INTEGRATION, BROWSER_PREVIEW,
   MCP_INTEGRATION, PLUGIN_ARCHITECTURE, PHASE3_IMPLEMENTATION, PHASE3_TEST_REPORT.
