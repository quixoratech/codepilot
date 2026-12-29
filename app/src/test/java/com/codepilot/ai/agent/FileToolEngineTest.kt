package com.codepilot.ai.agent

import com.codepilot.ai.domain.agent.FileToolEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileToolEngineTest {

    private class Fixture {
        val root: File = Files.createTempDirectory("codepilot-agent-test").toFile()
        val backups: File = Files.createTempDirectory("codepilot-backups-test").toFile()
        val engine = FileToolEngine(root, backups)
    }

    @Test
    fun createAndRollback() {
        val f = Fixture()
        val created = f.engine.createFile("notes/hello.txt", "hello world")
        assertTrue(created.success)
        assertTrue(File(f.root, "notes/hello.txt").exists())
        val rolled = f.engine.rollbackPatch(created.patchId!!)
        assertTrue(rolled.success)
        assertFalse(File(f.root, "notes/hello.txt").exists())
    }

    @Test
    fun editRequiresUniqueMatchAndRollsBack() {
        val f = Fixture()
        File(f.root, "a.txt").writeText("one\none\ntwo")
        val ambiguous = f.engine.editFile("a.txt", "one", "1")
        assertFalse(ambiguous.success)
        val edited = f.engine.editFile("a.txt", "two", "2")
        assertTrue(edited.success)
        assertEquals("one\none\n2", File(f.root, "a.txt").readText())
        assertTrue(edited.diffPreview!!.contains("+2"))
        val rolled = f.engine.rollbackPatch(edited.patchId!!)
        assertTrue(rolled.success)
        assertEquals("one\none\ntwo", File(f.root, "a.txt").readText())
    }

    @Test
    fun deleteAndRollbackRestores() {
        val f = Fixture()
        File(f.root, "keep.txt").writeText("precious")
        val deleted = f.engine.deleteFile("keep.txt")
        assertTrue(deleted.success)
        assertFalse(File(f.root, "keep.txt").exists())
        assertTrue(f.engine.rollbackPatch(deleted.patchId!!).success)
        assertEquals("precious", File(f.root, "keep.txt").readText())
    }

    @Test
    fun renameAndRollbackRestoresPath() {
        val f = Fixture()
        File(f.root, "old-name.txt").writeText("data")
        val renamed = f.engine.renameFile("old-name.txt", "sub/new-name.txt")
        assertTrue(renamed.success)
        assertTrue(File(f.root, "sub/new-name.txt").exists())
        assertTrue(f.engine.rollbackPatch(renamed.patchId!!).success)
        assertTrue(File(f.root, "old-name.txt").exists())
        assertFalse(File(f.root, "sub/new-name.txt").exists())
    }

    @Test
    fun applyPatchThenRollbackRestoresBothFiles() {
        val f = Fixture()
        File(f.root, "x.txt").writeText("keep\nold")
        File(f.root, "y.txt").writeText("hello")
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
        val applied = f.engine.applyPatch(patch)
        assertTrue(applied.success)
        assertEquals("keep\nnew", File(f.root, "x.txt").readText())
        assertEquals("hello\nworld", File(f.root, "y.txt").readText())
        assertTrue(f.engine.rollbackPatch(applied.patchId!!).success)
        assertEquals("keep\nold", File(f.root, "x.txt").readText())
        assertEquals("hello", File(f.root, "y.txt").readText())
    }

    @Test
    fun traversalIsRejected() {
        val f = Fixture()
        val outcome = f.engine.createFile("../escape.txt", "nope")
        assertFalse(outcome.success)
        val read = f.engine.readFile("../../etc/passwd")
        assertFalse(read.success)
    }

    @Test
    fun generateDiffWritesNothing() {
        val f = Fixture()
        File(f.root, "a.txt").writeText("before")
        val outcome = f.engine.generateDiff("a.txt", "after")
        assertTrue(outcome.success)
        assertTrue(outcome.output.contains("-before"))
        assertEquals("before", File(f.root, "a.txt").readText())
    }

    @Test
    fun validateDetectsBraceMismatchAndPassesWhenFixed() {
        val f = Fixture()
        File(f.root, "app.js").writeText("function f() { return 1;")
        val bad = f.engine.validateProject()
        assertFalse(bad.success)
        assertTrue(bad.output.contains("app.js"))
        File(f.root, "app.js").writeText("function f() { return 1; }")
        assertTrue(f.engine.validateProject().success)
    }

    @Test
    fun searchAndInspect() {
        val f = Fixture()
        File(f.root, "index.html").writeText("<p>needle</p>")
        File(f.root, "src").mkdir()
        File(f.root, "src/app.js").writeText("// needle here")
        val search = f.engine.searchFiles("needle")
        assertTrue(search.success)
        assertTrue(search.output.contains("index.html:1:"))
        assertTrue(search.output.contains("src/app.js:1:"))
        val inspect = f.engine.inspectProject()
        assertTrue(inspect.output.contains("index.html"))
    }
}
