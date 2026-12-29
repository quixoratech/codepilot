#!/usr/bin/env python3
"""Static verification for CodePilot AI Phase 1.

This does NOT compile Kotlin or build an APK (that needs a JDK + Android SDK
+ network access to Google/Maven). It checks everything that can be checked
with the standard library only:

  * XML resources/manifest are well formed
  * every @string/@mipmap/@drawable/@xml/@style reference resolves
  * every `libs.*` accessor referenced in Gradle files exists in the catalog
  * Kotlin package declarations match their directory paths
  * brace/paren/bracket balance per Kotlin file (strings/comments aware)
  * internal (com.codepilot.*) imports resolve to declared top-level names
  * Icons.Filled.* usages are within the material-icons-core set we depend on
  * the armeabi-v7a ABI filter is present in app/build.gradle.kts

Exit code 0 = all checks passed, 1 = at least one failure.
Run: python3 scripts/verify_static.py
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FAILURES = []


def check(name, ok, detail=""):
    status = "PASS" if ok else "FAIL"
    print(f"[{status}] {name}" + (f" — {detail}" if detail and not ok else ""))
    if not ok:
        FAILURES.append(f"{name}: {detail}")


def kotlin_files():
    return sorted((ROOT / "app/src").rglob("*.kt"))


def strip_strings_and_comments(src: str, filename: str):
    """Remove comments/string/char contents; return code with placeholders."""
    out = []
    i, n = 0, len(src)
    state = "code"
    block_depth = 0
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if state == "code":
            if c == "/" and nxt == "/":
                state = "line"; i += 2; continue
            if c == "/" and nxt == "*":
                state = "block"; block_depth = 1; i += 2; continue
            if c == '"' and src[i:i + 3] == '"""':
                state = "raw"; i += 3; continue
            if c == '"':
                state = "string"; i += 1; continue
            if c == "'":
                state = "char"; i += 1; continue
            out.append(c); i += 1; continue
        if state == "line":
            if c == "\n":
                state = "code"; out.append(c)
            i += 1; continue
        if state == "block":
            if c == "/" and nxt == "*":
                block_depth += 1; i += 2; continue
            if c == "*" and nxt == "/":
                block_depth -= 1; i += 2
                if block_depth == 0:
                    state = "code"
                continue
            i += 1; continue
        if state == "raw":
            if src[i:i + 3] == '"""':
                state = "code"; i += 3; continue
            i += 1; continue
        if state == "string":
            if c == "\\":
                i += 2; continue
            if c == '"':
                state = "code"
            i += 1; continue
        if state == "char":
            if c == "\\":
                i += 2; continue
            if c == "'":
                state = "code"
            i += 1; continue
    if state not in ("code", "line"):
        raise ValueError(f"{filename}: unterminated {state}")
    return "".join(out)


def check_braces():
    pairs = {"{": "}", "(": ")", "[": "]"}
    closers = {v: k for k, v in pairs.items()}
    for path in kotlin_files():
        src = path.read_text(encoding="utf-8")
        try:
            code = strip_strings_and_comments(src, path.name)
        except ValueError as exc:
            check(f"balanced delimiters: {path.relative_to(ROOT)}", False, str(exc))
            continue
        stack = []
        problem = ""
        line = 1
        for ch in code:
            if ch == "\n":
                line += 1
            elif ch in pairs:
                stack.append((ch, line))
            elif ch in closers:
                if not stack or stack[-1][0] != closers[ch]:
                    problem = f"unmatched '{ch}' at line {line}"
                    break
                stack.pop()
        if not problem and stack:
            problem = f"unclosed '{stack[-1][0]}' opened at line {stack[-1][1]}"
        check(f"balanced delimiters: {path.relative_to(ROOT)}", not problem, problem)


