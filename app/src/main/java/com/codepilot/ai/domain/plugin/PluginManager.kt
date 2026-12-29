package com.codepilot.ai.domain.plugin

import com.codepilot.ai.core.PathSafety
import com.codepilot.ai.domain.provider.ProviderJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * Phase 3 plugin system (local catalog only — there is NO remote marketplace
 * and nothing here pretends downloaded code is trusted).
 *
 * A plugin is a directory under the app's plugins root containing a
 * `manifest.json`:
 * ```
 * { "id": "my.tool", "name": "My Tool", "version": "1.0.0",
 *   "description": "...", "apiVersion": 1, "entry": "index.html",
 *   "permissions": ["notify", "clipboard.write"] }
 * ```
 * Web plugins run in a sandboxed WebView whose only bridge to the app is
 * permission-gated (see PluginBridgePolicy). Built-in mini-apps are core
 * Kotlin screens registered in [BuiltinPlugins] with the same catalog model.
 */

/** Permissions a web plugin may declare. Anything else is rejected at load. */
object PluginPermissions {
    const val NOTIFY = "notify"
    const val CLIPBOARD_READ = "clipboard.read"
    const val CLIPBOARD_WRITE = "clipboard.write"
    const val PROJECT_READ = "project.read"

    val ALL = setOf(NOTIFY, CLIPBOARD_READ, CLIPBOARD_WRITE, PROJECT_READ)

    /**
     * Permissions the Phase 3 bridge actually honours. (project.write is
     * deliberately absent in v1: web plugins cannot modify project files.)
     */
    val HONORED = ALL
}

data class PluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val apiVersion: Int,
    val entry: String,
    val permissions: List<String>
)

enum class PluginSource { IMPORTED, BUILTIN }

data class PluginInfo(
    val manifest: PluginManifest,
    val source: PluginSource,
    val directory: File?,
    val loadError: String? = null
) {
    val id: String get() = manifest.id
    val isUsable: Boolean get() = loadError == null
}

/** Pure permission decision used by the WebView bridge (unit-testable). */
object PluginBridgePolicy {
    fun isAllowed(manifest: PluginManifest, permission: String): Boolean =
        permission in PluginPermissions.HONORED && permission in manifest.permissions
}

class PluginManager(private val pluginsRoot: File) {

    /** Highest plugin API this build understands. */
    val supportedApiVersion: Int = 1

    fun scan(): List<PluginInfo> {
        pluginsRoot.mkdirs()
        val out = mutableListOf<PluginInfo>()
        pluginsRoot.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { dir ->
            out.add(load(dir))
        }
        return out
    }

    fun load(dir: File): PluginInfo {
        val fallback = PluginManifest(
            id = dir.name, name = dir.name, version = "?", description = "",
            apiVersion = 0, entry = "index.html", permissions = emptyList()
        )
        return try {
            val manifestFile = File(dir, "manifest.json")
            require(manifestFile.isFile) { "Missing manifest.json" }
            val manifest = parseManifest(manifestFile.readText(Charsets.UTF_8))
            val problems = validate(manifest, dir)
            PluginInfo(manifest, PluginSource.IMPORTED, dir, problems.firstOrNull())
        } catch (e: Exception) {
            PluginInfo(fallback, PluginSource.IMPORTED, dir, e.message ?: "Invalid manifest")
        }
    }

    fun validate(manifest: PluginManifest, dir: File?): List<String> {
        val problems = mutableListOf<String>()
        if (manifest.id.isBlank()) problems.add("Manifest has no plugin id")
        if (manifest.name.isBlank()) problems.add("Manifest has no display name")
        if (manifest.apiVersion > supportedApiVersion) {
            problems.add("Plugin needs API v${manifest.apiVersion}; this CodePilot supports up to v$supportedApiVersion")
        }
        val unknown = manifest.permissions.filter { it !in PluginPermissions.ALL }
        if (unknown.isNotEmpty()) problems.add("Unknown permission(s): ${unknown.joinToString(", ")}")
        if (dir != null) {
            val entry = try {
                PathSafety.resolveWithin(dir, manifest.entry)
            } catch (e: Exception) {
                problems.add("Entry path escapes the plugin folder: ${manifest.entry}")
                null
            }
            if (entry != null && !entry.isFile) {
                problems.add("Entry file not found: ${manifest.entry}")
            }
        }
        return problems
    }

