package com.codepilot.ai.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.codepilot.ai.core.PathSafety

/**
 * Lightweight offline syntax highlighter for Phase 1.
 *
 * Deliberately NOT CodeMirror/WebView: editing must stay fast and reliable on a
 * 3 GB ARM32 device. Highlighting only adds spans (never characters), so the
 * [OffsetMapping.Identity] mapping is correct and cursor/selection offsets
 * are unaffected. Supports Kotlin/Java, JS/TS, Python, HTML and CSS basics.
 */
object SyntaxHighlighter {

    val KEYWORD = Color(0xFFC792EA)
    val STRING = Color(0xFF9CCC65)
    val COMMENT = Color(0xFF7E7A99)
    val NUMBER = Color(0xFFF78C6C)
    val TYPE = Color(0xFF4DD0E1)
    val FUNCTION = Color(0xFF82AAFF)
    val BASE = Color(0xFFECE7FF)

    /**
     * Colour palette for the editor surfaces (Phase 3). [COSMIC] is the default
     * Deep Cosmic dark palette; [LIGHT] backs the optional light editor theme.
     * The convenience constants above remain the COSMIC values.
     */
    data class EditorPalette(
        val base: Color, val keyword: Color, val string: Color, val comment: Color,
        val number: Color, val type: Color, val function: Color
    )

    val COSMIC = EditorPalette(BASE, KEYWORD, STRING, COMMENT, NUMBER, TYPE, FUNCTION)
    val LIGHT = EditorPalette(
        base = Color(0xFF1F2430), keyword = Color(0xFF7B1FA2), string = Color(0xFF2E7D32),
        comment = Color(0xFF6B7280), number = Color(0xFFC2410C), type = Color(0xFF0369A1),
        function = Color(0xFF1D4ED8)
    )

    private val KEYWORDS = mapOf(
        "kotlin" to setOf("fun", "val", "var", "class", "object", "interface", "package", "import", "return", "if", "else", "when", "for", "while", "try", "catch", "throw", "null", "true", "false", "this", "super", "data", "sealed", "override", "private", "public", "internal", "companion", "init", "lambda"),
        "java" to setOf("class", "interface", "public", "private", "protected", "static", "final", "void", "int", "long", "boolean", "return", "if", "else", "for", "while", "try", "catch", "throw", "new", "this", "super", "null", "true", "false", "extends", "implements", "package", "import"),
        "js" to setOf("const", "let", "var", "function", "return", "if", "else", "for", "while", "new", "class", "extends", "import", "from", "export", "default", "null", "undefined", "true", "false", "this", "typeof", "await", "async"),
        "python" to setOf("def", "class", "return", "if", "elif", "else", "for", "while", "import", "from", "None", "True", "False", "try", "except", "raise", "with", "as", "lambda", "pass", "print"),
        "css" to setOf("important"),
        "html" to setOf("div", "span", "script", "style")
    )

    fun visualTransformationFor(fileName: String, palette: EditorPalette = COSMIC): VisualTransformation {
        val extension = PathSafety.extensionOf(fileName)
        return object : VisualTransformation {
            override fun filter(text: AnnotatedString): TransformedText {
                return TransformedText(highlight(text.text, extension, palette), OffsetMapping.Identity)
            }
        }
    }

