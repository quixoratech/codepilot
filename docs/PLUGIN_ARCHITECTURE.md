# Plugin & Mini-App Architecture (Phase 3)

## Model
Two plugin kinds share one catalog model (`ui/screens/PluginsScreen.kt`):

1. **Built-in mini-apps** — core Kotlin/Compose screens shipped with the app:
   JSON Tool (format/minify/validate), Regex Tester (live match highlighting +
   ranges), Text Tools (counts, case, slugify, line ops). Same trust as the
   rest of CodePilot (they *are* CodePilot code). Cannot be uninstalled;
   can be disabled. Nothing fake: every button performs its stated transform.
2. **Imported web plugins** — folders (typically inside a user project) with:
   ```
   manifest.json   {id, name, version, description, apiVersion, entry, permissions[]}
   index.html      (entry, default "index.html") + any sibling assets
   ```
   Import copies the folder into app-private `files/plugins/<id>/`
   (`PluginManager.importFrom`, size-capped copies, ignored dirs skipped).
   Uninstall deletes only that managed folder (path-checked).

There is **no remote catalog/marketplace** and no code is fetched from the
network: the catalog is built-ins + what the user imported locally. UI copy
says so plainly, with the trust warning that imported code is only as
trustworthy as its source.

## Compatibility & validation (`PluginManager`)
At scan/import: manifest must parse; `apiVersion` must be ≤ supported (1);
unknown permissions are listed as problems; entry path must stay inside the
plugin folder (via `PathSafety`) and exist. Problems are shown on the plugin
card ("Problems: …") and disable Launch — broken plugins are visible, never
silently launched or hidden.

## Permissions & isolation
Declared permissions: `notify`, `clipboard.read`, `clipboard.write`,
`project.read`. (`project.write` is deliberately NOT granted to web plugins
in v1 — declared-or-not, the bridge refuses it; validation flags it unknown.)

`PluginHostScreen` runs the entry page in its own WebView: JavaScript on
(required for web plugins), `allowFileAccess=true` scoped to the plugin's own
folder URL, `allowUniversalAccessFromFileURLs=false`, `allowContentAccess=false`,
no other bridges. The single bridge object `CodePilotBridge` exposes exactly:
- `notify(msg)` — toast (needs `notify`)
- `clipboardSet(text)` / `clipboardGet()` (need respective permissions)
- `readProjectFile(path)` — confined to the open project via `PathSafety`,
  text files ≤256 KiB only (needs `project.read`); returns `ERROR: …` strings
  to JS on denial/failure instead of throwing across the bridge.

Every call re-checks `PluginBridgePolicy.isAllowed(manifest, permission)`
(pure, unit-tested). WebViews are destroyed on exit; plugins hold no state in
CodePilot beyond their folder + enabled flag (DataStore `disabled_plugins`).

## Enable/disable, settings, errors
Enable/disable is per-plugin, persisted, and gates Launch. Per-plugin settings
UI beyond permissions display is v1-minimal (manifest has no settings schema
yet — documented limitation, Phase 4 candidate: plugin-declared settings pages
rendered inside the same sandbox). Load/manifest errors render on the card;
bridge denials return explicit strings the plugin can surface; host failures
(entry missing) show an empty-state explanation. No fake "installed from
gallery" entries exist anywhere in the catalog.
