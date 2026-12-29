package com.codepilot.ai.core

/** Pure text utilities shared by the editor, search/replace and the diff viewer. No Android deps. */
object TextSearch {

    fun countMatches(text: String, query: String, caseSensitive: Boolean): Int {
        if (query.isEmpty()) return 0
        val haystack = if (caseSensitive) text else text.lowercase()
        val needle = if (caseSensitive) query else query.lowercase()
        var count = 0
        var index = 0
        while (true) {
            val found = haystack.indexOf(needle, index)
            if (found < 0) break
            count++
            index = found + needle.length.coerceAtLeast(1)
        }
        return count
    }

    fun replaceAll(text: String, query: String, replacement: String, caseSensitive: Boolean): Pair<String, Int> {
        if (query.isEmpty()) return text to 0
        return if (caseSensitive) {
            val count = countMatches(text, query, true)
            text.replace(query, replacement) to count
        } else {
            // Manual scan so replacement text is inserted literally and matches keep original casing rules.
            val lowerText = text.lowercase()
            val lowerQuery = query.lowercase()
            val out = StringBuilder()
            var index = 0
            var count = 0
            while (index <= text.length - query.length) {
                val found = lowerText.indexOf(lowerQuery, index)
                if (found < 0) break
                out.append(text, index, found)
                out.append(replacement)
                count++
                index = found + query.length
            }
            if (count == 0) return text to 0
            out.append(text, index, text.length)
            out.toString() to count
        }
    }
}

enum class DiffLineKind { CONTEXT, REMOVED, ADDED }

data class DiffLine(val kind: DiffLineKind, val text: String)

/** Minimal LCS-based line diff. Fine for editor-sized files; capped by the 1 MiB editor limit. */
object TextDiff {

    fun diffLines(oldText: String, newText: String): List<DiffLine> {
        val oldLines = oldText.split("\n")
        val newLines = newText.split("\n")
        val n = oldLines.size
        val m = newLines.size
        // LCS table is O(n*m): for pathological many-line files on a 3 GB
        // device, fall back to a coarse whole-file diff instead of allocating
        // a huge Int table.
        if (n.toLong() * m.toLong() > 4_000_000L) {
            val coarse = mutableListOf<DiffLine>()
            oldLines.forEach { coarse.add(DiffLine(DiffLineKind.REMOVED, it)) }
            newLines.forEach { coarse.add(DiffLine(DiffLineKind.ADDED, it)) }
            return coarse
        }
        // LCS lengths table (IntArray rows to keep allocation modest on low-RAM devices).
        val lcs = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                lcs[i][j] = if (oldLines[i] == newLines[j]) {
                    1 + lcs[i + 1][j + 1]
                } else {
                    maxOf(lcs[i + 1][j], lcs[i][j + 1])
                }
            }
        }
        val out = mutableListOf<DiffLine>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                oldLines[i] == newLines[j] -> { out.add(DiffLine(DiffLineKind.CONTEXT, oldLines[i])); i++; j++ }
                lcs[i + 1][j] >= lcs[i][j + 1] -> { out.add(DiffLine(DiffLineKind.REMOVED, oldLines[i])); i++ }
                else -> { out.add(DiffLine(DiffLineKind.ADDED, newLines[j])); j++ }
            }
        }
        while (i < n) { out.add(DiffLine(DiffLineKind.REMOVED, oldLines[i])); i++ }
        while (j < m) { out.add(DiffLine(DiffLineKind.ADDED, newLines[j])); j++ }
        return out
    }
}