def check_packages_and_imports():
    declared = {}  # package -> set of top-level names
    decl_re = re.compile(
        r"^\s*(?:(?:abstract|open|final|internal|private|public|data|sealed|enum)\s+)*(?:class|object|interface|fun)\s+(?:[A-Za-z_]\w*\.)?([A-Za-z_]\w*)",
        re.M,
    )
    files = kotlin_files()
    pending = []
    for path in files:
        src = path.read_text(encoding="utf-8")
        pkg_match = re.search(r"^package\s+([\w.]+)", src, re.M)
        check(f"package decl: {path.relative_to(ROOT)}", pkg_match is not None)
        if not pkg_match:
            continue
        pkg = pkg_match.group(1)
        package_dir = pkg.replace(".", "/")
        parent = str(path.parent).replace("\\", "/")
        check(f"package path: {path.relative_to(ROOT)}",
              parent == package_dir or parent.endswith("/" + package_dir),
              f"package {pkg} vs dir {parent}")
        names = set(decl_re.findall(src))
        declared.setdefault(pkg, set()).update(names)
        pending.append((path, src))
    import_re = re.compile(r"^import\s+(com\.codepilot\.[\w.]+)", re.M)
    for path, src in pending:
        for imp in import_re.findall(src):
            *pkg_parts, name = imp.split(".")
            pkg = ".".join(pkg_parts)
            ok = name in declared.get(pkg, set())
            check(f"import resolves: {imp} ({path.name})", ok, f"{name} not declared in {pkg}")


def check_xml_and_resources():
    res = ROOT / "app/src/main/res"
    xml_files = sorted(res.rglob("*.xml")) + [ROOT / "app/src/main/AndroidManifest.xml"]
    for path in xml_files:
        try:
            ET.parse(path)
            check(f"XML well-formed: {path.relative_to(ROOT)}", True)
        except ET.ParseError as exc:
            check(f"XML well-formed: {path.relative_to(ROOT)}", False, str(exc))

    strings = set()
    strings_file = res / "values/strings.xml"
    if strings_file.exists():
        tree = ET.parse(strings_file)
        strings = {el.get("name") for el in tree.getroot().findall("string")}
    drawables = {p.stem for p in (res / "drawable").glob("*.xml")} | \
                {p.stem for p in res.rglob("*.xml") if "drawable" in str(p.parent)}
    mipmaps = {p.stem for p in res.glob("mipmap-*/*.png")} | {p.stem for p in res.glob("mipmap-*/*.xml")}
    xml_names = {p.stem for p in (res / "xml").glob("*.xml")}
    styles_file = res / "values/themes.xml"
    xml_styles = set()
    if styles_file.exists():
        tree = ET.parse(styles_file)
        xml_styles = {el.get("name") for el in tree.getroot().findall("style")}

    manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    for ref in re.findall(r"@(string|mipmap|drawable|xml|style)/([\w.]+)", manifest):
        kind, name = ref
        table = {"string": strings, "mipmap": mipmaps, "drawable": drawables,
                 "xml": xml_names, "style": xml_styles}[kind]
        check(f"manifest resource @{kind}/{name} resolves", name in table)


