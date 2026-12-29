package com.codepilot.ai.core

/**
 * Pure editor behaviours shared by the Compose editor (Phase 3). Everything
 * here works on plain [String] + cursor offsets so it is unit-testable on the
 * JVM without any Android/Compose types. The ViewModel translates these
 * results back into `TextFieldValue`s.
 */
object EditorLogic {

    private val OPEN_TO_CLOSE = mapOf('(' to ')', '[' to ']', '{' to '}')
    private val CLOSE_TO_OPEN = OPEN_TO_CLOSE.entries.associate { it.value to it.key }
    private val QUOTES = setOf('"', '\'', '`')

    data class EditResult(val text: String, val cursor: Int)

    /**
     * Apply smart typing on top of a raw text-field change.
     *
     * Handles, for single-character insertions only (pastes/multichar edits
     * pass through untouched):
     *  - auto-close brackets/quotes (`(` → `()` with the cursor inside),
     *  - type-over the matching closer/quote instead of duplicating it,
     *  - <Enter> between a pair expands it onto three indented lines,
     *  - auto-indent after <Enter> (copy previous indent, +1 level after an
     *    opener/`:`), and dedent when the new line starts with a closer,
     *  - Backspace between an empty pair deletes both characters.
     */
    fun applyChange(oldText: String, newText: String, newCursor: Int): EditResult {
        val inserted = diffInsertedText(oldText, newText)
            ?: return EditResult(newText, newCursor.coerceIn(0, newText.length))
        val (at, insertedText) = inserted

        // Backspace between a pair: old "(|)" -> new "()" via deleting ')' or '('.
        if (insertedText.isEmpty() && newText.length == oldText.length - 1) {
            val cursor = newCursor.coerceIn(0, newText.length)
            // Deleting one half of an EMPTY pair removes the other half too
            // (e.g. "()" with cursor inside, backspace/delete -> "").
            val deletedChar = oldText.getOrNull(at)
            if (deletedChar != null) {
                val openerBefore = oldText.getOrNull(at - 1)
                val closerAfter = oldText.getOrNull(at + 1)
                if (openerBefore != null && OPEN_TO_CLOSE[openerBefore] == deletedChar) {
                    return EditResult(newText.removeRange(at - 1, at), at - 1)
                }
                if (closerAfter != null && OPEN_TO_CLOSE[deletedChar] == closerAfter) {
                    return EditResult(newText.removeRange(at, at + 1), at)
                }
                if (deletedChar in QUOTES && (openerBefore == deletedChar || closerAfter == deletedChar)) {
                    val partnerIndex = if (openerBefore == deletedChar) at - 1 else at
                    return EditResult(newText.removeRange(partnerIndex, partnerIndex + 1), partnerIndex)
                }
            }
            val before = newText.getOrNull(cursor - 1)
            val after = newText.getOrNull(cursor)
            if (before != null && after != null && OPEN_TO_CLOSE[before] == after) {
                val cleaned = newText.removeRange(cursor - 1, cursor + 1)
                return EditResult(cleaned, cursor - 1)
            }
            if (before != null && before in QUOTES && after == before) {
                val cleaned = newText.removeRange(cursor - 1, cursor + 1)
                return EditResult(cleaned, cursor - 1)
            }
            return EditResult(newText, cursor)
        }

        if (insertedText.length != 1) return EditResult(newText, newCursor.coerceIn(0, newText.length))
        val ch = insertedText[0]
        val cursor = newCursor.coerceIn(oldText.length.coerceAtMost(newText.length), newText.length)
        val safeCursor = cursor.coerceIn(0, newText.length)

        // Type-over an existing closer/quote.
        val nextChar = newText.getOrNull(safeCursor)
        if ((ch in CLOSE_TO_OPEN || ch in QUOTES) && nextChar == ch) {
            return EditResult(oldText, (at + 1).coerceIn(0, oldText.length))
        }

        // Auto-close opener/quote.
        val closer = OPEN_TO_CLOSE[ch] ?: if (ch in QUOTES) ch else null
        if (closer != null) {
            // Don't auto-close right before a word character (e.g. typing ' in "don't").
            val following = newText.getOrNull(safeCursor)
            if (following != null && (following.isLetterOrDigit() || following == '_')) {
                return EditResult(newText, safeCursor)
            }
            val withCloser = newText.substring(0, safeCursor) + closer + newText.substring(safeCursor)
            return EditResult(withCloser, safeCursor)
        }

        // Enter: auto-indent (and pair expansion).
        if (ch == '\n') {
            return applyNewline(oldText, newText, at)
        }
        return EditResult(newText, safeCursor)
    }

