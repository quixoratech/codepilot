package com.codepilot.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/**
 * Built-in mini-apps (Phase 3): small, genuinely functional core screens
 * presented through the plugin catalog. They run as normal app code (no
 * WebView, no bridge) — the same trust level as the rest of CodePilot.
 */

@Composable
private fun MiniAppHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.Filled.ArrowBack, contentDescription = "Back to plugins")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun JsonToolScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    fun run(transform: (String) -> String) {
        try {
            output = transform(input)
            status = "OK"
            isError = false
        } catch (e: Exception) {
            output = ""
            status = e.message ?: "Invalid JSON"
            isError = true
        }
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MiniAppHeader("JSON Tool", onBack)
        OutlinedTextField(
            value = input, onValueChange = { input = it },
            label = { Text("JSON input") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                run { text ->
                    val trimmed = text.trim()
                    if (trimmed.startsWith("[")) JSONArray(trimmed).toString(2) else JSONObject(trimmed).toString(2)
                }
            }) { Text("Format") }
            OutlinedButton(onClick = {
                run { text ->
                    val trimmed = text.trim()
                    if (trimmed.startsWith("[")) JSONArray(trimmed).toString() else JSONObject(trimmed).toString()
                }
            }) { Text("Minify") }
            OutlinedButton(onClick = {
                run { text ->
                    val trimmed = text.trim()
                    val kind = if (trimmed.startsWith("[")) {
                        "array with ${JSONArray(trimmed).length()} item(s)"
                    } else {
                        "object with ${JSONObject(trimmed).length()} key(s)"
                    }
                    "Valid JSON: $kind"
                }
            }) { Text("Validate") }
        }
        status?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
            )
        }
        if (output.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                Text(
                    output,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
fun RegexTesterScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    var pattern by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var caseSensitive by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    val matches = remember(pattern, text, caseSensitive) {
        error = null
        if (pattern.isEmpty()) {
            emptyList()
        } else {
            try {
                val regex = if (caseSensitive) Regex(pattern) else Regex(pattern, RegexOption.IGNORE_CASE)
                regex.findAll(text).toList()
            } catch (e: Exception) {
                error = e.message ?: "Invalid pattern"
                emptyList()
            }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MiniAppHeader("Regex Tester", onBack)
        OutlinedTextField(
            value = pattern, onValueChange = { pattern = it },
            label = { Text("Pattern") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            label = { Text("Test text") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 200.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = caseSensitive, onCheckedChange = { caseSensitive = it })
            Text("Case sensitive", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        error?.let { message ->
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Text(
            "${matches.size} match(es)",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (matches.isNotEmpty()) {
            val annotated = buildAnnotatedString {
                var last = 0
                for (match in matches) {
                    append(text.substring(last, match.range.first))
                    withStyle(SpanStyle(color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold)) {
                        append(match.value)
                    }
                    last = match.range.last + 1
                }
                append(text.substring(last.coerceAtMost(text.length)))
            }
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                Text(
                    annotated,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                matches.take(20).forEachIndexed { index, match ->
                    Text(
                        "#${index + 1} [${match.range.first}..${match.range.last}] \"${match.value.take(80)}\"",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun TextToolsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    var input by remember { mutableStateOf("") }
    val lines = input.split("\n")
    val words = input.split(Regex("\\s+")).count { it.isNotEmpty() }

    fun transform(fn: (String) -> String) {
        input = fn(input)
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MiniAppHeader("Text Tools", onBack)
        OutlinedTextField(
            value = input, onValueChange = { input = it },
            label = { Text("Text") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp, max = 240.dp)
        )
        Text(
            "${input.length} chars · $words words · ${lines.size} line(s)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { transform { it.uppercase() } }) { Text("UPPERCASE") }
            OutlinedButton(onClick = { transform { it.lowercase() } }) { Text("lowercase") }
            OutlinedButton(onClick = {
                transform { text ->
                    text.split("\n").joinToString("\n") { line ->
                        line.split(" ").joinToString(" ") { word ->
                            word.lowercase().replaceFirstChar { c -> if (c.isLetter()) c.titlecase() else c.toString() }
                        }
                    }
                }
            }) { Text("Title Case") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                transform { text ->
                    text.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                }
            }) { Text("Slugify") }
            OutlinedButton(onClick = {
                transform { text -> text.lines().joinToString("\n") { it.trim() } }
            }) { Text("Trim lines") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                transform { text -> text.lines().sorted().joinToString("\n") }
            }) { Text("Sort lines") }
            OutlinedButton(onClick = {
                transform { text -> text.lines().reversed().joinToString("\n") }
            }) { Text("Reverse lines") }
            OutlinedButton(onClick = { input = "" }) { Text("Clear") }
        }
        Spacer(Modifier.padding(2.dp))
        Text(
            "Tip: paste any text above — everything runs on-device; nothing leaves the app.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
