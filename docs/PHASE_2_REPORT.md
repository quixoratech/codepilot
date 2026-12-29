# CODEPILOT AI — Phase 2 Report: Autonomous Agent Core

**Date:** 2026-12-29 · **Branch:** `arena/b04a15b8-codepilot` (on top of Phase 1 `dea2957`)
**Status:** Implemented in source. **NOT compiled. NOT run on a device. NO live provider called.**
There is no APK/AAB artifact. Do not describe any Phase 2 feature below as tested.

---

## 1. What Phase 2 set out to do

Turn the Phase 1 agent *shell* into a real, bounded, approval-gated autonomous coding
engine, without breaking ARM32-first/offline constraints:

- unified streaming chat (text + thinking + tool calls) across provider dialects;
- a bounded orchestrator: understand → inspect → plan → execute tools → review diff →
  validate → report, with hard step/timeout bounds, cancellation and session recovery;
- secure, project-confined file tools with backups, diffs and rollback;
- provider adapters kept strictly separate from native CLI execution (no vendor binary
  is ever installed or run on-device; remote servers/bridges are HTTP-only);
- encrypted API-key storage; user approval before writes/deletes by default.

## 2. Upstream research (what changed the design)

Re-cloned `antigem/antigem` and `antigem/antigem_agent` for this phase:

- `antigem_agent` (Rust) validates the adapter-first route: OpenAI-compatible Chat
  Completions with SSE streaming + indexed tool-call fragments is the accepted first
  dialect; Responses / Messages / Gemini / Converse are separate dialects behind one
  interface; auth is bearer/header only — **no browser sign-in, no CLI-token borrowing,
  no subscription fallback**; replay mode must not contact providers or execute tools;
  catalog metadata alone is never compatibility evidence. CodePilot mirrors this:
  one `AIProvider` interface, one adapter per dialect, `testConnection()` performs a
  real HTTP probe and `ChatCompletionsAdapter`/`ResponsesAdapter` refuse to run against
  a blank endpoint for bridge kinds instead of silently targeting a local binary.
- `antigem` (Kotlin app) keeps per-agent backends split by kind (`data/agent/agy`,
  `claude`, `codex`, `dsh`, `local`, `opencode`, `queue`) and streams line-delimited
  command-set snapshots over HTTP with reconnect semantics. Its native Go/Termux
  bridges are arm64/x86_64-oriented (Phase 1 finding, unchanged), so CodePilot's
  equivalent integrations are HTTPS adapters to **user-run** servers
  (`opencode serve`, Antigravity-compatible bridges) — see `docs/ANTIGEM_RESEARCH.md`.

## 3. Architecture (additions on top of Phase 1)

```
domain/provider/
  ProviderInterfaces.kt   unified model: UnifiedMessage/ToolCallData/ToolSpec,
                          ChatTurnRequest, AiChunk (+Thinking, tool-call ids),
                          ConnectionResult, ProviderException(retryable, httpCode)
  ProviderHttp.kt         OkHttp streaming transport, 8 MB caps, URL policy
  SseParser.kt            batch parser + Incremental live parser
  JsonExt.kt              tolerant JSON helpers (ProviderJson lenient)
  OpenAiAdapters.kt       ChatCompletionsAdapter (SSE + non-stream fallback,
                          reasoning_content) · ResponsesAdapter (lifecycle events)
  AnthropicAdapter.kt     Messages API (tool_use blocks, grouped tool_results)
  OpenCodeAdapter.kt      HTTP to a user-run `opencode serve` (remote execution)
  ProviderFactory.kt      kind → adapter mapping + honest capability summaries
  Phase1Providers.kt      honest not-connected backend, restricted shell (unchanged)

domain/agent/
  AgentModels.kt          ApprovalPolicy, AgentRunStatus, AgentPlan pipeline,
                          ApprovalRequest, AgentEvent, OrchestratorConfig (bounds)
  AgentOrchestrator.kt    bounded loop, approvals, retry-once-before-output,
                          auto-validate after changes, context pruning
  ToolRegistry.kt         14 tools: JSON schemas, approval policies, dispatch
  FileToolEngine.kt       confined file tools; every mutation backed up with a
                          manifest; rollbackPatch restores in reverse order
  UnifiedDiff.kt          unified-diff format + verified all-or-nothing apply

data/security/ApiKeyStore.kt  AndroidKeystore AES-GCM keys (memory-only fallback)
data/db/                      Room v2: agent_runs table (+ destructive migration)
data/preferences/             agentApprovalRequired (default true), agentMaxSteps
                              (default 16, coerced 1..64)
ui/screens/AgentScreen.kt     status dot, plan pipeline, approval dialog w/ diff,
                              streaming draft, thinking, timeline, tool activity,
                              Stop/Resume
ui/screens/SettingsScreen.kt  API-key field (masked), save/clear, Test connection,
                              approval toggle, max-rounds selector
ui/viewmodel/                 orchestrator integration, approval deferreds,
                              interrupted-run recovery, tab reload after edits
```

