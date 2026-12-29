package com.codepilot.ai.core

import java.io.File

/**
 * Restricted local command interpreter (Part 5C "LOCAL", extended in Phase 3).
 *
 * This is intentionally NOT a Linux distribution and never executes arbitrary
 * shell syntax: it recognises a fixed whitelist of project-file commands with
 * simple whitespace-separated arguments, rejects shell metacharacters, and
 * confines every path to the project root via [PathSafety]. State is just a
 * current working directory (relative to the root); the Phase 3 terminal UI
 * owns history/rendering and routes `python`/`node`/`git` specially (see
 * domain/terminal). Heavy/real Linux workloads belong to the optional remote
 * SSH mode — nothing here pretends otherwise.
 */
object RestrictedShell {

    private val FORBIDDEN = setOf(';', '&', '|', '>', '<', '$', '`', '\n', '\r', '\\')

    data class ShellResult(val cwdRelative: String, val output: String, val exitCode: Int)

    /** Phase 1 stateless API, preserved: runs at the project root. */
    fun execute(projectRoot: File, commandLine: String): String =
        executeSession(projectRoot, "", commandLine).output

    /**
     * Run one command in a session whose cwd is [cwdRelative] ("" = root).
     * Returns the (possibly changed) cwd, captured output and an exit code
     * (0 ok, 1 operation failed/unsupported, 2 usage or safety rejection).
     */
    fun executeSession(projectRoot: File, cwdRelative: String, commandLine: String): ShellResult {
        val line = commandLine.trim()
        if (line.isEmpty()) return ShellResult(cwdRelative, "", 0)
        if (line.any { it in FORBIDDEN }) {
            return ShellResult(cwdRelative, "Rejected: shell metacharacters are not allowed in the local interpreter.", 2)
        }
        val parts = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val command = parts[0].lowercase()
        val args = parts.drop(1)
        val root = projectRoot.canonicalFile
        val cwd = try {
            PathSafety.resolveWithin(root, cwdRelative)
        } catch (e: Exception) {
            root
        }
        var newCwd = cwdRelative

        fun resolve(arg: String): File {
            val base = if (File(arg).isAbsolute) root else cwd
            val candidate = File(base, arg).canonicalFile
            val rootPath = root.path
            if (candidate.path != rootPath && !candidate.path.startsWith(rootPath + File.separator)) {
                throw IllegalArgumentException("Path escapes the workspace: $arg")
            }
            return candidate
        }

        fun textOf(file: File): String {
            require(file.isFile) { "Not a file: ${file.name}" }
            require(!PathSafety.isBinaryFile(file)) { "Binary file: ${file.name}" }
            require(file.length() <= PathSafety.MAX_EDITABLE_FILE_BYTES) { "File too large for local terminal: ${file.name}" }
            return file.readText(Charsets.UTF_8)
        }

        val result: Pair<String, Int> = try {
            when (command) {
                "pwd" -> cwd.path to 0
                "cd" -> {
                    if (args.isEmpty()) {
                        newCwd = ""
                        root.path to 0
                    } else {
                        val target = resolve(args[0])
                        when {
                            !target.exists() -> "cd: no such file or directory: ${args[0]}" to 1
                            !target.isDirectory -> "cd: not a directory: ${args[0]}" to 1
                            else -> {
                                newCwd = PathSafety.relativeTo(root, target)
                                target.path to 0
                            }
                        }
                    }
                }
                "ls" -> {
                    val target = if (args.isEmpty()) cwd else resolve(args[0])
                    when {
                        !target.exists() -> "ls: no such file or directory: ${args.getOrNull(0).orEmpty()}" to 1
                        target.isFile -> target.name to 0
                        else -> (target.listFiles()
                            ?.filter { it.name !in PathSafety.IGNORED_NAMES }
                            ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                            ?.joinToString("\n") { if (it.isDirectory) "${it.name}/" else it.name }
                            .orEmpty()
                            .ifEmpty { "(empty)" }) to 0
                    }
                }
                "cat" -> {
                    if (args.isEmpty()) return ShellResult(cwdRelative, "Usage: cat <file>", 2)
                    val target = resolve(args[0])
                    when {
                        !target.isFile -> "cat: ${args[0]}: not a file" to 1
                        PathSafety.isBinaryFile(target) -> "cat: ${args[0]}: binary file" to 1
                        target.length() > PathSafety.MAX_EDITABLE_FILE_BYTES -> "cat: ${args[0]}: file too large for local preview" to 1
                        else -> target.readText(Charsets.UTF_8) to 0
                    }
                }
                "echo" -> args.joinToString(" ") to 0
                "grep" -> {
                    if (args.size < 2) return ShellResult(cwdRelative, "Usage: grep <pattern> <file-or-directory>", 2)
                    val pattern = args[0]
                    val target = resolve(args[1])
                    val files: Sequence<java.io.File> = if (target.isDirectory) {
                        target.walkTopDown()
                            .onEnter { dir -> dir == target || dir.name !in PathSafety.IGNORED_NAMES }
                            .filter { it.isFile && !PathSafety.isBinaryFile(it) && it.name !in PathSafety.IGNORED_NAMES }
                            .take(200)
                    } else sequenceOf(target)
                    val hits = mutableListOf<String>()
                    for (file in files) {
                        if (!file.isFile || file.length() > PathSafety.MAX_EDITABLE_FILE_BYTES) continue
                        val relative = PathSafety.relativeTo(root, file)
                        file.readLines(Charsets.UTF_8).forEachIndexed { index, text ->
                            if (text.contains(pattern)) hits.add("$relative:${index + 1}:$text")
                        }
                        if (hits.size >= 200) break
                    }
                    (if (hits.isEmpty()) "(no matches)" else hits.joinToString("\n")) to if (hits.isEmpty()) 1 else 0
                }
                "find" -> {
                    val target = if (args.isEmpty()) cwd else resolve(args[0])
                    if (!target.exists()) return ShellResult(cwdRelative, "find: ${args.getOrNull(0).orEmpty()}: no such file or directory", 1)
                    (target.walkTopDown()
                        .onEnter { dir -> dir == target || dir.name !in PathSafety.IGNORED_NAMES }
                        .filter { it.name !in PathSafety.IGNORED_NAMES }
                        .take(500)
                        .joinToString("\n") { PathSafety.relativeTo(root, it).ifEmpty { "." } }) to 0
                }
                "wc" -> {
                    if (args.isEmpty()) return ShellResult(cwdRelative, "Usage: wc <file>", 2)
                    val target = resolve(args[0])
                    if (!target.isFile) return ShellResult(cwdRelative, "wc: ${args[0]}: not a file", 1)
                    val text = textOf(target)
                    val lineCount = if (text.isEmpty()) 0 else text.count { it == '\n' } + if (text.endsWith("\n")) 0 else 1
                    val words = text.split(Regex("\\s+")).count { it.isNotEmpty() }
                    "$lineCount ${args[0]} (lines), $words words, ${text.length} chars" to 0
                }
                "head", "tail" -> {
                    val fileArg = args.lastOrNull()
                        ?: return ShellResult(cwdRelative, "Usage: $command [-n <count>] <file>", 2)
                    val count = if (args.size >= 3 && args[0] == "-n") args[1].toIntOrNull() ?: 10 else 10
                    val target = resolve(fileArg)
                    if (!target.isFile) return ShellResult(cwdRelative, "$command: $fileArg: not a file", 1)
                    val lines = textOf(target).split("\n")
                    val picked = if (command == "head") lines.take(count.coerceIn(0, 1000)) else lines.takeLast(count.coerceIn(0, 1000))
                    picked.joinToString("\n") to 0
                }
                "mkdir" -> {
                    if (args.isEmpty()) return ShellResult(cwdRelative, "Usage: mkdir <path>", 2)
                    val target = resolve(args[0])
                    if (target.exists()) return ShellResult(cwdRelative, "mkdir: ${args[0]}: already exists", 1)
                    target.mkdirs()
                    "Created directory ${args[0]}" to 0
                }
                "touch" -> {
                    if (args.isEmpty()) return ShellResult(cwdRelative, "Usage: touch <file>", 2)
                    val target = resolve(args[0])
                    if (target.isDirectory) return ShellResult(cwdRelative, "touch: ${args[0]}: is a directory", 1)
                    target.parentFile?.mkdirs()
                    if (!target.exists()) target.createNewFile()
                    "Touched ${args[0]}" to 0
                }
                "cp" -> {
                    if (args.size < 2) return ShellResult(cwdRelative, "Usage: cp <source-file> <dest-file>", 2)
                    val source = resolve(args[0])
                    val dest = resolve(args[1])
                    when {
                        !source.isFile -> "cp: ${args[0]}: not a file (directories need the remote terminal)" to 1
                        dest.isDirectory -> "cp: destination is a directory; name a target file" to 1
                        dest.exists() -> "cp: ${args[1]}: already exists (refusing to overwrite)" to 1
                        else -> {
                            dest.parentFile?.mkdirs()
                            source.copyTo(dest)
                            "Copied ${args[0]} -> ${args[1]}" to 0
                        }
                    }
                }
                "mv" -> {
                    if (args.size < 2) return ShellResult(cwdRelative, "Usage: mv <source> <dest>", 2)
                    val source = resolve(args[0])
                    val dest = resolve(args[1])
                    val finalDest = if (dest.isDirectory) File(dest, source.name) else dest
                    when {
                        !source.exists() -> "mv: ${args[0]}: no such file or directory" to 1
                        finalDest.exists() -> "mv: destination already exists: ${PathSafety.relativeTo(root, finalDest)}" to 1
                        PathSafety.relativeTo(root, finalDest).startsWith(PathSafety.relativeTo(root, source) + "/") &&
                            source.isDirectory -> "mv: cannot move a directory into itself" to 1
                        else -> {
                            finalDest.parentFile?.mkdirs()
                            source.renameTo(finalDest)
                            "Moved ${args[0]} -> ${PathSafety.relativeTo(root, finalDest)}" to 0
                        }
                    }
                }
                "rm" -> {
                    val confirmFlag = "--confirm" in args
                    val targetArg = args.firstOrNull { it != "--confirm" && it != "-r" && it != "-rf" }
                        ?: return ShellResult(cwdRelative, "Usage: rm [--confirm] [-r] <path>", 2)
                    if (!confirmFlag) {
                        return ShellResult(
                            cwdRelative,
                            "rm: refusing to delete '${targetArg}' without --confirm. " +
                                "Re-run as: rm --confirm $targetArg (deletion inside this project cannot be undone here; " +
                                "the agent's backed-up tools are the safer path for AI-driven changes).",
                            2
                        )
                    }
                    val target = resolve(targetArg)
                    when {
                        !target.exists() -> "rm: ${targetArg}: no such file or directory" to 1
                        target.path == root.path -> "rm: refusing to delete the project root" to 1
                        target.isDirectory && "-r" !in args && "-rf" !in args ->
                            "rm: ${targetArg}: is a directory (add -r to delete recursively)" to 1
                        target.isDirectory -> {
                            PathSafety.deleteWithin(root, target)
                            "Deleted directory $targetArg" to 0
                        }
                        else -> {
                            target.delete()
                            "Deleted $targetArg" to 0
                        }
                    }
                }
                "date" -> java.util.Date().toString() to 0
                "help" -> (HELP_TEXT) to 0
                "python", "python3" -> ("python is not available in the local ARM32 Android environment " +
                    "(no interpreter binary is packaged, by design). Use the Remote (SSH) terminal mode for Python workloads.") to 1
                "node", "npm", "npx" -> ("$command is not available locally (no Node.js runtime exists on stock ARM32 Android " +
                    "and none is packaged). Use the Remote (SSH) terminal mode, or the built-in local preview server for static sites.") to 1
                else -> "Unsupported command: $command. Try 'help'." to 1
            }
        } catch (e: Exception) {
            ("Error: ${e.message ?: e.javaClass.simpleName}") to 1
        }
        return ShellResult(newCwd, result.first, result.second)
    }

    const val HELP_TEXT =
        "Local commands (project-confined, no shell syntax):\n" +
            "  pwd | cd [path] | ls [path] | cat <file> | echo <text>\n" +
            "  grep <pattern> <path> | find [path] | wc <file>\n" +
            "  head [-n count] <file> | tail [-n count] <file>\n" +
            "  mkdir <path> | touch <file> | cp <src-file> <dst-file> | mv <src> <dst>\n" +
            "  rm --confirm [-r] <path>   (deletes only inside this project)\n" +
            "  date | help\n" +
            "Not available locally: python, node, compilers, arbitrary binaries.\n" +
            "Use the Terminal screen's Remote (SSH) mode for those."
}
