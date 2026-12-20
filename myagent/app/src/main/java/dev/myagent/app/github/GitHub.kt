package dev.myagent.app.github

/** GitHub-only sign-in via OAuth device flow (scopes: repo, workflow). Token goes in encrypted storage. */
class GitHubAuth(private val clientId: String) {
    // TODO: POST github.com/login/device/code -> show user_code -> poll /login/oauth/access_token
    // Fallback: paste a personal access token.
}

/** Commit & push with no git binary: GitHub REST (create blobs -> tree -> commit -> update ref). */
class GitHubRepo(private val token: () -> String?) {
    suspend fun createPrivateRepo(name: String) { /* TODO */ }
    suspend fun commitAndPush(owner: String, repo: String, branch: String, message: String, changedFiles: Map<String, ByteArray>) { /* TODO */ }
    // TODO: listPulls(), createPull() for the Pulls tab
}
