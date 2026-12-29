# Security Audit (Phase 4)

Scope: WebViews/bridges, crypto/secret storage, network, SSH, Git, MCP, plugins,
file operations, manifest/components, imported content. Method: source review of
the full tree this phase + targeted greps; fixes applied where noted. **No
runtime/pen-test evidence exists (no device/build in sandbox) — findings marked
"verify at runtime" need the first device pass.**

## Findings & remediation status

### FIXED this phase
- **[Medium] Backup included secrets-bearing data** — manifest had
  `allowBackup="true"`; user project files (often containing their own
  credentials) would enter Auto Backup. → `allowBackup="false"`.
- **[Medium] Cleartext policy mismatch** — `ProviderUrls` allows HTTP only to
  loopback/RFC1918/.local by design, but with `usesCleartextTraffic="false"`
  and no config, the platform blocks LAN HTTP anyway (loopback exempt by
  platform default). → explicit `network_security_config.xml`: cleartext denied
  globally, allowed only for `127.0.0.1`/`localhost`. LAN services must use
  HTTPS or an SSH tunnel (documented in-app and in BROWSER_PREVIEW).
- **[Medium] Plugin WebView could navigate/fetch outside its sandbox** —
  `allowFileAccess=true` + unrestricted navigation let a plugin page load other
  `file://` paths or remote scripts that could then abuse the bridge.
  → `shouldOverrideUrlLoading` + `shouldInterceptRequest` now allow ONLY
  `file://` URLs inside the plugin's own folder (`isPluginHostUrlAllowed`).
- **[Low] Secret store re-read frequency** — perf, not security; also reduced
  decrypt-oracle surface. → in-memory cached map (ApiKeyStore).
- **[Low] Release hygiene** — `versionName 0.1.0`, no signing config, minify off.
  → 1.0.0, guarded release signing (keystore.properties/env, git-ignored),
  R8+shrink on for release, artifact naming, splash. (See BUILD_AND_INSTALL.)

### Verified sound (no change needed)
- **Secret storage**: ApiKeyStore = AES-256-GCM, AndroidKeystore-held key,
  random IV prepended, atomic tmp+rename persist, memory-only degradation
  (never plaintext-on-disk fallback), no logging anywhere (grep-verified
  `Log.` absent), never in Room/DataStore/UI (shows only saved/not-saved).
  Same store backs Git token, MCP tokens, SSH password.
- **WebViews**: Preview — JS on (user's own project), no bridges, file/content
  access off, universal-from-file off, safe browsing. Browser — no bridges,
  file access off, `MIXED_CONTENT_NEVER_ALLOW`, SSL errors **cancelled/refused**
  (no proceed-anyway path). Plugin host — single permission-gated bridge,
  every method re-checks manifest permissions; `project.write` never honoured;
  confined reads ≤256 KiB text-only.
- **SSH**: TOFU host-key pinning with change-rejection; password never logged;
  commands run only when typed after explicit Connect; Stop disconnects.
- **Git**: token sanitised from all exception messages; remote URLs masked in
  UI; commit-time secret-file refusal (`.env`, `*.key`, `*.pem`, …); nothing
  auto-commits; push/pull confirm dialogs; no force-push exists.
- **MCP**: bearer token header-only from Keystore; every tool call passes a
  two-step confirmation showing exact arguments; disabled servers inert.
- **Agent/file tools**: PathSafety confinement on every path (canonical checks),
  backups before writes, approvals (writes default-on, deletes always),
  terminal `rm` requires `--confirm`, explorer delete confirmation default-on.
- **Manifest/components**: only INTERNET + ACCESS_NETWORK_STATE; launcher
  activity is the sole exported component (required); FileProvider
  `exported=false` with `grantUriPermissions`; **no deep links, no other
  intent filters**; no `android:debuggable`; `largeHeap` noted as perf tradeoff.
- **Imported/untrusted content**: nothing auto-executes — project open never
  runs scripts; preview is static-file serving; plugin import is an explicit
  user act with manifest validation and permission display; ZIP is export-only.
- **Network**: HTTPS enforced in code (`ProviderUrls.requireSecure`) with the
  loopback/LAN exception confined to user-typed endpoints; 8 MB stream caps.

## Unresolved risks (documented, accepted for 1.0-source-release)
1. **Uncompiled/unrun code** remains the dominant risk overall: JGit/JSch API
   behaviour, R8 keep-rule sufficiency, and Compose runtime behaviour all need
   the first device pass. A mis-kept R8 rule could break serialization/room —
   smoke-test checklist in BUILD_AND_INSTALL.md.
2. **JSch**: the original `com.jcraft.jsch:jsch:0.1.55` was relocated on Maven
   Central (no longer resolves — CI-proven) and superseded by the maintained
   fork `com.github.mwiede:jsch:0.2.26` (same packages/API, modern algorithm
   defaults). Password-only auth in v1.
3. **Plugin trust model**: imported web plugins are sandboxed as above, but
   their JavaScript still runs with declared permissions (clipboard/project
   reads when granted). Permission review at enable-time is the control.
4. **LAN HTTP services** (MCP/OpenCode on a PC) need HTTPS/tunnel due to the
   cleartext config — by design; error messages say to use HTTPS.
5. **Room destructive migration** still configured (pre-release): an upgrade
   would wipe local metadata (not files/secrets). Replace before public 1.x updates.
6. `allowBackup=false` means uninstall/reinstall loses app data (projects are
   files in app-private storage too) — export ZIP first. Documented in README.
