package com.codepilot.ai.domain.service

import android.content.Context
import com.codepilot.ai.core.PathSafety
import com.codepilot.ai.domain.model.FileEntry
import com.codepilot.ai.domain.model.ProjectInfo
import com.codepilot.ai.domain.model.ProjectTemplate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * All local project/file operations. Runs on IO, confines every path to
 * filesDir/projects/<project> via [PathSafety], and streams ZIP export so a
 * large project on 3 GB RAM is never loaded fully into memory.
 */
data class ProjectSearchHit(
    val relativePath: String,
    val line: Int,
    val column: Int,
    val snippet: String
)

class ProjectFileService(context: Context) {

    private val appContext = context.applicationContext
    val projectsRoot: File = File(appContext.filesDir, "projects").apply { mkdirs() }

    val exportsDir: File = File(appContext.cacheDir, "exports").apply { mkdirs() }

    private fun projectDir(directoryName: String): File {
        val dir = PathSafety.resolveWithin(projectsRoot, PathSafety.requireSafeName(directoryName))
        dir.mkdirs()
        return dir
    }

    suspend fun createProject(name: String, template: ProjectTemplate): ProjectInfo = withContext(Dispatchers.IO) {
        val displayName = name.trim().ifBlank { "Untitled project" }
        val id = "${PathSafety.slugify(displayName)}-${System.currentTimeMillis().toString(36)}"
        val dir = projectDir(id)
        val now = System.currentTimeMillis()

        when (template) {
            ProjectTemplate.WEB -> {
                File(dir, "index.html").writeText(WEB_INDEX_HTML)
                File(dir, "style.css").writeText(WEB_STYLE_CSS)
                File(dir, "script.js").writeText(WEB_SCRIPT_JS)
            }
            ProjectTemplate.NOTES -> {
                File(dir, "README.md").writeText("# $displayName\n\nCreated with CodePilot AI (Phase 1 local IDE).\n")
                File(dir, "Main.kt").writeText("fun main() {\n    println(\"Hello from CodePilot AI\")\n}\n")
            }
            ProjectTemplate.EMPTY -> {
                File(dir, "README.md").writeText("# $displayName\n\nCreated with CodePilot AI (Phase 1 local IDE).\n")
            }
        }
        writeMetadata(dir, id, displayName, now)
        ProjectInfo(
            id = id,
            name = displayName,
            directoryName = id,
            rootPath = dir.absolutePath,
            createdAt = now,
            lastOpenedAt = now,
            fileCount = countFiles(dir)
        )
    }