    fun highlight(text: String, extension: String, palette: EditorPalette = COSMIC): AnnotatedString {
        if (text.isEmpty()) return AnnotatedString(text)
        // Phase 4 perf guard: regex spanning a very large file on every
        // keystroke is wasteful on low-end devices; render plain beyond
        // 256 KiB (editing/cursor behaviour is unaffected — spans only).
        if (text.length > 262_144) return AnnotatedString(text)
        val language = languageGroup(extension)
        val builder = AnnotatedString.Builder(text)

        data class Span(val start: Int, val end: Int, val style: SpanStyle)
        val spans = mutableListOf<Span>()

        fun addMatches(regex: Regex, style: SpanStyle, group: Int = 0) {
            for (match in regex.findAll(text)) {
                val range = if (group == 0) match.range else match.groups[group]?.range ?: continue
                spans.add(Span(range.first, range.last + 1, style))
            }
        }

        when (language) {
            "python" -> {
                addMatches(Regex("#.*"), SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic))
                addMatches(Regex("\"\"\"[\\s\\S]*?\"\"\"|'''[\\s\\S]*?'''|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), SpanStyle(color = palette.string))
            }
            "html" -> {
                addMatches(Regex("<!--[\\s\\S]*?-->"), SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic))
                addMatches(Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), SpanStyle(color = palette.string))
                addMatches(Regex("</?[a-zA-Z][a-zA-Z0-9-]*"), SpanStyle(color = palette.function, fontWeight = FontWeight.Bold))
            }
            "css" -> {
                addMatches(Regex("/\\*[\\s\\S]*?\\*/"), SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic))
                addMatches(Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), SpanStyle(color = palette.string))
                addMatches(Regex("[#.][a-zA-Z_][\\w-]*"), SpanStyle(color = palette.type))
                addMatches(Regex("[a-zA-Z-]+(?=\\s*:)"), SpanStyle(color = palette.function))
            }
            "json" -> {
                addMatches(Regex("\"(?:\\\\.|[^\"\\\\])*\"(?=\\s*:)"), SpanStyle(color = palette.function))
                addMatches(Regex("\"(?:\\\\.|[^\"\\\\])*\""), SpanStyle(color = palette.string))
            }
            "md" -> {
                addMatches(Regex("^#{1,6} .*", setOf(RegexOption.MULTILINE)), SpanStyle(color = palette.function, fontWeight = FontWeight.Bold))
                addMatches(Regex("`[^`]*`"), SpanStyle(color = palette.string))
            }
            "shell" -> {
                addMatches(Regex("#.*"), SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic))
                addMatches(Regex("\"(?:\\\\.|[^\"\\\\])*\"|\'(?:\\\\.|[^\'\\\\])*\'"), SpanStyle(color = palette.string))
            }
            else -> { // kotlin / java / js / ts and generic text
                addMatches(Regex("//.*"), SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic))
                addMatches(Regex("/\\*[\\s\\S]*?\\*/"), SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic))
                addMatches(Regex("\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), SpanStyle(color = palette.string))
            }
        }

        addMatches(Regex("\\b\\d+(?:\\.\\d+)?\\b"), SpanStyle(color = palette.number))

        val keywords = KEYWORDS[language].orEmpty()
        if (keywords.isNotEmpty()) {
            val pattern = keywords.joinToString("|") { Regex.escape(it) }
            addMatches(Regex("\\b(?:$pattern)\\b"), SpanStyle(color = palette.keyword, fontWeight = FontWeight.Bold))
        }
        if (language == "kotlin" || language == "java" || language == "js") {
            addMatches(Regex("\\b[A-Z][A-Za-z0-9_]*\\b"), SpanStyle(color = palette.type))
            addMatches(Regex("\\b[a-zA-Z_][A-Za-z0-9_]*(?=\\()"), SpanStyle(color = palette.function))
        }

        spans.sortBy { it.start }
        var lastEnd = -1
        for (span in spans) {
            if (span.start < lastEnd) continue // skip overlaps (e.g. keyword inside a comment/string)
            val end = span.end.coerceAtMost(text.length)
            if (span.start < end) {
                builder.addStyle(span.style, span.start, end)
                lastEnd = end
            }
        }
        // Unstyled text keeps the editor's base textStyle colour; adding a
        // full-range span last could override the keyword/string colours.
        return builder.toAnnotatedString()
    }

    private fun languageGroup(extension: String): String = when (extension) {
        "kt", "kts" -> "kotlin"
        "java" -> "java"
        "js", "ts", "jsx", "tsx", "mjs" -> "js"
        "py" -> "python"
        "html", "htm", "xml" -> "html"
        "css", "scss" -> "css"
        "json" -> "json"
        "md", "markdown" -> "md"
        "sh", "bash" -> "shell"
        else -> "kotlin"
    }
}
