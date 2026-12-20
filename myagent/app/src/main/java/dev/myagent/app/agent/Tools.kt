package dev.myagent.app.agent

import dev.myagent.app.data.Workspace
import dev.myagent.app.github.GitHubRepo

interface Tool { val name: String; val writes: Boolean; suspend fun run(args: Map<String, String>): String }

class ToolRegistry(ws: Workspace, gh: GitHubRepo, shell: Tool) {
    private val tools: List<Tool> = listOf(
        shell, // run_shell (runtime/ShellRunner.kt)
        // TODO implement each: read_file, list_dir, grep, write_file, edit_file, update_todos, git_commit_push, web_search
    )
    /** PLAN and REVIEW modes may only call tools where writes == false. */
    suspend fun run(mode: Mode, name: String, args: Map<String, String>): String {
        val t = tools.firstOrNull { it.name == name } ?: return "Unknown tool: $name"
        if (t.writes && !mode.canWrite) return "Blocked: ${mode.label} mode is read-only."
        return t.run(args)
    }
}
