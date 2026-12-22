package dev.myagent.app.data

import dev.myagent.app.agent.Mode
import java.io.File

/**
 * ICM-style project: numbered folders give the order, markdown files hold the state and scope the context.
 *   CONTEXT.md        what this project is + how to navigate (read first, every session)
 *   STATE.md          current stage, last result, next step (the agent updates it)
 *   00-brief/  10-plan/  20-build/  30-review/   each has its own CONTEXT.md (the contract for that stage)
 *   repo/             the real code (git repo, mounted as /work in the shell)
 * Mode -> stage: Plan = 10-plan, Code = 20-build, Review = 30-review.
 */
object IcmWorkspace {
    private val stages = mapOf("00-brief" to "Capture goal, constraints, done-criteria in brief.md.",
        "10-plan" to "Write plan.md: steps, risks. Read-only. Do not edit repo/.",
        "20-build" to "Implement the plan in repo/. Log what changed in log.md. Update STATE.md.",
        "30-review" to "Review repo/ changes against the plan. Write review.md by severity. Do not edit repo/.")

    fun stageFor(mode: Mode) = when (mode) { Mode.PLAN -> "10-plan"; Mode.CODE -> "20-build"; Mode.REVIEW -> "30-review" }

    fun scaffold(project: File, name: String) {
        File(project, "repo").mkdirs()
        File(project, "CONTEXT.md").writeText("# $name\nRead STATE.md, then the CONTEXT.md of the current stage folder. Only open other folders when told to.\n")
        File(project, "STATE.md").writeText("stage: 00-brief\nlast: (nothing yet)\nnext: write 00-brief/brief.md\n")
        stages.forEach { (dir, rule) -> File(project, dir).apply { mkdirs(); File(this, "CONTEXT.md").writeText("# $dir\n$rule\n") } }
    }

    /** Only these files go into the model's context for a mode -- not the whole project. */
    fun contextFor(project: File, mode: Mode): String =
        listOf("CONTEXT.md", "STATE.md", "${stageFor(mode)}/CONTEXT.md").map { File(project, it) }
            .filter { it.exists() }.joinToString("\n\n") { "## ${it.relativeTo(project)}\n${it.readText()}" }

    /** System prompt for a session: mode rules + workspace layout + the current stage's ICM context. */
    fun systemPrompt(project: File, mode: Mode): String = buildString {
        append(mode.systemPrompt)
        append("\n\nWorkspace: the project folder is mounted as /work in run_shell; the git repository lives in /work/repo. ")
        append("File tool paths are relative to the project root (for example repo/src/main.kt). ")
        append("Use update_todos to keep the task list current and keep progress summaries concise. ")
        append("Reply directly to greetings, thanks, small talk and general questions, without calling any tools. ")
        append("Do not call tools just to get oriented or look around; inspect files or run commands only when the user asks for real work on the project.")
        val ctx = contextFor(project, mode)
        if (ctx.isNotBlank()) {
            append("\n\n")
            append(ctx)
        }
    }
}
