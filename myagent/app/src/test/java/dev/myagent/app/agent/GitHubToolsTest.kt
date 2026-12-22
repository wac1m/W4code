package dev.myagent.app.agent

import dev.myagent.app.github.GitHubApi
import dev.myagent.app.github.GitHubPusher
import dev.myagent.app.github.HttpResult
import dev.myagent.app.github.HttpTransport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitHubToolsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private data class Req(val method: String, val url: String, val body: String?)

    private class FakeTransport(
        private val handler: (Req) -> HttpResult,
    ) : HttpTransport {
        val requests = mutableListOf<Req>()
        override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
            val r = Req(method, url, body)
            requests += r
            return handler(r)
        }
    }

    private fun projectWithRepo(): File {
        val project = tmp.newFolder("project")
        File(project, "repo").mkdirs()
        File(project, "repo/a.txt").writeText("hello\n")
        return project
    }

    private fun pushFakeTransport(owner: String, name: String): FakeTransport = FakeTransport { req ->
        val path = req.url.removePrefix("https://api.github.com")
        when {
            req.method == "GET" && path == "/repos/$owner/$name" ->
                HttpResult(200, """{"default_branch":"main","html_url":"https://github.com/$owner/$name","private":false}""")
            req.method == "GET" && path.contains("/git/ref/heads/") ->
                HttpResult(404, """{"message":"Not Found"}""")
            req.method == "POST" && path.endsWith("/git/blobs") ->
                HttpResult(201, """{"sha":"blob1"}""")
            req.method == "POST" && path.endsWith("/git/trees") ->
                HttpResult(201, """{"sha":"tree1"}""")
            req.method == "POST" && path.endsWith("/git/commits") ->
                HttpResult(201, """{"sha":"commit1234567","html_url":"https://github.com/$owner/$name/commit/commit1234567"}""")
            req.method == "POST" && path.endsWith("/git/refs") ->
                HttpResult(201, """{"ref":"refs/heads/x","object":{"sha":"commit1234567"}}""")
            else -> HttpResult(404, """{"message":"Not Found"}""")
        }
    }

    @Test
    fun `push tool explains when github is not connected`() = runBlocking {
        val api = GitHubApi(FakeTransport { HttpResult(500, "should not be called") }, tokenProvider = { null })
        val tool = GitHubPushTool(api, GitHubPusher(api), { projectWithRepo() })
        val result = tool.run(mapOf("message" to "hi"))
        assertFalse(result.ok)
        assertTrue(result.content.contains("not signed in"))
    }

    @Test
    fun `push tool asks for a repo when none is configured`() = runBlocking {
        val api = GitHubApi(FakeTransport { HttpResult(500, "should not be called") }, tokenProvider = { "t" })
        val project = projectWithRepo()
        val tool = GitHubPushTool(api, GitHubPusher(api), { project })
        val result = tool.run(mapOf("message" to "hi"))
        assertFalse(result.ok)
        assertTrue(result.content.contains("No GitHub repository is configured"))
    }

    @Test
    fun `push tool rejects an invalid repo argument`() = runBlocking {
        val api = GitHubApi(FakeTransport { HttpResult(500, "should not be called") }, tokenProvider = { "t" })
        val project = projectWithRepo()
        val tool = GitHubPushTool(api, GitHubPusher(api), { project })
        val result = tool.run(mapOf("message" to "hi", "repo" to "not-a-repo"))
        assertFalse(result.ok)
        assertTrue(result.content.contains("Invalid repo"))
    }

    @Test
    fun `push tool uses saved target and reports the commit`() = runBlocking {
        val transport = pushFakeTransport("wac1m", "demo")
        val api = GitHubApi(transport, tokenProvider = { "t" })
        val project = projectWithRepo()
        var saved: Pair<String, String>? = "wac1m/demo" to "dev"
        var savedCall: Pair<String, String>? = null
        val tool = GitHubPushTool(
            api = api,
            pusher = GitHubPusher(api),
            projectDir = { project },
            savedTarget = { saved },
            saveTarget = { repo, branch -> savedCall = repo to branch; saved = repo to branch },
        )

        val result = tool.run(mapOf("message" to "First push"))

        assertTrue(result.content, result.ok)
        assertTrue(result.content.contains("Pushed 1 file change(s) to wac1m/demo@dev in commit commit1."))
        assertTrue(result.content.contains("https://github.com/wac1m/demo/commit/commit1234567"))
        assertEquals("wac1m/demo" to "dev", savedCall)
        assertTrue(transport.requests.any { it.method == "POST" && it.url.endsWith("/git/refs") })
        val treeBody = Json.parseToJsonElement(transport.requests.single { it.url.endsWith("/git/trees") }.body!!) as JsonObject
        assertFalse(treeBody.containsKey("base_tree"))
        assertTrue(treeBody["tree"].toString().contains("a.txt"))
    }

    @Test
    fun `push tool infers repo and branch from git metadata`() = runBlocking {
        val transport = pushFakeTransport("acme", "app")
        val api = GitHubApi(transport, tokenProvider = { "t" })
        val project = projectWithRepo()
        val repoDir = File(project, "repo")
        File(repoDir, ".git").mkdirs()
        File(repoDir, ".git/HEAD").writeText("ref: refs/heads/trunk\n")
        File(repoDir, ".git/config").writeText("[remote \"origin\"]\n\turl = https://github.com/acme/app.git\n")
        var savedCall: Pair<String, String>? = null
        val tool = GitHubPushTool(
            api = api,
            pusher = GitHubPusher(api),
            projectDir = { project },
            saveTarget = { repo, branch -> savedCall = repo to branch },
        )

        val result = tool.run(mapOf("message" to "Push via origin"))

        assertTrue(result.content, result.ok)
        assertTrue(result.content.contains("Pushed 1 file change(s) to acme/app@trunk"))
        assertEquals("acme/app" to "trunk", savedCall)
        assertTrue(transport.requests.any { it.method == "GET" && it.url.endsWith("/git/ref/heads/trunk") })
    }

    @Test
    fun `push tool surfaces push failures as tool errors`() = runBlocking {
        val transport = FakeTransport { HttpResult(401, """{"message":"Bad credentials"}""") }
        val api = GitHubApi(transport, tokenProvider = { "t" })
        val tool = GitHubPushTool(api, GitHubPusher(api), { projectWithRepo() })
        val result = tool.run(mapOf("message" to "hi", "repo" to "o/r"))
        assertFalse(result.ok)
        assertTrue(result.content.contains("GitHub push failed"))
        assertTrue(result.content.contains("Bad credentials"))
    }

    @Test
    fun `create repo tool defaults to private and honors public flag`() = runBlocking {
        val transport = FakeTransport { HttpResult(201, """{"full_name":"me/new-repo"}""") }
        val api = GitHubApi(transport, tokenProvider = { "t" })
        val tool = GitHubCreateRepoTool(api)

        val first = tool.run(mapOf("name" to "new-repo"))
        assertTrue(first.ok)
        assertTrue(first.content.contains("Created private repository me/new-repo"))
        val firstBody = Json.parseToJsonElement(transport.requests.first().body!!) as JsonObject
        assertEquals("true", firstBody["private"]!!.jsonPrimitive.content)

        val second = tool.run(mapOf("name" to "new-repo", "private" to "false"))
        assertTrue(second.ok)
        assertTrue(second.content.contains("Created public repository"))
        val secondBody = Json.parseToJsonElement(transport.requests.last().body!!) as JsonObject
        assertEquals("false", secondBody["private"]!!.jsonPrimitive.content)
    }

    @Test
    fun `create repo tool requires sign in and a name`() = runBlocking {
        val unsigned = GitHubApi(FakeTransport { HttpResult(500, "") }, tokenProvider = { null })
        val unsignedResult = GitHubCreateRepoTool(unsigned).run(mapOf("name" to "x"))
        assertFalse(unsignedResult.ok)
        assertTrue(unsignedResult.content.contains("not signed in"))

        val signed = GitHubApi(FakeTransport { HttpResult(500, "") }, tokenProvider = { "t" })
        val missingName = GitHubCreateRepoTool(signed).run(emptyMap())
        assertFalse(missingName.ok)
        assertTrue(missingName.content.contains("Missing 'name'"))
    }
}
