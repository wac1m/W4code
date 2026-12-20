package dev.myagent.app.runtime

import dev.myagent.app.agent.Tool
import dev.myagent.app.agent.ToolResult
import dev.myagent.app.agent.prop
import dev.myagent.app.agent.schema
import java.io.File

/** The agent's `run_shell` tool. Runs in the project folder (/work). */
class RunShellTool(private val rt: RuntimeManager, private val projectDir: () -> File) : Tool {
    override val name = "run_shell"
    override val writes = true
    override val description =
        "Run a shell command inside the Alpine Linux runtime. The project root is /work (the git repo is /work/repo). " +
            "Each call starts a fresh shell; prefer non-interactive commands. Returns stdout+stderr and the exit code."
    override val parameters = schema(
        "command" to prop("string", "Shell command to run"),
        "timeout_s" to prop("integer", "Timeout in seconds (default 120, max 900)"),
        required = listOf("command"),
    )

    override suspend fun run(args: Map<String, String>): ToolResult {
        if (rt.state.value != RuntimeState.Ready) {
            return ToolResult(false, "Runtime not installed. Open Settings > Runtimes to install it.")
        }
        val cmd = args["command"] ?: return ToolResult(false, "Missing 'command'")
        val timeoutMs = (args["timeout_s"]?.toLongOrNull() ?: 120L).coerceIn(1L, 900L) * 1000
        val (code, out) = rt.exec(projectDir(), cmd, timeoutMs)
        return ToolResult(ok = code == 0, content = "${out.takeLast(20_000)}[exit $code]")
    }
}
