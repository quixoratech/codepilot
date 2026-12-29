package com.codepilot.ai.domain.agent

import com.codepilot.ai.core.PathSafety
import com.codepilot.ai.core.TextSearch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.random.Random

@Serializable
data class BackupOp(
    val kind: String,
    val path: String,
    val newPath: String? = null,
    val backupRel: String? = null,
    val existedBefore: Boolean = true
)

@Serializable
data class PatchManifest(
    val patchId: String,
    val createdAt: Long,
    val ops: List<BackupOp>
)

/**
 * Pure java.io implementation of every agent file tool. No Android APIs, so it
 * is fully unit-testable on the JVM.
 *
 * Safety model:
 *  - every path goes through [PathSafety.resolveWithin] (no escapes, no symlinks out);
 *  - every mutation first copies the affected file(s) into
 *    `backupRoot/<patchId>/files/...` and writes a `manifest.json`, so
 *    [rollbackPatch] can restore the exact prior state;
 *  - reads/searches are size-capped and skip binary/ignored trees.
 */
class FileToolEngine(
    private val root: File,
    private val backupRoot: File
) {
    private val rootCanonical: File = root.canonicalFile

    init {
        require(rootCanonical.isDirectory) { "Project root is not a directory: ${root.path}" }
        backupRoot.mkdirs()
    }

    // ---------- read-only tools ----------

    fun listFiles(path: String = "", depth: Int = 3): ToolOutcome = guardText {
        val dir = resolve(path)
        require(dir.isDirectory) { "Not a directory: $path" }
        val lines = mutableListOf<String>()
        fun walk(current: File, level: Int, relPrefix: String) {
            if (lines.size >= MAX_LIST_LINES) return
            val children = current.listFiles()
                ?.filter { it.name !in PathSafety.IGNORED_NAMES }
                ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                ?: return
            for (child in children) {
                val rel = if (relPrefix.isEmpty()) child.name else "$relPrefix/${child.name}"
                lines.add("  ".repeat(level) + if (child.isDirectory) "${child.name}/" else child.name)
                if (child.isDirectory && level < depth) walk(child, level + 1, rel)
                if (lines.size >= MAX_LIST_LINES) return
            }
        }
        walk(dir, 0, PathSafety.relativeTo(rootCanonical, dir))
        if (lines.isEmpty()) "(empty directory)" else lines.joinToString("\n") +
            if (lines.size >= MAX_LIST_LINES) "\n… (truncated at $MAX_LIST_LINES entries)" else ""
    }

    fun readFile(path: String, startLine: Int = 1, maxLines: Int = 400): ToolOutcome = guardText {
        val file = resolve(path)
        require(file.isFile) { "Not a file: $path" }
        require(!PathSafety.isBinaryFile(file)) { "Binary file cannot be read as text: $path" }
        require(file.length() <= MAX_TEXT_BYTES) { "File exceeds 1 MiB tool limit: $path (use search_files)" }
        val allLines = file.readText(Charsets.UTF_8).split("\n")
        val from = (startLine - 1).coerceIn(0, allLines.size)
        val slice = allLines.drop(from).take(maxLines.coerceIn(1, 2000))
        val numbered = slice.mapIndexed { index, text -> "${from + index + 1}|$text" }
        numbered.joinToString("\n") +
            if (from + slice.size < allLines.size) "\n… (${allLines.size - from - slice.size} more line(s); call read_file with start_line=${from + slice.size + 1})" else ""
    }

    fun searchFiles(query: String, path: String = "", caseSensitive: Boolean = false): ToolOutcome = guardText {
        require(query.isNotEmpty()) { "query must not be empty" }
        val base = resolve(path)
        val files = if (base.isFile) listOf(base) else walkFiles(base)
        val hits = mutableListOf<String>()
        for (file in files) {
            if (hits.size >= MAX_SEARCH_HITS) break
            if (PathSafety.isBinaryFile(file) || file.length() > MAX_TEXT_BYTES) continue
            val rel = PathSafety.relativeTo(rootCanonical, file)
            val lines = runCatching { file.readText(Charsets.UTF_8).split("\n") }.getOrNull() ?: continue
            lines.forEachIndexed { index, text ->
                val found = if (caseSensitive) text.contains(query) else text.contains(query, ignoreCase = true)
                if (found) {
                    hits.add("$rel:${index + 1}:${text.take(240)}")
                    if (hits.size >= MAX_SEARCH_HITS) return@forEachIndexed
                }
            }
        }
        if (hits.isEmpty()) "No matches for \"$query\" under \"${path.ifBlank { "." }}\"" else hits.joinToString("\n")
    }

    fun inspectProject(): ToolOutcome = guardText {
        var fileCount = 0
        var dirCount = 0
        var totalBytes = 0L
        val byExtension = mutableMapOf<String, Int>()
        for (file in walkAll(rootCanonical)) {
            if (file.isDirectory) {
                dirCount++
            } else {
                fileCount++
                totalBytes += file.length()
                val ext = PathSafety.extensionOf(file.name).ifBlank { "(none)" }
                byExtension[ext] = (byExtension[ext] ?: 0) + 1
            }
        }
        val topLevel = rootCanonical.listFiles()
            ?.filter { it.name !in PathSafety.IGNORED_NAMES }
            ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            ?.joinToString(", ") { if (it.isDirectory) "${it.name}/" else it.name }
            .orEmpty()
        val notable = NOTABLE_FILES.filter { File(rootCanonical, it).exists() }
        buildString {
            append("Project: ${rootCanonical.name}\n")
            append("Files: $fileCount · Folders: $dirCount · Size: $totalBytes bytes\n")
            append("Top level: ${topLevel.ifBlank { "(empty)" }}\n")
            if (notable.isNotEmpty()) append("Notable files: ${notable.joinToString(", ")}\n")
            val topExt = byExtension.entries.sortedByDescending { it.value }.take(8)
            if (topExt.isNotEmpty()) {
                append("By extension: " + topExt.joinToString(", ") { "${it.key}×${it.value}" })
            }
        }
    }

    fun validateProject(): ToolOutcome = guard {
        val issues = mutableListOf<String>()
        val checked = mutableListOf<String>()
        var fileTotal = 0
        for (file in walkFiles(rootCanonical)) {
            fileTotal++
            if (file.length() > MAX_TEXT_BYTES) continue
            val ext = PathSafety.extensionOf(file.name)
            if (ext !in VALIDATABLE_EXTENSIONS) continue
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            val rel = PathSafety.relativeTo(rootCanonical, file)
            checked.add(rel)
            when (ext) {
                "json" -> {
                    val error = runCatching { Json.parseToJsonElement(text) }.exceptionOrNull()
                    if (error != null) issues.add("$rel: invalid JSON (${error.message?.take(120)})")
                }
                "html", "htm" -> {
                    val lower = text.lowercase()
                    if (lower.contains("<html") && !lower.contains("</html>")) issues.add("$rel: <html> without </html>")
                    if (lower.contains("<body") && !lower.contains("</body>")) issues.add("$rel: <body> without </body>")
                }
                "js", "ts", "jsx", "tsx", "css", "kt", "kts", "java", "py" -> {
                    val problem = balanceProblem(text, hashComments = ext == "py")
                    if (problem != null) issues.add("$rel: $problem")
                }
            }
        }
        val output = buildString {
            append("Validated $fileTotal file(s), ${checked.size} text source(s) checked.\n")
            if (issues.isEmpty()) {
                append("VALIDATION PASSED: no structural issues found in checked files.")
            } else {
                append("VALIDATION ISSUES (${issues.size}):\n")
                append(issues.take(50).joinToString("\n"))
                if (issues.size > 50) append("\n… and ${issues.size - 50} more")
            }
        }
        ToolOutcome(success = issues.isEmpty(), output = output)
    }

    /** Diff of the current file against proposed [content] (nothing is written). */
    fun generateDiff(path: String, content: String): ToolOutcome = guard {
        val file = resolve(path)
        val current = if (file.isFile) file.readText(Charsets.UTF_8) else ""
        val diff = UnifiedDiff.format(PathSafety.relativeTo(rootCanonical, file), current, content)
        if (diff.isEmpty()) {
            ToolOutcome(true, "No differences for $path")
        } else {
            ToolOutcome(true, diff, diffPreview = diff)
        }
    }

    // ---------- mutating tools (backed up, rollback-capable) ----------

    fun createFile(path: String, content: String): ToolOutcome = mutate { patchId, ops ->
        val file = resolve(path)
        require(!file.exists()) { "File already exists: $path (use edit_file to modify it)" }
        file.parentFile?.mkdirs()
        val rel = PathSafety.relativeTo(rootCanonical, file)
        ops.add(BackupOp("CREATE", rel, existedBefore = false))
        file.writeText(content, Charsets.UTF_8)
        ToolOutcome(
            success = true,
            output = "Created $path (${content.length} chars)",
            changedFiles = listOf(path),
            patchId = patchId,
            diffPreview = UnifiedDiff.format(rel, "", content).ifEmpty { null }
        )
    }

    fun editFile(path: String, oldText: String, newText: String, replaceAll: Boolean = false): ToolOutcome =
        mutate { patchId, ops ->
            val file = resolve(path)
            require(file.isFile) { "Not a file: $path" }
            require(!PathSafety.isBinaryFile(file)) { "Binary file cannot be edited as text: $path" }
            val current = file.readText(Charsets.UTF_8)
            val count = TextSearch.countMatches(current, oldText, caseSensitive = true)
            require(count > 0) { "old_text not found in $path (exact match required)" }
            require(count == 1 || replaceAll) { "old_text occurs $count times in $path; pass replace_all=true or use a longer unique context" }
            val updated = if (replaceAll) current.replace(oldText, newText) else current.replaceFirst(oldText, newText)
            val rel = PathSafety.relativeTo(rootCanonical, file)
            ops.add(BackupOp("WRITE", rel, backupRel = backupCopy(patchId, file, rel), existedBefore = true))
            file.writeText(updated, Charsets.UTF_8)
            ToolOutcome(
                success = true,
                output = "Edited $path ($count replacement(s))",
                changedFiles = listOf(path),
                patchId = patchId,
                diffPreview = UnifiedDiff.format(rel, current, updated).ifEmpty { null }
            )
        }

    fun deleteFile(path: String): ToolOutcome = mutate { patchId, ops ->
        val file = resolve(path)
        require(file.isFile) { "Not a regular file: $path (directories need delete_directory)" }
        val rel = PathSafety.relativeTo(rootCanonical, file)
        val oldText = if (!PathSafety.isBinaryFile(file) && file.length() <= MAX_TEXT_BYTES) {
            runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
        } else ""
        ops.add(BackupOp("DELETE", rel, backupRel = backupCopy(patchId, file, rel), existedBefore = true))
        require(file.delete()) { "Could not delete $path" }
        ToolOutcome(
            success = true,
            output = "Deleted $path (backup kept for rollback)",
            changedFiles = listOf(path),
            patchId = patchId,
            diffPreview = UnifiedDiff.format(rel, oldText, "").ifEmpty { null }
        )
    }

    fun deleteDirectory(path: String, recursive: Boolean = false): ToolOutcome = mutate { patchId, ops ->
        val dir = resolve(path)
        require(dir.isDirectory) { "Not a directory: $path" }
        require(PathSafety.relativeTo(rootCanonical, dir).isNotEmpty()) { "Refusing to delete the project root" }
        val rel = PathSafety.relativeTo(rootCanonical, dir)
        val children = dir.listFiles()?.toList().orEmpty()
        if (children.isNotEmpty() && !recursive) {
            throw IllegalArgumentException("Directory is not empty: $path (pass recursive=true to delete its contents)")
        }
        if (recursive) {
            for (file in walkFiles(dir)) {
                val fileRel = PathSafety.relativeTo(rootCanonical, file)
                ops.add(BackupOp("DELETE", fileRel, backupRel = backupCopy(patchId, file, fileRel), existedBefore = true))
            }
        }
        PathSafety.deleteWithin(rootCanonical, dir)
        ToolOutcome(true, "Deleted directory $path${if (recursive) " recursively" else ""} (backups kept)", listOf(path), patchId)
    }

    fun renameFile(oldPath: String, newPath: String): ToolOutcome = mutate { patchId, ops ->
        val source = resolve(oldPath)
        val destination = resolve(newPath)
        require(source.exists()) { "Source does not exist: $oldPath" }
        require(!destination.exists()) { "Destination already exists: $newPath" }
        require(PathSafety.relativeTo(rootCanonical, source).isNotEmpty()) { "Cannot rename the project root" }
        destination.parentFile?.mkdirs()
        val relOld = PathSafety.relativeTo(rootCanonical, source)
        val relNew = PathSafety.relativeTo(rootCanonical, destination)
        val backupRel = if (source.isFile) backupCopy(patchId, source, relOld) else null
        ops.add(BackupOp("RENAME", relOld, newPath = relNew, backupRel = backupRel, existedBefore = true))
        require(source.renameTo(destination)) { "Rename failed: $oldPath -> $newPath" }
        ToolOutcome(true, "Renamed $oldPath -> $newPath", listOf(oldPath, newPath), patchId)
    }

    fun createDirectory(path: String): ToolOutcome = mutate { patchId, ops ->
        val dir = resolve(path)
        if (dir.exists()) {
            require(dir.isDirectory) { "A file exists at $path" }
            return@mutate ToolOutcome(true, "Directory already exists: $path")
        }
        dir.mkdirs()
        require(dir.isDirectory) { "Could not create directory: $path" }
        val rel = PathSafety.relativeTo(rootCanonical, dir)
        ops.add(BackupOp("CREATE_DIR", rel, existedBefore = false))
        ToolOutcome(true, "Created directory $path", listOf(path), patchId)
    }

    /**
     * Apply a unified diff across one or more files. All contents are computed
     * and verified first; backups are taken before anything is written.
     */
    fun applyPatch(patchText: String): ToolOutcome = mutate { patchId, ops ->
        val paths = UnifiedDiff.patchPaths(patchText)
        require(paths.isNotEmpty()) { "Patch has no file sections" }
        val contents = mutableMapOf<String, String>()
        for (rel in paths) {
            val file = resolve(rel)
            require(!PathSafety.isBinaryFile(file)) { "Patch targets a binary file: $rel" }
            if (file.isFile) contents[rel] = file.readText(Charsets.UTF_8)
        }
        val newContents = UnifiedDiff.applyPatchToContents(contents, patchText)
        require(newContents.isNotEmpty()) { "Patch produced no changes" }
        for ((rel, newText) in newContents) {
            val file = resolve(rel)
            val existed = file.exists()
            val backupRel = if (existed && file.isFile) backupCopy(patchId, file, rel) else null
            ops.add(BackupOp(if (existed) "WRITE" else "CREATE", rel, backupRel = backupRel, existedBefore = existed))
        }
        for ((rel, newText) in newContents) {
            val file = resolve(rel)
            file.parentFile?.mkdirs()
            file.writeText(newText, Charsets.UTF_8)
        }
        ToolOutcome(
            success = true,
            output = "Applied patch to ${newContents.size} file(s): ${newContents.keys.joinToString(", ")}",
            changedFiles = newContents.keys.toList(),
            patchId = patchId,
            diffPreview = patchText.take(MAX_DIFF_PREVIEW)
        )
    }

    /** Undo one patch (and its manifest) in reverse order. */
    fun rollbackPatch(patchId: String): ToolOutcome = guard {
        require(PATCH_ID_REGEX.matches(patchId)) { "Invalid patch id: $patchId" }
        val patchDir = File(backupRoot, patchId)
        val manifestFile = File(patchDir, "manifest.json")
        require(manifestFile.isFile) { "No backup manifest for $patchId (nothing to roll back)" }
        val manifest = MANIFEST_JSON.decodeFromString(PatchManifest.serializer(), manifestFile.readText(Charsets.UTF_8))
        val results = mutableListOf<String>()
        val errors = mutableListOf<String>()
        for (op in manifest.ops.asReversed()) {
            runCatching {
                when (op.kind) {
                    "CREATE" -> {
                        val file = resolve(op.path)
                        if (file.exists()) file.delete()
                        results.add("removed created ${op.path}")
                    }
                    "CREATE_DIR" -> {
                        val dir = resolve(op.path)
                        if (dir.isDirectory && dir.listFiles().isNullOrEmpty()) dir.delete()
                        results.add("removed created dir ${op.path}")
                    }
                    "WRITE", "DELETE", "PATCH" -> {
                        val backupRel = op.backupRel ?: throw IllegalStateException("missing backup for ${op.path}")
                        val source = File(patchDir, backupRel)
                        require(source.isFile) { "backup missing for ${op.path}" }
                        val dest = resolve(op.path)
                        dest.parentFile?.mkdirs()
                        source.copyTo(dest, overwrite = true)
                        results.add("restored ${op.path}")
                    }
                    "RENAME" -> {
                        val newPath = op.newPath ?: throw IllegalStateException("rename op missing newPath")
                        val current = resolve(newPath)
                        val original = resolve(op.path)
                        when {
                            current.exists() -> {
                                original.parentFile?.mkdirs()
                                if (original.exists()) original.deleteRecursively()
                                require(current.renameTo(original)) { "could not move $newPath back" }
                            }
                            op.backupRel != null -> {
                                val source = File(patchDir, op.backupRel)
                                if (source.isFile) {
                                    original.parentFile?.mkdirs()
                                    source.copyTo(original, overwrite = true)
                                }
                            }
                        }
                        results.add("renamed $newPath back to ${op.path}")
                    }
                    else -> throw IllegalStateException("unknown backup op ${op.kind}")
                }
            }.onFailure { errors.add("${op.path}: ${it.message}") }
        }
        ToolOutcome(
            success = errors.isEmpty(),
            output = buildString {
                append("Rollback $patchId: ")
                append(results.joinToString("; ").ifEmpty { "no operations" })
                if (errors.isNotEmpty()) append("\nErrors: ${errors.joinToString("; ")}")
            }
        )
    }

    fun listPatchIds(): List<String> =
        backupRoot.listFiles()?.filter { it.isDirectory && PATCH_ID_REGEX.matches(it.name) }?.map { it.name }?.sorted().orEmpty()

    /** Raw text of a readable project file, or null when unreadable/binary/too large. */
    fun rawTextOrNull(path: String): String? {
        val file = runCatching { resolve(path) }.getOrNull() ?: return null
        if (!file.isFile || PathSafety.isBinaryFile(file) || file.length() > MAX_TEXT_BYTES) return null
        return runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    /** Human-reviewable diff for a would-be write, without applying it. */
    fun diffPreview(path: String, newContent: String?): String? {
        val file = runCatching { resolve(path) }.getOrNull() ?: return null
        val current = if (file.isFile) runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null else ""
        val proposed = newContent ?: ""
        val diff = UnifiedDiff.format(PathSafety.relativeTo(rootCanonical, file), current, proposed)
        return diff.take(MAX_DIFF_PREVIEW).ifEmpty { null }
    }

    // ---------- internals ----------

    private fun resolve(relative: String): File = PathSafety.resolveWithin(rootCanonical, relative)

    private fun walkFiles(base: File): List<File> {
        if (base.isFile) return listOf(base)
        if (!base.isDirectory) return emptyList()
        val out = mutableListOf<File>()
        base.walkTopDown()
            .onEnter { dir -> dir == base || dir.name !in PathSafety.IGNORED_NAMES }
            .forEach { if (it.isFile) out.add(it) }
        return out
    }

    private fun walkAll(base: File): List<File> {
        if (!base.exists()) return emptyList()
        val out = mutableListOf<File>()
        base.walkTopDown()
            .onEnter { dir -> dir == base || dir.name !in PathSafety.IGNORED_NAMES }
            .forEach { out.add(it) }
        return out
    }

    private fun backupCopy(patchId: String, source: File, rel: String): String {
        val backupRel = "files/$rel"
        val dest = File(backupRoot, "$patchId/$backupRel")
        dest.parentFile?.mkdirs()
        source.copyTo(dest, overwrite = true)
        return backupRel
    }

    private fun commitManifest(patchId: String, ops: List<BackupOp>) {
        if (ops.isEmpty()) return
        val dir = File(backupRoot, patchId)
        dir.mkdirs()
        val manifest = PatchManifest(patchId, System.currentTimeMillis(), ops.toList())
        File(dir, "manifest.json").writeText(MANIFEST_JSON.encodeToString(manifest), Charsets.UTF_8)
    }

    private fun rollbackOpsBestEffort(patchId: String, ops: List<BackupOp>) {
        runCatching {
            val dir = File(backupRoot, patchId)
            dir.mkdirs()
            File(dir, "manifest.json").writeText(
                MANIFEST_JSON.encodeToString(PatchManifest(patchId, System.currentTimeMillis(), ops.toList())),
                Charsets.UTF_8
            )
            rollbackPatch(patchId)
        }
    }

    /**
     * Runs a mutating body with a fresh patch id; on failure, best-effort
     * rollback of any ops already recorded, then a failure outcome.
     */
    private inline fun mutate(block: (patchId: String, ops: MutableList<BackupOp>) -> ToolOutcome): ToolOutcome {
        val patchId = newPatchId()
        val ops = mutableListOf<BackupOp>()
        return try {
            val outcome = block(patchId, ops)
            if (ops.isNotEmpty()) commitManifest(patchId, ops)
            outcome.copy(patchId = outcome.patchId ?: if (ops.isEmpty()) null else patchId)
        } catch (e: Exception) {
            if (ops.isNotEmpty()) rollbackOpsBestEffort(patchId, ops)
            ToolOutcome(false, "Error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private inline fun guard(block: () -> ToolOutcome): ToolOutcome =
        try {
            block()
        } catch (e: Exception) {
            ToolOutcome(false, "Error: ${e.message ?: e.javaClass.simpleName}")
        }

    private fun guardText(block: () -> String): ToolOutcome = guard { ToolOutcome(true, block()) }

    private fun newPatchId(): String =
        "patch-" + System.currentTimeMillis().toString(36) + "-" + Random.nextInt(1000, 9999)

    /** Brace/paren balance outside strings & comments; returns a problem description or null. */
    private fun balanceProblem(text: String, hashComments: Boolean): String? {
        var state = "code" // code | line | block | string | char | template
        var blockDepth = 0
        val stack = mutableListOf<Char>()
        val pairs = mapOf('(' to ')', '{' to '}', '[' to ']')
        val closers = mapOf(')' to '(', '}' to '{', ']' to '[')
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val next = if (i + 1 < text.length) text[i + 1] else '\u0000'
            when (state) {
                "code" -> {
                    when {
                        c == '/' && next == '/' -> { state = "line"; i++ }
                        c == '/' && next == '*' -> { state = "block"; blockDepth = 1; i++ }
                        hashComments && c == '#' -> state = "line"
                        c == '"' -> state = "string"
                        c == '\'' -> state = "char"
                        c == '`' -> state = "template"
                        c in pairs -> stack.add(c)
                        c in closers -> {
                            if (stack.isEmpty() || stack.last() != closers[c]) return "unmatched '$c'"
                            stack.removeAt(stack.lastIndex)
                        }
                    }
                }
                "line" -> if (c == '\n') state = "code"
                "block" -> {
                    if (c == '/' && next == '*') { blockDepth++; i++ }
                    else if (c == '*' && next == '/') {
                        blockDepth--; i++
                        if (blockDepth == 0) state = "code"
                    }
                }
                "string", "char", "template" -> {
                    val quote = when (state) {
                        "string" -> '"'
                        "char" -> '\''
                        else -> '`'
                    }
                    if (c == '\\') i++
                    else if (c == quote) state = "code"
                    else if (c == '\n' && state != "template") state = "code"
                }
            }
            i++
        }
        return if (stack.isEmpty()) null else "unclosed '${stack.last()}'"
    }

    private companion object {
        const val MAX_TEXT_BYTES = 1_048_576L
        const val MAX_LIST_LINES = 300
        const val MAX_SEARCH_HITS = 100
        const val MAX_DIFF_PREVIEW = 6_000
        val PATCH_ID_REGEX = Regex("""patch-[a-z0-9]+-\d{4}""")
        val VALIDATABLE_EXTENSIONS = setOf("html", "htm", "css", "js", "ts", "jsx", "tsx", "kt", "kts", "java", "py", "json")
        val NOTABLE_FILES = listOf(
            "index.html", "README.md", "build.gradle.kts", "app/build.gradle.kts",
            "settings.gradle.kts", "package.json", "requirements.txt", "pyproject.toml",
            "Cargo.toml", "go.mod", "AndroidManifest.xml", "app/src/main/AndroidManifest.xml"
        )
        val MANIFEST_JSON = Json { prettyPrint = true; ignoreUnknownKeys = true }
    }
}
