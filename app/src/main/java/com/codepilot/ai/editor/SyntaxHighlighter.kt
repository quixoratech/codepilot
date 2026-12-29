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

    private val KEYWORDS = mapOf(
        "kotlin" to setOf("fun", "val", "var", "class", "object", "interface", "package", "import", "return", "if", "else", "when", "for", "while", "try", "catch", "throw", "null", "true", "false", "this", "super", "data", "sealed", "override", "private", "public", "internal", "companion", "init", "lambda"),
        "java" to setOf("class", "interface", "public", "private", "protected", "static", "final", "void", "int", "long", "boolean", "return", "if", "else", "for", "while", "try", "catch", "throw", "new", "this", "super", "null", "true", "false", "extends", "implements", "package", "import"),
        "js" to setOf("const", "let", "var", "function", "return", "if", "else", "for", "while", "new", "class", "extends", "import", "from", "export", "default", "null", "undefined", "true", "false", "this", "typeof", "await", "async"),
        "python" to setOf("def", "class", "return", "if", "elif", "else", "for", "while", "import", "from", "None", "True", "False", "try", "except", "raise", "with", "as", "lambda", "pass", "print"),
        "css" to setOf("important"),
        "html" to setOf("div", "span", "script", "style")
    )

    fun visualTransformationFor(fileName: String): VisualTransformation {
        val extension = PathSafety.extensionOf(fileName)
        return object : VisualTransformation {
            override fun filter(text: AnnotatedString): TransformedText {
                return TransformedText(highlight(text.text, extension), OffsetMapping.Identity)
            }
        }
    }

    fun highlight(text: String, extension: String): AnnotatedString {
        if (text.isEmpty()) return AnnotatedString(text)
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
                addMatches(Regex("#.*"), SpanStyle(color = COMMENT, fontStyle = FontStyle.Italic))
                addMatches(Regex("\"\"\"[\\s\\S]*?\"\"\"|'''[\\s\\S]*?'''|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), SpanStyle(color = STRING))
            }
            "html" -> {
                addMatches(Regex("<!--[\\s\\S]*?-->"), SpanStyle(color = COMMENT, fontStyle = FontStyle.Italic))
                addMatches(Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), SpanStyle(color = STRING))
                addMatches(Regex("</?[a-zA-Z][a-zA-Z0-9-]*"), SpanStyle(color = FUNCTION, fontWeight = FontWeight.Bold))
            }
            "css" -> {
                addMatches(Regex("/\\*[\\s\\S]*?\\*/"), SpanStyle(color = COMMENT, fontStyle = FontStyle.Italic))
                addMatches(Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), SpanStyle(color = STRING))
                addMatches(Regex("[#.][a-zA-Z_][\\w-]*"), SpanStyle(color = TYPE))
                addMatches(Regex("[a-zA-Z-]+(?=\\s*:)"), SpanStyle(color = FUNCTION))
            }
            else -> { // kotlin / java / js / ts and generic text
                addMatches(Regex("//.*"), SpanStyle(color = COMMENT, fontStyle = FontStyle.Italic))
                addMatches(Regex("/\\*[\\s\\S]*?\\*/"), SpanStyle(color = COMMENT, fontStyle = FontStyle.Italic))
                addMatches(Regex("\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'"), SpanStyle(color = STRING))
            }
        }

        addMatches(Regex("\\b\\d+(?:\\.\\d+)?\\b"), SpanStyle(color = NUMBER))

        val keywords = KEYWORDS[language].orEmpty()
        if (keywords.isNotEmpty()) {
            val pattern = keywords.joinToString("|") { Regex.escape(it) }
            addMatches(Regex("\\b(?:$pattern)\\b"), SpanStyle(color = KEYWORD, fontWeight = FontWeight.Bold))
        }
        if (language == "kotlin" || language == "java" || language == "js") {
            addMatches(Regex("\\b[A-Z][A-Za-z0-9_]*\\b"), SpanStyle(color = TYPE))
            addMatches(Regex("\\b[a-zA-Z_][A-Za-z0-9_]*(?=\\()"), SpanStyle(color = FUNCTION))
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
        else -> "kotlin"
    }
}
