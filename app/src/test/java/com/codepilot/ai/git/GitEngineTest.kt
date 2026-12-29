package com.codepilot.ai.git

import com.codepilot.ai.domain.git.GitEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GitEngineTest {

    private fun tempRepo(): File = Files.createTempDirectory("codepilot-git").toFile()

    @Test
    fun initStatusStageCommitLog() = runBlocking {
        val root = tempRepo()
        val engine = GitEngine()
        assertTrue(engine.init(root).contains("Initialized"))
        File(root, "a.txt").writeText("one\n")
        var status = engine.status(root)
        assertTrue(status.isRepository)
        assertEquals(listOf("a.txt"), status.untracked)
        engine.stage(root, listOf("a.txt"))
        status = engine.status(root)
        assertEquals(listOf("a.txt"), status.stagedPaths)
        val commitMsg = engine.commit(root, "first commit", "Tester", "t@example.com")
        assertTrue(commitMsg, commitMsg.contains("first commit"))
        val log = engine.log(root)
        assertEquals(1, log.size)
        assertEquals("first commit", log[0].message)
        assertEquals("Tester", log[0].authorName)
        assertTrue(engine.status(root).isClean)
    }

    @Test
    fun modifiedDiffAndBranches() = runBlocking {
        val root = tempRepo()
        val engine = GitEngine()
        engine.init(root)
        val f = File(root, "a.txt")
        f.writeText("alpha\n")
        engine.stage(root, listOf("a.txt"))
        engine.commit(root, "c1", "T", "t@e.c")
        f.writeText("beta\n")
        val status = engine.status(root)
        assertEquals(listOf("a.txt"), status.unstagedPaths)
        val diff = engine.diffFile(root, "a.txt", staged = false)
        assertTrue(diff, diff.contains("a.txt"))
        assertTrue(diff, diff.contains("-alpha"))
        assertTrue(diff, diff.contains("+beta"))
        engine.createBranch(root, "feature", checkout = false)
        assertTrue(engine.branches(root).any { it.name == "feature" })
        engine.checkout(root, "feature")
        assertEquals("feature", engine.currentBranch(root))
    }

    @Test
    fun commitRefusesSecretFiles() = runBlocking {
        val root = tempRepo()
        val engine = GitEngine()
        engine.init(root)
        File(root, ".env").writeText("API_KEY=supersecret")
        engine.stage(root, listOf(".env"))
        try {
            engine.commit(root, "oops", "T", "t@e.c")
            fail("commit should refuse .env")
        } catch (e: GitEngine.GitException) {
            assertTrue(e.message!!, e.message!!.contains("secret"))
        }
    }

    @Test
    fun secretNameDetection() {
        assertTrue(GitEngine.looksLikeSecret(".env"))
        assertTrue(GitEngine.looksLikeSecret("config/prod.key"))
        assertTrue(GitEngine.looksLikeSecret("~/.ssh/id_rsa"))
        assertTrue(!GitEngine.looksLikeSecret("src/Main.kt"))
        assertTrue(!GitEngine.looksLikeSecret("environment.txt"))
    }
}
