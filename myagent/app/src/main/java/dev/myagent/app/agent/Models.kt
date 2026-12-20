package dev.myagent.app.agent

enum class Mode(val label: String, val canWrite: Boolean, val systemPrompt: String) {
    CODE("Code", true, "You are a coding agent. Edit files, run tools, commit when asked."),
    PLAN("Plan", false, "Read-only. Explore the project and produce a step-by-step plan. Never edit files."),
    REVIEW("Review", false, "Read-only. Review the diff/files and list issues by severity with fixes.")
}

enum class TodoState { PENDING, ACTIVE, DONE }
data class Todo(val text: String, val state: TodoState)

/** One row in the session timeline (matches the screen recording). */
sealed interface Item {
    data class User(val text: String) : Item
    data class Assistant(val text: String, val streaming: Boolean = false) : Item
    data class Thought(val text: String, val seconds: Int) : Item          // collapsible
    data class ToolRun(val title: String, val detail: String, val ok: Boolean?, val diff: String? = null) : Item // "Ran ...", "Wrote ... +47"
}

data class QueuedMsg(val text: String, val steer: Boolean) // steer = interrupt now, else follow-up after run

data class SessionState(
    val id: String, val title: String, val mode: Mode = Mode.CODE,
    val items: List<Item> = emptyList(), val todos: List<Todo> = emptyList(),
    val queue: List<QueuedMsg> = emptyList(),
    val running: Boolean = false, val elapsedSec: Int = 0,
    val contextUsedPct: Int = 0, val model: String = "", val thinking: String = "Off",
)
