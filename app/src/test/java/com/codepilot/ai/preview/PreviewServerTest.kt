package com.codepilot.ai.preview

import com.codepilot.ai.domain.preview.PreviewServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files

class PreviewServerTest {

    private fun get(url: String): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 5_000
        conn.readTimeout = 5_000
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.readBytes()?.toString(Charsets.UTF_8).orEmpty()
        conn.disconnect()
        return code to body
    }

    @Test
    fun servesIndexAndSiblings() {
        val root = Files.createTempDirectory("codepilot-preview").toFile()
        File(root, "index.html").writeText("<h1>Hello</h1>")
        File(root, "style.css").writeText("body{color:red}")
        val server = PreviewServer()
        try {
            val base = server.start(root)
            assertTrue(server.isRunning)
            val (code, body) = get(base)
            assertEquals(200, code)
            assertTrue(body.contains("Hello"))
            val (cssCode, css) = get(base + "style.css")
            assertEquals(200, cssCode)
            assertTrue(css.contains("color:red"))
        } finally {
            server.stop()
        }
        assertEquals(false, server.isRunning)
    }

    @Test
    fun missingFileIs404AndTraversalIsForbidden() {
        val root = Files.createTempDirectory("codepilot-preview").toFile()
        File(root, "index.html").writeText("ok")
        val outside = File(root.parentFile, "secret-${System.nanoTime()}.txt")
        outside.writeText("secret")
        val server = PreviewServer()
        try {
            val base = server.start(root)
            assertEquals(404, get(base + "nope.html").first)
            val traversal = get(base + "%2e%2e/" + outside.name)
            assertTrue("expected 403/404 but got ${traversal.first}", traversal.first == 403 || traversal.first == 404)
            assertTrue(!traversal.second.contains("secret"))
        } finally {
            server.stop()
            outside.delete()
        }
    }

    @Test
    fun missingIndexIsHonestStartupError() {
        val root = Files.createTempDirectory("codepilot-preview-empty").toFile()
        val server = PreviewServer()
        try {
            server.start(root)
            fail("start() should reject a project without index.html")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!, e.message!!.contains("index.html"))
        } finally {
            server.stop()
        }
    }
}