### Key design decisions

- **Bounded by construction.** `OrchestratorConfig`: max tool rounds (default 16,
  hard cap 64), per-turn provider timeout (default 120 s), tool-output cap (8 000
  chars, older outputs pruned to 3 000). One retry, only before any user-visible
  output. Cancellation is cooperative and prompt (Stop cancels the job *and* any
  pending approval deferred).
- **Approvals.** Read-only tools run freely. `WRITE`-policy tools
  (create/edit/patch/rename/mkdir) pause for approval when the setting is on
  (default on); `ALWAYS`-policy tools (delete file/dir, rollback) always ask.
  The approval card shows tool, arguments summary and a write-free diff preview.
  Rejection feeds a "rejected by user, choose safer alternative" tool result back
  to the model. Nothing executes before the tap.
- **Backups before writes.** Every mutating tool copies affected files to
  `files/codepilot_backups/<patchId>/files/...` and writes `manifest.json` *before*
  modifying the workspace. `rollback_patch` replays the manifest in reverse.
  A failing multi-op patch triggers best-effort rollback of already-recorded ops.
- **Diff verification.** `UnifiedDiff.applyPatchToContents` checks every context and
  removed line against current contents and computes the full result before any
  write; multi-file patches are all-or-nothing at compute time.
- **API access ≠ CLI agents (honest labelling).** `ProviderFactory.capabilitySummary`
  states plainly which kinds are API dialects (OpenAI-compatible, DeepSeek, Claude,
  Codex-compatible Responses), which require the user's own server
  (OpenCode `opencode serve`, Antigravity-compatible bridge), and that no vendor CLI
  runs on-device. Adapters refuse blank endpoints rather than guessing a local binary.
- **URL policy.** HTTPS everywhere; plain HTTP only for loopback / RFC1918 / `.local`
  hosts the user configured (e.g. a LAN `opencode serve`). Public `http://` is
  rejected in code. Note the manifest still declares `usesCleartextTraffic=false`,
  which Android enforces separately — LAN HTTP from the app may therefore still be
  blocked by the platform on some builds; HTTPS/tailscale-style endpoints are the
  safe default. This tension is documented, not hidden.
- **Keys.** AES-GCM under an AndroidKeystore key in app-private storage; plaintext
  only in memory; never in Room/DataStore/logs/UI output; the UI shows only
  "saved/not saved". Keystore failure degrades to memory-only storage with an
  honest status message, never to plaintext on disk.
- **Recovery.** Runs persist to Room (`agent_runs`). A run still marked RUNNING at
  launch was killed mid-flight: it is flipped to INTERRUPTED with a system chat
  note (no auto-rollback, no fabricated resume). Editor tabs open on agent-edited
  files reload when clean, and warn when dirty, so autosave cannot clobber agent
  changes silently.

## 4. Build result — NOT BUILT (unchanged environment limit)

This sandbox still has **no `java`, `gradle`, or `kotlinc`**, `ANDROID_HOME` is unset,
and outbound access to Google/Maven/Gradle hosts fails (HTTP 000 / TLS errors), so:

- ❌ No compilation (Kotlin/Android) has ever run on this tree.
- ❌ No APK/AAB exists.
- ❌ No JUnit test has executed (41 tests written: 15 Phase 1 + 26 Phase 2).
- ❌ No live provider endpoint has been contacted; `testConnection()` semantics are
  implemented but unverified against a real server.
- ❌ UI behaviour, Room migration v1→v2, Keystore encryption, and ARM32 launch are
  all unverified on device.

The Phase 2 code was instead reviewed statically: every `AIProvider` implementation
(ChatCompletions, Responses, Anthropic, OpenCode, test fakes) implements
`chat`/`streamTurn`/`testConnection`; ViewModel↔orchestrator↔registry↔engine↔adapter
signatures were cross-checked by grep; the ViewModel event `when` is exhaustive;
Stop releases a pending approval via deferred cancellation.

