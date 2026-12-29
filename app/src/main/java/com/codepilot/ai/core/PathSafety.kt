package com.codepilot.ai.core

import java.io.File
import java.io.IOException

/**
 * Central workspace-sandboxing helpers (Part 8 of the master prompt).
 *
 * Every file operation that takes a user/AI-supplied relative path must go
 * through [resolveWithin] so that "..", absolute paths and symlink tricks
 * cannot escape the project root. All checks use canonical paths.
 */
object PathSafety {

    /** Files/directories never shown or exported by default. */
    val IGNORED_NAMES = setOf(".git", "node_modules", ".gradle", "build", ".codepilot.json")

    const val MAX_EDITABLE_FILE_BYTES: Long = 1_048_576L // 1 MiB cap for the text editor

    private val BINARY_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "ico", "bmp",
        "zip", "jar", "apk", "aab", "pdf", "mp3", "mp4", "wav", "ogg",
        "woff", "woff2", "ttf", "otf", "so", "o", "class", "dex"
    )

    fun extensionOf(name: String): String =
        name.substringAfterLast('.', "").lowercase()

    fun isBinaryFile(file: File): Boolean =
        extensionOf(file.name) in BINARY_EXTENSIONS

    /**
     * Resolve [relative] inside [root] and guarantee the result stays there.
     * @throws IOException if the path escapes the root or is absolute-outside.
     */
    fun resolveWithin(root: File, relative: String): File {
        val rootCanonical = root.canonicalFile
        val candidate = if (relative.isBlank()) {
            rootCanonical
        } else {
            File(rootCanonical, relative).canonicalFile
        }
        val rootPath = rootCanonical.path
        if (candidate.path != rootPath && !candidate.path.startsWith(rootPath + File.separator)) {
            throw IOException("Path escapes the workspace: $relative")
        }
        return candidate
    }

    /** Relative path of [file] under [root] using '/' separators, "" for root itself. */
    fun relativeTo(root: File, file: File): String {
        val rootPath = root.canonicalFile.path
        val path = file.canonicalFile.path
        return if (path == rootPath) "" else path.removePrefix("$rootPath${File.separator}").replace(File.separatorChar, '/')
    }

    /** A single path segment (file/folder name) must not contain separators or be . / .. */
    fun requireSafeName(name: String): String {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Name must not be blank" }
        require(trimmed != "." && trimmed != "..") { "Invalid name: $trimmed" }
        require(!trimmed.contains('/') && !trimmed.contains('\\') && !trimmed.contains('\u0000')) {
            "Name must not contain path separators: $trimmed"
        }
        return trimmed
    }

    /** Filesystem-safe slug for project directory names (ASCII letters/digits/-/_). */
    fun slugify(raw: String): String {
        val slug = raw.lowercase()
            .map { if (it.isLetterOrDigit()) it else '-' }
            .joinToString("")
            .replace(Regex("-{2,}"), "-")
            .trim('-')
        return slug.ifBlank { "project" }
    }

    /** Recursively delete [target], refusing anything outside [root]. */
    fun deleteWithin(root: File, target: File) {
        val rootCanonical = root.canonicalFile
        val targetCanonical = target.canonicalFile
        val rootPath = rootCanonical.path
        require(targetCanonical.path.startsWith(rootPath + File.separator)) {
            "Refusing to delete outside the workspace"
        }
        if (!targetCanonical.exists()) return
        // Iterative post-order walk to avoid deep-recursion surprises on long paths.
        val stack = ArrayDeque<File>()
        val ordered = mutableListOf<File>()
        stack.addLast(targetCanonical)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            ordered.add(current)
            if (current.isDirectory) {
                current.listFiles()?.forEach { stack.addLast(it) }
            }
        }
        for (file in ordered.asReversed()) {
            file.delete()
        }
    }
}