def check_gradle_catalog():
    catalog = (ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")

    def accessor(section, key):
        return key.replace("-", ".") if section == "plugins" else key.replace("-", ".")

    available = set()
    for section in ("libraries", "plugins"):
        match = re.search(rf"\[{section}\](.*?)(?:\n\[|\Z)", catalog, re.S)
        if match:
            for key in re.findall(r"^([A-Za-z0-9\-]+)\s*=", match.group(1), re.M):
                acc = accessor(section, key)
                available.add(acc)
                if section == "plugins":
                    available.add("plugins." + acc)
    for gradle_file in [ROOT / "build.gradle.kts", ROOT / "app/build.gradle.kts"]:
        # Strip // line comments so prose mentioning libs.* is not a reference.
        text = "\n".join(line.split("//")[0] for line in gradle_file.read_text(encoding="utf-8").splitlines())
        for ref in sorted(set(re.findall(r"libs((?:\.[a-zA-Z0-9_]+)+)", text))):
            name = ref.lstrip(".")
            check(f"catalog ref libs.{name} in {gradle_file.relative_to(ROOT)}", name in available,
                  f"available sample: {sorted(available)[:5]} ...")
    app_gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    check("armeabi-v7a is the primary ABI filter", '"armeabi-v7a"' in app_gradle)
    check("arm64-v8a only secondary", '"arm64-v8a"' in app_gradle)


CORE_ICONS = {
    "AccountBox", "AccountCircle", "Add", "AddCircle", "ArrowBack", "ArrowDropDown",
    "ArrowForward", "Build", "Call", "Check", "CheckCircle", "Clear", "Close", "Create",
    "DateRange", "Delete", "Done", "Edit", "Email", "ExitToApp", "Face", "Favorite",
    "FavoriteBorder", "Home", "Info", "KeyboardArrowDown", "KeyboardArrowLeft",
    "KeyboardArrowRight", "KeyboardArrowUp", "List", "LocationOn", "Lock", "MailOutline",
    "Menu", "MoreVert", "Notifications", "Person", "Phone", "Place", "PlayArrow",
    "Refresh", "Search", "Send", "Settings", "Share", "ShoppingCart", "Star", "ThumbUp", "Warning",
}


def check_icons():
    used = set()
    for path in kotlin_files():
        used.update(re.findall(r"Icons\.(?:Filled|Outlined|Rounded|Sharp|TwoTone)\.([A-Za-z]+)", path.read_text(encoding="utf-8")))
    for icon in sorted(used):
        check(f"icon within material-icons-core: Icons.Filled.{icon}", icon in CORE_ICONS,
              "icon may require material-icons-extended (not a dependency)")


def check_phase2():
    base = ROOT / "app/src/main/java/com/codepilot/ai"
    expected = [
        "domain/agent/AgentOrchestrator.kt",
        "domain/agent/AgentModels.kt",
        "domain/agent/FileToolEngine.kt",
        "domain/agent/ToolRegistry.kt",
        "domain/agent/UnifiedDiff.kt",
        "domain/provider/OpenAiAdapters.kt",
        "domain/provider/AnthropicAdapter.kt",
        "domain/provider/OpenCodeAdapter.kt",
        "domain/provider/ProviderFactory.kt",
        "domain/provider/SseParser.kt",
        "data/security/ApiKeyStore.kt",
    ]
    for rel in expected:
        check(f"Phase 2 file exists: {rel}", (base / rel).exists())
    orchestrator = (base / "domain/agent/AgentOrchestrator.kt").read_text(encoding="utf-8")
    check("orchestrator enforces maxToolRounds bound", "maxToolRounds" in orchestrator and "toolRounds > config.maxToolRounds" in orchestrator)
    check("orchestrator has approval gate", "WAITING_APPROVAL" in orchestrator)
    agent_provider_text = ""
    for path in (base / "domain/agent").glob("*.kt"):
        agent_provider_text += path.read_text(encoding="utf-8")
    for path in (base / "domain/provider").glob("*.kt"):
        agent_provider_text += path.read_text(encoding="utf-8")
    check("no Runtime.exec/ProcessBuilder in agent/provider code",
          "Runtime.getRuntime" not in agent_provider_text and "ProcessBuilder" not in agent_provider_text)
    keystore = (base / "data/security/ApiKeyStore.kt").read_text(encoding="utf-8")
    check("API keys use Android Keystore AES-GCM", "AndroidKeyStore" in keystore and "AES/GCM/NoPadding" in keystore)
    engine = (base / "domain/agent/FileToolEngine.kt").read_text(encoding="utf-8")
    check("file tools record rollback backups", "rollbackPatch" in engine and "manifest.json" in engine)
    check("credential store never logs keys", "Log." not in keystore)
    # Honest-output guard: success-flavoured wording only allowed near error/failure.
    for path in (base / "domain/provider").glob("*.kt"):
        text = path.read_text(encoding="utf-8").lower()
        bad = False
        for phrase in ("successfully", "all done", "great news"):
            idx = text.find(phrase)
            if idx != -1:
                window = text[max(0, idx - 120):idx + 40]
                if "error" not in window and "fail" not in window:
                    bad = True
        check(f"no fake success wording in provider code: {path.name}", not bad)
    for path in (base / "domain/agent").glob("*.kt"):
        text = path.read_text(encoding="utf-8").lower()
        bad = False
        for phrase in ("successfully", "all done", "great news"):
            idx = text.find(phrase)
            if idx != -1:
                window = text[max(0, idx - 120):idx + 40]
                if "error" not in window and "fail" not in window:
                    bad = True
        check(f"no fake success wording in agent code: {path.name}", not bad)


def check_phase3():
    base = ROOT / "app/src/main/java/com/codepilot/ai"
    expected = [
        "core/EditorLogic.kt",
        "domain/preview/PreviewServer.kt",
        "domain/mcp/McpClient.kt",
        "domain/git/GitEngine.kt",
        "domain/terminal/SshRemoteEngine.kt",
        "domain/plugin/PluginManager.kt",
        "ui/screens/TerminalScreen.kt",
        "ui/screens/GitScreen.kt",
        "ui/screens/BrowserScreen.kt",
        "ui/screens/McpScreen.kt",
        "ui/screens/PluginsScreen.kt",
        "ui/screens/ToolsScreen.kt",
        "ui/screens/MiniApps.kt",
    ]
    for rel in expected:
        check(f"Phase 3 file exists: {rel}", (base / rel).exists())
    catalog = (ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    check("JSch dependency declared (pure-Java SSH, mwiede fork)", "com.github.mwiede:jsch" in catalog)
    check("JGit dependency declared (pure-Java Git)", "org.eclipse.jgit:org.eclipse.jgit" in catalog)
    app_gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    check("core library desugaring enabled for JGit APIs", "isCoreLibraryDesugaringEnabled = true" in app_gradle)
    check("app depends on jsch+jgit", "implementation(libs.jsch)" in app_gradle and "implementation(libs.jgit)" in app_gradle)
    for sub in ("domain/terminal", "domain/git", "domain/mcp", "domain/plugin", "domain/preview"):
        text = ""
        for path in (base / sub).glob("*.kt"):
            text += path.read_text(encoding="utf-8")
        check(f"no Runtime.exec/ProcessBuilder in {sub}",
              "Runtime.getRuntime" not in text and "ProcessBuilder" not in text)
        lowered = text.lower()
        bad = False
        for phrase in ("successfully", "all done", "great news"):
            idx = lowered.find(phrase)
            if idx != -1:
                window = lowered[max(0, idx - 120):idx + 40]
                if "error" not in window and "fail" not in window:
                    bad = True
        check(f"no fake success wording in {sub}", not bad)
    ssh = (base / "domain/terminal/SshRemoteEngine.kt").read_text(encoding="utf-8")
    check("SSH host keys are TOFU-pinned", "TofuHostKeyRepository" in ssh and "REJECT" in ssh)
    git = (base / "domain/git/GitEngine.kt").read_text(encoding="utf-8")
    check("Git commit refuses secret-looking files", "looksLikeSecret" in git and "Refusing to commit secret" in git)
    check("Git tokens sanitised from messages", "sanitize" in git)
    mcp = (base / "domain/mcp/McpClient.kt").read_text(encoding="utf-8")
    check("MCP client is Streamable HTTP (honest stdio note)", "Streamable HTTP" in mcp and "stdio transport is intentionally NOT supported" in mcp)
    preview = (base / "domain/preview/PreviewServer.kt").read_text(encoding="utf-8")
    check("preview server binds loopback only", 'getByName("127.0.0.1")' in preview)
    db = (base / "data/db/CodePilotDatabase.kt").read_text(encoding="utf-8")
    check("Room v3 includes MCP servers", "version = 3" in db and "McpServerEntity" in db)
    check("agentRunDao accessor declared (Phase 2 latent bug)", "abstract fun agentRunDao()" in db)


def check_phase4():
    base = ROOT / "app/src/main/java/com/codepilot/ai"
    manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    check("backup disabled (no secret-bearing backup)", 'android:allowBackup="false"' in manifest)
    check("network security config wired", 'android:networkSecurityConfig="@xml/network_security_config"' in manifest)
    nsc = ROOT / "app/src/main/res/xml/network_security_config.xml"
    nsc_text = nsc.read_text(encoding="utf-8") if nsc.exists() else ""
    check("cleartext denied except explicit loopback",
          'cleartextTrafficPermitted="false"' in nsc_text and "127.0.0.1" in nsc_text and "localhost" in nsc_text)
    so_files = [p for p in ROOT.rglob("*.so") if ".git" not in p.parts]
    check("no bundled native libraries in repo", len(so_files) == 0, str(so_files[:3]))
    plugins_screen = (base / "ui/screens/PluginsScreen.kt").read_text(encoding="utf-8")
    check("plugin WebView navigation locked to plugin folder",
          "shouldInterceptRequest" in plugins_screen and "isPluginHostUrlAllowed" in plugins_screen)
    check("plugin bridge permission-gated", "PluginBridgePolicy.isAllowed" in plugins_screen)
    browser = (base / "ui/screens/BrowserScreen.kt").read_text(encoding="utf-8")
    check("browser caps live WebViews on low-end devices", "webViews.size > 3" in browser)
    check("browser refuses certificate errors", "onReceivedSslError" in browser and "handler?.cancel()" in browser)
    keystore = (base / "data/security/ApiKeyStore.kt").read_text(encoding="utf-8")
    check("key store caches decrypted map", "cachedMap" in keystore)
    highlighter = (base / "app/src/main/java/com/codepilot/ai/editor/SyntaxHighlighter.kt") if False else (base / "editor/SyntaxHighlighter.kt")
    check("highlighter large-file cap", "262_144" in highlighter.read_text(encoding="utf-8"))
    vm = (base / "ui/viewmodel/CodePilotViewModel.kt").read_text(encoding="utf-8")
    check("chat history windowed (pagination)", "messagesHasMore" in vm and "loadOlderMessages" in vm)
    check("agent completion lists changed files", "Files changed:" in vm)
    gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    check("versionName 1.0.0", 'versionName = "1.0.0"' in gradle)
    check("release signing config present", 'create("release")' in gradle and "keystore.properties" in gradle)
    check("release minification enabled", "isMinifyEnabled = true" in gradle)
    check("release artifact name", "CodePilotAI-arm32-release.apk" in gradle)
    themes = (ROOT / "app/src/main/res/values/themes.xml").read_text(encoding="utf-8")
    check("splash screen attrs", "windowSplashScreenBackground" in themes)
    proguard = (ROOT / "app/proguard-rules.pro").read_text(encoding="utf-8")
    check("R8 keeps for JSch/JGit/serialization", "com.jcraft.jsch" in proguard and "org.eclipse.jgit" in proguard and "serializer" in proguard)


def main():
    check("app module exists (settings.gradle.kts includes :app)", (ROOT / "app/build.gradle.kts").exists())
    check_braces()
    check_packages_and_imports()
    check_xml_and_resources()
    check_gradle_catalog()
    check_icons()
    check_phase2()
    check_phase3()
    check_phase4()
    print()
    if FAILURES:
        print(f"STATIC VERIFICATION FAILED: {len(FAILURES)} problem(s)")
        for failure in FAILURES:
            print(f"  - {failure}")
        return 1
    print("STATIC VERIFICATION PASSED (compilation/APK build NOT covered — see docs/PHASE_1_REPORT.md)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
