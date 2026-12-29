package com.codepilot.ai.plugin

import com.codepilot.ai.domain.plugin.PluginBridgePolicy
import com.codepilot.ai.domain.plugin.PluginManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PluginManifestTest {

    private fun writePlugin(root: File, manifestJson: String, entry: Boolean = true): File {
        val dir = File(root, "demo")
        dir.mkdirs()
        File(dir, "manifest.json").writeText(manifestJson)
        if (entry) File(dir, "index.html").writeText("<html>hi</html>")
        return dir
    }

    @Test
    fun parseManifest() {
        val manifest = PluginManager.parseManifest(
            """{"id":"demo.tool","name":"Demo","version":"2.1","description":"d",
               "apiVersion":1,"entry":"main.html","permissions":["notify"]}"""
        )
        assertEquals("demo.tool", manifest.id)
        assertEquals("main.html", manifest.entry)
        assertEquals(listOf("notify"), manifest.permissions)
    }

    @Test
    fun scanValidPlugin() {
        val root = Files.createTempDirectory("codepilot-plugins").toFile()
        writePlugin(
            root,
            """{"id":"demo","name":"Demo","version":"1.0","apiVersion":1,"entry":"index.html","permissions":["notify"]}"""
        )
        val manager = PluginManager(root)
        val scanned = manager.scan()
        assertEquals(1, scanned.size)
        assertTrue(scanned[0].isUsable)
        assertEquals("demo", scanned[0].id)
    }

    @Test
    fun unknownPermissionAndMissingEntryAreReported() {
        val root = Files.createTempDirectory("codepilot-plugins").toFile()
        writePlugin(
            root,
            """{"id":"demo","name":"Demo","version":"1.0","apiVersion":99,"entry":"gone.html","permissions":["root.access"]}""",
            entry = false
        )
        val manager = PluginManager(root)
        val info = manager.load(File(root, "demo"))
        assertFalse(info.isUsable)
        val error = info.loadError.orEmpty()
        assertTrue(error, error.contains("API") || error.contains("permission") || error.contains("not found"))
        val problems = manager.validate(info.manifest, File(root, "demo"))
        assertTrue(problems.any { it.contains("Unknown permission") })
        assertTrue(problems.any { it.contains("API") })
        assertTrue(problems.any { it.contains("not found") })
    }

    @Test
    fun bridgePolicyHonoursOnlyDeclaredPermissions() {
        val manifest = PluginManager.parseManifest(
            """{"id":"demo","name":"Demo","permissions":["notify","clipboard.read","project.write"]}"""
        )
        assertTrue(PluginBridgePolicy.isAllowed(manifest, "notify"))
        assertTrue(PluginBridgePolicy.isAllowed(manifest, "clipboard.read"))
        assertFalse(PluginBridgePolicy.isAllowed(manifest, "clipboard.write"))
        // project.write is never honoured in v1, even if declared.
        assertFalse(PluginBridgePolicy.isAllowed(manifest, "project.write"))
    }

    @Test
    fun importAndUninstall() {
        val managed = Files.createTempDirectory("codepilot-managed").toFile()
        val sourceRoot = Files.createTempDirectory("codepilot-source").toFile()
        writePlugin(
            sourceRoot,
            """{"id":"demo","name":"Demo","apiVersion":1,"entry":"index.html","permissions":[]}"""
        )
        val manager = PluginManager(managed)
        val info = manager.importFrom(File(sourceRoot, "demo"))
        assertTrue(info.isUsable)
        assertTrue(File(managed, "demo/index.html").exists())
        assertTrue(manager.uninstall("demo"))
        assertFalse(File(managed, "demo").exists())
    }
}
