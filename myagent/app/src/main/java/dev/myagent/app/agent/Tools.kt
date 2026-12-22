package dev.myagent.app.agent

import dev.myagent.app.github.GitHubApi
import dev.myagent.app.github.GitHubPusher
import dev.myagent.app.providers.ToolSpec
import dev.myagent.app.runtime.RunShellTool
import dev.myagent.app.runtime.RuntimeManager
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File

data class ToolResult(val ok: Boolean, val content: String, val diff: String? = null)

interface Tool {
    val name: String
    val writes: Boolean
    val description: String
    val parameters: JsonObject
    suspend fun run(args: Map<String, String>): ToolResult
}

class ToolRegistry(private val tools: List<Tool>) {
    fun specs(): List<ToolSpec> = tools.map { ToolSpec(it.name, it.description, it.parameters) }

    fun has(name: String): Boolean = tools.any { it.name == name }

    /** PLAN and REVIEW modes may only call tools where writes == false. */
    suspend fun run(mode: Mode, name: String, args: Map<String, String>): ToolResult {
        val t = tools.firstOrNull { it.name == name } ?: return ToolResult(false, "Unknown tool: $name")
        if (t.writes && !mode.canWrite) return ToolResult(false, "Blocked: ${mode.label} mode is read-only.")
        return try {
            t.run(args)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolResult(false, "Error: ${e.message ?: e.toString()}")
        }
    }

    companion object {
        fun default(
            projectDir: () -> File,
            runtime: RuntimeManager,
            onTodos: (List<Todo>) -> Unit = {},
            github: GitHubApi? = null,
            githubPusher: GitHubPusher? = null,
            savedGitHubTarget: () -> Pair<String, String>? = { null },
            saveGitHubTarget: (String, String) -> Unit = { _, _ -> },
        ): ToolRegistry {
            val tools = mutableListOf<Tool>(
                RunShellTool(runtime, projectDir),
                ReadFileTool(projectDir),
                ListDirTool(projectDir),
                GrepTool(projectDir),
                WriteFileTool(projectDir),
                EditFileTool(projectDir),
                UpdateTodosTool(onTodos),
            )
            if (github != null) {
                val pusher = githubPusher ?: GitHubPusher(github)
                tools += GitHubPushTool(
                    api = github,
                    pusher = pusher,
                    projectDir = projectDir,
                    savedTarget = savedGitHubTarget,
                    saveTarget = saveGitHubTarget,
                )
                tools += GitHubCreateRepoTool(github)
            }
            return ToolRegistry(tools)
        }
    }
}

/** Builds a JSON-schema object for tool parameters. */
fun schema(vararg props: Pair<String, JsonObject>, required: List<String> = emptyList()): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", buildJsonObject { props.forEach { (k, v) -> put(k, v) } })
    if (required.isNotEmpty()) {
        put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
    }
}

fun prop(type: String, description: String, enum: List<String>? = null): JsonObject = buildJsonObject {
    put("type", type)
    put("description", description)
    if (enum != null) put("enum", buildJsonArray { enum.forEach { add(JsonPrimitive(it)) } })
}

/** Lets the model replace the session task checklist. */
class UpdateTodosTool(private val onTodos: (List<Todo>) -> Unit) : Tool {
    override val name = "update_todos"
    override val writes = false
    override val description =
        "Replace the session task list. Call whenever the plan changes or a task starts/finishes. Keep it short (2-8 items)."
    override val parameters = schema(
        "todos" to prop("array", "Tasks in order. Each item: {\"text\": string, \"state\": \"pending|active|done|blocked|failed\"}")
    )

    override suspend fun run(args: Map<String, String>): ToolResult {
        val raw = args["todos"] ?: return ToolResult(false, "Missing 'todos' array")
        val arr = try {
            Json.parseToJsonElement(raw) as? JsonArray
        } catch (_: Exception) {
            null
        } ?: return ToolResult(false, "todos must be a JSON array")
        val todos = arr.mapNotNull { el ->
            when (el) {
                is JsonObject -> {
                    val text = (el["text"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    if (text.isEmpty()) null else Todo(text, TodoState.parse((el["state"] as? JsonPrimitive)?.contentOrNull))
                }
                is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { Todo(it, TodoState.PENDING) }
                else -> null
            }
        }
        onTodos(todos)
        return ToolResult(true, "Todos updated: ${todos.count { it.state == TodoState.DONE }}/${todos.size} completed.")
    }
}
