package dev.myagent.app.agent

import dev.myagent.app.data.IcmWorkspace
import dev.myagent.app.data.SettingsStore
import dev.myagent.app.data.Workspace
import dev.myagent.app.github.GitHubApi
import dev.myagent.app.github.GitHubPusher
import dev.myagent.app.providers.OpenAiCompatibleProvider
import dev.myagent.app.runtime.RuntimeManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.UUID

/** Owns the live agent sessions for the process and wires each one to its project folder and settings. */
class SessionManager(
    private val workspace: Workspace,
    private val runtime: RuntimeManager,
    private val settings: SettingsStore,
    private val github: GitHubApi,
) {
    private val githubPusher = GitHubPusher(github)
    private val _loops = MutableStateFlow<List<AgentLoop>>(emptyList())
    val loops: StateFlow<List<AgentLoop>> = _loops

    fun create(project: String, mode: Mode = Mode.CODE, title: String = "New session"): AgentLoop {
        val name = try {
            Workspace.safeName(project)
        } catch (_: Exception) {
            "Scratchpad"
        }
        val dir = workspace.project(name)
        if (!File(dir, "CONTEXT.md").exists()) IcmWorkspace.scaffold(dir, name)
        val cfg = settings.config.value
        var loopRef: AgentLoop? = null
        val tools = ToolRegistry.default(
            projectDir = { dir },
            runtime = runtime,
            onTodos = { todos -> loopRef?.applyTodos(todos) },
            github = github,
            githubPusher = githubPusher,
            savedGitHubTarget = { settings.gitHubTarget(name) },
            saveGitHubTarget = { repo, branch -> settings.saveGitHubTarget(name, repo, branch) },
        )
        val loop = AgentLoop(
            providerFactory = { c -> OpenAiCompatibleProvider(c) },
            config = { settings.config.value },
            tools = tools,
            systemPrompt = { m ->
                val gh = settings.github.value
                val hint = if (gh.signedIn) {
                    "\n\nGitHub is connected as @${gh.login}. Use github_push to commit and push repo/ changes when the user asks to push; " +
                        "use github_create_repo first if they want a new GitHub repository."
                } else ""
                IcmWorkspace.systemPrompt(dir, m) + hint
            },
            initial = SessionState(
                id = UUID.randomUUID().toString().take(8),
                title = title,
                mode = mode,
                project = name,
                model = cfg.model,
                providerName = cfg.name,
                contextLimit = cfg.contextLimit,
            ),
        )
        loopRef = loop
        _loops.update { listOf(loop) + it }
        return loop
    }

    fun find(id: String): AgentLoop? = _loops.value.firstOrNull { it.state.value.id == id }

    fun forProject(project: String): List<AgentLoop> = _loops.value.filter { it.state.value.project == project }
}
