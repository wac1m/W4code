package dev.myagent.app.github

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GitHubApiTest {
    private data class Req(
        val method: String,
        val url: String,
        val headers: Map<String, String>,
        val body: String?,
    )

    private class FakeTransport(
        private val handler: (Req) -> HttpResult,
    ) : HttpTransport {
        val requests = mutableListOf<Req>()
        override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
            val req = Req(method, url, headers, body)
            requests += req
            return handler(req)
        }
    }

    private fun api(
        token: String? = "stored-token",
        handler: (Req) -> HttpResult,
    ): Pair<GitHubApi, FakeTransport> {
        val transport = FakeTransport(handler)
        return GitHubApi(transport, tokenProvider = { token }) to transport
    }

    private fun json(body: String): JsonObject = Json.parseToJsonElement(body) as JsonObject

    @Test
    fun `starts device flow and parses code response`() = runBlocking {
        val (client, transport) = api(token = null) {
            HttpResult(
                200,
                """{"device_code":"dev123","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device","expires_in":900,"interval":5}""",
            )
        }

        val code = client.startDeviceFlow("client-1")

        assertEquals("dev123", code.deviceCode)
        assertEquals("ABCD-1234", code.userCode)
        assertEquals("https://github.com/login/device", code.verificationUri)
        assertEquals(900, code.expiresIn)
        assertEquals(5, code.interval)
        val req = transport.requests.single()
        assertEquals("POST", req.method)
        assertEquals("https://github.com/login/device/code", req.url)
        assertEquals("application/json", req.headers["Accept"])
        assertEquals("application/x-www-form-urlencoded", req.headers["Content-Type"])
        assertTrue(req.body!!.contains("client_id=client-1"))
        assertTrue(req.body!!.contains("scope=repo+workflow"))
    }

    @Test
    fun `device flow requires client id and reports start errors`() = runBlocking {
        val (client, transport) = api(token = null) { HttpResult(200, """{"error":"invalid_client","error_description":"bad client"}""") }
        try {
            client.startDeviceFlow("  ")
            fail("expected exception")
        } catch (e: GitHubException) {
            assertTrue(e.message!!.contains("client ID"))
        }
        assertTrue(transport.requests.isEmpty())

        try {
            client.startDeviceFlow("bad")
            fail("expected exception")
        } catch (e: GitHubException) {
            assertTrue(e.message!!.contains("bad client"))
        }
    }

    @Test
    fun `poll device token handles every documented state`() = runBlocking {
        val responses = ArrayDeque(
            listOf(
                HttpResult(200, """{"error":"authorization_pending"}"""),
                HttpResult(200, """{"error":"slow_down","interval":15}"""),
                HttpResult(200, """{"error":"access_denied"}"""),
                HttpResult(200, """{"error":"expired_token"}"""),
                HttpResult(200, """{"access_token":"gho_abc","token_type":"bearer","scope":"repo"}"""),
                HttpResult(200, """{"error":"incorrect_client_credentials","error_description":"wrong app"}"""),
                HttpResult(500, "oops"),
            )
        )
        val (client, transport) = api(token = null) { responses.removeFirst() }

        assertEquals(DeviceTokenResult.Pending, client.pollDeviceToken("cid", "dev"))
        assertEquals(DeviceTokenResult.SlowDown(15), client.pollDeviceToken("cid", "dev"))
        assertEquals(DeviceTokenResult.Denied, client.pollDeviceToken("cid", "dev"))
        assertEquals(DeviceTokenResult.Expired, client.pollDeviceToken("cid", "dev"))
        assertEquals(DeviceTokenResult.Success("gho_abc"), client.pollDeviceToken("cid", "dev"))
        val failure = client.pollDeviceToken("cid", "dev") as DeviceTokenResult.Failure
        assertTrue(failure.message.contains("wrong app"))
        val serverError = client.pollDeviceToken("cid", "dev") as DeviceTokenResult.Failure
        assertTrue(serverError.message.contains("500"))

        val first = transport.requests.first()
        assertEquals("https://github.com/login/oauth/access_token", first.url)
        assertTrue(first.body!!.contains("device_code=dev"))
        assertTrue(first.body!!.contains("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code"))
    }

    @Test
    fun `validates a token and returns the signed in user`() = runBlocking {
        val (client, transport) = api(token = "stored") { req ->
            if (req.url.endsWith("/user") && req.headers["Authorization"] == "Bearer pasted") {
                HttpResult(200, """{"login":"wac1m","name":"Wassim","avatar_url":"https://example/a.png"}""")
            } else {
                HttpResult(401, """{"message":"Bad credentials"}""")
            }
        }

        val user = client.getUser("pasted")
        assertEquals("wac1m", user.login)
        assertEquals("Wassim", user.name)
        assertEquals("https://example/a.png", user.avatarUrl)
        val req = transport.requests.single()
        assertEquals("GET", req.method)
        assertEquals("https://api.github.com/user", req.url)
        assertEquals("Bearer pasted", req.headers["Authorization"])
        assertEquals("application/vnd.github+json", req.headers["Accept"])
        assertTrue(client.isSignedIn())

        try {
            client.getUser("wrong")
            fail("expected exception")
        } catch (e: GitHubException) {
            assertEquals(401, e.code)
            assertTrue(e.message!!.contains("Bad credentials"))
        }
    }

    @Test
    fun `unsigned client rejects api calls`() = runBlocking {
        val (client, transport) = api(token = null) { HttpResult(200, "{}") }
        assertFalse(client.isSignedIn())
        try {
            client.getUser()
            fail("expected exception")
        } catch (e: GitHubException) {
            assertEquals(401, e.code)
        }
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `creates repository and validates its name`() = runBlocking {
        val (client, transport) = api { HttpResult(201, """{"full_name":"wac1m/new-repo","html_url":"https://github.com/wac1m/new-repo"}""") }

        val slug = client.createRepo("new-repo", private = false, description = "hello")
        assertEquals("wac1m/new-repo", slug.fullName)
        val req = transport.requests.single()
        assertEquals("POST", req.method)
        assertEquals("https://api.github.com/user/repos", req.url)
        assertEquals("Bearer stored-token", req.headers["Authorization"])
        val body = json(req.body!!)
        assertEquals("new-repo", body["name"]!!.jsonPrimitive.content)
        assertEquals("false", body["private"]!!.jsonPrimitive.content)
        assertEquals("false", body["auto_init"]!!.jsonPrimitive.content)
        assertEquals("hello", body["description"]!!.jsonPrimitive.content)

        try {
            client.createRepo("bad name")
            fail("expected exception")
        } catch (e: GitHubException) {
            assertEquals(400, e.code)
        }
    }

    @Test
    fun `lists open pull requests from search results`() = runBlocking {
        val (client, transport) = api { req ->
            if (req.url.contains("/search/issues")) {
                HttpResult(
                    200,
                    """{"total_count":2,"items":[
                        {"number":12,"title":"Fix login","html_url":"https://github.com/acme/app/pull/12","repository_url":"https://api.github.com/repos/acme/app","user":{"login":"alice"},"updated_at":"2026-12-21T10:00:00Z","draft":false},
                        {"number":7,"title":"Draft docs","html_url":"https://github.com/acme/docs/pull/7","repository_url":"https://api.github.com/repos/acme/docs","user":{"login":"bob"},"updated_at":"2026-12-20T09:00:00Z","draft":true}
                    ]}""",
                )
            } else {
                HttpResult(404, """{"message":"Not Found"}""")
            }
        }

        val pulls = client.listOpenPulls("wac1m")
        assertEquals(2, pulls.size)
        assertEquals(GitHubPullRequest(12, "Fix login", "acme/app", "alice", "https://github.com/acme/app/pull/12", "2026-12-21T10:00:00Z", false), pulls[0])
        assertEquals("acme/docs", pulls[1].repo)
        assertTrue(pulls[1].draft)
        val req = transport.requests.single()
        assertTrue(req.url.contains("q=is%3Apr+is%3Aopen+involves%3Awac1m"))
        assertTrue(req.url.contains("per_page=50"))
        assertEquals("Bearer stored-token", req.headers["Authorization"])
    }

    @Test
    fun `tree parsing rejects truncated responses`() = runBlocking {
        val (client, _) = api { HttpResult(200, """{"sha":"t","truncated":true,"tree":[]}""") }
        try {
            client.getTreeRecursive(GitHubRepoSlug("o", "r"), "t")
            fail("expected exception")
        } catch (e: GitHubException) {
            assertTrue(e.message!!.contains("too large"))
        }
    }

    @Test
    fun `branch ref helpers surface GitHub errors`() = runBlocking {
        val (client, transport) = api { req ->
            when {
                req.url.endsWith("/git/ref/heads/main") -> HttpResult(200, """{"object":{"sha":"c1"}}""")
                req.url.endsWith("/git/commits/c1") -> HttpResult(200, """{"tree":{"sha":"t1"}}""")
                req.url.endsWith("/git/ref/heads/missing") -> HttpResult(404, """{"message":"Not Found"}""")
                else -> HttpResult(200, """{"ref":"refs/heads/main","object":{"sha":"c1"}}""")
            }
        }
        val slug = GitHubRepoSlug("o", "r")
        assertEquals(GitHubRemoteRef("c1", "t1"), client.getBranchHead(slug, "main"))
        assertEquals(null, client.getBranchHead(slug, "missing"))
        assertNotNull(transport.requests.last())
    }
}
