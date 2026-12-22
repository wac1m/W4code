package dev.myagent.app.agent

import dev.myagent.app.github.GitHubApi
import dev.myagent.app.github.GitHubPusher
import dev.myagent.app.github.GitHubRepoSlug
import dev.myagent.app.github.currentBranch
import dev.myagent.app.github.parseGitHubRemote
import dev.myagent.app.github.remoteOrigin
import java.io.File

/** Commits the local `repo/` snapshot and pushes it to GitHub through the REST API. */
class GitHubPushTool(
    private val api: GitHubApi,
    private val pusher: GitHubPusher,
    private val projectDir: () -> File,
    private val savedTarget: () -> Pair<String, String>? = { null },
    private val saveTarget: (String, String) -> Unit = { _, _ -> },
) : Tool {
    override val name = "github_push"
    override val writes = true
    override val description =
        "Commit all current files in the project's repo/ folder and push them to GitHub as one commit " +
            "(uses the GitHub REST API, no git binary needed). Requires the user to be signed in to GitHub in the app. " +
            "Files matching .gitignore and the .git folder are skipped; files missing locally are deleted from the remote branch. " +
            "Returns a clear error when nothing is configured so you can ask the user for owner/name and branch."
    override val parameters = schema(
        "message" to prop("string", "Commit message"),
        "repo" to prop("string", "GitHub repository as owner/name. Optional if saved for this project or set as origin in repo/.git/config."),
        "branch" to prop("string", "Target branch. Optional; defaults to the current git branch, saved branch, or main."),
        required = listOf("message"),
    )

    override suspend fun run(args: Map<String, String>): ToolResult {
        if (!api.isSignedIn()) {
            return ToolResult(false, "GitHub is not signed in. Open Settings > GitHub (sign in) and add a personal access token or complete device sign-in.")
        }
        val message = args["message"]?.trim().orEmpty()
        if (message.isEmpty()) return ToolResult(false, "Missing 'message'")
        val root = File(projectDir(), "repo")
        val saved = savedTarget()
        val repoArg = args["repo"]?.trim().orEmpty()
        val slug = when {
            repoArg.isNotEmpty() -> GitHubRepoSlug.parse(repoArg)
                ?: return ToolResult(false, "Invalid repo '$repoArg'; use owner/name.")
            saved?.first != null -> GitHubRepoSlug.parse(saved.first)
            else -> remoteOrigin(root)?.let { parseGitHubRemote(it) }
        } ?: return ToolResult(
            false,
            "No GitHub repository is configured for this project. Pass repo=\"owner/name\" or add a GitHub origin remote in repo/.git/config.",
        )
        val branch = args["branch"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: currentBranch(root)
            ?: saved?.takeIf { it.first.equals(slug.fullName, ignoreCase = true) }?.second?.takeIf { it.isNotBlank() }
            ?: "main"
        return try {
            val result = pusher.push(slug, branch, root, message)
            saveTarget(slug.fullName, branch)
            if (result.upToDate) {
                val extra = if (result.createdBranch) " Created branch ${result.branch} at ${result.commitSha?.take(7)}." else ""
                ToolResult(true, "Already up to date on ${slug.fullName}@${result.branch} (${result.unchanged} files).$extra")
            } else {
                val lines = buildList {
                    add("Pushed ${result.changedCount} file change(s) to ${slug.fullName}@${result.branch} in commit ${result.commitSha?.take(7)}.")
                    if (!result.commitUrl.isNullOrBlank()) add(result.commitUrl)
                    if (result.uploaded.isNotEmpty()) {
                        add("Updated: " + summarize(result.uploaded))
                    }
                    if (result.deleted.isNotEmpty()) {
                        add("Deleted: " + summarize(result.deleted))
                    }
                    add("Unchanged: ${result.unchanged} file(s).")
                }
                ToolResult(true, lines.joinToString("\n"))
            }
        } catch (e: Exception) {
            ToolResult(false, "GitHub push failed: ${e.message ?: e}")
        }
    }

    private fun summarize(paths: List<String>): String =
        paths.take(20).joinToString(", ") + if (paths.size > 20) " (+${paths.size - 20} more)" else ""
}

/** Creates a new repository under the signed-in user's account, ready for github_push. */
class GitHubCreateRepoTool(private val api: GitHubApi) : Tool {
    override val name = "github_create_repo"
    override val writes = true
    override val description =
        "Create a new GitHub repository under the signed-in user's account. Returns owner/name suitable for github_push. " +
            "Defaults to private; set private=false to make it public."
    override val parameters = schema(
        "name" to prop("string", "Repository name (letters, digits, '.', '_', '-')"),
        "private" to prop("boolean", "true for a private repository (default), false for public"),
        "description" to prop("string", "Optional repository description"),
        required = listOf("name"),
    )

    override suspend fun run(args: Map<String, String>): ToolResult {
        if (!api.isSignedIn()) {
            return ToolResult(false, "GitHub is not signed in. Open Settings > GitHub (sign in) to connect an account.")
        }
        val name = args["name"]?.trim().orEmpty()
        if (name.isEmpty()) return ToolResult(false, "Missing 'name'")
        val private = when (args["private"]?.trim()?.lowercase()) {
            "false", "0", "no", "public" -> false
            else -> true
        }
        return try {
            val slug = api.createRepo(name, private, args["description"].orEmpty())
            ToolResult(
                true,
                "Created ${if (private) "private" else "public"} repository ${slug.fullName}. " +
                    "Push with github_push using repo=\"${slug.fullName}\".",
            )
        } catch (e: Exception) {
            ToolResult(false, "Could not create repository: ${e.message ?: e}")
        }
    }
}
