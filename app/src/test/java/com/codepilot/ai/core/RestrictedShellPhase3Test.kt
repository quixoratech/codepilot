package com.codepilot.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RestrictedShellPhase3Test {

    private fun fixture(): File = Files.createTempDirectory("codepilot-shell3").toFile()

    @Test
    fun sessionCdAndTouch() {
        val root = fixture()
        var result = RestrictedShell.executeSession(root, "", "mkdir src")
        assertEquals(0, result.exitCode)
        assertTrue(File(root, "src").isDirectory)
        result = RestrictedShell.executeSession(root, "", "cd src")
        assertEquals("src", result.cwdRelative)
        result = RestrictedShell.executeSession(root, "src", "touch a.txt")
        assertEquals(0, result.exitCode)
        assertTrue(File(root, "src/a.txt").isFile)
        result = RestrictedShell.executeSession(root, "src", "cd ..")
        assertEquals("", result.cwdRelative)
    }

    @Test
    fun echoWcHeadTail() {
        val root = fixture()
        File(root, "a.txt").writeText("one two\nthree\nfour five six")
        assertEquals("hello world", RestrictedShell.executeSession(root, "", "echo hello world").output)
        val wc = RestrictedShell.executeSession(root, "", "wc a.txt").output
        assertTrue(wc, wc.contains("3"))
        assertEquals("one two", RestrictedShell.executeSession(root, "", "head -n 1 a.txt").output)
        assertEquals("four five six", RestrictedShell.executeSession(root, "", "tail -n 1 a.txt").output)
    }

    @Test
    fun cpMvAndOverwriteGuards() {
        val root = fixture()
        File(root, "a.txt").writeText("data")
        File(root, "b.txt").writeText("other")
        assertEquals(0, RestrictedShell.executeSession(root, "", "cp a.txt c.txt").exitCode)
        assertTrue(File(root, "c.txt").exists())
        // Refuses to overwrite.
        assertEquals(1, RestrictedShell.executeSession(root, "", "cp a.txt b.txt").exitCode)
        assertEquals(0, RestrictedShell.executeSession(root, "", "mv c.txt d.txt").exitCode)
        assertTrue(File(root, "d.txt").exists())
        assertFalse(File(root, "c.txt").exists())
    }

    @Test
    fun rmRequiresConfirmFlag() {
        val root = fixture()
        File(root, "victim.txt").writeText("x")
        val refused = RestrictedShell.executeSession(root, "", "rm victim.txt")
        assertEquals(2, refused.exitCode)
        assertTrue(refused.output, refused.output.contains("--confirm"))
        assertTrue(File(root, "victim.txt").exists())
        val done = RestrictedShell.executeSession(root, "", "rm --confirm victim.txt")
        assertEquals(0, done.exitCode)
        assertFalse(File(root, "victim.txt").exists())
    }

    @Test
    fun rmDirectoryNeedsRecurseFlag() {
        val root = fixture()
        File(root, "dir").mkdir()
        File(root, "dir/f.txt").writeText("x")
        assertEquals(1, RestrictedShell.executeSession(root, "", "rm --confirm dir").exitCode)
        assertEquals(0, RestrictedShell.executeSession(root, "", "rm --confirm -r dir").exitCode)
        assertFalse(File(root, "dir").exists())
    }

    @Test
    fun pythonAndNodeAreHonestlyUnavailableLocally() {
        val root = fixture()
        val python = RestrictedShell.executeSession(root, "", "python3 script.py")
        assertEquals(1, python.exitCode)
        assertTrue(python.output, python.output.contains("not available"))
        val node = RestrictedShell.executeSession(root, "", "node server.js")
        assertEquals(1, node.exitCode)
        assertTrue(node.output, node.output.contains("Remote (SSH)"))
    }

    @Test
    fun escapingCwdIsConfined() {
        val root = fixture()
        val result = RestrictedShell.executeSession(root, "", "ls ../..")
        assertTrue(result.output, result.output.startsWith("Error:"))
    }
}
