# Terminal Architecture (Phase 3)

Two strictly separated modes. The UI makes the active mode unmissable, and
nothing executes in either mode until the user types a command and submits it.

## A. Local mode — genuinely runs on stock ARM32 Android

`core/RestrictedShell` (Phase 1) extended in Phase 3 with a cwd-aware session
API: `executeSession(root, cwdRelative, line) -> ShellResult(cwd, output, exitCode)`.
The old stateless `execute()` is preserved (agent/execution-provider compat).

Properties, unchanged in spirit and verified by tests:
- Fixed whitelist only; **shell metacharacters rejected** (`; & | > < $ \` \\` newline).
- Every path confined to the project root via `PathSafety` (canonical checks;
  `../` stays honest-error, never escapes). No project open → the app's scratch
  workspace is the root (labelled in the UI).
- Commands: `pwd cd ls cat echo grep find wc head tail mkdir touch cp mv rm date help`.
  File writes are confined, `cp`/`mv` refuse overwrites, `rm` requires an
  explicit `--confirm` (and `-r` for directories) — deletion inside the project
  is irreversible from here, and the UI text says so.
- `git …` is routed by the terminal layer to the JGit engine for a safe subset
  (status/add/commit -m/log/branch-list/diff/init/pull/push/fetch). This is the
  *same* engine as the Git tab — no `git` binary exists or is invoked.
- `python`, `node`, `npm`, compilers: return an explicit "not available locally
  (no interpreter is packaged on ARM32 Android) — use Remote (SSH)" message.
  **Never faked, never silently attempted.**

Honest capability statement: local mode is a project file-workbench, not a Linux
shell. There are no processes, pipes, redirects, environment, job control, or
third-party binaries. That restraint is what makes it safe and ARM32-viable.

## B. Remote mode — SSH to a server YOU control (JSch)

`domain/terminal/SshRemoteEngine.kt` — JSch 0.1.55 (pure Java, zero native code).

- **Config**: host/port/username/remote-working-dir (DataStore, non-secret) +
  password in `ApiKeyStore` under `ssh:<user>@<host>`. Save & connect is explicit.
- **Host keys**: TOFU repository (`TofuHostKeyRepository`, app-private
  `known_hosts` file). First connect pins the key (SHA-256 fingerprint shown in
  the UI); a *changed* key is rejected (no silent MITM acceptance); "Forget
  pinned key" is an explicit user action.
- **Execution**: one exec channel per submitted command; optional
  `cd '<remoteDir>' &&` prefix (shell-quoted); stdout+stderr streamed line-wise
  into the transcript; 120 s default timeout; **Stop** disconnects the channel;
  exit code reported when non-zero.
- **Auth limits (honest)**: password authentication only in v1. Key-pair auth is
  not implemented (documented Phase 4 candidate) — enable password auth on your
  server or use a jump setup you control. Old JSch ciphers may not suit servers
  that disabled legacy algorithms; the error surfaced is the server's, verbatim-ish.
- **Remote preview**: `setPortForwardingL(0, "127.0.0.1", remotePort)` forwards a
  loopback port into the SSH tunnel; the Browser opens `http://127.0.0.1:<local>/`.
  Start your dev server on the host first (this same terminal can do it).
- Nothing auto-connects, auto-runs, or transfers files. There is no SCP/SFTP in
  v1 (deliberate: less surface; document as future work).

## ARM32 statement

No ARM64 (or any) executables are packaged. Local mode is interpreted Kotlin;
remote mode is a pure-Java SSH client. The app remains fully functional with no
remote configured. Unverified until a device build runs — see PHASE3_TEST_REPORT.