    private fun applyNewline(oldText: String, newText: String, at: Int): EditResult {
        val lineStart = oldText.lastIndexOf('\n', (at - 1).coerceAtLeast(-1)) + 1
        val currentLine = oldText.substring(lineStart, at)
        val baseIndent = currentLine.takeWhile { it == ' ' || it == '\t' }
        val trimmedEnd = currentLine.trimEnd()
        val lastChar = trimmedEnd.lastOrNull()
        val extra = if (lastChar != null && (lastChar in OPEN_TO_CLOSE || lastChar == ':')) "    " else ""
        // Pair expansion: cursor was between '(' and ')' (now split by the newline).
        val afterCursor = newText.getOrNull(at + 1)
        val beforeChar = newText.getOrNull(at - 1)
        return if (beforeChar != null && afterCursor != null && OPEN_TO_CLOSE[beforeChar] == afterCursor) {
            val indent = baseIndent + extra
            val inserted = "\n$indent"
            val withIndent = newText.substring(0, at + 1) + inserted + newText.substring(at + 1)
            EditResult(withIndent, at + 1 + inserted.length)
        } else {
            val indent = baseIndent + extra
            val withIndent = newText.substring(0, at + 1) + indent + newText.substring(at + 1)
            EditResult(withIndent, at + 1 + indent.length)
        }
    }

    /** Returns (position, insertedText) when [newText] is [oldText] plus one contiguous insertion, else null. */
    fun diffInsertedText(oldText: String, newText: String): Pair<Int, String>? {
        if (newText.length < oldText.length) {
            // Pure deletion: represent as insertion of "" at the changed index.
            var i = 0
            val min = minOf(oldText.length, newText.length)
            while (i < min && oldText[i] == newText[i]) i++
            return i to ""
        }
        var prefix = 0
        val maxPrefix = minOf(oldText.length, newText.length)
        while (prefix < maxPrefix && oldText[prefix] == newText[prefix]) prefix++
        var suffix = 0
        while (suffix < maxPrefix - prefix &&
            oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
        ) {
            suffix++
        }
        val oldMiddle = oldText.substring(prefix, oldText.length - suffix)
        if (oldMiddle.isNotEmpty()) return null // replacement, not a pure insertion
        return prefix to newText.substring(prefix, newText.length - suffix)
    }

    /**
     * Find the bracket matching the one at/before [cursor]. Skips string
     * literals and line/block comments so brackets inside them don't count.
     * Returns (openIndex, closeIndex) or null.
     */
    fun findMatchingBracket(text: String, cursor: Int): Pair<Int, Int>? {
        if (text.isEmpty()) return null
        val bracketPositions = bracketCharPositions(text)
        // Prefer a bracket exactly at the cursor or just before it.
        val anchor = bracketPositions.firstOrNull { it == cursor }
            ?: bracketPositions.lastOrNull { it < cursor }
            ?: return null
        val ch = text[anchor]
        if (ch in OPEN_TO_CLOSE) {
            val close = OPEN_TO_CLOSE.getValue(ch)
            var depth = 0
            for (pos in bracketPositions) {
                if (pos < anchor) continue
                val c = text[pos]
                if (c == ch) depth++ else if (c == close) {
                    depth--
                    if (depth == 0) return anchor to pos
                }
            }
            return null
        }
        if (ch in CLOSE_TO_OPEN) {
            val open = CLOSE_TO_OPEN.getValue(ch)
            var depth = 0
            for (pos in bracketPositions.asReversed()) {
                if (pos > anchor) continue
                val c = text[pos]
                if (c == ch) depth++ else if (c == open) {
                    depth--
                    if (depth == 0) return pos to anchor
                }
            }
            return null
        }
        return null
    }

    /** Offsets of bracket characters that are not inside strings/comments. */
    fun bracketCharPositions(text: String): List<Int> {
        val out = mutableListOf<Int>()
        var i = 0
        var quote: Char? = null
        var inLineComment = false
        var inBlockComment = false
        while (i < text.length) {
            val c = text[i]
            val next = text.getOrNull(i + 1)
            when {
                inLineComment -> if (c == '\n') inLineComment = false
                inBlockComment -> if (c == '*' && next == '/') {
                    inBlockComment = false; i++
                }
                quote != null -> {
                    if (c == '\\') i++ // skip escaped char
                    else if (c == quote) quote = null
                    else if (c == '\n' && quote != '\'') quote = null // unterminated string ends at EOL (except ' char literals may span? keep simple)
                }
                c == '/' && next == '/' -> inLineComment = true
                c == '/' && next == '*' -> {
                    inBlockComment = true; i++
                }
                c == '#' && next == null -> Unit // (hash comments handled by diagnostics only; brackets in py comments are rare)
                c == '"' || c == '\'' || c == '`' -> quote = c
                c in OPEN_TO_CLOSE || c in CLOSE_TO_OPEN -> out.add(i)
            }
            i++
        }
        return out
    }

