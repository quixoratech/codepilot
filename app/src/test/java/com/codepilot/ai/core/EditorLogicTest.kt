package com.codepilot.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorLogicTest {

    @Test
    fun autoCloseBracket() {
        val result = EditorLogic.applyChange("", "(", 1)
        assertEquals("()", result.text)
        assertEquals(1, result.cursor)
    }

    @Test
    fun autoCloseQuote() {
        val result = EditorLogic.applyChange("", "\"", 1)
        assertEquals("\"\"", result.text)
        assertEquals(1, result.cursor)
    }

    @Test
    fun typeOverCloserInsteadOfDuplicating() {
        // Cursor between () typing ')' should just move past it.
        val result = EditorLogic.applyChange("()", "())", 2)
        assertEquals("()", result.text)
        assertEquals(2, result.cursor)
    }

    @Test
    fun pasteIsUntouched() {
        val result = EditorLogic.applyChange("", "hello (world)", 13)
        assertEquals("hello (world)", result.text)
        assertEquals(13, result.cursor)
    }

    @Test
    fun newlineAutoIndentsAfterOpener() {
        val result = EditorLogic.applyChange("fun f() {", "fun f() {\n", 10)
        assertEquals("fun f() {\n    ", result.text)
        assertEquals(14, result.cursor)
    }

    @Test
    fun newlineBetweenPairExpands() {
        val result = EditorLogic.applyChange("()", "(\n)", 2)
        assertTrue(result.text.startsWith("(\n"))
        assertTrue(result.text.endsWith(")"))
        assertEquals(')', result.text[result.cursor])
    }

    @Test
    fun backspaceBetweenPairDeletesBoth() {
        val result = EditorLogic.applyChange("()", "(", 1)
        assertEquals("", result.text)
        assertEquals(0, result.cursor)
    }

    @Test
    fun matchingBracketSkipsNested() {
        val text = "a(b[c]d)e"
        assertEquals(1 to 7, EditorLogic.findMatchingBracket(text, 1))
        assertEquals(3 to 5, EditorLogic.findMatchingBracket(text, 5))
        assertEquals(1 to 7, EditorLogic.findMatchingBracket(text, 7))
    }

    @Test
    fun bracketsInStringsAreIgnored() {
        val text = "\"(\" + x // ) comment"
        assertTrue(EditorLogic.bracketCharPositions(text).isEmpty())
        assertTrue(EditorLogic.unbalancedBrackets(text).isEmpty())
    }

    @Test
    fun unbalancedDetection() {
        val bad = EditorLogic.unbalancedBrackets("{\n")
        assertEquals(listOf(0), bad)
        assertTrue(EditorLogic.unbalancedBrackets("{}\n").isEmpty())
    }

    @Test
    fun foldRegionsAndMapRoundTrip() {
        val text = "{\na\nb\n}"
        val folds = EditorLogic.computeFolds(text)
        assertEquals(1, folds.size)
        assertEquals(3, folds[0].hiddenLines)
        val map = EditorLogic.FoldMap(text, setOf(folds[0].startOffset))
        assertTrue(map.displayText.startsWith("{"))
        assertTrue(map.displayText.endsWith("}"))
        assertTrue(map.displayText.contains("folded"))
        for (offset in listOf(0, 1, 6, 7)) {
            assertEquals(offset, map.displayToOriginal(map.originalToDisplay(offset)))
        }
    }

    @Test
    fun diagnosticsReportProblems() {
        val diagnostics = EditorLogic.diagnose("{\nTODO fix this \n", "A.kt")
        assertTrue(diagnostics.any { it.severity == EditorLogic.Severity.ERROR })
        assertTrue(diagnostics.any { it.message.contains("TODO") })
        assertTrue(diagnostics.any { it.message.contains("Trailing") })
    }

    @Test
    fun languageDetection() {
        assertEquals(EditorLogic.EditorLanguage.KOTLIN, EditorLogic.detectLanguage("Main.kt"))
        assertEquals(EditorLogic.EditorLanguage.PYTHON, EditorLogic.detectLanguage("app.py"))
        assertEquals(EditorLogic.EditorLanguage.SHELL, EditorLogic.detectLanguage("Dockerfile"))
        assertEquals(EditorLogic.EditorLanguage.JSON, EditorLogic.detectLanguage("data.json"))
        assertEquals(EditorLogic.EditorLanguage.TEXT, EditorLogic.detectLanguage("noext"))
        assertEquals(EditorLogic.EditorLanguage.JAVASCRIPT, EditorLogic.detectLanguage("src/main.tsx"))
    }

    @Test
    fun noMatchReturnsNull() {
        assertNull(EditorLogic.findMatchingBracket("plain text", 3))
    }
}
