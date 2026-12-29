# Performance Report (Phase 4)

**Measurements: none claimed.** This sandbox has no JDK, emulator, or device,
so no benchmark numbers exist and none are invented here. What follows is
(1) the budgets the code already enforces, (2) optimizations made this phase,
(3) remaining known bottlenecks, (4) how to measure properly on a dev machine.

## Budgets already enforced in code (Phases 1–3)
- Editor files capped at 1 MiB (`PathSafety.MAX_EDITABLE_FILE_BYTES`); agent tool
  outputs capped (8 000 chars, older pruned to 3 000); LCS diff falls back
  beyond 4M cells; shell grep/find bounded (200/500 hits); ZIP export streams.
- Agent: bounded rounds/timeouts; per-turn provider timeout default 120 s.
- Timeline capped (60), tool activity capped (30), terminal transcript capped (600 lines).

## Optimizations made in Phase 4
- **Chat history pagination**: session now loads the latest 200 messages via a
  windowed Room query (`observeRecentForSession`); "Load older messages" grows
  the window by 200. Long-lived chats no longer load/decode unbounded history.
- **ApiKeyStore caching**: decrypted map cached in memory (was: file read +
  decrypt on every `get()`, called in loops during init).
- **Syntax highlighter cap**: plain rendering beyond 256 KiB (regex spans over
  huge text each keystroke were the editor's main avoidable CPU cost).
- **Diagnostics threshold** lowered 128 KiB → 64 KiB for live recompute.
- **Browser WebView LRU cap (3)**: each WebView is a Chromium renderer process;
  excess tabs' renderers are destroyed and recreated on revisit.
- **Release size**: R8 minification + resource shrinking enabled for release
  (debug untouched). Expected APK reduction is real but unmeasured here.

## Startup path (static analysis)
`Application.onCreate` builds the manual DI container; Room's builder is lazy
(database opens on first DAO call from ViewModel collectors, off the critical
render path as `Dispatchers.IO`/viewModelScope launches); no network at startup;
no WorkManager/periodic work exists anywhere. First frame shows the existing
loading state while projects reconcile. Remaining startup cost on device:
Compose first composition + Room open + project disk scan (`listProjectsOnDisk`
walks the projects root — fine for dozens of projects, watch at hundreds).

## Known remaining bottlenecks (honest list)
- Editor `BasicTextField` + visual transformation recomputes spans per keystroke
  (capped at 256 KiB rendering; text ops still O(file size) for undo snapshots —
  undo stacks store full-text snapshots, capped at 100 per tab: at 1 MiB/file
  that is up to ~100 MB worst-case across many tabs. Mitigation if profiling
  demands: delta-based undo. Not changed this phase — risk/benefit.)
- File tree is fully materialised and rendered via flatten+LazyColumn
  (virtualised rows; tree build is O(files) at open/refresh).
- JGit operations are synchronous-blocking on IO dispatcher (correct) but a
  large repo on slow flash will feel slow; no progress streaming for clone/pull.
- WebView (browser/plugin/preview) instances are the dominant memory consumers;
  plugin host keeps one renderer while open (destroyed on exit ✓).

## How to measure (dev machine / device)
```bash
./gradlew :app:assembleRelease   # compare APK size vs debug; check lib/ STABILITY
adb shell am start -W -n com.codepilot.ai/.MainActivity     # cold-start time
adb shell dumpsys meminfo com.codepilot.ai | grep -E "TOTAL|WebView"  # after browser+editor use
adb shell cmd appops get com.codepilot.ai  # battery/network sanity
# Android Studio Profiler: CPU (editor typing on a 500 KB file), Memory
# (open 5 browser tabs — renderer count should stay ≤3 + preview).
```
Report actual numbers back into this file when measured; do not backfill guesses.
