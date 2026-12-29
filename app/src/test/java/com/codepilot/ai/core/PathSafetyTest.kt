package com.codepilot.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class PathSafetyTest {

    private fun tempRoot(): File = Files.createTempDirectory("codepilot-pathtest").toFile()

    @Test
    fun slugifyProducesSafeDirectoryNames() {
        assertEquals("my-cool-app", PathSafety.slugify("My Cool App!"))
        assertEquals("project", PathSafety.slugify("!!!"))
        assertEquals("a-b", PathSafety.slugify("  A---B  "))
    }

    @Test
    fun resolveWithinAcceptsNestedPaths() {
        val root = tempRoot()
        val resolved = PathSafety.resolveWithin(root, "src/main/Main.kt")
        assertTrue(resolved.path.startsWith(root.canonicalFile.path))
        assertEquals("src/main/Main.kt", PathSafety.relativeTo(root, resolved))
    }

    @Test
    fun resolveWithinRejectsTraversal() {
        val root = tempRoot()
        assertThrows(IOException::class.java) {
            PathSafety.resolveWithin(root, "../escape.txt")
        }
        assertThrows(IOException::class.java) {
            PathSafety.resolveWithin(root, "a/../../escape.txt")
        }
    }

    @Test
    fun safeNameRejectsSeparatorsAndDotSegments() {
        assertThrows(IllegalArgumentException::class.java) { PathSafety.requireSafeName("../evil") }
        assertThrows(IllegalArgumentException::class.java) { PathSafety.requireSafeName("a/b") }
        assertThrows(IllegalArgumentException::class.java) { PathSafety.requireSafeName("..") }
        assertThrows(IllegalArgumentException::class.java) { PathSafety.requireSafeName("  ") }
        assertEquals("notes.md", PathSafety.requireSafeName(" notes.md "))
    }
}