    /** Scan projectsRoot for project folders (survives Room DB loss). */
    suspend fun listProjectsOnDisk(): List<ProjectInfo> = withContext(Dispatchers.IO) {
        projectsRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir ->
                val meta = readMetadata(dir)
                val id = meta?.optString("id")?.takeIf { it.isNotBlank() } ?: dir.name
                val name = meta?.optString("name")?.takeIf { it.isNotBlank() } ?: dir.name
                val created = meta?.optLong("createdAt") ?: dir.lastModified()
                ProjectInfo(
                    id = id,
                    name = name,
                    directoryName = dir.name,
                    rootPath = dir.absolutePath,
                    createdAt = created,
                    lastOpenedAt = meta?.optLong("lastOpenedAt") ?: dir.lastModified(),
                    fileCount = countFiles(dir)
                )
            }
            ?.sortedByDescending { it.lastOpenedAt }
            ?: emptyList()
    }

    suspend fun touchProject(directoryName: String) = withContext(Dispatchers.IO) {
        val dir = projectDir(directoryName)
        val meta = readMetadata(dir) ?: return@withContext
        meta.put("lastOpenedAt", System.currentTimeMillis())
        writeMetadataObject(dir, meta)
    }

    suspend fun deleteProject(directoryName: String) = withContext(Dispatchers.IO) {
        val dir = PathSafety.resolveWithin(projectsRoot, PathSafety.requireSafeName(directoryName))
        if (dir.exists()) PathSafety.deleteWithin(projectsRoot, dir)
    }

    suspend fun loadTree(projectDirectoryName: String): List<FileEntry> = withContext(Dispatchers.IO) {
        val root = projectDir(projectDirectoryName)
        buildEntries(root, root, depth = 0)
    }

    fun countFiles(root: File): Int {
        if (!root.exists()) return 0
        var count = 0
        root.walkTopDown()
            .onEnter { dir -> dir == root || dir.name !in PathSafety.IGNORED_NAMES }
            .forEach { file ->
                if (file.isFile && file.name !in PathSafety.IGNORED_NAMES) count++
            }
        return count
    }

    suspend fun createFile(projectDirectoryName: String, parentRelative: String, name: String): FileEntry =
        withContext(Dispatchers.IO) {
            val root = projectDir(projectDirectoryName)
            val parent = PathSafety.resolveWithin(root, parentRelative)
            require(parent.isDirectory) { "Parent is not a folder" }
            val target = PathSafety.resolveWithin(root, joinRelative(PathSafety.relativeTo(root, parent), PathSafety.requireSafeName(name)))
            require(!target.exists()) { "Already exists: ${target.name}" }
            target.createNewFile()
            entryFor(root, target)
        }

    suspend fun createFolder(projectDirectoryName: String, parentRelative: String, name: String): FileEntry =
        withContext(Dispatchers.IO) {
            val root = projectDir(projectDirectoryName)
            val parent = PathSafety.resolveWithin(root, parentRelative)
            require(parent.isDirectory) { "Parent is not a folder" }
            val target = PathSafety.resolveWithin(root, joinRelative(PathSafety.relativeTo(root, parent), PathSafety.requireSafeName(name)))
            require(!target.exists()) { "Already exists: ${target.name}" }
            require(target.mkdir()) { "Could not create folder" }
            entryFor(root, target)
        }

    suspend fun rename(projectDirectoryName: String, relativePath: String, newName: String) = withContext(Dispatchers.IO) {
        val root = projectDir(projectDirectoryName)
        val target = PathSafety.resolveWithin(root, relativePath)
        require(target.exists()) { "Item no longer exists" }
        require(relativePath.isNotBlank()) { "Cannot rename the project root" }
        val destination = PathSafety.resolveWithin(root, joinRelative(PathSafety.relativeTo(root, target.parentFile ?: root), PathSafety.requireSafeName(newName)))
        require(!destination.exists()) { "Already exists: ${destination.name}" }
        require(target.renameTo(destination)) { "Rename failed" }
    }

    suspend fun deleteEntry(projectDirectoryName: String, relativePath: String) = withContext(Dispatchers.IO) {
        val root = projectDir(projectDirectoryName)
        val target = PathSafety.resolveWithin(root, relativePath)
        require(relativePath.isNotBlank()) { "Cannot delete the project root here" }
        PathSafety.deleteWithin(root, target)
    }

    /** Read a text file for editing, with binary/size guards. */
    suspend fun readText(projectDirectoryName: String, relativePath: String): String = withContext(Dispatchers.IO) {
        val root = projectDir(projectDirectoryName)
        val target = PathSafety.resolveWithin(root, relativePath)
        require(target.isFile) { "Not a file: $relativePath" }
        require(!PathSafety.isBinaryFile(target)) { "Binary files cannot be edited as text: ${target.name}" }
        require(target.length() <= PathSafety.MAX_EDITABLE_FILE_BYTES) {
            "File is larger than 1 MiB and cannot be opened in the Phase 1 editor: ${target.name}"
        }
        decodeTextStrict(target.readBytes(), target.name)
    }

    /**
     * Strict UTF-8 decoding (Phase 3): malformed input raises an honest,
     * user-readable error instead of silently inserting U+FFFD replacements.
     * A UTF-8 BOM is stripped. Writes always use plain UTF-8 (no BOM).
     */
    fun decodeTextStrict(bytes: ByteArray, displayName: String): String {
        val body = if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) bytes.copyOfRange(3, bytes.size) else bytes
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(body)).toString()
        } catch (e: Exception) {
            throw IOException(
                "$displayName is not valid UTF-8 text and cannot be opened in the editor. " +
                    "It may be a binary file or use another encoding."
            )
        }
    }

    suspend fun writeText(projectDirectoryName: String, relativePath: String, content: String) = withContext(Dispatchers.IO) {
        val root = projectDir(projectDirectoryName)
        val target = PathSafety.resolveWithin(root, relativePath)
        require(target.isFile) { "Not a file: $relativePath" }
        target.writeText(content, Charsets.UTF_8)
    }

    /**
     * Move a file/folder inside the project (Phase 3 explorer). [destRelative]
     * is the full destination path (parent must exist or be creatable).
     * Refuses overwrites and moving a folder into itself.
     */
    suspend fun move(projectDirectoryName: String, relativePath: String, destRelative: String): FileEntry =
        withContext(Dispatchers.IO) {
            val root = projectDir(projectDirectoryName)
            val source = PathSafety.resolveWithin(root, relativePath)
            require(source.exists()) { "Nothing to move: $relativePath" }
            require(source.canonicalFile.path != root.canonicalFile.path) { "Cannot move the project root" }
            val dest = PathSafety.resolveWithin(root, destRelative)
            require(!dest.exists()) { "Destination already exists: $destRelative" }
            val relSource = PathSafety.relativeTo(root, source)
            val relDest = PathSafety.relativeTo(root, dest)
            require(!(source.isDirectory && relDest.startsWith("$relSource/"))) {
                "Cannot move a folder into itself"
            }
            dest.parentFile?.mkdirs()
            val moved = source.renameTo(dest) || try {
                if (source.isDirectory) {
                    source.copyRecursively(dest, overwrite = false)
                } else {
                    source.copyTo(dest, overwrite = false)
                }
                true
            } catch (e: Exception) {
                false
            }
            require(moved) { "Move failed (cross-filesystem copy may have partially run — check the explorer)" }
            if (dest.exists() && source.exists() && source.canonicalFile.path != dest.canonicalFile.path) {
                // renameTo failed path: copy succeeded, remove the original.
                try { PathSafety.deleteWithin(root, source) } catch (_: Exception) { }
            }
            entryFor(root, dest)
        }

    /** Bounded project-wide text search for the Phase 3 editor search panel. */
    suspend fun searchText(
        projectDirectoryName: String,
        query: String,
        caseSensitive: Boolean = true,
        maxResults: Int = 200
    ): List<ProjectSearchHit> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val root = projectDir(projectDirectoryName)
        val needle = if (caseSensitive) query else query.lowercase()
        val hits = mutableListOf<ProjectSearchHit>()
        root.walkTopDown()
            .onEnter { dir -> dir == root || dir.name !in PathSafety.IGNORED_NAMES }
            .filter { it.isFile && !PathSafety.isBinaryFile(it) && it.name !in PathSafety.IGNORED_NAMES }
            .take(2_000)
            .forEach { file ->
                if (hits.size >= maxResults) return@forEach
                if (file.length() > PathSafety.MAX_EDITABLE_FILE_BYTES) return@forEach
                val text = try {
                    decodeTextStrict(file.readBytes(), file.name)
                } catch (_: Exception) {
                    return@forEach
                }
                text.lineSequence().forEachIndexed { index, line ->
                    val haystack = if (caseSensitive) line else line.lowercase()
                    val at = haystack.indexOf(needle)
                    if (at >= 0 && hits.size < maxResults) {
                        hits.add(
                            ProjectSearchHit(
                                relativePath = PathSafety.relativeTo(root, file),
                                line = index + 1,
                                column = at + 1,
                                snippet = line.trim().take(160)
                            )
                        )
                    }
                }
            }
        hits
    }

    /** index.html content + its file:// base URL for the preview WebView, or null. */
    suspend fun readPreview(projectDirectoryName: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        val root = projectDir(projectDirectoryName)
        val index = File(root, "index.html")
        if (!index.isFile) return@withContext null
        val baseUrl = root.toURI().toString()
        baseUrl to index.readText(Charsets.UTF_8)
    }

    suspend fun exportZip(project: ProjectInfo): File = withContext(Dispatchers.IO) {
        val root = PathSafety.resolveWithin(projectsRoot, PathSafety.requireSafeName(project.directoryName))
        require(root.isDirectory) { "Project folder is missing" }
        val zipFile = File(exportsDir, "${PathSafety.slugify(project.name)}.zip")
        if (zipFile.exists()) zipFile.delete()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zip ->
            root.walkTopDown()
                .onEnter { dir -> dir == root || dir.name !in PathSafety.IGNORED_NAMES }
                .filter { it.name !in PathSafety.IGNORED_NAMES && it.path != root.path }
                .forEach { file ->
                    val entryName = PathSafety.relativeTo(root, file) + if (file.isDirectory) "/" else ""
                    zip.putNextEntry(ZipEntry(entryName))
                    if (file.isFile) {
                        BufferedInputStream(FileInputStream(file)).use { input ->
                            input.copyTo(zip, bufferSize = 16 * 1024)
                        }
                    }
                    zip.closeEntry()
                }
        }
        zipFile
    }

    /** Absolute path helper used by the restricted local shell. */
    fun projectRootFile(directoryName: String): File =
        PathSafety.resolveWithin(projectsRoot, PathSafety.requireSafeName(directoryName))

    /** Join a parent relative path ("" for root) with a safe single name. */
    private fun joinRelative(parentRelative: String, name: String): String =
        if (parentRelative.isBlank()) name else "$parentRelative/$name"

    private fun entryFor(root: File, file: File): FileEntry = FileEntry(
        name = file.name,
        relativePath = PathSafety.relativeTo(root, file),
        isDirectory = file.isDirectory,
        sizeBytes = if (file.isFile) file.length() else 0L
    )

    private fun buildEntries(root: File, dir: File, depth: Int): List<FileEntry> {
        if (depth > 24) return emptyList() // safety cap for pathological trees
        val children = dir.listFiles()
            ?.filter { it.name !in PathSafety.IGNORED_NAMES }
            ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            ?: return emptyList()
        return children.map { child ->
            FileEntry(
                name = child.name,
                relativePath = PathSafety.relativeTo(root, child),
                isDirectory = child.isDirectory,
                sizeBytes = if (child.isFile) child.length() else 0L,
                children = if (child.isDirectory) buildEntries(root, child, depth + 1) else emptyList()
            )
        }
    }

    private fun metadataFile(dir: File) = File(dir, ".codepilot.json")

    private fun readMetadata(dir: File): JSONObject? = try {
        val file = metadataFile(dir)
        if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else null
    } catch (_: Exception) {
        null
    }

    private fun writeMetadata(dir: File, id: String, name: String, createdAt: Long) {
        val meta = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("createdAt", createdAt)
            .put("lastOpenedAt", createdAt)
            .put("generator", "CodePilot AI Phase 1 (${UUID.randomUUID()})")
        writeMetadataObject(dir, meta)
    }

    private fun writeMetadataObject(dir: File, meta: JSONObject) {
        try {
            metadataFile(dir).writeText(meta.toString(2), Charsets.UTF_8)
        } catch (_: IOException) {
            // Metadata is a convenience cache; the folder itself remains usable.
        }
    }

    private companion object {
        val WEB_INDEX_HTML = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>CodePilot AI — Hello</title>
              <link rel="stylesheet" href="style.css">
            </head>
            <body>
              <main class="card">
                <h1>Hello from CodePilot AI</h1>
                <p>Edit this project in the local editor, then tap Preview to reload.</p>
                <button id="tap">Tap me</button>
                <p id="out"></p>
              </main>
              <script src="script.js"></script>
            </body>
            </html>
        """.trimIndent() + "\n"

        val WEB_STYLE_CSS = """
            body { font-family: system-ui, sans-serif; background: #0b0714; color: #ece7ff; margin: 24px; }
            .card { max-width: 560px; margin: 0 auto; padding: 24px; border-radius: 16px; background: #1b1230; }
            button { background: #7c3aed; color: white; border: 0; padding: 10px 18px; border-radius: 999px; }
        """.trimIndent() + "\n"

        val WEB_SCRIPT_JS = """
            document.getElementById('tap').addEventListener('click', function () {
              document.getElementById('out').textContent = 'JavaScript preview works.';
            });
        """.trimIndent() + "\n"
    }
}
