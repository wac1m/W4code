package dev.myagent.app.providers

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** HTTP error from a provider. [code] lets the agent loop decide whether a retry makes sense. */
class ProviderHttpException(val code: Int, message: String) : IOException(message)

/**
 * OpenAI-compatible chat-completions adapter with SSE streaming.
 * Covers DeepSeek, OpenRouter, OpenAI and most self-hosted gateways.
 */
class OpenAiCompatibleProvider(
    override val config: ProviderConfig,
    private val client: OkHttpClient = defaultClient,
) : LlmProvider {

    override fun stream(messages: List<ChatMessage>, tools: List<ToolSpec>): Flow<LlmEvent> = callbackFlow {
        val request = Request.Builder()
            .url(endpoint(config.baseUrl))
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .post(requestBody(config.model, messages, tools).toString().toRequestBody(JSON_MEDIA))
            .build()
        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                close(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { r ->
                    try {
                        if (!r.isSuccessful) {
                            val raw = r.body?.string().orEmpty()
                            close(ProviderHttpException(r.code, "HTTP ${r.code}: ${errorMessage(raw)}"))
                            return
                        }
                        val body = r.body
                        if (body == null) {
                            close(IOException("Empty response body"))
                            return
                        }
                        val parser = SseParser()
                        body.source().use { source ->
                            while (true) {
                                val line = source.readUtf8Line() ?: break
                                parser.onLine(line).forEach { trySend(it) }
                            }
                        }
                        parser.finish().forEach { trySend(it) }
                        close()
                    } catch (e: Exception) {
                        close(e)
                    }
                }
            }
        })
        awaitClose { call.cancel() }
    }.buffer(Channel.UNLIMITED)

    companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS) // streaming responses stay open
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false) // the agent loop owns retries
                .build()
        }

        fun endpoint(baseUrl: String): String {
            val b = baseUrl.trim().trimEnd('/')
            return if (b.endsWith("/chat/completions")) b else "$b/chat/completions"
        }

        fun requestBody(model: String, messages: List<ChatMessage>, tools: List<ToolSpec>): JsonObject =
            buildJsonObject {
                put("model", model)
                put("messages", buildJsonArray { messages.forEach { add(messageJson(it)) } })
                put("stream", true)
                put("stream_options", buildJsonObject { put("include_usage", true) })
                if (tools.isNotEmpty()) {
                    put("tools", buildJsonArray {
                        tools.forEach { t ->
                            add(buildJsonObject {
                                put("type", "function")
                                put("function", buildJsonObject {
                                    put("name", t.name)
                                    put("description", t.description)
                                    put("parameters", t.parameters)
                                })
                            })
                        }
                    })
                }
            }

        fun messageJson(m: ChatMessage): JsonObject = when (m) {
            is ChatMessage.System -> buildJsonObject {
                put("role", "system")
                put("content", m.content)
            }
            is ChatMessage.User -> buildJsonObject {
                put("role", "user")
                put("content", m.content)
            }
            is ChatMessage.Assistant -> buildJsonObject {
                put("role", "assistant")
                put("content", m.content)
                if (!m.reasoning.isNullOrBlank()) put("reasoning_content", m.reasoning)
                if (m.toolCalls.isNotEmpty()) {
                    put("tool_calls", buildJsonArray {
                        m.toolCalls.forEach { c ->
                            add(buildJsonObject {
                                put("id", c.id)
                                put("type", "function")
                                put("function", buildJsonObject {
                                    put("name", c.name)
                                    put("arguments", c.rawArgs.ifEmpty { argsToJson(c.args) })
                                })
                            })
                        }
                    })
                }
            }
            is ChatMessage.ToolResult -> buildJsonObject {
                put("role", "tool")
                put("tool_call_id", m.toolCallId)
                put("content", m.content)
            }
        }

        fun argsToJson(args: Map<String, String>): String =
            JsonObject(args.mapValues { JsonPrimitive(it.value) }).toString()

        /** Pulls the human-readable message out of an OpenAI-style error body. */
        fun errorMessage(raw: String): String {
            if (raw.isBlank()) return "empty error body"
            return try {
                val obj = Json.parseToJsonElement(raw) as? JsonObject
                val err = obj?.get("error")
                val message = when (err) {
                    is JsonObject -> (err["message"] as? JsonPrimitive)?.contentOrNull
                    is JsonPrimitive -> err.contentOrNull
                    else -> null
                } ?: (obj?.get("message") as? JsonPrimitive)?.contentOrNull
                message ?: raw.take(300)
            } catch (_: Exception) {
                raw.take(300)
            }
        }
    }
}

