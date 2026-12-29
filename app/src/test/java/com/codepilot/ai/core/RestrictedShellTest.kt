package com.codepilot.ai.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RestrictedShellTest {

    private fun projectRoot(): File {
        val root = Files.createTempDirectory("codepilot-shelltest").toFile()
        File(root, "index.html").writeText("<h1>Hello</h1>\n<p>needle here</p>")
        File(root, "src").mkdir()
        File(root, "src/app.js").writeText("console.log('needle');")
        return root
    }

    @Test
    fun lsListsProjectFiles() {
        val output = RestrictedShell.execute(projectRoot(), "ls")
        assertTrue(output.contains("index.html"))
        assertTrue(output.contains("src/"))
    }

    @Test
    fun catReadsFileInsideProject() {
        val output = RestrictedShell.execute(projectRoot(), "cat index.html")
        assertTrue(output.contains("<h1>Hello</h1>"))
    }

    @Test
    fun catCannotEscapeProject() {
        val output = RestrictedShell.execute(projectRoot(), "cat ../secret.txt")
        assertTrue(output.startsWith("Error:"))
    }

    @Test
    fun grepFindsMatchesWithLineNumbers() {
        val output = RestrictedShell.execute(projectRoot(), "grep needle index.html")
        assertTrue(output.contains("index.html:2:"))
    }

    @Test
    fun shellMetacharactersAreRejected() {
        val output = RestrictedShell.execute(projectRoot(), "ls; rm -rf /")
        assertTrue(output.startsWith("Rejected:"))
    }

    @Test
    fun unknownCommandsAreRejectedPolitely() {
        val output = RestrictedShell.execute(projectRoot(), "sudo make everything")
        assertTrue(output.startsWith("Unsupported command:"))
    }
}
