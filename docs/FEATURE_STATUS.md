# Feature Status (Phase 4 — honest matrix)

Legend: **Implemented** = source complete, static checks pass. **Unverified** =
nothing has been compiled/run on a device yet (sandbox has no JDK/SDK), so
runtime behaviour is unproven for everything below the line unless noted.

| Area | Feature | Status |
|---|---|---|
| Workspace | Projects (create/open/rename/share-ZIP/delete), file explorer (create/rename/move/delete), editor tabs w/ autosave modes, find/replace, project-wide search, strict-UTF-8 open, 4 themes + font size | Implemented, unverified at runtime |
| Editor pro | Smart typing/pairs, bracket match, folding (FoldMap elision), live diagnostics, goto-line, themes, perf caps | Implemented, unverified |
| Chat | Sessions, streaming, stop, regenerate, windowed history + load-older (P4) | Implemented, unverified |
| Agent | Bounded loop, 4 provider adapters, SSE, approval-gated tools w/ diff+rollback, changed-files report (P4), Git refresh after edits (P4), interrupted-run recovery | Implemented, live-provider behaviour unverified |
| Keys/secrets | AndroidKeystore AES-GCM store, cached reads (P4), degrade-to-memory | Implemented, unverified |
| Terminal local | Restricted Kotlin shell, cwd sessions, honest python/node absence | Implemented + unit tests written (not run) |
| Terminal remote | SSH exec streaming, TOFU pins, cancel, port forwarding | Implemented, unverified vs real server |
| Git | JGit status/diff/log/init/add/commit(pull/push/clone), secret guards, token masking | Implemented, unverified on device |
| Browser | Tabs, WebView cap 3 (P4), SSL-refusal, preview-server + SSH-forward tabs | Implemented, unverified |
| Preview | Loopback static server, index.html requirement | Implemented + tests written (not run) |
| MCP | Streamable HTTP client, session header, SSE/JSON, two-step call confirmation, ping | Implemented, unverified vs real server |
| Plugins | Catalog, import/uninstall, manifest validation, sandboxed host (nav-locked P4), permission-gated bridge, 3 built-ins | Implemented, unverified |
| Mini-apps | JSON formatter, Regex tester, Text tools (built-in, offline) | Implemented |
| Settings | Profile CRUD + test, approval toggles, max steps, autosave mode, font, theme | Implemented |
| Release | v1.0.0, signing config (props/env), R8+shrink, artifact names, splash, backup off, network config | Config done; **APK not built** (no JDK/SDK in sandbox) |
| Tests | 80 JUnit tests / 13 files; static verifier 564 checks pass | Written, **not run** |

No feature is claimed working end-to-end until the first successful build +
device run (commands in BUILD_AND_INSTALL.md / TEST_REPORT.md).
