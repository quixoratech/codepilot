# Test Report (Phase 4)

## What was actually executed
- **GitHub Actions (`.github/workflows/android-build.yml`)**: full compile,
  **80/80 unit tests pass**, debug + release APKs build and are aapt2/apksigner
  verified — latest green run 52548421885
  (https://github.com/quixoratech/codepilot/actions/runs/52548421885).
  See `docs/GITHUB_ACTIONS_BUILD.md` for the fix history this took.
- `python3 scripts/verify_static.py` — **567 checks, all PASS** (structural
  source verification; complement to, not substitute for, compilation).
- Still NOT done anywhere: emulator/device execution, live provider/SSH/Git/MCP
  interaction. On-device behaviour remains unverified.

## Unit tests written but NOT RUN (80 tests / 13 files, JUnit 4)
Phase 1 (15): core utilities/store logic. Phase 2 (26): UnifiedDiff(5),
FileToolEngine(9), ProviderParsing(7), Orchestrator(5). Phase 3 (40):
EditorLogic(15), RestrictedShellPhase3(7), PreviewServer(3), McpProtocol(6),
PluginManifest(5), GitEngine(4).
Run with: `./gradlew testDebugUnitTest` on a JDK 17 + SDK machine — **now
actually executed in CI: 80/80 pass** (run 52548421885).

## Manual/acceptance testing still REQUIRED (first build)
Use the 9-step smoke checklist in BUILD_AND_INSTALL.md. Expected compile-fix
hotspots from static review (ranked): (1) JGit 6.8 coordinate/API on Android,
(2) JSch API surface in SshRemoteEngine, (3) Compose API mismatches in screens,
(4) R8 keep-rule gaps in release, (5) Room KSP generation for the v3 schema.

## Regression posture
Phases 1–3 code paths were extended, not replaced; the static verifier's
per-phase sections (Phase 1/2/3/4 checks) all pass, guarding the previously
verified contracts (approval gates, sandboxing, secret handling, no fakes).
Known pre-existing minor issues carried forward (documented in PHASE3 docs):
MCP `createdAt` reset on connect-error upsert; unused `ensureBrowserTab`;
async-tab polling in `openSearchHit`. None block 1.0 source release; all are
device-pass fixes.

## Acceptance mapping (criteria from the Phase 4 brief)
- Builds: **yes** — debug + release assemble via GitHub Actions (and locally with JDK 17 + SDK 35); release signed only when secrets are configured.
- ARM32 ABI verified: **yes at binary level** (aapt2 native-code + packaged armeabi-v7a .so slices; see ARM32_RELEASE_VERIFICATION.md). Device launch still pending.
- App launches/core features work: **unproven** until first device run.
- Critical crashes fixed: static-review bugs fixed this phase (8 hardening items); runtime crashes unknown until run.
- Security addressed/documented: yes (SECURITY_AUDIT.md, 3 mediums fixed).
- Phases 1–3 intact: yes, extended in place; verifier green.
- No fake integrations; no essential paid dependency; offline-capable core;
  limitations documented: yes (KNOWN_LIMITATIONS.md).

**Verdict: builds green in CI (tests 80/80, debug+release APKs verified), still
NOT production-ready.** The gate for any stronger claim is the on-device smoke
pass in BUILD_AND_INSTALL.md (launch, editor, agent with a real provider key,
SSH/Git/MCP against real servers).
