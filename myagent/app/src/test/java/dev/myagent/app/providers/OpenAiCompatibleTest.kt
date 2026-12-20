package dev.myagent.app.providers

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatibleTest {

    @Test
    fun `parses text deltas and usage`() {
        val p = SseParser()
        val events = mutableListOf<LlmEvent>()
        events += p.onLine("""data: {"choices":[{"delta":{"content":"Hel"}}]}""")
        events += p.onLine("""data: {"choices":[{"delta":{"content":"lo"}}]}""")
        events += p.onLine(": keep-alive")
        events += p.onLine("")
        events += p.onLine("""data: {"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":3,"prompt_cache_hit_tokens":5}}""")
        events += p.onLine("data: [DONE]")
        events += p.finish()

        val text = events.filterIsInstance<LlmEvent.Text>().joinToString("") { it.delta }
        assertEquals("Hello", text)
        val usage = events.filterIsInstance<LlmEvent.Usage>().single()
        assertEquals(12, usage.input)
        assertEquals(3, usage.output)
        assertEquals(5, usage.cacheRead)
        assertTrue(events.filterIsInstance<LlmEvent.ToolCallEvent>().isEmpty())
    }

    @Test
    fun `parses reasoning content`() {
        val p = SseParser()
        val events = p.onLine("""data: {"choices":[{"delta":{"reasoning_content":"think"}}]}""")
        assertEquals("think", (events.single() as LlmEvent.Thinking).delta)
    }

    @Test
    fun `accumulates fragmented tool calls`() {
        val p = SseParser()
        val events = mutableListOf<LlmEvent>()
        events += p.onLine("""data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_a","function":{"name":"write_","arguments":"{\"path\":\"repo/a.txt\","}}]}}]}""")
        events += p.onLine("""data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"file","arguments":"\"content\":\"hi\"}"}}]}}]}""")
        events += p.finish()

        val call = events.filterIsInstance<LlmEvent.ToolCallEvent>().single().call
        assertEquals("call_a", call.id)
        assertEquals("write_file", call.name)
        assertEquals("repo/a.txt", call.args["path"])
        assertEquals("hi", call.args["content"])
        assertEquals("""{"path":"repo/a.txt","content":"hi"}""", call.rawArgs)
    }

    @Test
    fun `finish flushes calls once and tolerates malformed lines`() {
        val p = SseParser()
        assertTrue(p.onLine("data: not json").isEmpty())
        assertTrue(p.onLine("event: message").isEmpty())
        p.onLine("""data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"list_dir"}}]}}]}""")
        val first = p.finish()
        assertEquals("list_dir", (first.single() as LlmEvent.ToolCallEvent).call.name)
        assertTrue(p.finish().isEmpty())
    }

    @Test
    fun `parseToolArgs keeps nested values as json`() {
        val args = SseParser.parseToolArgs("""{"path":"a","todos":[{"text":"x"}],"n":3,"flag":true}""")
        assertEquals("a", args["path"])
        assertEquals("""[{"text":"x"}]""", args["todos"])
        assertEquals("3", args["n"])
        assertEquals("true", args["flag"])
        assertTrue(SseParser.parseToolArgs("").isEmpty())
        assertTrue(SseParser.parseToolArgs("not json").isEmpty())
    }

    @Test
    fun `request body maps messages and tools`() {
        val call = ToolCall("call_1", "read_file", mapOf("path" to "repo/a.kt"), rawArgs = """{"path":"repo/a.kt"}""")
        val messages = listOf(
            ChatMessage.System("rules"),
            ChatMessage.User("do it"),
            ChatMessage.Assistant("calling", listOf(call), reasoning = "why"),
            ChatMessage.ToolResult("call_1", "read_file", "1\tline"),
        )
        val tools = listOf(
            ToolSpec("read_file", "reads a file", buildJsonObject { put("type", JsonPrimitive("object")) })
        )
        val body = OpenAiCompatibleProvider.requestBody("m1", messages, tools)
        assertEquals("m1", body["model"]!!.jsonPrimitive.content)
        assertEquals(true, body["stream"]!!.jsonPrimitive.content.toBoolean())

        val arr = body["messages"]!!.jsonArray
        assertEquals(listOf("system", "user", "assistant", "tool"), arr.map { it.jsonObject["role"]!!.jsonPrimitive.content })
        val assistant = arr[2].jsonObject
        assertEquals("why", assistant["reasoning_content"]!!.jsonPrimitive.content)
        val sentCall = assistant["tool_calls"]!!.jsonArray.single().jsonObject
        assertEquals("call_1", sentCall["id"]!!.jsonPrimitive.content)
        assertEquals("""{"path":"repo/a.kt"}""", sentCall["function"]!!.jsonObject["arguments"]!!.jsonPrimitive.content)
        val toolResult = arr[3].jsonObject
        assertEquals("call_1", toolResult["tool_call_id"]!!.jsonPrimitive.content)

        val tool = body["tools"]!!.jsonArray.single().jsonObject
        assertEquals("read_file", tool["function"]!!.jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun `request body omits tools when none are provided`() {
        val body: JsonObject = OpenAiCompatibleProvider.requestBody("m", listOf(ChatMessage.User("hi")), emptyList())
        assertTrue(body["tools"] == null)
    }

    @Test
    fun `endpoint joins base url and tolerates full path`() {
        assertEquals("https://api.deepseek.com/v1/chat/completions", OpenAiCompatibleProvider.endpoint("https://api.deepseek.com/v1/"))
        assertEquals("https://x.test/chat/completions", OpenAiCompatibleProvider.endpoint("https://x.test/chat/completions"))
    }

    @Test
    fun `errorMessage extracts provider error text`() {
        assertEquals("Invalid key", OpenAiCompatibleProvider.errorMessage("""{"error":{"message":"Invalid key"}}"""))
        assertEquals("bad", OpenAiCompatibleProvider.errorMessage("""{"message":"bad"}"""))
        assertEquals("plain text", OpenAiCompatibleProvider.errorMessage("plain text"))
        assertEquals("empty error body", OpenAiCompatibleProvider.errorMessage(""))
    }
}
