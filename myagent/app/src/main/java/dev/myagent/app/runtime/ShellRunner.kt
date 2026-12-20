package dev.myagent.app.runtime

import dev.myagent.app.agent.Tool
import java.io.File

/** The agent's `run_shell` tool. Runs in the project folder (/work). */
class RunShellTool(private val rt: RuntimeManager, private val projectDir: () -> File) : Tool {
    override val name = "run_shell"
    override val writes = true
    override suspend fun run(args: Map<String, String>): String {
        if (rt.state.value != RuntimeState.Ready) return "Runtime not installed. Open Settings > Runtimes."
        val (code, out) = rt.exec(projectDir(), args["command"] ?: return "missing command", (args["timeout_s"]?.toLongOrNull() ?: 120L) * 1000)
        return "$out[exit $code]"
    }
}
