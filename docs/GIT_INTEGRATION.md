# Git Integration (Phase 3)

## Engine: JGit, and why

Stock ARM32 Android has no `git` binary and none can be assumed. Options were:
(a) package a binary — forbidden by the ARM32/no-assumed-Linux rules and
unbuildable here; (b) hand-roll the Git object/pack/transport formats — months
of work, unverifiable; (c) **JGit** — Eclipse's pure-Java Git implementation,
the standard genuine option. CodePilot uses (c): `domain/git/GitEngine.kt`
wraps JGit 6.8 (`org.eclipse.jgit:org.eclipse.jgit:6.8.0.202311291450-r`) with
core-library desugaring enabled in the app build.

⚠️ **Unverified risks** (no JDK in the build sandbox — first dev-machine build
must confirm): exact JGit version coordinate availability on Maven Central,
desugaring sufficiency for JGit's Java-8+ APIs on minSdk 24, and any Android
runtime quirks (ServiceLoader/NIO). If JGit misbehaves on-device, the engine
boundary means a replacement implementation can drop in behind the same API.

## Operations (all real JGit calls, confined to the open project)
- `init`, `clone` (HTTPS; folder must be new/empty), `status`
  (added/changed/modified/removed/missing/untracked/conflicting + branch + remote),
  per-file `diff` (staged vs HEAD, unstaged vs index; untracked shows capped content),
  `stage`/`unstage` (mixed reset per-path)/stage-all, `commit`, `log` (30),
  `branches` (local+remote), `createBranch`, `checkout`, `fetch`, `pull`, `push`.
- Repository discovery walks up from the project root to find `.git`
  (projects cloned into a subfolder work).

## Safety rules (enforced in code, not just UI)
- **Tokens**: HTTPS credential comes from `ApiKeyStore` (`git:credentials`) at
  call time as `UsernamePasswordCredentialsProvider("token", …)`. Tokens are
  sanitised out of every exception message (`sanitize()`), never shown in the
  UI after saving, and never logged. Remote URLs displayed in the UI are masked
  (`user:***@host`) in case a token was embedded in the clone URL.
- **Commit guard**: commits refuse secret-looking staged files
  (`.env*`, `*.key`, `*.pem`, `*.p12`, `*.keystore`, `id_rsa`, `id_ed25519`,
  `credentials(.json)`, `.npmrc`) with the offending list — the user unstages
  or gitignores them. Nothing auto-commits; the UI shows the exact staged set
  and requires a confirmation dialog with the message.
- **Confirmations**: push and pull have confirm dialogs; branch checkout with a
  dirty tree asks first. There is no force-push anywhere.
- **Conflicts**: `status.conflicting` is surfaced with resolution guidance
  (find markers → edit → stage → commit). Pull reports post-merge conflicts the
  same way. CodePilot never auto-resolves.
- Author identity defaults to "CodePilot AI <noreply@codepilot.local>" unless
  the user sets name/email in the Git tab (DataStore).

## Known limitations
- HTTPS only for clone/fetch/pull/push (SSH remotes unsupported in v1).
- No stash, rebase, cherry-pick, tags, blame, bisect, or submodule UI.
- LFS not supported. Large-repo performance on 3 GB ARM32 devices unmeasured.
- JGit behaviour unverified on-device (see risk note above).
