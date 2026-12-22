package dev.myagent.app.github

import java.io.IOException

/** An error response from GitHub (or a local GitHub precondition failure). */
class GitHubException(val code: Int, message: String) : IOException(message)

data class GitHubUser(val login: String, val name: String? = null, val avatarUrl: String? = null)

data class GitHubDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresIn: Int,
    val interval: Int,
)

sealed interface DeviceTokenResult {
    data class Success(val token: String) : DeviceTokenResult
    data object Pending : DeviceTokenResult
    data class SlowDown(val interval: Int) : DeviceTokenResult
    data object Expired : DeviceTokenResult
    data object Denied : DeviceTokenResult
    data class Failure(val message: String) : DeviceTokenResult
}

data class GitHubRepoSlug(val owner: String, val name: String) {
    val fullName: String get() = "$owner/$name"

    companion object {
        fun parse(raw: String): GitHubRepoSlug? {
            var s = raw.trim()
            if (s.startsWith("https://github.com/", ignoreCase = true)) {
                s = s.substring("https://github.com/".length)
            }
            s = s.trimEnd('/').removeSuffix(".git")
            val parts = s.split("/")
            if (parts.size != 2) return null
            val owner = parts[0].trim()
            val name = parts[1].trim()
            if (!owner.matches(Regex("[A-Za-z0-9_.-]+")) || !name.matches(Regex("[A-Za-z0-9_.-]+"))) return null
            return GitHubRepoSlug(owner, name)
        }
    }
}

data class GitHubRepoInfo(
    val slug: GitHubRepoSlug,
    val defaultBranch: String,
    val htmlUrl: String,
    val private: Boolean,
)

data class GitHubRemoteRef(val sha: String, val treeSha: String)

data class RemoteTreeEntry(
    val path: String,
    val type: String,
    val sha: String,
    val mode: String,
)

data class GitHubTreeItem(
    val path: String,
    val mode: String = "100644",
    val type: String = "blob",
    val sha: String?, // null deletes the path when a base_tree is supplied
)

data class GitHubCommitInfo(val sha: String, val url: String?)

data class GitHubPullRequest(
    val number: Int,
    val title: String,
    val repo: String,
    val author: String,
    val htmlUrl: String,
    val updatedAt: String,
    val draft: Boolean = false,
)
