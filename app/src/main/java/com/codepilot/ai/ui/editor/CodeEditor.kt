package com.codepilot.ai.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codepilot.ai.core.EditorLogic
import com.codepilot.ai.core.PathSafety
import com.codepilot.ai.editor.SyntaxHighlighter
import com.codepilot.ai.ui.viewmodel.EditorTabUi

/**
 * Phase 3 code editor: multi-tab host is the Workspace screen; this renders
 * one tab with line numbers, offline syntax highlighting (cosmic/light
 * palettes), undo/redo, save, find toggle, bracket-match readout, fold chips
 * with elision, and a diagnostics strip. Smart typing (auto-close/indent)
 * happens in the ViewModel via `EditorLogic`. Cursor/selection state lives in
 * the tab's TextFieldValue, so folding uses a real OffsetMapping (FoldMap).
 *
 * Known limitation: while regions are folded, the line-number gutter still
 * shows original numbering (the folded lines are elided inline instead).
 */
@Composable
fun CodeEditor(
    tab: EditorTabUi,
    onValueChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    modifier: Modifier = Modifier,
    fontSizeSp: Int = 14,
    editorTheme: String = "cosmic",
    diagnostics: List<EditorLogic.Diagnostic> = emptyList(),
    foldedStarts: Set<Int> = emptySet(),
    onToggleFold: (Int) -> Unit = {},
    onToggleFind: () -> Unit = {}
) {
    val scrollState = rememberScrollState()
    var showDiagnostics by remember(tab.id) { mutableStateOf(false) }
    val light = editorTheme == "light"
    val palette = if (light) SyntaxHighlighter.LIGHT else SyntaxHighlighter.COSMIC
    val editorBackground = if (light) Color(0xFFFAFAF7) else MaterialTheme.colorScheme.background
    val lineCount = remember(tab.text) { tab.text.count { it == '\n' } + 1 }
    val lineNumbers = remember(lineCount) {
        (1..lineCount).joinToString("\n")
    }
    val extension = remember(tab.fileName) { PathSafety.extensionOf(tab.fileName) }
    val foldMap = remember(tab.text, foldedStarts) {
        if (foldedStarts.isEmpty()) null else EditorLogic.FoldMap(tab.text, foldedStarts)
    }
    val visualTransformation = remember(tab.fileName, palette, foldMap) {
        FoldAwareTransformation(extension, palette, foldMap)
    }
    val fontSize = fontSizeSp.coerceIn(11, 20)
    val editorTextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = fontSize.sp,
        lineHeight = (fontSize * 1.45f).sp,
        color = palette.base
    )
    val selection = tab.value.selection.start
    val beforeCursor = remember(tab.text, selection) { tab.text.take(selection.coerceIn(0, tab.text.length)) }
    val line = beforeCursor.count { it == '\n' } + 1
    val column = selection - beforeCursor.lastIndexOf('\n')
    val bracketMatch = remember(tab.text, selection) {
        EditorLogic.findMatchingBracket(tab.text, selection)
    }
    val bracketInfo = bracketMatch?.let { (open, close) ->
        fun lineOf(offset: Int) = tab.text.substring(0, offset.coerceIn(0, tab.text.length)).count { it == '\n' } + 1
        "brackets: Ln ${lineOf(open)} ↔ Ln ${lineOf(close)}"
    }
    val folds = remember(tab.text) { EditorLogic.computeFolds(tab.text) }
    val errorCount = diagnostics.count { it.severity == EditorLogic.Severity.ERROR }
    val warningCount = diagnostics.count { it.severity == EditorLogic.Severity.WARNING }

    Surface(modifier = modifier.fillMaxSize(), color = editorBackground) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    tab.fileName + if (tab.isDirty) " ●" else "",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onSave) { Text("Save") }
                TextButton(onClick = onUndo, enabled = tab.undoStack.isNotEmpty()) { Text("Undo") }
                TextButton(onClick = onRedo, enabled = tab.redoStack.isNotEmpty()) { Text("Redo") }
                TextButton(onClick = onToggleFind) { Text("Find") }
                TextButton(
                    onClick = {
                        onValueChange(tab.value.copy(selection = TextRange(0, tab.text.length)))
                    },
                    enabled = tab.text.isNotEmpty()
                ) { Text("Select all") }
                Spacer(Modifier.width(4.dp))
                Text(
                    "Ln $line, Col $column",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (bracketInfo != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        bracketInfo,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                if (diagnostics.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { showDiagnostics = !showDiagnostics }) {
                        Text(
                            "Errors $errorCount · Warnings $warningCount",
                            color = if (errorCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (folds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
                ) {
                    folds.take(24).forEach { fold ->
                        val folded = fold.startOffset in foldedStarts
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (folded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickableFold { onToggleFold(fold.startOffset) }
                        ) {
                            Text(
                                "${if (folded) "▾" else "▸"} Ln ${fold.startLine + 1}–${fold.endLine + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (folded) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
            if (showDiagnostics && diagnostics.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 150.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp)
                ) {
                    diagnostics.take(30).forEach { diagnostic ->
                        Text(
                            "Ln ${diagnostic.line} · ${diagnostic.severity.name.lowercase()} · ${diagnostic.message}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = when (diagnostic.severity) {
                                EditorLogic.Severity.ERROR -> MaterialTheme.colorScheme.error
                                EditorLogic.Severity.WARNING -> Color(0xFFFBBF24)
                                EditorLogic.Severity.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .width(52.dp)
                        .fillMaxHeight()
                        .verticalScroll(scrollState)
                        .padding(top = 10.dp, bottom = 10.dp, end = 6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = lineNumbers,
                        style = editorTextStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                        fontFamily = FontFamily.Monospace
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(editorBackground)
                ) {
                    BasicTextField(
                        value = tab.value,
                        onValueChange = onValueChange,
                        textStyle = editorTextStyle,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary),
                        visualTransformation = visualTransformation,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .padding(top = 10.dp, bottom = 10.dp, end = 10.dp)
                    )
                }
            }
        }
    }
}

/** Highlighting + optional fold elision with a correct two-way OffsetMapping. */
private class FoldAwareTransformation(
    private val extension: String,
    private val palette: SyntaxHighlighter.EditorPalette,
    private val foldMap: EditorLogic.FoldMap?
) : VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): TransformedText {
        val map = foldMap
        return if (map == null) {
            TransformedText(
                SyntaxHighlighter.highlight(text.text, extension, palette),
                OffsetMapping.Identity
            )
        } else {
            val display = map.displayText
            val mapping = object : OffsetMapping {
                override fun originalToTransformed(offset: Int): Int = map.originalToDisplay(offset)
                override fun transformedToOriginal(offset: Int): Int = map.displayToOriginal(offset)
            }
            TransformedText(SyntaxHighlighter.highlight(display, extension, palette), mapping)
        }
    }
}

private fun Modifier.clickableFold(onClick: () -> Unit): Modifier =
    this.then(clickable(onClick = onClick))
