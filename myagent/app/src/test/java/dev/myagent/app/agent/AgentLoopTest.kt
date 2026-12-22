package dev.myagent.app.agent

import dev.myagent.app.providers.ChatMessage
import dev.myagent.app.providers.LlmEvent
import dev.myagent.app.providers.LlmProvider
import dev.myagent.app.providers.ProviderConfig
import dev.myagent.app.providers.ProviderHttpException
import dev.myagent.app.providers.ToolCall
import dev.myagent.app.providers.ToolSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class AgentLoopTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun config(apiKey: String = "key") =
        ProviderConfig(name = "test", baseUrl = "http://localhost/v1", apiKey = apiKey, model = "test-model", contextLimit = 2000)

    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private fun build(
        project: File,
        provider: LlmProvider,
        scope: CoroutineScope,
        mode: Mode = Mode.CODE,
        cfg: ProviderConfig = config(),
        retryBaseMs: Long = 5L,
    ): AgentLoop {
        var ref: AgentLoop? = null
        val tools = ToolRegistry(
            listOf(
                ReadFileTool { project },
                WriteFileTool { project },
                EditFileTool { project },
                ListDirTool { project },
                GrepTool { project },
                UpdateTodosTool { todos -> ref?.applyTodos(todos) },
            )
        )
        val loop = AgentLoop(
            providerFactory = { provider },
            config = { cfg },
            tools = tools,
            systemPrompt = { "system for ${it.label}" },
            initial = SessionState(id = "s1", title = "New session", project = "p", mode = mode),
            scope = scope,
            retryBaseMs = retryBaseMs,
        )
        ref = loop
        return loop
    }

    private class ScriptedProvider(
        override val config: ProviderConfig,
        private val scripts: MutableList<List<LlmEvent>>,
    ) : LlmProvider {
        val requests = mutableListOf<Pair<List<ChatMessage>, List<ToolSpec>>>()
        override fun stream(messages: List<ChatMessage>, tools: List<ToolSpec>): Flow<LlmEvent> = flow {
            requests += messages to tools
            val events = if (scripts.isNotEmpty()) scripts.removeAt(0) else emptyList()
            events.forEach { emit(it) }
        }
    }

    private class GatedProvider(
        override val config: ProviderConfig,
        private val gate: CompletableDeferred<Unit>,
        private val afterGate: List<LlmEvent>,
        private val later: List<LlmEvent>,
    ) : LlmProvider {
        var calls = 0
        override fun stream(messages: List<ChatMessage>, tools: List<ToolSpec>): Flow<LlmEvent> = flow {
            calls++
            if (calls == 1) {
                emit(LlmEvent.Text("first"))
                gate.await()
                afterGate.forEach { emit(it) }
            } else {
                later.forEach { emit(it) }
            }
        }
    }

    private class FailingThenOkProvider(
        override val config: ProviderConfig,
        private val failures: Int,
    ) : LlmProvider {
        var calls = 0
        override fun stream(messages: List<ChatMessage>, tools: List<ToolSpec>): Flow<LlmEvent> = flow {
            calls++
            if (calls <= failures) throw IOException("network down")
            emit(LlmEvent.Text("recovered"))
        }
    }

    @Test
    fun `streams assistant text and records reported usage`() {
        val scope = newScope()
        val project = tmp.newFolder("p1")
        val provider = ScriptedProvider(
            config(),
            mutableListOf(listOf(LlmEvent.Text("Hello "), LlmEvent.Text("world"), LlmEvent.Usage(100, 20, 10))),
        )
        val loop = build(project, provider, scope)

        loop.send("hi")

        val s = loop.state.value
        assertEquals(listOf(Item.User("hi"), Item.Assistant("Hello world", streaming = false)), s.items)
        assertEquals("hi", s.title)
        assertFalse(s.running)
        assertNull(s.error)
        assertEquals(100, s.inputTokens)
        assertEquals(20, s.outputTokens)
        assertEquals(10, s.cacheRead)
        assertEquals(120, s.contextUsed)
        assertEquals(6, s.contextUsedPct)
        assertEquals("test-model", s.model)
        assertEquals("test", s.providerName)

        val (messages, tools) = provider.requests.single()
        assertEquals(ChatMessage.System("system for Code"), messages.first())
        assertEquals(ChatMessage.User("hi"), messages.last())
        // "hi" is small talk, so no tools are offered.
        assertTrue(tools.isEmpty())
        scope.cancel()
    }

    @Test
    fun `small talk gets no tools and any tool call is ignored`() {
        val scope = newScope()
        val project = tmp.newFolder("p14")
        val call = ToolCall(
            id = "c1",
            name = "write_file",
            args = mapOf("path" to "repo/x.txt", "content" to "no"),
            rawArgs = """{"path":"repo/x.txt","content":"no"}""",
        )
        val provider = ScriptedProvider(
            config(),
            mutableListOf(listOf(LlmEvent.ToolCallEvent(call), LlmEvent.Text("Hey! How can I help?"))),
        )
        val loop = build(project, provider, scope)

        loop.send("hey")

        assertFalse(File(project, "repo/x.txt").exists())
        val s = loop.state.value
        assertTrue(s.items.none { it is Item.ToolRun })
        assertEquals(Item.User("hey"), s.items.first())
        assertEquals(Item.Assistant("Hey! How can I help?"), s.items.last())
        assertEquals(1, provider.requests.size)
        assertTrue(provider.requests.single().second.isEmpty())
        assertFalse(s.running)
        scope.cancel()
    }

    @Test
    fun `greeting with a real request still offers tools`() {
        val scope = newScope()
        val project = tmp.newFolder("p15")
        val provider = ScriptedProvider(
            config(),
            mutableListOf(listOf(LlmEvent.Text("Sure."))),
        )
        val loop = build(project, provider, scope)

        loop.send("hey, can you fix the login bug?")

        assertTrue(provider.requests.single().second.any { it.name == "write_file" })
        scope.cancel()
    }

    @Test
    fun `executes tool calls and feeds results back to the model`() {
        val scope = newScope()
        val project = tmp.newFolder("p2")
        val call = ToolCall(
            id = "call_1",
            name = "write_file",
            args = mapOf("path" to "repo/a.txt", "content" to "hello\nworld"),
            rawArgs = """{"path":"repo/a.txt","content":"hello\nworld"}""",
        )
        val provider = ScriptedProvider(
            config(),
            mutableListOf(
                listOf(LlmEvent.ToolCallEvent(call)),
                listOf(LlmEvent.Text("Done"), LlmEvent.Usage(200, 10, 0)),
            ),
        )
        val loop = build(project, provider, scope)

        loop.send("create a file")

        assertEquals("hello\nworld", File(project, "repo/a.txt").readText())
        val s = loop.state.value
        assertEquals(3, s.items.size)
        assertTrue(s.items[0] is Item.User)
        val tool = s.items[1] as Item.ToolRun
        assertEquals("Wrote", tool.title)
        assertEquals("repo/a.txt", tool.detail)
        assertEquals(true, tool.ok)
        assertEquals("+2", tool.diff)
        assertNotNull(tool.output)
        assertEquals(Item.Assistant("Done"), s.items[2])
        assertFalse(s.running)
        assertEquals(210, s.contextUsed)
        assertEquals(210, s.inputTokens + s.outputTokens)

        assertEquals(2, provider.requests.size)
        assertTrue(provider.requests[0].second.any { it.name == "write_file" })
        val secondMessages = provider.requests[1].first
        val assistant = secondMessages.filterIsInstance<ChatMessage.Assistant>().single()
        assertEquals(listOf(call), assistant.toolCalls)
        val toolResult = secondMessages.filterIsInstance<ChatMessage.ToolResult>().single()
        assertEquals("call_1", toolResult.toolCallId)
        assertTrue(toolResult.content.contains("Created repo/a.txt"))
        scope.cancel()
    }

    @Test
    fun `read-only mode blocks write tools`() {
        val scope = newScope()
        val project = tmp.newFolder("p3")
        val call = ToolCall("c1", "write_file", mapOf("path" to "x.txt", "content" to "no"), """{"path":"x.txt","content":"no"}""")
        val provider = ScriptedProvider(
            config(),
            mutableListOf(listOf(LlmEvent.ToolCallEvent(call)), listOf(LlmEvent.Text("Blocked"))),
        )
        val loop = build(project, provider, scope, mode = Mode.PLAN)

        loop.send("write something")

        assertFalse(File(project, "x.txt").exists())
        val tool = loop.state.value.items.filterIsInstance<Item.ToolRun>().single()
        assertEquals(false, tool.ok)
        assertTrue(tool.output!!.contains("Blocked"))
        scope.cancel()
    }

    @Test
    fun `update_todos updates session checklist`() {
        val scope = newScope()
        val project = tmp.newFolder("p4")
        val todosJson = """[{"text":"Read code","state":"done"},{"text":"Write fix","state":"active"},{"text":"Verify","state":"pending"}]"""
        val call = ToolCall("c1", "update_todos", mapOf("todos" to todosJson), """{"todos":$todosJson}""")
        val provider = ScriptedProvider(
            config(),
            mutableListOf(listOf(LlmEvent.ToolCallEvent(call)), listOf(LlmEvent.Text("ok"))),
        )
        val loop = build(project, provider, scope)

        loop.send("plan it")

        val s = loop.state.value
        assertEquals(
            listOf(
                Todo("Read code", TodoState.DONE),
                Todo("Write fix", TodoState.ACTIVE),
                Todo("Verify", TodoState.PENDING),
            ),
            s.todos,
        )
        val tool = s.items.filterIsInstance<Item.ToolRun>().single()
        assertEquals("Updated", tool.title)
        assertEquals(true, tool.ok)
        scope.cancel()
    }

    @Test
    fun `queues follow-ups while running and drains them in order`() = runBlocking {
        val scope = newScope()
        val project = tmp.newFolder("p5")
        val gate = CompletableDeferred<Unit>()
        val provider = GatedProvider(config(), gate, listOf(LlmEvent.Text(" done")), listOf(LlmEvent.Text("second done")))
        val loop = build(project, provider, scope)

        loop.send("one")
        assertTrue(loop.state.value.running)
        assertEquals(Item.Assistant("first", streaming = true), loop.state.value.items.last())

        loop.send("two")
        assertEquals(listOf(QueuedMsg("two", false)), loop.state.value.queue)
        assertEquals(1, provider.calls)

        gate.complete(Unit)
        withTimeout(2_000) { loop.state.first { !it.running && it.items.size == 4 } }

        val s = loop.state.value
        assertEquals(
            listOf(
                Item.User("one"),
                Item.Assistant("first done", streaming = false),
                Item.User("two"),
                Item.Assistant("second done", streaming = false),
            ),
            s.items,
        )
        assertTrue(s.queue.isEmpty())
        assertEquals(2, provider.calls)
        scope.cancel()
    }

    @Test
    fun `stop cancels the turn and keeps queued messages`() = runBlocking {
        val scope = newScope()
        val project = tmp.newFolder("p6")
        val gate = CompletableDeferred<Unit>()
        val provider = GatedProvider(config(), gate, emptyList(), listOf(LlmEvent.Text("never")))
        val loop = build(project, provider, scope)

        loop.send("one")
        loop.send("two")
        loop.stop()
        withTimeout(2_000) { loop.state.first { !it.running } }

        val s = loop.state.value
        assertFalse(s.cancelling)
        assertEquals(listOf(QueuedMsg("two", false)), s.queue)
        assertEquals(1, provider.calls)
        val last = s.items.last() as Item.Assistant
        assertFalse(last.streaming)
        assertEquals("first", last.text)
        scope.cancel()
    }

    @Test
    fun `steer cancels the turn and runs the new message next`() = runBlocking {
        val scope = newScope()
        val project = tmp.newFolder("p7")
        val gate = CompletableDeferred<Unit>()
        val provider = GatedProvider(config(), gate, emptyList(), listOf(LlmEvent.Text("steered")))
        val loop = build(project, provider, scope)

        loop.send("one")
        loop.send("change of plan", steer = true)
        withTimeout(2_000) { loop.state.first { !it.running && it.items.any { i -> i is Item.Assistant && i.text == "steered" } } }

        val s = loop.state.value
        assertTrue(s.queue.isEmpty())
        assertEquals(2, provider.calls)
        assertEquals(
            listOf(
                Item.User("one"),
                Item.Assistant("first", streaming = false),
                Item.User("change of plan"),
                Item.Assistant("steered", streaming = false),
            ),
            s.items,
        )
        scope.cancel()
    }

    @Test
    fun `removing a queued message works`() = runBlocking {
        val scope = newScope()
        val project = tmp.newFolder("p8")
        val gate = CompletableDeferred<Unit>()
        val provider = GatedProvider(config(), gate, emptyList(), listOf(LlmEvent.Text("later")))
        val loop = build(project, provider, scope)

        loop.send("one")
        loop.send("two")
        loop.send("three")
        loop.removeQueued(0)
        assertEquals(listOf(QueuedMsg("three", false)), loop.state.value.queue)
        gate.complete(Unit)
        withTimeout(2_000) { loop.state.first { !it.running && it.queue.isEmpty() } }
        assertTrue(loop.state.value.items.any { it is Item.User && it.text == "three" })
        assertFalse(loop.state.value.items.any { it is Item.User && it.text == "two" })
        scope.cancel()
    }

    @Test
    fun `retries transient errors then succeeds`() = runBlocking {
        val scope = newScope()
        val project = tmp.newFolder("p9")
        val provider = FailingThenOkProvider(config(), failures = 2)
        val loop = build(project, provider, scope, retryBaseMs = 5L)

        loop.send("hi")
        withTimeout(3_000) { loop.state.first { !it.running && it.items.any { i -> i is Item.Assistant } } }

        val s = loop.state.value
        assertEquals(3, provider.calls)
        assertNull(s.error)
        assertTrue(s.items.none { it is Item.Error })
        assertEquals("recovered", (s.items.last() as Item.Assistant).text)
        scope.cancel()
    }

    @Test
    fun `does not retry non-retryable http errors`() {
        val scope = newScope()
        val project = tmp.newFolder("p10")
        val provider = object : LlmProvider {
            override val config = config()
            var calls = 0
            override fun stream(messages: List<ChatMessage>, tools: List<ToolSpec>): Flow<LlmEvent> = flow {
                calls++
                throw ProviderHttpException(401, "HTTP 401: Invalid key")
            }
        }
        val loop = build(project, provider, scope)

        loop.send("hi")

        val s = loop.state.value
        assertEquals(1, provider.calls)
        assertNotNull(s.error)
        assertTrue(s.error!!.contains("Invalid key"))
        assertTrue(s.items.last() is Item.Error)
        assertFalse(s.running)
        scope.cancel()
    }

    @Test
    fun `unconfigured provider reports an error without calling the model`() {
        val scope = newScope()
        val project = tmp.newFolder("p11")
        val provider = ScriptedProvider(config(), mutableListOf())
        val loop = build(project, provider, scope, cfg = config(apiKey = ""))

        loop.send("hi")

        val s = loop.state.value
        assertTrue(provider.requests.isEmpty())
        assertTrue(s.items.any { it is Item.Error && it.message.contains("No provider configured") })
        assertFalse(s.running)
        scope.cancel()
    }

    @Test
    fun `cancelling between tool calls leaves valid history for the next turn`() = runBlocking {
        val scope = newScope()
        val project = tmp.newFolder("p13")
        val gate = CompletableDeferred<Unit>()
        val hanging = object : Tool {
            override val name = "write_file"
            override val writes = true
            override val description = "hangs"
            override val parameters = schema("path" to prop("string", "p"), "content" to prop("string", "c"))
            override suspend fun run(args: Map<String, String>): ToolResult {
                gate.await()
                return ToolResult(true, "ok")
            }
        }
        val call1 = ToolCall("c1", "write_file", mapOf("path" to "a", "content" to "x"), """{"path":"a","content":"x"}""")
        val call2 = ToolCall("c2", "write_file", mapOf("path" to "b", "content" to "y"), """{"path":"b","content":"y"}""")
        val provider = ScriptedProvider(
            config(),
            mutableListOf(
                listOf(LlmEvent.ToolCallEvent(call1), LlmEvent.ToolCallEvent(call2)),
                listOf(LlmEvent.Text("after")),
            ),
        )
        val loop = AgentLoop(
            providerFactory = { provider },
            config = { config() },
            tools = ToolRegistry(listOf(hanging)),
            systemPrompt = { "system" },
            initial = SessionState(id = "s1", title = "t", project = "p"),
            scope = scope,
        )

        loop.send("one")
        loop.stop()
        withTimeout(2_000) { loop.state.first { !it.running } }

        loop.send("two")
        withTimeout(2_000) { loop.state.first { !it.running && it.items.any { i -> i is Item.Assistant && i.text == "after" } } }

        val secondRequest = provider.requests[1].first
        val results = secondRequest.filterIsInstance<ChatMessage.ToolResult>()
        assertEquals(listOf("c1", "c2"), results.map { it.toolCallId })
        assertTrue(results.all { it.content.contains("interrupted") })
        scope.cancel()
    }

    @Test
    fun `mode can change only while idle and rename persists`() = runBlocking {
        val scope = newScope()
        val project = tmp.newFolder("p12")
        val gate = CompletableDeferred<Unit>()
        val provider = GatedProvider(config(), gate, emptyList(), listOf(LlmEvent.Text("ok")))
        val loop = build(project, provider, scope)

        loop.setMode(Mode.REVIEW)
        assertEquals(Mode.REVIEW, loop.state.value.mode)

        loop.rename("  My session  ")
        assertEquals("My session", loop.state.value.title)

        loop.send("run")
        loop.setMode(Mode.PLAN)
        assertEquals(Mode.REVIEW, loop.state.value.mode)
        gate.complete(Unit)
        withTimeout(2_000) { loop.state.first { !it.running } }
        loop.setMode(Mode.PLAN)
        assertEquals(Mode.PLAN, loop.state.value.mode)
        scope.cancel()
    }
}
