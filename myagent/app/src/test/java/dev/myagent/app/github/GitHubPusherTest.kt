package dev.myagent.app.github

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class GitHubPusherTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val slug = GitHubRepoSlug("o", "r")

    private data class Req(val method: String, val url: String, val body: String?)

    private class RecordingTransport(
        private val handler: (Req) -> HttpResult,
    ) : HttpTransport {
        val requests = mutableListOf<Req>()
        override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
            val req = Req(method, url, body)
            requests += req
            return handler(req)
        }
    }

    /** Minimal in-memory implementation of the GitHub Git Data API used by GitHubPusher. */
    private inner class FakeGitHub {
        var defaultBranch = "main"
        val refs = mutableMapOf<String, String>()
        val commits = mutableMapOf<String, Pair<String, List<String>>>()
        val trees = mutableMapOf<String, MutableMap<String, String>>()
        val blobs = mutableMapOf<String, ByteArray>()
        val treeBodies = mutableListOf<JsonObject>()
        val commitBodies = mutableListOf<JsonObject>()
        val requests = mutableListOf<Req>()
        private var counter = 0

        fun seed(branch: String, files: Map<String, ByteArray>): String {
            val map = mutableMapOf<String, String>()
            files.forEach { (path, bytes) ->
                val sha = gitBlobSha(bytes)
                blobs[sha] = bytes
                map[path] = sha
            }
            val treeId = "seedTree${++counter}"
            trees[treeId] = map
            val commitId = "seedCommit${++counter}"
            commits[commitId] = treeId to emptyList()
            refs[branch] = commitId
            return commitId
        }

        fun transport(): HttpTransport = RecordingTransport { req ->
            requests += req
            handle(req)
        }

        private fun handle(req: Req): HttpResult {
            val pathAndQuery = req.url.removePrefix("https://api.github.com")
            val path = pathAndQuery.substringBefore('?')
            val base = "/repos/o/r"
            return when {
                req.method == "GET" && path == base -> HttpResult(
                    200,
                    """{"default_branch":"$defaultBranch","html_url":"https://github.com/o/r","private":false}""",
                )
                req.method == "GET" && path.startsWith("$base/git/ref/heads/") -> {
                    val branch = path.removePrefix("$base/git/ref/heads/")
                    val sha = refs[branch]
                    if (sha == null) HttpResult(404, """{"message":"Not Found"}""")
                    else HttpResult(200, """{"ref":"refs/heads/$branch","object":{"sha":"$sha"}}""")
                }
                req.method == "GET" && path.startsWith("$base/git/commits/") -> {
                    val sha = path.removePrefix("$base/git/commits/")
                    val c = commits[sha]
                    if (c == null) HttpResult(404, """{"message":"Not Found"}""")
                    else {
                        val parents = buildJsonArray { c.second.forEach { add(JsonPrimitive(it)) } }
                        HttpResult(200, """{"sha":"$sha","tree":{"sha":"${c.first}"},"parents":$parents}""")
                    }
                }
                req.method == "GET" && path.startsWith("$base/git/trees/") -> {
                    val sha = path.removePrefix("$base/git/trees/")
                    val t = trees[sha]
                    if (t == null) HttpResult(404, """{"message":"Not Found"}""")
                    else {
                        val body = buildJsonObject {
                            put("sha", sha)
                            put("truncated", false)
                            put("tree", buildJsonArray {
                                t.forEach { (p, blobSha) ->
                                    add(buildJsonObject {
                                        put("path", p)
                                        put("type", "blob")
                                        put("sha", blobSha)
                                        put("mode", "100644")
                                    })
                                }
                            })
                        }
                        HttpResult(200, body.toString())
                    }
                }
                req.method == "POST" && path == "$base/git/blobs" -> {
                    val body = json.parseToJsonElement(req.body!!) as JsonObject
                    val content = body["content"]!!.jsonPrimitive.content
                    val encoding = body["encoding"]!!.jsonPrimitive.content
                    assertEquals("base64", encoding)
                    val bytes = Base64.getDecoder().decode(content)
                    val sha = gitBlobSha(bytes)
                    blobs[sha] = bytes
                    HttpResult(201, """{"sha":"$sha"}""")
                }
                req.method == "POST" && path == "$base/git/trees" -> {
                    val body = json.parseToJsonElement(req.body!!) as JsonObject
                    treeBodies += body
                    val baseTree = (body["base_tree"] as? JsonPrimitive)?.contentOrNull
                    val map = baseTree?.let { trees[it]?.toMutableMap() } ?: mutableMapOf()
                    (body["tree"] as JsonArray).forEach { el ->
                        val e = el as JsonObject
                        val p = e["path"]!!.jsonPrimitive.content
                        val shaEl = e["sha"]
                        if (shaEl == null || shaEl is JsonNull) map.remove(p) else map[p] = shaEl.jsonPrimitive.content
                    }
                    val id = "tree${++counter}"
                    trees[id] = map
                    HttpResult(201, """{"sha":"$id"}""")
                }
                req.method == "POST" && path == "$base/git/commits" -> {
                    val body = json.parseToJsonElement(req.body!!) as JsonObject
                    commitBodies += body
                    val tree = body["tree"]!!.jsonPrimitive.content
                    val parents = (body["parents"] as JsonArray).map { it.jsonPrimitive.content }
                    val id = "commit${++counter}"
                    commits[id] = tree to parents
                    HttpResult(201, """{"sha":"$id","html_url":"https://github.com/o/r/commit/$id"}""")
                }
                req.method == "PATCH" && path.startsWith("$base/git/refs/heads/") -> {
                    val branch = path.removePrefix("$base/git/refs/heads/")
                    val body = json.parseToJsonElement(req.body!!) as JsonObject
                    val sha = body["sha"]!!.jsonPrimitive.content
                    if (branch !in refs) HttpResult(422, """{"message":"Reference does not exist"}""")
                    else {
                        refs[branch] = sha
                        HttpResult(200, """{"ref":"refs/heads/$branch","object":{"sha":"$sha"}}""")
                    }
                }
                req.method == "POST" && path == "$base/git/refs" -> {
                    val body = json.parseToJsonElement(req.body!!) as JsonObject
                    val ref = body["ref"]!!.jsonPrimitive.content
                    val branch = ref.removePrefix("refs/heads/")
                    val sha = body["sha"]!!.jsonPrimitive.content
                    if (branch in refs) HttpResult(422, """{"message":"Reference already exists"}""")
                    else {
                        refs[branch] = sha
                        HttpResult(201, """{"ref":"$ref","object":{"sha":"$sha"}}""")
                    }
                }
                else -> HttpResult(404, """{"message":"Not Found"}""")
            }
        }
    }

    private fun pusher(fake: FakeGitHub): GitHubPusher =
        GitHubPusher(GitHubApi(fake.transport(), tokenProvider = { "token" }))

    private fun bytes(s: String) = s.toByteArray()

    private fun write(root: File, path: String, content: String) {
        File(root, path).apply { parentFile.mkdirs(); writeText(content) }
    }

    @Test
    fun `pushes modified added and deleted files on existing branch`() = runBlocking {
        val fake = FakeGitHub()
        val baseCommit = fake.seed(
            "main",
            mapOf(
                "keep.txt" to bytes("same"),
                "mod.txt" to bytes("old"),
                "old.txt" to bytes("remove me"),
                "ignored.log" to bytes("tracked even though ignored now"),
            ),
        )
        val baseTree = fake.commits[baseCommit]!!.first
        val repo = tmp.newFolder("repo1")
        write(repo, ".gitignore", "*.log\nbuild/\n")
        write(repo, "keep.txt", "same")
        write(repo, "mod.txt", "new content")
        write(repo, "new.txt", "hello\n")
        write(repo, "debug.log", "should not upload")
        write(repo, "build/out.bin", "should not upload")
        File(repo, ".git").mkdirs()
        File(repo, ".git/config").writeText("[core]\n")

        val result = pusher(fake).push(slug, "main", repo, "Fix things")

        assertFalse(result.upToDate)
        assertEquals(4, result.changedCount)
        assertEquals(listOf(".gitignore", "mod.txt", "new.txt"), result.uploaded)
        assertEquals(listOf("old.txt"), result.deleted)
        assertEquals(1, result.unchanged)
        assertEquals("main", result.branch)
        assertFalse(result.createdBranch)
        assertNotNull(result.commitSha)
        assertTrue(result.commitUrl!!.endsWith(result.commitSha!!))
        assertEquals(result.commitSha, fake.refs["main"])

        val (treeId, parents) = fake.commits[result.commitSha!!]!!
        assertEquals(listOf(baseCommit), parents)
        assertEquals(baseTree, fake.treeBodies.single()["base_tree"]!!.jsonPrimitive.content)
        val tree = fake.trees[treeId]!!
        assertEquals(setOf(".gitignore", "keep.txt", "mod.txt", "new.txt", "ignored.log"), tree.keys)
        assertEquals("new content", fake.blobs[tree["mod.txt"]!!]!!.decodeToString())
        assertEquals("hello\n", fake.blobs[tree["new.txt"]!!]!!.decodeToString())
        assertEquals("tracked even though ignored now", fake.blobs[tree["ignored.log"]!!]!!.decodeToString())

        val treeEntries = (fake.treeBodies.single()["tree"] as JsonArray).map { it as JsonObject }
        val deleted = treeEntries.single { it["path"]!!.jsonPrimitive.content == "old.txt" }
        assertTrue(deleted["sha"] is JsonNull)
        val uploadedPaths = treeEntries.filter { it["sha"] !is JsonNull }.map { it["path"]!!.jsonPrimitive.content }.toSet()
        assertEquals(setOf(".gitignore", "mod.txt", "new.txt"), uploadedPaths)
        assertEquals("Fix things", fake.commitBodies.single()["message"]!!.jsonPrimitive.content)
    }

    @Test
    fun `creates a new branch from the default branch`() = runBlocking {
        val fake = FakeGitHub()
        val baseCommit = fake.seed("main", mapOf("a.txt" to bytes("a")))
        val repo = tmp.newFolder("repo2")
        write(repo, "a.txt", "a")
        write(repo, "b.txt", "b")

        val result = pusher(fake).push(slug, "feature/x", repo, "Add b")

        assertTrue(result.createdBranch)
        assertEquals("feature/x", result.branch)
        assertEquals(result.commitSha, fake.refs["feature/x"])
        assertEquals(baseCommit, fake.refs["main"])
        val (treeId, parents) = fake.commits[result.commitSha!!]!!
        assertEquals(listOf(baseCommit), parents)
        assertEquals(setOf("a.txt", "b.txt"), fake.trees[treeId]!!.keys)
        assertTrue(fake.requests.any { it.method == "POST" && it.url.endsWith("/git/refs") })
        assertFalse(fake.requests.any { it.method == "PATCH" })
    }

    @Test
    fun `pushes first commit to an empty repository`() = runBlocking {
        val fake = FakeGitHub()
        val repo = tmp.newFolder("repo3")
        write(repo, "README.md", "# hello\n")

        val result = pusher(fake).push(slug, "main", repo, "Initial commit")

        assertTrue(result.createdBranch)
        assertEquals(listOf("README.md"), result.uploaded)
        assertEquals(result.commitSha, fake.refs["main"])
        val (_, parents) = fake.commits[result.commitSha!!]!!
        assertTrue(parents.isEmpty())
        assertFalse(fake.treeBodies.single().containsKey("base_tree"))
        val refReq = fake.requests.single { it.method == "POST" && it.url.endsWith("/git/refs") }
        val refBody = json.parseToJsonElement(refReq.body!!) as JsonObject
        assertEquals("refs/heads/main", refBody["ref"]!!.jsonPrimitive.content)
        assertEquals(result.commitSha, refBody["sha"]!!.jsonPrimitive.content)
    }

    @Test
    fun `reports up to date without creating commits`() = runBlocking {
        val fake = FakeGitHub()
        val baseCommit = fake.seed("main", mapOf("same.txt" to bytes("same")))
        val repo = tmp.newFolder("repo4")
        write(repo, "same.txt", "same")

        val result = pusher(fake).push(slug, "main", repo, "No change")

        assertTrue(result.upToDate)
        assertNull(result.commitSha)
        assertNull(result.commitUrl)
        assertEquals(1, result.unchanged)
        assertEquals(baseCommit, fake.refs["main"])
        assertTrue(fake.requests.none { it.method != "GET" })
    }

    @Test
    fun `creates missing branch at base commit when content is unchanged`() = runBlocking {
        val fake = FakeGitHub()
        val baseCommit = fake.seed("main", mapOf("same.txt" to bytes("same")))
        val repo = tmp.newFolder("repo5")
        write(repo, "same.txt", "same")

        val result = pusher(fake).push(slug, "release", repo, "Branch only")

        assertTrue(result.upToDate)
        assertTrue(result.createdBranch)
        assertEquals(baseCommit, fake.refs["release"])
        assertEquals(baseCommit, fake.refs["main"])
        assertTrue(fake.requests.none { it.method == "PATCH" || (it.method == "POST" && !it.url.endsWith("/git/refs")) })
        assertEquals(1, fake.requests.count { it.method == "POST" && it.url.endsWith("/git/refs") })
    }

    @Test
    fun `refuses to wipe remote when local repo folder is empty`() = runBlocking {
        val fake = FakeGitHub()
        val baseCommit = fake.seed("main", mapOf("a.txt" to bytes("a")))
        val repo = tmp.newFolder("repo6")
        try {
            pusher(fake).push(slug, "main", repo, "Oops")
            fail("expected exception")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("empty"))
        }
        assertEquals(baseCommit, fake.refs["main"])
        assertTrue(fake.requests.none { it.method != "GET" })
    }

    @Test
    fun `can leave remote-only files when deletes are disabled`() = runBlocking {
        val fake = FakeGitHub()
        fake.seed("main", mapOf("old.txt" to bytes("old")))
        val repo = tmp.newFolder("repo7")
        write(repo, "new.txt", "new")

        val result = pusher(fake).push(slug, "main", repo, "Only add", deleteMissing = false)

        assertTrue(result.deleted.isEmpty())
        val tree = fake.trees[fake.commits[result.commitSha!!]!!.first]!!
        assertEquals(setOf("old.txt", "new.txt"), tree.keys)
    }

    @Test
    fun `propagates github errors`() = runBlocking {
        val transport = RecordingTransport { HttpResult(404, """{"message":"Not Found"}""") }
        val p = GitHubPusher(GitHubApi(transport, tokenProvider = { "token" }))
        val repo = tmp.newFolder("repo8")
        write(repo, "a.txt", "a")
        try {
            p.push(slug, "main", repo, "msg")
            fail("expected exception")
        } catch (e: GitHubException) {
            assertEquals(404, e.code)
            assertTrue(e.message!!.contains("repository o/r"))
        }
    }
}
