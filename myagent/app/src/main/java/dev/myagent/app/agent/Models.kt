package dev.myagent.app.agent

enum class Mode(val label: String, val canWrite: Boolean, val systemPrompt: String) {
    CODE("Code", true, "You are a coding agent. Edit files, run tools, commit when asked."),
    PLAN("Plan", false, "Read-only. Explore the project and produce a step-by-step plan. Never edit files."),
    REVIEW("Review", false, "Read-only. Review the diff/files and list issues by severity with fixes.")
}

enum class TodoState(val label: String) {
    PENDING("Pending"),
    ACTIVE("In progress"),
    DONE("Completed"),
    BLOCKED("Blocked"),
    FAILED("Failed");

    companion object {
        fun parse(raw: String?): TodoState = when (raw?.trim()?.lowercase()) {
            "active", "in_progress", "in-progress", "doing", "running" -> ACTIVE
            "done", "completed", "complete" -> DONE
            "blocked" -> BLOCKED
            "failed", "error" -> FAILED
            else -> PENDING
        }
    }
}

data class Todo(val text: String, val state: TodoState)

/** One row in the session timeline (matches the screen recording). */
sealed interface Item {
    data class User(val text: String) : Item
    data class Assistant(val text: String, val streaming: Boolean = false) : Item
    data class Thought(val text: String, val seconds: Int = 0, val streaming: Boolean = false) : Item // collapsible
    data class ToolRun(
        val title: String,
        val detail: String,
        val ok: Boolean?,
        val diff: String? = null,
        val output: String? = null,
        val tool: String = "",
    ) : Item // "Ran ...", "Wrote ... +47"
    data class Error(val message: String) : Item
}

data class QueuedMsg(val text: String, val steer: Boolean) // steer = interrupt now, else follow-up after run

data class SessionState(
    val id: String,
    val title: String,
    val mode: Mode = Mode.CODE,
    val project: String = "",
    val items: List<Item> = emptyList(),
    val todos: List<Todo> = emptyList(),
    val queue: List<QueuedMsg> = emptyList(),
    val running: Boolean = false,
    val cancelling: Boolean = false,
    val elapsedSec: Int = 0,
    val activity: String? = null,
    val contextUsed: Int = 0,
    val contextLimit: Int = 0,
    val contextUsedPct: Int = 0,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val cacheRead: Int = 0,
    val model: String = "",
    val providerName: String = "",
    val thinking: String = "Off",
    val error: String? = null,
)
