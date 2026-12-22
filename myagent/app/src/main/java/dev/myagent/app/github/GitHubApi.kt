package dev.myagent.app.github

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.util.Base64

/**
 * GitHub REST + OAuth device-flow client.
 *
 * The token is supplied lazily by [tokenProvider] so it can live in encrypted storage and be
 * changed at runtime without recreating the API client. Sign-in validation and device flow pass
 * an explicit token / no token instead.
 */
class GitHubApi(
    private val transport: HttpTransport,
    private val tokenProvider: () -> String? = { null },
    private val apiBase: String = "https://api.github.com",
    private val oauthBase: String = "https://github.com",
) {
    fun isSignedIn(): Boolean = !tokenProvider().isNullOrBlank()

    // ---- Auth ----

    suspend fun startDeviceFlow(clientId: String, scopes: String = DEFAULT_SCOPES): GitHubDeviceCode {
        val id = clientId.trim()
        if (id.isEmpty()) throw GitHubException(400, "Missing GitHub OAuth App client ID")
        val res = oauthPost(
            "/login/device/code",
            mapOf("client_id" to id, "scope" to scopes),
        )
        val obj = parseObj(res.body)
        val err = obj?.str("error")
        if (res.code !in 200..299 || obj == null || err != null) {
            throw GitHubException(
                res.code,
                obj?.str("error_description") ?: err ?: "Could not start GitHub device flow (HTTP ${res.code})",
            )
        }
        return GitHubDeviceCode(
            deviceCode = obj.str("device_code") ?: throw GitHubException(res.code, "GitHub response is missing device_code"),
            userCode = obj.str("user_code") ?: throw GitHubException(res.code, "GitHub response is missing user_code"),
            verificationUri = obj.str("verification_uri") ?: obj.str("verification_uri_complete")
                ?: "https://github.com/login/device",
            expiresIn = obj.int("expires_in") ?: 900,
            interval = obj.int("interval") ?: 5,
        )
    }

    suspend fun pollDeviceToken(clientId: String, deviceCode: String): DeviceTokenResult {
        val res = oauthPost(
            "/login/oauth/access_token",
            mapOf(
                "client_id" to clientId.trim(),
                "device_code" to deviceCode,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
            ),
        )
        val obj = parseObj(res.body)
            ?: return DeviceTokenResult.Failure("GitHub returned an unreadable response (HTTP ${res.code})")
        obj.str("access_token")?.takeIf { it.isNotBlank() }?.let { return DeviceTokenResult.Success(it) }
        return when (val err = obj.str("error")) {
            "authorization_pending" -> DeviceTokenResult.Pending
            "slow_down" -> DeviceTokenResult.SlowDown((obj.int("interval") ?: 10).coerceAtLeast(5))
            "expired_token" -> DeviceTokenResult.Expired
            "access_denied" -> DeviceTokenResult.Denied
            null -> DeviceTokenResult.Failure(
                if (res.code !in 200..299) "GitHub sign-in failed: HTTP ${res.code}" else "GitHub sign-in failed"
            )
            else -> DeviceTokenResult.Failure(
                "GitHub sign-in failed: ${obj.str("error_description") ?: err}"
            )
        }
    }

    /** Validates [token] (or the stored token) and returns the signed-in account. */
    suspend fun getUser(token: String? = null): GitHubUser {
        val t = token?.trim()?.takeIf { it.isNotEmpty() } ?: currentToken()
        val res = apiRequest("GET", "/user", token = t)
        val obj = parseObj(requireOk(res, "authenticate"))
        val login = obj?.str("login") ?: throw GitHubException(res.code, "GitHub response did not include a login")
        return GitHubUser(login, obj.str("name"), obj.str("avatar_url"))
    }

    // ---- Repositories ----

    suspend fun getRepo(slug: GitHubRepoSlug): GitHubRepoInfo {
        val res = apiRequest("GET", "/repos/${slug.owner}/${slug.name}")
        val obj = parseObj(requireOk(res, "repository ${slug.fullName}"))
        return GitHubRepoInfo(
            slug = slug,
            defaultBranch = obj?.str("default_branch")?.takeIf { it.isNotBlank() } ?: "main",
            htmlUrl = obj?.str("html_url") ?: "https://github.com/${slug.fullName}",
            private = obj?.bool("private") ?: false,
        )
    }

    suspend fun createRepo(name: String, private: Boolean = true, description: String = ""): GitHubRepoSlug {
        val clean = name.trim()
        if (!Regex("^[A-Za-z0-9._-]+$").matches(clean)) {
            throw GitHubException(400, "Invalid repository name: $name")
        }
        val body = buildJsonObject {
            put("name", clean)
            put("private", private)
            put("auto_init", false)
            if (description.isNotBlank()) put("description", description.trim())
        }
        val res = apiRequest("POST", "/user/repos", body)
        val obj = parseObj(requireOk(res, "create repository $clean"))
        val fullName = obj?.str("full_name")
            ?: throw GitHubException(res.code, "GitHub response did not include the repository name")
        return GitHubRepoSlug.parse(fullName) ?: throw GitHubException(res.code, "Unexpected repository name: $fullName")
    }

    /** Returns the branch head commit and its tree, or null when the branch/repository has no commits yet. */
    suspend fun getBranchHead(slug: GitHubRepoSlug, branch: String): GitHubRemoteRef? {
        val refRes = apiRequest(
            "GET",
            "/repos/${slug.owner}/${slug.name}/git/ref/heads/${encodePath(branch)}",
        )
        if (refRes.code == 404 || refRes.code == 409) return null
        val refObj = parseObj(requireOk(refRes, "branch $branch"))
        val sha = ((refObj?.get("object") as? JsonObject)?.str("sha")) ?: return null
        val commitRes = apiRequest("GET", "/repos/${slug.owner}/${slug.name}/git/commits/$sha")
        val commitObj = parseObj(requireOk(commitRes, "commit $sha"))
        val treeSha = ((commitObj?.get("tree") as? JsonObject)?.str("sha"))
            ?: throw GitHubException(commitRes.code, "Commit $sha has no tree")
        return GitHubRemoteRef(sha, treeSha)
    }

    suspend fun getTreeRecursive(slug: GitHubRepoSlug, treeSha: String): List<RemoteTreeEntry> {
        val res = apiRequest("GET", "/repos/${slug.owner}/${slug.name}/git/trees/$treeSha?recursive=1")
        val obj = parseObj(requireOk(res, "read repository tree"))
        if (obj?.bool("truncated") == true) {
            throw GitHubException(422, "Repository file tree is too large to sync through the GitHub API")
        }
        return (obj?.get("tree") as? JsonArray)?.mapNotNull { el ->
            val e = el as? JsonObject ?: return@mapNotNull null
            val path = e.str("path") ?: return@mapNotNull null
            val type = e.str("type") ?: return@mapNotNull null
            val sha = e.str("sha") ?: return@mapNotNull null
            RemoteTreeEntry(path, type, sha, e.str("mode") ?: "100644")
        } ?: emptyList()
    }

    suspend fun createBlob(slug: GitHubRepoSlug, bytes: ByteArray): String {
        val body = buildJsonObject {
            put("content", Base64.getEncoder().encodeToString(bytes))
            put("encoding", "base64")
        }
        val res = apiRequest("POST", "/repos/${slug.owner}/${slug.name}/git/blobs", body)
        val obj = parseObj(requireOk(res, "create blob"))
        return obj?.str("sha") ?: throw GitHubException(res.code, "Blob response is missing sha")
    }

    suspend fun createTree(slug: GitHubRepoSlug, baseTree: String?, entries: List<GitHubTreeItem>): String {
        val body = buildJsonObject {
            if (baseTree != null) put("base_tree", baseTree)
            put("tree", buildJsonArray {
                entries.forEach { item ->
                    add(buildJsonObject {
                        put("path", item.path)
                        put("mode", item.mode)
                        put("type", item.type)
                        if (item.sha == null) put("sha", JsonNull) else put("sha", item.sha)
                    })
                }
            })
        }
        val res = apiRequest("POST", "/repos/${slug.owner}/${slug.name}/git/trees", body)
        val obj = parseObj(requireOk(res, "create tree"))
        return obj?.str("sha") ?: throw GitHubException(res.code, "Tree response is missing sha")
    }

    suspend fun createCommit(
        slug: GitHubRepoSlug,
        message: String,
        treeSha: String,
        parents: List<String>,
    ): GitHubCommitInfo {
        val body = buildJsonObject {
            put("message", message)
            put("tree", treeSha)
            put("parents", buildJsonArray { parents.forEach { add(JsonPrimitive(it)) } })
        }
        val res = apiRequest("POST", "/repos/${slug.owner}/${slug.name}/git/commits", body)
        val obj = parseObj(requireOk(res, "create commit"))
        val sha = obj?.str("sha") ?: throw GitHubException(res.code, "Commit response is missing sha")
        return GitHubCommitInfo(sha, obj.str("html_url"))
    }

    suspend fun updateRef(slug: GitHubRepoSlug, branch: String, sha: String, force: Boolean = false) {
        val body = buildJsonObject {
            put("sha", sha)
            put("force", force)
        }
        val res = apiRequest(
            "PATCH",
            "/repos/${slug.owner}/${slug.name}/git/refs/heads/${encodePath(branch)}",
            body,
        )
        requireOk(res, "update branch $branch")
    }

    suspend fun createRef(slug: GitHubRepoSlug, branch: String, sha: String) {
        val body = buildJsonObject {
            put("ref", "refs/heads/$branch")
            put("sha", sha)
        }
        val res = apiRequest("POST", "/repos/${slug.owner}/${slug.name}/git/refs", body)
        requireOk(res, "create branch $branch")
    }

    // ---- Pull requests ----

    suspend fun listOpenPulls(login: String): List<GitHubPullRequest> {
        val query = encodeQuery("is:pr is:open involves:$login")
        val res = apiRequest("GET", "/search/issues?q=$query&sort=updated&order=desc&per_page=50")
        val obj = parseObj(requireOk(res, "list pull requests"))
        return (obj?.get("items") as? JsonArray)?.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            val number = item.int("number") ?: return@mapNotNull null
            val title = item.str("title") ?: return@mapNotNull null
            val htmlUrl = item.str("html_url") ?: return@mapNotNull null
            val repo = item.str("repository_url")?.substringAfter("/repos/", "")?.takeIf { it.isNotBlank() }
                ?: htmlUrl.substringAfter("github.com/", "").split("/").take(2).joinToString("/")
            val author = ((item["user"] as? JsonObject)?.str("login")).orEmpty()
            val draft = item.bool("draft") ?: ((item["pull_request"] as? JsonObject)?.bool("draft") ?: false)
            GitHubPullRequest(
                number = number,
                title = title,
                repo = repo,
                author = author,
                htmlUrl = htmlUrl,
                updatedAt = item.str("updated_at").orEmpty(),
                draft = draft,
            )
        } ?: emptyList()
    }

    // ---- Plumbing ----

    private fun currentToken(): String =
        tokenProvider()?.trim()?.takeIf { it.isNotEmpty() } ?: throw GitHubException(401, "Not signed in to GitHub")

    private suspend fun apiRequest(
        method: String,
        path: String,
        body: JsonObject? = null,
        token: String? = currentToken(),
    ): HttpResult {
        val headers = buildMap {
            put("Accept", "application/vnd.github+json")
            put("X-GitHub-Api-Version", "2022-11-28")
            put("User-Agent", "W4code-MyAgent")
            if (token != null) put("Authorization", "Bearer $token")
        }
        return transport.execute(method, "$apiBase$path", headers, body?.toString())
    }

    private suspend fun oauthPost(path: String, form: Map<String, String>): HttpResult {
        val body = form.entries.joinToString("&") { "${encodeQuery(it.key)}=${encodeQuery(it.value)}" }
        return transport.execute(
            "POST",
            "$oauthBase$path",
            mapOf(
                "Accept" to "application/json",
                "Content-Type" to "application/x-www-form-urlencoded",
                "User-Agent" to "W4code-MyAgent",
            ),
            body,
        )
    }

    private fun requireOk(res: HttpResult, context: String): String {
        if (res.code in 200..299) return res.body
        val msg = parseObj(res.body)?.str("message")
        val detail = msg ?: res.body.trim().take(200).ifEmpty { "request failed" }
        throw GitHubException(res.code, "GitHub HTTP ${res.code}: $detail ($context)")
    }

    private fun parseObj(body: String): JsonObject? = try {
        json.parseToJsonElement(body) as? JsonObject
    } catch (_: Exception) {
        null
    }

    companion object {
        const val DEFAULT_SCOPES = "repo workflow"

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        internal fun encodeQuery(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

        private fun encodePath(value: String): String =
            value.split('/').joinToString("/") { encodeQuery(it).replace("+", "%20") }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

        private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}
