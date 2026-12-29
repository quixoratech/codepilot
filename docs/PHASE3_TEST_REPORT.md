# PHASE 3 TEST REPORT — what was tested, what was not, and why

## Environment (rechecked this phase)
- Toolchain: **none** — `java`, `gradle`, `kotlinc` absent; `ANDROID_HOME` unset;
  dependency hosts unreachable. Identical constraint to Phases 1–2.
- Therefore: **no compilation, no unit-test execution, no APK, no device run,
  no live SSH/Git/MCP/browser interaction.** Every "test" below was *written*;
  none has *run*. This report never upgrades written → passed.

## What WAS executed (evidence in this session)
1. `python3 scripts/verify_static.py` before Phase 3 edits (baseline):
   **exit 0, 381 PASS / 0 FAIL** on the untouched Phase 2 tree.
2. Same script after all Phase 3 edits: **exit 0, 544 PASS / 0 FAIL**,
   including new Phase 3 checks: all 13 new files present; JSch+JGit deps in
   catalog and app module; desugaring enabled; no `Runtime.exec`/`ProcessBuilder`
   in terminal/git/mcp/plugin/preview code; no fake-success wording in those
   packages; TOFU pinning present; Git secret-commit guard + token sanitiser
   present; MCP stdio-honesty note present; preview binds 127.0.0.1 only;
   Room v3 + MCP entity; `agentRunDao()` accessor present.
3. Static cross-reference audits (grep-based) of every new ViewModel function ↔
   engine signature, every screen ↔ ViewModel call, icon usage vs the
   material-icons-core allow-list, and a scan that found (and we fixed) two
   latent compile errors from earlier phases: missing `agentRunDao()` accessor
   and missing `Button` import in WorkspaceScreen.
4. Secret scan remains green (part of verify_static; no credentials in tree).
5. `find` for `*.apk/*.aab`: **none exist** — consistent with "not built".

## Tests WRITTEN (41 pre-existing + 34 new = 75; NONE executed here)
New this phase:
- `EditorLogicTest` (15): auto-close brackets/quotes, type-over, paste passthrough,
  newline indent, pair expansion, backspace-pair, bracket matching ± nesting,
  string-skipping, unbalanced detection, folds + FoldMap round-trip, diagnostics,
  language detection.
- `RestrictedShellPhase3Test` (7): session cd/touch, echo/wc/head/tail,
  cp/mv + overwrite guards, `rm` confirm-gate, recursive-rm gate, python/node
  honest-unavailable messages, cwd escape confinement.
- `PreviewServerTest` (3): serves index + siblings over real HTTP on loopback,
  404 + traversal-forbidden, missing-index startup error. (JVM socket test.)
- `McpProtocolTest` (6): tools/list parsing, text/resource/structured content
  extraction, SSE-body payload extraction, plain-JSON passthrough.
- `PluginManifestTest` (5): manifest parsing, valid scan, unknown-permission/
  API/missing-entry reporting, bridge permission policy (incl. project.write
  never honoured), import + uninstall round-trip.
- `GitEngineTest` (4): init→status→stage→commit→log→clean; modify→diff content;
  branch create/checkout; **commit refuses `.env`**; secret-name detection unit checks.
  (JGit runs on desktop JVM, so these are the right shape for `testDebugUnitTest`.)

Pre-existing (unchanged, still unrun): Phase 1 core tests (15) + Phase 2
agent/provider tests (26) incl. orchestrator-with-fake-provider.

## NOT tested (explicitly — needs a dev machine / device / servers)
- Kotlin/Android compilation of the entire Phase 3 tree (imports, JGit/JSch API
  surface, Compose APIs). First build will likely need a small fix pass.
- JGit version coordinate resolvable from Maven; JGit behaviour on Android
  (desugaring sufficiency, minSdk 24); GitHub HTTPS clone/push with a real token.
- JSch against a real SSH server (auth methods beyond password, host-key TOFU
  flow, exec streaming/cancel, port forwarding).
- MCP client against a real MCP Streamable-HTTP server (initialize/tools/call).
- Preview server + WebView rendering on a device; browser tabs/error paths.
- Editor behaviours on a touchscreen (known limitation: gutter numbering while folded).
- Process recreation, low-memory behaviour, ARM32 device launch.
- Room v2→v3 migration on an install that has Phase 2 data (destructive fallback
  is still configured pre-release).

## How to run everything on a dev machine
```bash
java -version                       # JDK 17+
gradle wrapper --gradle-version 8.9 # wrapper JAR still not committed
./gradlew :app:testDebugUnitTest    # expect 75 tests; fix compile errors first if any
./gradlew :app:assembleDebug        # then verify armeabi-v7a APK contents
python3 scripts/verify_static.py    # 544 structural checks (no JDK needed)
# Manual device checks: editor find/fold/diagnostics, terminal local+SSH,
# git init→commit→push to a throwaway repo, browser tabs, MCP against a local server.
```
