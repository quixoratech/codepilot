package com.codepilot.ai.agent

import com.codepilot.ai.domain.agent.UnifiedDiff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedDiffTest {

    @Test
    fun formatProducesUnifiedDiff() {
        val diff = UnifiedDiff.format("a.txt", "one\ntwo\nthree", "one\nTWO\nthree\nfour")
        assertTrue(diff.contains("--- a/a.txt"))
        assertTrue(diff.contains("+++ b/a.txt"))
        assertTrue(diff.contains("-two"))
        assertTrue(diff.contains("+TWO"))
        assertTrue(diff.contains("+four"))
    }

    @Test
    fun formatToPatchRoundTrip() {
        val old = "alpha\nbeta\ngamma\n"
        val new = "alpha\nBETA\ngamma\ndelta\n"
        val patch = UnifiedDiff.format("f.txt", old, new)
        val result = UnifiedDiff.applyPatchToContents(mapOf("f.txt" to old), patch)
        assertEquals(new, result["f.txt"])
    }

    @Test
    fun applyMultiFilePatch() {
        val patch = """
            --- a/x.txt
            +++ b/x.txt
            @@ -1,2 +1,2 @@
             keep
            -old
            +new
            --- a/y.txt
            +++ b/y.txt
            @@ -1,1 +1,2 @@
             hello
            +world
        """.trimIndent()
        val result = UnifiedDiff.applyPatchToContents(
            mapOf("x.txt" to "keep\nold", "y.txt" to "hello"),
            patch
        )
        assertEquals("keep\nnew", result["x.txt"])
        assertEquals("hello\nworld", result["y.txt"])
        assertEquals(listOf("x.txt", "y.txt"), UnifiedDiff.patchPaths(patch))
    }

    @Test
    fun applyCreationPatch() {
        val patch = """
            --- a/new.txt
            +++ b/new.txt
            @@ -1,0 +1,2 @@
            +first
            +second
        """.trimIndent()
        val result = UnifiedDiff.applyPatchToContents(emptyMap(), patch)
        assertEquals("first\nsecond", result["new.txt"])
    }

    @Test
    fun contextMismatchIsRejected() {
        val patch = """
            --- a/x.txt
            +++ b/x.txt
            @@ -1,1 +1,1 @@
            -expected
            +actual
        """.trimIndent()
        assertThrows(IllegalArgumentException::class.java) {
            UnifiedDiff.applyPatchToContents(mapOf("x.txt" to "different"), patch)
        }
    }
}
