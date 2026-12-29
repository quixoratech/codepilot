package com.codepilot.ai.domain.agent

import com.codepilot.ai.domain.provider.ToolSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class RegisteredTool(
    val spec: ToolSpec,
    val approvalPolicy: ApprovalPolicy,
    val executor: (JsonObject) -> ToolOutcome
)

/**
 * The agent's tool surface. Every tool is confined to the project by
 * [FileToolEngine]; approval policy is decided here, execution in the engine.
 * This registry is also what gets advertised to providers as function schemas,
 * so the model can only ever ask for these operations.
 */
class ToolRegistry(private val engine: FileToolEngine) {

    val tools: List<RegisteredTool> = listOf(
        RegisteredTool(
            ToolSpec("list_files", "List files and folders in the project (or a sub-path), as an indented tree.", schema(
                props = { put("path", stringProp("Folder path relative to project root (default: root)")); put("depth", intProp("Tree depth, 1..6 (default 3)")) }
            )),
            ApprovalPolicy.NONE
        ) { args -> engine.listFiles(args.argString("path", ""), args.argInt("depth", 3).coerceIn(1, 6)) },

        RegisteredTool(
            ToolSpec("read_file", "Read a text file with line numbers. Use start_line to page through large files.", schema(
                props = {
                    put("path", stringProp("File path relative to project root"))
                    put("start_line", intProp("First line to return (default 1)"))
                    put("max_lines", intProp("Maximum lines (default 400)"))
                },
                required = listOf("path")
            )),
            ApprovalPolicy.NONE
        ) { args -> engine.readFile(args.requiredString("path"), args.argInt("start_line", 1), args.argInt("max_lines", 400)) },

        RegisteredTool(
            ToolSpec("search_files", "Search file contents for a literal string and return path:line matches.", schema(
                props = {
                    put("query", stringProp("Literal text to search for"))
                    put("path", stringProp("Sub-folder to search (default: whole project)"))
                    put("case_sensitive", boolProp("Case-sensitive matching (default false)"))
                },
                required = listOf("query")
            )),
            ApprovalPolicy.NONE
        ) { args -> engine.searchFiles(args.requiredString("query"), args.argString("path", ""), args.argBoolean("case_sensitive", false)) },

        RegisteredTool(
            ToolSpec("inspect_project", "Summarise the project: file counts, size, top-level entries and notable config files.", schema()),
            ApprovalPolicy.NONE
        ) { engine.inspectProject() },

        RegisteredTool(
            ToolSpec("validate_project", "Run lightweight structural validation over project source files (JSON parse, HTML tag closure, brace/paren balance). Call this after edits.", schema()),
            ApprovalPolicy.NONE
        ) { engine.validateProject() },

        RegisteredTool(
            ToolSpec("generate_diff", "Preview a unified diff of a file against proposed new content, without writing anything.", schema(
                props = { put("path", stringProp("File path")); put("content", stringProp("Proposed full new content")) },
                required = listOf("path", "content")
            )),
            ApprovalPolicy.NONE
        ) { args -> engine.generateDiff(args.requiredString("path"), args.requiredStringAllowEmpty("content")) },

        RegisteredTool(
            ToolSpec("create_file", "Create a new file with the given content. Fails if the file already exists.", schema(
                props = { put("path", stringProp("New file path relative to project root")); put("content", stringProp("Full file content")) },
                required = listOf("path", "content")
            )),
            ApprovalPolicy.WRITE
        ) { args -> engine.createFile(args.requiredString("path"), args.requiredStringAllowEmpty("content")) },

        RegisteredTool(
            ToolSpec("edit_file", "Replace an exact unique text block in a file with new text. Set replace_all to replace every occurrence.", schema(
                props = {
                    put("path", stringProp("File path"))
                    put("old_text", stringProp("Exact text to replace (must match verbatim)"))
                    put("new_text", stringProp("Replacement text"))
                    put("replace_all", boolProp("Replace all occurrences (default false)"))
                },
                required = listOf("path", "old_text", "new_text")
            )),
            ApprovalPolicy.WRITE
        ) { args ->
            engine.editFile(
                path = args.requiredString("path"),
                oldText = args.requiredStringAllowEmpty("old_text"),
                newText = args.requiredStringAllowEmpty("new_text"),
                replaceAll = args.argBoolean("replace_all", false)
            )
        },

        RegisteredTool(
            ToolSpec("apply_patch", "Apply a unified diff (---/+++/@@ hunks) across one or more files. Verified before writing; backed up for rollback.", schema(
                props = { put("patch", stringProp("Unified diff text")) },
                required = listOf("patch")
            )),
            ApprovalPolicy.WRITE
        ) { args -> engine.applyPatch(args.requiredString("patch")) },

        RegisteredTool(
            ToolSpec("rename_file", "Rename or move a file or folder within the project.", schema(
                props = { put("old_path", stringProp("Current path")); put("new_path", stringProp("New path (must not exist)")) },
                required = listOf("old_path", "new_path")
            )),
            ApprovalPolicy.WRITE
        ) { args -> engine.renameFile(args.requiredString("old_path"), args.requiredString("new_path")) },

        RegisteredTool(
            ToolSpec("create_directory", "Create a folder (and any missing parents) inside the project.", schema(
                props = { put("path", stringProp("Folder path")) },
                required = listOf("path")
            )),
            ApprovalPolicy.WRITE
        ) { args -> engine.createDirectory(args.requiredString("path")) },

        RegisteredTool(
            ToolSpec("delete_file", "Delete a file. A backup is kept and the deletion can be rolled back.", schema(
                props = { put("path", stringProp("File path")) },
                required = listOf("path")
            )),
            ApprovalPolicy.ALWAYS
        ) { args -> engine.deleteFile(args.requiredString("path")) },

        RegisteredTool(
            ToolSpec("delete_directory", "Delete a folder (recursively when recursive=true). Backups are kept for rollback.", schema(
                props = { put("path", stringProp("Folder path")); put("recursive", boolProp("Delete contents too (default false)")) },
                required = listOf("path")
            )),
            ApprovalPolicy.ALWAYS
        ) { args -> engine.deleteDirectory(args.requiredString("path"), args.argBoolean("recursive", false)) },

        RegisteredTool(
            ToolSpec("rollback_patch", "Undo a previous mutating tool call by its patch_id, restoring backed-up files.", schema(
                props = { put("patch_id", stringProp("Patch id returned by an earlier mutating tool")) },
                required = listOf("patch_id")
            )),
            ApprovalPolicy.ALWAYS
        ) { args -> engine.rollbackPatch(args.requiredString("patch_id")) }
    )