    /**
     * Import a plugin directory (typically `<project>/plugins/<id>` chosen by
     * the user) into the managed plugins root. Returns the loaded info.
     */
    fun importFrom(sourceDir: File): PluginInfo {
        require(sourceDir.isDirectory) { "Plugin folder not found: ${sourceDir.name}" }
        val manifestFile = File(sourceDir, "manifest.json")
        require(manifestFile.isFile) { "That folder has no manifest.json, so it is not a CodePilot plugin" }
        val manifest = parseManifest(manifestFile.readText(Charsets.UTF_8))
        require(manifest.id.isNotBlank() && !manifest.id.contains('/') && !manifest.id.contains('\\')) {
            "Plugin id is invalid"
        }
        val dest = File(pluginsRoot, manifest.id)
        dest.mkdirs()
        copyRecursivelyConfined(sourceDir, dest)
        return load(dest)
    }

    fun uninstall(id: String): Boolean {
        val dir = File(pluginsRoot, id)
        if (!dir.exists()) return false
        // Only delete inside our own plugins root.
        val rootPath = pluginsRoot.canonicalFile.path
        val targetPath = dir.canonicalFile.path
        require(targetPath.startsWith(rootPath + File.separator)) { "Refusing to delete outside the plugins folder" }
        return deleteRecursively(dir)
    }

    private fun deleteRecursively(file: File): Boolean {
        var ok = true
        if (file.isDirectory) {
            file.listFiles()?.forEach { ok = deleteRecursively(it) && ok }
        }
        return file.delete() && ok
    }

    private fun copyRecursivelyConfined(source: File, dest: File) {
        source.listFiles()?.forEach { child ->
            if (child.name in PathSafety.IGNORED_NAMES) return@forEach
            val target = File(dest, child.name)
            if (child.isDirectory) {
                target.mkdirs()
                copyRecursivelyConfined(child, target)
            } else if (child.isFile && child.length() <= 8 * 1024 * 1024) {
                child.copyTo(target, overwrite = true)
            }
        }
    }

    companion object {
        fun parseManifest(jsonText: String): PluginManifest {
            val root = ProviderJson.lenient.parseToJsonElement(jsonText) as? JsonObject
                ?: throw IllegalArgumentException("manifest.json must be a JSON object")
            fun str(name: String): String =
                (root[name] as? JsonPrimitive)?.contentOrNullSafe().orEmpty()
            val permissions = (root["permissions"] as? kotlinx.serialization.json.JsonArray)
                .orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNullSafe() }
            return PluginManifest(
                id = str("id").trim(),
                name = str("name").trim(),
                version = str("version").ifBlank { "1.0.0" },
                description = str("description").trim(),
                apiVersion = (root["apiVersion"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1,
                entry = str("entry").ifBlank { "index.html" },
                permissions = permissions
            )
        }

        private fun JsonPrimitive.contentOrNullSafe(): String? =
            if (isString) content else content
    }
}

/**
 * Built-in mini-apps: real, functional core screens (JSON tool, regex tester,
 * text tools) presented through the same catalog model as imported plugins.
 * They cannot be uninstalled (they ship with the app) but can be disabled.
 */
object BuiltinPlugins {
    val all: List<PluginInfo> = listOf(
        PluginInfo(
            PluginManifest(
                id = "builtin.json-tool", name = "JSON Tool", version = "1.0.0",
                description = "Format, validate and inspect JSON instantly.",
                apiVersion = 1, entry = "builtin", permissions = emptyList()
            ),
            PluginSource.BUILTIN, directory = null
        ),
        PluginInfo(
            PluginManifest(
                id = "builtin.regex-tester", name = "Regex Tester", version = "1.0.0",
                description = "Test regular expressions against sample text with match highlighting.",
                apiVersion = 1, entry = "builtin", permissions = emptyList()
            ),
            PluginSource.BUILTIN, directory = null
        ),
        PluginInfo(
            PluginManifest(
                id = "builtin.text-tools", name = "Text Tools", version = "1.0.0",
                description = "Word counts, case conversion, slugify and line utilities.",
                apiVersion = 1, entry = "builtin", permissions = emptyList()
            ),
            PluginSource.BUILTIN, directory = null
        )
    )
}
