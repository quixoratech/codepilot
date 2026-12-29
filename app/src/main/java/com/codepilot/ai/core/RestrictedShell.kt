package com.codepilot.ai.core

import java.io.File

/**
 * Restricted local command interpreter (Part 5C "LOCAL").
 *
 * This is intentionally NOT a Linux distribution and never executes arbitrary
 * shell syntax: it recognises a tiny whitelist (pwd, ls, cat, grep, find) with
 * simple whitespace-separated arguments, rejects shell metacharacters, and
 * confines every path to the project root via [PathSafety]. Full terminal /
 * remote Linux execution arrives in Phase 3 through an ExecutionProvider.
 */
object RestrictedShell {

    private val FORBIDDEN = setOf(';', '&', '|', '>', '<', '$', '`', '\n', '\r', '\\')

    fun execute(projectRoot: File, commandLine: String): String {
        val line = commandLine.trim()
        if (line.isEmpty()) return ""
        if (line.any { it in FORBIDDEN }) {
            return "Rejected: shell metacharacters are not allowed in the local interpreter."
        }
        val parts = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val command = parts[0].lowercase()
        val args = parts.drop(1)
        val root = projectRoot.canonicalFile

        return try {
            when (command) {
                "pwd" -> root.path
                "ls" -> {
                    val target = if (args.isEmpty()) root else PathSafety.resolveWithin(root, args[0])
                    when {
                        !target.exists() -> "ls: no such file or directory: ${args.getOrNull(0).orEmpty()}"
                        target.isFile -> target.name
                        else -> target.listFiles()
                            ?.filter { it.name !in PathSafety.IGNORED_NAMES }
                            ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                            ?.joinToString("\n") { if (it.isDirectory) "${it.name}/" else it.name }
                            .orEmpty()
                            .ifEmpty { "(empty)" }
                    }
                }
                "cat" -> {
                    if (args.isEmpty()) return "Usage: cat <file>"
                    val target = PathSafety.resolveWithin(root, args[0])
                    when {
                        !target.isFile -> "cat: ${args[0]}: not a file"
                        PathSafety.isBinaryFile(target) -> "cat: ${args[0]}: binary file"
                        target.length() > PathSafety.MAX_EDITABLE_FILE_BYTES -> "cat: ${args[0]}: file too large for local preview"
                        else -> target.readText(Charsets.UTF_8)
                    }
                }
                "grep" -> {
                    if (args.size < 2) return "Usage: grep <pattern> <file-or-directory>"
                    val pattern = args[0]
                    val target = PathSafety.resolveWithin(root, args[1])
                    val files = if (target.isDirectory) {
                        target.walkTopDown()
                            .onEnter { dir -> dir == target || dir.name !in PathSafety.IGNORED_NAMES }
                            .filter { it.isFile && !PathSafety.isBinaryFile(it) && it.name !in PathSafety.IGNORED_NAMES }
                            .take(200)
                    } else listOf(target)
                    val hits = mutableListOf<String>()
                    for (file in files) {
                        if (!file.isFile || file.length() > PathSafety.MAX_EDITABLE_FILE_BYTES) continue
                        val relative = PathSafety.relativeTo(root, file)
                        file.readLines(Charsets.UTF_8).forEachIndexed { index, text ->
                            if (text.contains(pattern)) hits.add("$relative:${index + 1}:$text")
                        }
                        if (hits.size >= 200) break
                    }
                    if (hits.isEmpty()) "(no matches)" else hits.joinToString("\n")
                }
                "find" -> {
                    val target = if (args.isEmpty()) root else PathSafety.resolveWithin(root, args[0])
                    if (!target.exists()) return "find: ${args.getOrNull(0).orEmpty()}: no such file or directory"
                    target.walkTopDown()
                        .onEnter { dir -> dir == target || dir.name !in PathSafety.IGNORED_NAMES }
                        .filter { it.name !in PathSafety.IGNORED_NAMES }
                        .take(500)
                        .joinToString("\n") { PathSafety.relativeTo(root, it).ifEmpty { "." } }
                }
                "help" -> "Supported local commands: pwd | ls [path] | cat <file> | grep <pattern> <path> | find [path]\n" +
                    "This is a restricted project interpreter, not a full Linux shell."
                else -> "Unsupported command: $command. Try 'help'. (Full terminal is a Phase 3 remote feature.)"
            }
        } catch (e: Exception) {
            "Error: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}
