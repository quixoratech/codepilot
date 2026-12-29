package com.codepilot.ai.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codepilot.ai.editor.SyntaxHighlighter
import com.codepilot.ai.ui.viewmodel.EditorTabUi

/**
 * Phase 1 code editor: multi-tab host is the Workspace screen; this composable
 * renders one tab with line numbers, offline syntax highlighting, undo/redo
 * and save. Cursor position is retained because the tab owns a TextFieldValue
 * in the ViewModel. No WebView is used for editing (keeps ARM32 CPU/RAM low).
 */
@Composable
fun CodeEditor(
    tab: EditorTabUi,
    onValueChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val lineCount = remember(tab.text) { tab.text.count { it == '\n' } + 1 }
    val lineNumbers = remember(lineCount) {
        (1..lineCount).joinToString("\n")
    }
    val visualTransformation = remember(tab.fileName) {
        SyntaxHighlighter.visualTransformationFor(tab.fileName)
    }
    val editorTextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = SyntaxHighlighter.BASE
    )

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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
                val selection = tab.value.selection.start
                val beforeCursor = remember(tab.text, selection) { tab.text.take(selection.coerceIn(0, tab.text.length)) }
                val line = beforeCursor.count { it == '\n' } + 1
                val column = selection - (beforeCursor.lastIndexOf('\n'))
                Text(
                    "Ln $line, Col $column",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                        .background(MaterialTheme.colorScheme.background)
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