    fun specs(): List<ToolSpec> = tools.map { it.spec }

    fun find(name: String): RegisteredTool? = tools.firstOrNull { it.spec.name == name }

    fun requiresApproval(tool: RegisteredTool, requireApprovalForWrites: Boolean): Boolean =
        tool.approvalPolicy == ApprovalPolicy.ALWAYS ||
            (tool.approvalPolicy == ApprovalPolicy.WRITE && requireApprovalForWrites)

    /** One-line human description of a proposed call, for approval UI + timeline. */
    fun describe(toolName: String, args: JsonObject): String {
        val path = args.argString("path", args.argString("old_path", ""))
        return when (toolName) {
            "read_file", "create_file", "edit_file", "delete_file", "generate_diff", "delete_directory" ->
                "$toolName ${path}".trim()
            "rename_file" -> "rename_file ${args.argString("old_path", "")} → ${args.argString("new_path", "")}"
            "create_directory", "list_files" -> "$toolName ${path.ifBlank { "(root)" }}"
            "search_files" -> "search_files \"${args.argString("query", "")}\""
            "apply_patch" -> "apply_patch (${args.argString("patch", "").count { it == '\n' }} lines)"
            "rollback_patch" -> "rollback_patch ${args.argString("patch_id", "")}"
            else -> toolName
        }
    }

    /** Reviewable diff preview for a proposed call, when one can be computed without writing. */
    fun diffPreview(toolName: String, args: JsonObject): String? {
        return when (toolName) {
            "create_file" -> engine.diffPreview(args.argString("path", ""), args.argString("content", ""))
            "edit_file" -> {
                val path = args.argString("path", "")
                val current = engine.rawTextOrNull(path)
                if (current == null) {
                    null
                } else {
                    val oldText = args.argString("old_text", "")
                    val newText = args.argString("new_text", "")
                    val proposed = if (args.argBoolean("replace_all", false)) {
                        current.replace(oldText, newText)
                    } else {
                        current.replaceFirst(oldText, newText)
                    }
                    engine.diffPreview(path, proposed)
                }
            }
            "delete_file", "delete_directory" -> engine.diffPreview(args.argString("path", ""), null)
            "apply_patch" -> args.argString("patch", "").take(6_000).ifEmpty { null }
            else -> null
        }
    }

    /** Execute a tool by name with a JSON arguments string. Always returns an outcome; never throws. */
    suspend fun execute(name: String, argumentsJson: String): ToolOutcome = withContext(Dispatchers.IO) {
        val tool = find(name)
            ?: return@withContext ToolOutcome(false, "Unknown tool: $name. Available: ${tools.joinToString(", ") { it.spec.name }}")
        val args = runCatching {
            val element = Json.parseToJsonElement(argumentsJson.ifBlank { "{}" })
            element as? JsonObject ?: throw IllegalArgumentException("Tool arguments must be a JSON object")
        }.getOrElse { error ->
            return@withContext ToolOutcome(false, "Invalid arguments for $name: ${error.message}")
        }
        runCatching { tool.executor(args) }
            .getOrElse { error -> ToolOutcome(false, "Tool $name failed: ${error.message ?: error.javaClass.simpleName}") }
    }

    private fun schema(
        props: JsonObjectBuilder.() -> Unit = {},
        required: List<String> = emptyList()
    ): String = buildJsonObject {
        put("type", JsonPrimitive("object"))
        putJsonObject("properties") { props() }
        putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
    }.toString()

    private fun stringProp(description: String) = buildJsonObject {
        put("type", JsonPrimitive("string"))
        put("description", JsonPrimitive(description))
    }

    private fun intProp(description: String) = buildJsonObject {
        put("type", JsonPrimitive("integer"))
        put("description", JsonPrimitive(description))
    }

    private fun boolProp(description: String) = buildJsonObject {
        put("type", JsonPrimitive("boolean"))
        put("description", JsonPrimitive(description))
    }
}

private fun JsonObject.argString(name: String, default: String): String =
    (this[name] as? JsonPrimitive)?.contentOrNull ?: default

private fun JsonObject.requiredString(name: String): String {
    val value = argString(name, "")
    require(value.isNotBlank()) { "Missing required argument: $name" }
    return value
}

private fun JsonObject.requiredStringAllowEmpty(name: String): String {
    val primitive = this[name] as? JsonPrimitive
        ?: throw IllegalArgumentException("Missing required argument: $name")
    return primitive.contentOrNull ?: throw IllegalArgumentException("Argument $name must be a string")
}

private fun JsonObject.argInt(name: String, default: Int): Int =
    (this[name] as? JsonPrimitive)?.intOrNull ?: default

private fun JsonObject.argBoolean(name: String, default: Boolean): Boolean =
    (this[name] as? JsonPrimitive)?.booleanOrNull ?: default
