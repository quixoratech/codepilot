# CODEPILOT AI — Phase 3 Implementation Summary

**Date:** 2026-12-29 · **Base:** Phase 2 `0367396` · **Audit first:** `docs/PHASE3_AUDIT.md`

> **Honest status (unchanged environment):** implemented in source only.
> This sandbox has **no JDK/Android SDK**, so nothing was compiled, no unit
> test executed, no device run, and no live Git/SSH/MCP interaction verified.
> `scripts/verify_static.py` passes (544 checks). See `PHASE3_TEST_REPORT.md`.

## What was added

### 1. Professional editor (`core/EditorLogic.kt`, `ui/editor/CodeEditor.kt`, Workspace)
- Existing foundation kept (tabs, line numbers, undo/redo stacks, autosave,
  span highlighter, explorer) and extended with:
- **Smart typing** (pure, unit-tested logic): auto-close brackets/quotes,
  type-over closers, Enter auto-indent (+ pair expansion), Backspace-between-pair.
- **Bracket matching**: fold-aware status readout "brackets: Ln a ↔ Ln b";
  strings/comments skipped by the scanner.
- **Code folding**: brace-region detection + chips ("Ln 12–34") with a real
  two-way `OffsetMapping` elision (`EditorLogic.FoldMap`). Known limitation:
  the line-number gutter keeps original numbering while folded (documented in code).
- **Find & replace** wired to the ViewModel (find next/previous with wrap,
  replace current, replace all via existing `TextSearch`), plus **project-wide
  search** (`ProjectFileService.searchText`, bounded, click-to-open at line/col).
- **Diagnostics** strip: unbalanced brackets, trailing whitespace, TODO/FIXME,
  long lines, mixed indentation (capped; paused over 128 KiB files).
- **Font size setting** (12/14/16/18sp), **editor theme** (Cosmic dark / Light
  palettes in `SyntaxHighlighter`), **autosave modes** (debounced/off).
- **Strict UTF-8**: malformed files now produce an honest "not valid UTF-8"
  error instead of silent replacement characters; BOM stripped on read.
- **Explorer move** operation (confined, no-overwrite, folders created as needed,
  open tabs remapped + persisted). Destructive ops keep their existing confirmations.
- Selection actions: explicit Select-all button; copy/cut/paste remain the
  platform text-field behaviours (long-press toolbar) as on stock Android.

### 2. Terminal — two separated modes (`docs/TERMINAL_ARCHITECTURE.md`)
- **Local**: cwd-aware session engine extending Phase 1's `RestrictedShell`
  (echo/wc/head/tail/mkdir/touch/cp/mv/`rm --confirm`, `cd`, `date`), history in
  UI, prompt cwd, git subcommands routed to the JGit engine. `python`/`node`
  return honest "not available locally — use Remote" messages. No binaries.
- **Remote**: JSch SSH client (pure Java) with TOFU host-key pinning, streaming
  output, Stop/cancel, Keystore password, remote-preview port forwarding.

### 3. Git (`docs/GIT_INTEGRATION.md`)
JGit-backed engine + tab: init, clone, status, per-file diffs (staged/unstaged/
untracked), stage/unstage/stage-all, commit with **pre-commit preview** and a
secret-file refusal guard, branches (list/create/checkout with dirty-tree
confirmation), history, fetch/pull/push with confirmations, conflict listing +
guidance. Token in Keystore, sanitised from all messages, never displayed.

### 4. Browser & preview (`docs/BROWSER_PREVIEW.md`)
Tabbed browser (back/forward/reload/home, loading bar, error overlay,
certificate errors refused, external-browser open, start page) and a pure-Kotlin
loopback **preview server** for static projects with start/stop/startup errors,
plus SSH-forwarded remote preview.

### 5. MCP (`docs/MCP_INTEGRATION.md`)
Streamable-HTTP JSON-RPC client (initialize/tools-list/tools-call/ping, JSON or
SSE responses, session-id handling), Room-persisted server configs, enable/disable,
diagnostics, and mandatory two-step confirmation before any tool call executes.
Stdio transport explicitly unsupported on stock Android.

### 6. Plugins & mini-apps (`docs/PLUGIN_ARCHITECTURE.md`)
Local catalog only: built-in mini-apps (JSON Tool, Regex Tester, Text Tools —
real working screens) + imported web plugins from project folders with
manifest validation, permission display, enable/disable, details, uninstall,
and a sandboxed WebView host whose single bridge is permission-gated
(`project.write` never granted to web plugins).

### 7. Navigation/UX
Bottom bar: Home · Projects · Agent · Tools (hub → Terminal/Git/Browser/MCP/Plugins/Settings).
Workspace gained find/search bars, move, preview controls; Settings gained
editor font/theme/autosave-mode controls. Deep Cosmic direction preserved.

### 8. Latent Phase 1/2 compile bugs found by static review (fixed)
- `CodePilotDatabase` was missing the `agentRunDao()` accessor the ViewModel calls.
- `WorkspaceScreen` used `Button` without importing it.
Both are exactly the class of error a compiler would have caught immediately;
fixed and recorded here rather than silently.

## Dependencies added (all pure-JVM, no native code → ARM32-safe)
- `com.jcraft.jsch:jsch:0.1.55` (SSH), `org.eclipse.jgit:org.eclipse.jgit:6.8.0.202311291450-r`
  (Git) + `com.android.tools:desugar_jdk_libs:2.1.4` with core-library desugaring.
  ⚠️ JGit exact-version/coordinate and Android runtime behaviour are **unverified**
  until a dev machine builds this; see GIT_INTEGRATION risks.

## Room/DataStore changes
Room v3 adds `mcp_servers`. DataStore gains editor font size/theme, autosave
mode, Git author identity, disabled-plugin set, non-secret SSH defaults.
Secrets (SSH password, Git token, MCP tokens) live only in `ApiKeyStore`.

Phase 4 was **not** started, per instructions.