/**
 * Incremental parser for OpenAI-compatible chat-completion SSE streams.
 * Feed raw lines with [onLine]; call [finish] at end of stream.
 */
class SseParser {
    private data class PartialCall(
        var id: String = "",
        var name: String = "",
        val args: StringBuilder = StringBuilder(),
    )

    private val calls = sortedMapOf<Int, PartialCall>()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun onLine(rawLine: String): List<LlmEvent> {
        val line = rawLine.trimEnd('\r')
        if (!line.startsWith("data:")) return emptyList() // blank lines, comments, event: fields
        val payload = line.removePrefix("data:").trim()
        if (payload.isEmpty() || payload == "[DONE]") return emptyList()
        return parseChunk(payload)
    }

    /** Emits tool calls accumulated from the stream. Call once after the last line. */
    fun finish(): List<LlmEvent> {
        if (calls.isEmpty()) return emptyList()
        val out = calls.map { (index, p) ->
            val raw = p.args.toString()
            LlmEvent.ToolCallEvent(
                ToolCall(
                    id = p.id.ifEmpty { "call_$index" },
                    name = p.name.ifEmpty { "unknown" },
                    args = parseToolArgs(raw),
                    rawArgs = raw,
                )
            )
        }
        calls.clear()
        return out
    }

    private fun parseChunk(payload: String): List<LlmEvent> {
        val root = try {
            json.parseToJsonElement(payload) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val out = mutableListOf<LlmEvent>()

        (root["choices"] as? JsonArray)?.forEach { c ->
            val choice = c as? JsonObject ?: return@forEach
            val delta = choice["delta"] as? JsonObject ?: return@forEach

            (delta["content"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                ?.takeIf { it.isNotEmpty() }
                ?.let { out += LlmEvent.Text(it) }

            val reasoning = (delta["reasoning_content"] as? JsonPrimitive)?.contentOrNull
                ?: (delta["reasoning"] as? JsonPrimitive)?.contentOrNull
            reasoning?.takeIf { it.isNotEmpty() }?.let { out += LlmEvent.Thinking(it) }

            (delta["tool_calls"] as? JsonArray)?.forEach { tc ->
                val t = tc as? JsonObject ?: return@forEach
                val index = (t["index"] as? JsonPrimitive)?.intOrNull ?: calls.size
                val p = calls.getOrPut(index) { PartialCall() }
                (t["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { p.id = it }
                val fn = t["function"] as? JsonObject
                (fn?.get("name") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { p.name += it }
                (fn?.get("arguments") as? JsonPrimitive)?.contentOrNull?.let { p.args.append(it) }
            }
        }

        val usage = root["usage"] as? JsonObject
        if (usage != null) {
            val input = (usage["prompt_tokens"] as? JsonPrimitive)?.intOrNull ?: 0
            val output = (usage["completion_tokens"] as? JsonPrimitive)?.intOrNull ?: 0
            val cacheRead = (usage["prompt_cache_hit_tokens"] as? JsonPrimitive)?.intOrNull
                ?: ((usage["prompt_tokens_details"] as? JsonObject)?.get("cached_tokens") as? JsonPrimitive)?.intOrNull
                ?: (usage["cache_read_input_tokens"] as? JsonPrimitive)?.intOrNull
                ?: 0
            out += LlmEvent.Usage(input, output, cacheRead)
        }
        return out
    }

    companion object {
        /** Flattens a JSON arguments object into string values (nested values keep their JSON text). */
        fun parseToolArgs(raw: String): Map<String, String> {
            if (raw.isBlank()) return emptyMap()
            val el = try {
                Json.parseToJsonElement(raw)
            } catch (_: Exception) {
                return emptyMap()
            }
            val obj = el as? JsonObject ?: return emptyMap()
            return obj.mapValues { (_, v) ->
                when (v) {
                    is JsonPrimitive -> if (v.isString) v.content else v.toString()
                    else -> v.toString()
                }
            }
        }
    }
}
