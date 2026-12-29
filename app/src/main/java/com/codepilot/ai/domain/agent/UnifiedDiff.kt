package com.codepilot.ai.domain.agent

import com.codepilot.ai.core.DiffLineKind
import com.codepilot.ai.core.TextDiff

/**
 * Unified-diff formatting and applying (pure Kotlin — no Android deps).
 *
 * [format] emits a single-hunk diff for one file (sufficient for review
 * previews and for patches our own tools generate). [applyPatchToContents]
 * parses multi-file unified diffs, verifies every context/removed line
 * against the current contents, and only then produces new contents —
 * callers write the returned map, so a patch that fails verification
 * anywhere changes nothing (all-or-nothing at compute time).
 */
object UnifiedDiff {

    fun linesOf(text: String): List<String> =
        if (text.isEmpty()) emptyList() else text.split("\n")

    /** Format a one-file unified diff (no trailing newline handling beyond line joins). */
    fun format(path: String, oldText: String, newText: String): String {
        if (oldText == newText) return ""
        val diff = TextDiff.diffLines(oldText, newText)
        val oldCount = diff.count { it.kind != DiffLineKind.ADDED }
        val newCount = diff.count { it.kind != DiffLineKind.REMOVED }
        val out = StringBuilder()
        out.append("--- a/").append(path).append('\n')
        out.append("+++ b/").append(path).append('\n')
        out.append("@@ -1,").append(oldCount).append(" +1,").append(newCount).append(" @@\n")
        for (line in diff) {
            val prefix = when (line.kind) {
                DiffLineKind.CONTEXT -> ' '
                DiffLineKind.REMOVED -> '-'
                DiffLineKind.ADDED -> '+'
            }
            out.append(prefix).append(line.text).append('\n')
        }
        return out.toString()
    }

    /** Relative paths touched by [patchText], in file order. */
    fun patchPaths(patchText: String): List<String> = parse(patchText).keys.toList()

    private data class Hunk(val oldStart: Int, val lines: List<Pair<Char, String>>)

    /**
     * Apply [patchText] to [contents] (relative path -> current text).
     * Returns relative path -> new text for changed files only.
     * @throws IllegalArgumentException if the patch is malformed or does not apply cleanly.
     */
    fun applyPatchToContents(contents: Map<String, String>, patchText: String): Map<String, String> {
        val files = parse(patchText)
        if (files.isEmpty()) throw IllegalArgumentException("Patch contains no file sections")
        val results = linkedMapOf<String, String>()
        for ((path, hunks) in files) {
            val currentText = contents[path]
            val currentLines = if (currentText == null) {
                // A creation patch must consist purely of additions.
                if (hunks.any { hunk -> hunk.lines.any { it.first == '-' || it.first == ' ' } }) {
                    throw IllegalArgumentException("Patch modifies $path but the file does not exist")
                }
                mutableListOf()
            } else {
                linesOf(currentText).toMutableList()
            }
            var offset = 0
            for (hunk in hunks) {
                var cursor = (hunk.oldStart - 1 + offset).coerceAtLeast(0)
                if (cursor > currentLines.size) {
                    throw IllegalArgumentException("Patch hunk for $path starts past end of file")
                }
                for ((kind, text) in hunk.lines) {
                    when (kind) {
                        ' ' -> {
                            if (cursor >= currentLines.size || currentLines[cursor] != text) {
                                throw IllegalArgumentException("Patch context mismatch in $path at line ${cursor + 1}")
                            }
                            cursor++
                        }
                        '-' -> {
                            if (cursor >= currentLines.size || currentLines[cursor] != text) {
                                throw IllegalArgumentException("Patch removed-line mismatch in $path at line ${cursor + 1}")
                            }
                            currentLines.removeAt(cursor)
                            offset--
                        }
                        '+' -> {
                            currentLines.add(cursor, text)
                            cursor++
                            offset++
                        }
                        else -> throw IllegalArgumentException("Unknown patch line kind '$kind' in $path")
                    }
                }
            }
            val newText = if (currentLines.isEmpty()) "" else currentLines.joinToString("\n")
            if (newText != (currentText ?: "")) {
                results[path] = newText
            }
        }
        return results
    }

    private fun parse(patchText: String): Map<String, List<Hunk>> {
        val files = linkedMapOf<String, MutableList<Hunk>>()
        var currentPath: String? = null
        var hunkStart = -1
        var hunkLines: MutableList<Pair<Char, String>>? = null

        fun flushHunk() {
            val path = currentPath
            val lines = hunkLines
            if (path != null && lines != null && hunkStart >= 0) {
                files.getOrPut(path) { mutableListOf() }.add(Hunk(hunkStart, lines.toList()))
            }
            hunkLines = null
            hunkStart = -1
        }

        for (rawLine in patchText.split("\n")) {
            val line = rawLine.trimEnd('\r')
            when {
                line.startsWith("diff --git") -> {
                    flushHunk()
                    currentPath = null
                }
                line.startsWith("--- ") -> {
                    flushHunk()
                    // Path captured from the +++ line below; keep old path as fallback.
                    currentPath = cleanPath(line.removePrefix("--- "))
                }
                line.startsWith("+++ ") -> {
                    flushHunk()
                    currentPath = cleanPath(line.removePrefix("+++ "))
                }
                line.startsWith("@@") -> {
                    flushHunk()
                    val match = Regex("""@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@""").find(line)
                        ?: throw IllegalArgumentException("Malformed hunk header: $line")
                    hunkStart = match.groupValues[1].toInt()
                    hunkLines = mutableListOf()
                }
                line.startsWith("\\") -> Unit // "\ No newline at end of file" markers are ignored.
                else -> {
                    val lines = hunkLines ?: continue
                    val path = currentPath ?: throw IllegalArgumentException("Patch content outside a file section")
                    if (line.isEmpty()) {
                        // Blank raw lines (incl. the patch's trailing newline) carry
                        // no content; a real empty context line is encoded as " ".
                        Unit
                    } else {
                        lines.add(line[0] to line.substring(1))
                    }
                    check(path.isNotEmpty())
                }
            }
        }
        flushHunk()
        return files
    }

    private fun cleanPath(raw: String): String {
        val path = raw.substringBefore('\t').trim()
        val stripped = path.removePrefix("a/").removePrefix("b/")
        require(stripped.isNotEmpty() && stripped != "/dev/null") { "Invalid patch path: $raw" }
        return stripped
    }
}
