# CODEPILOT AI — Phase 4 Final Audit (pre-change inventory)

**Date:** 2026-12-29 · **Base:** Phase 3 tip `69af105` (restored from
`origin/arena/b04a15b8-codepilot` after another sandbox HEAD reset; tree verified
identical, `git status` clean).
**Toolchain recheck:** still **no JDK/Gradle/Android SDK anywhere** in this
sandbox (`find / -name java` empty, `ANDROID_HOME` unset, no `~/Android`).
Baseline re-run on the untouched tree: **544 PASS / 0 FAIL**.

## Implemented (source-complete; Phases 1–3)
Local IDE (projects/files/Compose editor with smart typing, folding, find/replace,
project search, diagnostics, themes), Room+DataStore persistence, ZIP export,
bounded agent orchestrator + 4 provider adapters + approval/diff/rollback tools,
two-mode terminal (restricted local + JSch SSH), JGit Git tab, tabbed browser +
loopback preview server (+SSH forwarding), MCP Streamable-HTTP client with call
confirmations, plugin catalog (built-in mini-apps + sandboxed web plugins),
Keystore-encrypted secrets (provider keys, Git token, MCP tokens, SSH password).

## Incomplete (known, documented in earlier reports)
- Nothing has ever been **compiled or run** (no JDK here in any phase).
- MCP tools are user-driven only (not exposed to the agent orchestrator).
- SSH: password auth only (no key-pair). No SCP/SFTP file transfer.
- Git: HTTPS remotes only; no stash/rebase/tags/blame/submodules/LFS.
- Editor folding: gutter keeps original line numbers while folded.
- Room migrations use `fallbackToDestructiveMigration()` (pre-release).
- Gradle wrapper JAR not committed (needs one local Gradle run).

## Broken / latent bugs found THIS audit
1. **Manifest `allowBackup="true"`** — project files (which may contain the
   user's own secrets) would be included in Auto Backup. → set `false`.
2. **No `networkSecurityConfig`** — LAN plain-HTTP endpoints that
   `ProviderUrls.requireSecure` deliberately allows in code (loopback/RFC1918/
   .local MCP/OpenCode servers) are blocked by the platform cleartext policy
   (`usesCleartextTraffic=false`). Loopback is platform-exempt; LAN is not.
   → add explicit config (loopback cleartext allowed, everything else HTTPS).
3. **Plugin WebView navigation unrestricted** — an imported plugin page could
   navigate/fetch arbitrary `file://` or `https://` URLs, defeating the
   confined-`readProjectFile` design (e.g. loading a remote script that then
   exfiltrates via the bridge). → lock navigation/interception to the
   plugin's own folder.
4. **Release build is debug-shaped**: `versionName 0.1.0`, minify disabled, no
   signing config, no artifact naming, no splash screen. → release-prep pass.
5. **Chat history loads unbounded** (`observeForSession` returns every message;
   long chats grow memory/startup cost). → windowed query (latest 200 + "load older").
6. **`ApiKeyStore` re-reads + decrypts its file on every `get()`** (called in
   loops in init collectors). → in-memory cached map, invalidated on write.
7. **Syntax highlighter runs over arbitrarily large text** on every keystroke
   (editor caps files at 1 MiB, but 1 MiB of regex spans/char is wasteful).
   → plain-text rendering beyond 256 KiB.
8. **Browser keeps a WebView per tab forever**; many tabs = many Chromium
   renderers on a 3 GB device. → LRU cap of 3 live WebViews.
9. **Diagnostics recompute on every keystroke up to 128 KiB.** → lower live
   threshold (64 KiB); full diagnose still runs on tab select.
10. **Agent completion message doesn't list changed files** (only in fallback
    summary path of the orchestrator). → VM appends a Files-changed line to the
    persisted assistant message. Also refresh Git status after agent edits.

## ARM32 notes
- Dependencies: OkHttp, kotlinx-serialization, Room, Compose (all
  bytecode-only for our usage); JSch + JGit pure Java; desugar runtime is a
  JAR. **No `.so` files are authored by this project**; the only possible
  bundled natives come from libraries (Okio ships platform natives in some
  artifacts) — ABI filters (`armeabi-v7a` primary + `arm64-v8a`) ensure only
  matching ABIs are packaged. Full evidence + caveats:
  `docs/ARM32_RELEASE_VERIFICATION.md`.
- `largeHeap=true` is set — justified for editor+WebView on this device class,
  at some LMK-pressure cost; documented tradeoff, kept.

## Security posture summary (details in SECURITY_AUDIT.md)
Strong: Keystore AES-GCM secrets (atomic write, memory-only degradation),
path-confined file tools with backups, approval gates, secret-commit guard,
token sanitisation, TOFU SSH pinning, MCP call confirmations, no exported
components besides the launcher activity, zero deep links, minimal permissions
(INTERNET + ACCESS_NETWORK_STATE). Fix list = items 1–3 above.

## Performance bottlenecks (details in PERFORMANCE_REPORT.md)
Items 5–9 above, plus: file tree is fully materialised (bounded, acceptable);
preview/terminal already capped; browser WebViews are the main memory risk
besides the editor's 1 MiB text cap. No background polling exists anywhere
(no WorkManager/periodic jobs); OkHttp retry is single-shot with timeouts.

## Build problems
Environment-only (no JDK/SDK/network to dependency hosts). Source-level:
none found this audit beyond items above; the two Phase 1/2 latent compile
errors were fixed in Phase 3. R8/shrink enablement this phase is guarded by
extensive keep rules and flagged "smoke-test required".
