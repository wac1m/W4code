package dev.myagent.app.github

import java.io.File

data class PushResult(
    val slug: GitHubRepoSlug,
    val branch: String,
    val commitSha: String?,
    val commitUrl: String?,
    val uploaded: List<String>,
    val deleted: List<String>,
    val unchanged: Int,
    val createdBranch: Boolean = false,
) {
    val upToDate: Boolean get() = uploaded.isEmpty() && deleted.isEmpty()
    val changedCount: Int get() = uploaded.size + deleted.size
}

/**
 * Pushes the local `repo/` snapshot to a GitHub branch using only the REST Git Data API
 * (blobs -> tree -> commit -> ref), so no git binary is required on the phone.
 */
class GitHubPusher(private val api: GitHubApi) {
    suspend fun push(
        slug: GitHubRepoSlug,
        branch: String,
        repoRoot: File,
        message: String,
        deleteMissing: Boolean = true,
    ): PushResult {
        val targetBranch = branch.trim().ifEmpty { "main" }
        val commitMessage = message.trim().ifEmpty { "Update from W4code" }
        if (!repoRoot.isDirectory) {
            throw IllegalArgumentException("Project repo folder not found: ${repoRoot.path}")
        }

        val repo = api.getRepo(slug)
        val existing = api.getBranchHead(slug, targetBranch)
        var baseTree: String? = null
        var parents = emptyList<String>()
        var createBranch = false
        if (existing != null) {
            baseTree = existing.treeSha
            parents = listOf(existing.sha)
        } else {
            createBranch = true
            if (targetBranch != repo.defaultBranch) {
                val defaultHead = api.getBranchHead(slug, repo.defaultBranch)
                if (defaultHead != null) {
                    baseTree = defaultHead.treeSha
                    parents = listOf(defaultHead.sha)
                }
            }
        }

        val scan = scanRepo(repoRoot)
        val remoteTree = if (baseTree != null) api.getTreeRecursive(slug, baseTree) else emptyList()
        if (scan.files.isEmpty() && remoteTree.isNotEmpty()) {
            throw IllegalArgumentException("Local repo/ folder is empty; refusing to delete remote files.")
        }
        val plan = planSync(scan.files, remoteTree) { path -> scan.isIgnoredRemote(path) }
        val deletions = if (deleteMissing) plan.deletes else emptyList()

        if (plan.uploads.isEmpty() && deletions.isEmpty()) {
            if (createBranch && parents.isNotEmpty()) {
                // No content changes, but the requested branch doesn't exist yet: point it at the base commit.
                api.createRef(slug, targetBranch, parents.first())
                val sha = parents.first()
                return PushResult(
                    slug = slug,
                    branch = targetBranch,
                    commitSha = sha,
                    commitUrl = "${repo.htmlUrl.trimEnd('/')}/commit/$sha",
                    uploaded = emptyList(),
                    deleted = emptyList(),
                    unchanged = scan.files.size,
                    createdBranch = true,
                )
            }
            if (scan.files.isEmpty() && remoteTree.isEmpty()) {
                throw IllegalArgumentException("Nothing to push: repo/ has no files.")
            }
            return PushResult(
                slug = slug,
                branch = targetBranch,
                commitSha = null,
                commitUrl = null,
                uploaded = emptyList(),
                deleted = emptyList(),
                unchanged = scan.files.size,
            )
        }

        val treeItems = mutableListOf<GitHubTreeItem>()
        for (file in plan.uploads) {
            val blobSha = api.createBlob(slug, file.bytes)
            treeItems += GitHubTreeItem(path = file.path, sha = blobSha)
        }
        for (path in deletions) {
            treeItems += GitHubTreeItem(path = path, sha = null)
        }

        val newTree = api.createTree(slug, baseTree, treeItems)
        val commit = api.createCommit(slug, commitMessage, newTree, parents)
        if (createBranch) {
            api.createRef(slug, targetBranch, commit.sha)
        } else {
            api.updateRef(slug, targetBranch, commit.sha)
        }
        return PushResult(
            slug = slug,
            branch = targetBranch,
            commitSha = commit.sha,
            commitUrl = commit.url ?: "${repo.htmlUrl.trimEnd('/')}/commit/${commit.sha}",
            uploaded = plan.uploads.map { it.path },
            deleted = deletions,
            unchanged = plan.unchanged,
            createdBranch = createBranch,
        )
    }
}