    /** Unbalanced bracket offsets (openers without closers and vice versa), ignoring strings/comments. */
    fun unbalancedBrackets(text: String): List<Int> {
        val positions = bracketCharPositions(text)
        val stack = mutableListOf<Int>()
        val bad = mutableListOf<Int>()
        for (pos in positions) {
            val c = text[pos]
            if (c in OPEN_TO_CLOSE) {
                stack.add(pos)
            } else {
                val expectedOpen = CLOSE_TO_OPEN[c]
                if (stack.isEmpty() || text[stack.last()] != expectedOpen) {
                    bad.add(pos)
                } else {
                    stack.removeAt(stack.lastIndex)
                }
            }
        }
        bad.addAll(stack)
        return bad.sorted()
    }

    // ---------------------------------------------------------------- folding

    data class FoldRegion(
        val startLine: Int,      // 0-based line containing the opener
        val endLine: Int,        // 0-based line containing the closer
        val startOffset: Int,    // offset of the opener char
        val endOffset: Int       // offset of the closer char
    ) {
        val hiddenLines: Int get() = endLine - startLine
    }

    /** Brace-based fold regions spanning at least two lines. */
    fun computeFolds(text: String): List<FoldRegion> {
        if (text.isEmpty()) return emptyList()
        val lineStarts = mutableListOf(0)
        for (i in text.indices) if (text[i] == '\n') lineStarts.add(i + 1)
        fun lineOf(offset: Int): Int {
            var lo = 0
            var hi = lineStarts.lastIndex
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (lineStarts[mid] <= offset) lo = mid else hi = mid - 1
            }
            return lo
        }
        val positions = bracketCharPositions(text).filter { text[it] == '{' }
        val closers = bracketCharPositions(text).filter { text[it] == '}' }
        val folds = mutableListOf<FoldRegion>()
        val stack = mutableListOf<Int>()
        val events = (positions.map { it to true } + closers.map { it to false }).sortedBy { it.first }
        for ((pos, isOpen) in events) {
            if (isOpen) {
                stack.add(pos)
            } else if (stack.isNotEmpty()) {
                val start = stack.removeAt(stack.lastIndex)
                val startLine = lineOf(start)
                val endLine = lineOf(pos)
                if (endLine > startLine) {
                    folds.add(FoldRegion(startLine, endLine, start, pos))
                }
            }
        }
        return folds.sortedBy { it.startOffset }
    }

    /**
     * Maps between original text offsets and the folded display text where
     * collapsed regions are elided to " … N lines folded".
     */
    class FoldMap(text: String, collapsedStarts: Set<Int>) {
        private data class Segment(val origStart: Int, val origEnd: Int, val dispStart: Int, val dispEnd: Int)

        val displayText: String
        private val segments: List<Segment>

        init {
            val folds = computeFolds(text).filter { it.startOffset in collapsedStarts }
            val builder = StringBuilder()
            val segs = mutableListOf<Segment>()
            var last = 0
            for (fold in folds) {
                if (fold.startOffset < last) continue // nested inside an already-folded region
                // Keep everything up to the end of the opener line.
                val lineEnd = text.indexOf('\n', fold.startOffset).let { if (it < 0) text.length else it }
                val endLineStart = text.lastIndexOf('\n', fold.endOffset).let { if (it < 0) 0 else it + 1 }
                if (lineEnd < last || endLineStart < lineEnd) continue
                val placeholder = " … (${fold.hiddenLines} lines folded)"
                segs.add(Segment(last, lineEnd, builder.length, builder.length + (lineEnd - last)))
                builder.append(text, last, lineEnd)
                segs.add(Segment(lineEnd, endLineStart, builder.length, builder.length + placeholder.length))
                builder.append(placeholder)
                last = endLineStart
            }
            segs.add(Segment(last, text.length, builder.length, builder.length + (text.length - last)))
            builder.append(text, last, text.length)
            segments = segs
            displayText = builder.toString()
        }

        fun originalToDisplay(offset: Int): Int {
            val clamped = offset.coerceIn(0, segments.lastOrNull()?.origEnd ?: 0)
            for (seg in segments) {
                if (clamped in seg.origStart..seg.origEnd) {
                    return (seg.dispStart + (clamped - seg.origStart)).coerceAtMost(seg.dispEnd)
                }
            }
            return displayText.length
        }

        fun displayToOriginal(offset: Int): Int {
            val clamped = offset.coerceIn(0, displayText.length)
            for (seg in segments) {
                if (clamped in seg.dispStart..seg.dispEnd) {
                    return (seg.origStart + (clamped - seg.dispStart)).coerceAtMost(seg.origEnd)
                }
            }
            return segments.lastOrNull()?.origEnd ?: 0
        }
    }

    // ------------------------------------------------------------- diagnostics

    enum class Severity { ERROR, WARNING, INFO }

    data class Diagnostic(val line: Int, val severity: Severity, val message: String)

    /**
     * Lightweight built-in diagnostics (no compiler exists on-device):
     * unbalanced brackets, trailing whitespace, TODO/FIXME notes, mixed
     * indentation and very long lines. Capped output for low-end devices.
     */
    fun diagnose(text: String, fileName: String): List<Diagnostic> {
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf<Diagnostic>()
        val lines = text.split("\n")
        val lineStarts = mutableListOf(0)
        for (i in text.indices) if (text[i] == '\n') lineStarts.add(i + 1)
        fun lineAt(offset: Int): Int {
            var line = 0
            for (idx in lineStarts.indices) {
                if (lineStarts[idx] > offset) break
                line = idx
            }
            return line
        }
        for (pos in unbalancedBrackets(text)) {
            out.add(Diagnostic(lineAt(pos) + 1, Severity.ERROR, "Unbalanced bracket '${text[pos]}'"))
            if (out.size >= 50) return out
        }
        var tabLines = 0
        var spaceLines = 0
        lines.forEachIndexed { index, line ->
            if (line.endsWith(" ") || line.endsWith("\t")) {
                out.add(Diagnostic(index + 1, Severity.WARNING, "Trailing whitespace"))
            }
            if (line.contains("TODO")) out.add(Diagnostic(index + 1, Severity.INFO, "TODO marker"))
            if (line.contains("FIXME")) out.add(Diagnostic(index + 1, Severity.WARNING, "FIXME marker"))
            if (line.length > 160) out.add(Diagnostic(index + 1, Severity.INFO, "Very long line (${line.length} chars)"))
            when {
                line.startsWith("\t") -> tabLines++
                line.startsWith("  ") -> spaceLines++
            }
            if (out.size >= 50) return out
        }
        if (tabLines > 0 && spaceLines > 0) {
            out.add(Diagnostic(1, Severity.WARNING, "Mixed tab/space indentation ($tabLines tabbed, $spaceLines space-indented lines)"))
        }
        return out.take(50)
    }

    // --------------------------------------------------------------- language

    enum class EditorLanguage(val label: String) {
        KOTLIN("Kotlin"), JAVA("Java"), JAVASCRIPT("JavaScript/TypeScript"),
        PYTHON("Python"), HTML("HTML"), CSS("CSS"), JSON("JSON"),
        MARKDOWN("Markdown"), SHELL("Shell"), TEXT("Plain text")
    }

    fun detectLanguage(fileName: String): EditorLanguage {
        val name = fileName.substringAfterLast('/').substringAfterLast('\\').lowercase()
        return when {
            name == "dockerfile" || name.startsWith("dockerfile.") -> EditorLanguage.SHELL
            name == "makefile" || name == "cmakelists.txt" -> EditorLanguage.SHELL
            '.' !in name -> EditorLanguage.TEXT
            else -> when (name.substringAfterLast('.')) {
                "kt", "kts" -> EditorLanguage.KOTLIN
                "java" -> EditorLanguage.JAVA
                "js", "ts", "jsx", "tsx", "mjs", "cjs" -> EditorLanguage.JAVASCRIPT
                "py", "pyw" -> EditorLanguage.PYTHON
                "html", "htm", "xml", "svg" -> EditorLanguage.HTML
                "css", "scss", "less" -> EditorLanguage.CSS
                "json" -> EditorLanguage.JSON
                "md", "markdown" -> EditorLanguage.MARKDOWN
                "sh", "bash", "zsh" -> EditorLanguage.SHELL
                else -> EditorLanguage.TEXT
            }
        }
    }
}
