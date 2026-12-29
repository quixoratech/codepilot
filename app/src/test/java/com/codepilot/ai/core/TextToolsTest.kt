package com.codepilot.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToolsTest {

    @Test
    fun countMatchesCaseSensitiveAndInsensitive() {
        val text = "Foo foo FOO"
        assertEquals(1, TextSearch.countMatches(text, "foo", caseSensitive = true))
        assertEquals(3, TextSearch.countMatches(text, "foo", caseSensitive = false))
        assertEquals(0, TextSearch.countMatches(text, "", caseSensitive = true))
    }

    @Test
    fun replaceAllPreservesNonMatches() {
        val (result, count) = TextSearch.replaceAll("one two one", "one", "1", caseSensitive = true)
        assertEquals("1 two 1", result)
        assertEquals(2, count)
    }

    @Test
    fun replaceAllCaseInsensitive() {
        val (result, count) = TextSearch.replaceAll("Cat cat CAT", "cat", "dog", caseSensitive = false)
        assertEquals("dog dog dog", result)
        assertEquals(3, count)
    }

    @Test
    fun diffMarksAddedAndRemovedLines() {
        val diff = TextDiff.diffLines("alpha\nbeta\ngamma", "alpha\nBETA\ngamma\ndelta")
        assertTrue(diff.any { it.kind == DiffLineKind.ADDED && it.text == "BETA" })
        assertTrue(diff.any { it.kind == DiffLineKind.ADDED && it.text == "delta" })
        assertTrue(diff.any { it.kind == DiffLineKind.REMOVED && it.text == "beta" })
        assertTrue(diff.any { it.kind == DiffLineKind.CONTEXT && it.text == "alpha" })
    }

    @Test
    fun diffOfIdenticalTextIsAllContext() {
        val diff = TextDiff.diffLines("same\ntext", "same\ntext")
        assertTrue(diff.all { it.kind == DiffLineKind.CONTEXT })
    }
}