### To build and test on a dev machine

```bash
java -version            # JDK 17+
gradle wrapper --gradle-version 8.9   # wrapper JAR is not committed (no JDK here)
./gradlew :app:testDebugUnitTest      # 41 unit tests (incl. orchestrator fakes)
./gradlew :app:assembleDebug          # APK; check armeabi-v7a with apkanalyzer/aapt
# then: install on an ARM32 device/emulator, configure a provider in Settings,
# use "Test connection" before running any task.
```

## 5. Verification performed (evidence)

- `python3 scripts/verify_static.py` → **PASS, 381 checks, 0 failures**
  (Phase 1 structural checks + Phase 2 checks: orchestrator bound + approval gate
  present, no `Runtime.exec`/`ProcessBuilder` in agent/provider code, Keystore
  AES-GCM present and never logging keys, rollback manifests present, no fake-success
  wording in provider/agent code).
- Secret scan (Phase 1 script checks) remains green; no credentials in the tree.
- Static cross-reference audit described in §4.

**These checks verify structure and honesty invariants only. They are not a
substitute for compilation.**

## 6. New tests written (NOT RUN)

- `UnifiedDiffTest` (5): format, round-trip format→apply, multi-file apply +
  `patchPaths`, creation patch, context-mismatch rejection.
- `FileToolEngineTest` (9): create/edit/delete/rename + rollback, ambiguous edit
  rejection, patch apply + two-file rollback, path-traversal rejection, diff
  generation writes nothing, brace validation, search/inspect.
- `ProviderParsingTest` (7): SSE batch + incremental parsing, URL normalisation,
  public-HTTP rejection vs LAN allowance, OpenAI tool-pairing serialisation,
  Anthropic tool_result grouping, Responses function-call output.
- `OrchestratorTest` (5): approval-gated create round-trips with a scripted fake
  provider and emits a diff event; rejection writes nothing; looping provider stops
  at max rounds with `Failed`; provider error fails the run; cancellation is prompt.

## 7. Known limitations / risks (honest list)

1. **Uncompiled code.** Expect a first-build fix pass (imports, minor type friction)
   on a real toolchain; the static audit minimises but cannot eliminate this.
2. **Cleartext tension** (§3): manifest disables cleartext while `requireSecure`
   permits LAN HTTP in code; Android may still block LAN HTTP. Prefer HTTPS endpoints.
3. **OpenCode adapter** speaks to `opencode serve` HTTP (`/session`, message post,
   `/global/health` probe) with honest `supportsStreaming=false` /
   `supportsToolCalling=false`; server-side execution is the server's, unverified
   against a live `opencode serve` here.
4. **Antigravity-compatible** kind maps to the Chat Completions bridge adapter —
   API access only, not the proprietary Antigravity CLI agent.
5. **Validation is shallow** (brace/paren/bracket balance + size caps), not a build
   system; there is no on-device compiler, by design (ARM32, no Linux assumption).
6. **Room v2 migration** uses `fallbackToDestructiveMigration()` — acceptable pre-1.0,
   but a real migration should replace it before any public release.
7. Gradle wrapper JAR still absent (needs one local Gradle run to generate).

## 8. Explicitly NOT in Phase 2 (unchanged scope)

Git operations/GitHub push, remote terminal/Linux execution, MCP/plugins, mini-apps,
Connect-to-PC, multi-agent swarms, voice. These remain Phase 3+ candidates.
No `Runtime.exec`/`ProcessBuilder`/bundled binaries were introduced; the restricted
shell from Phase 1 is untouched by the agent (the orchestrator has no shell tool).

## 9. Phase 2 acceptance checklist

| Requirement | State |
|---|---|
| Agent orchestrator (bounded, cancellable, recoverable) | Implemented, uncompiled |
| Unified streaming chat + stop/resume | Implemented, uncompiled |
| Provider adapters separated from native CLIs | Implemented, uncompiled |
| File tools confined, backed-up, diffs, rollback | Implemented, unit tests written (not run) |
| Approval flows with diff preview | Implemented, uncompiled |
| Encrypted API-key storage | Implemented, uncompiled |
| Honest testing claims | This report; `verify_static.py` 381 PASS |
| APK built / device verified | **No — no toolchain/device available** |
