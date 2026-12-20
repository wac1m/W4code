package dev.myagent.app.providers

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject

/** Provider-neutral description of a tool the model may call. */
data class ToolSpec(val name: String, val description: String, val parameters: JsonObject)

/** A tool call requested by the model. [args] flattens JSON values to strings; [rawArgs] is the exact JSON. */
data class ToolCall(
    val id: String,
    val name: String,
    val args: Map<String, String>,
    val rawArgs: String = "",
)

/** Provider-neutral conversation message. */
sealed interface ChatMessage {
    data class System(val content: String) : ChatMessage
    data class User(val content: String) : ChatMessage
    data class Assistant(
        val content: String,
        val toolCalls: List<ToolCall> = emptyList(),
        val reasoning: String? = null,
    ) : ChatMessage
    data class ToolResult(val toolCallId: String, val name: String, val content: String) : ChatMessage
}

/** Normalized streaming events emitted by every provider adapter. */
sealed interface LlmEvent {
    data class Text(val delta: String) : LlmEvent
    data class Thinking(val delta: String) : LlmEvent
    data class ToolCallEvent(val call: ToolCall) : LlmEvent
    data class Usage(val input: Int, val output: Int, val cacheRead: Int) : LlmEvent
}

data class ProviderConfig(
    val name: String = "DeepSeek",
    val baseUrl: String = "https://api.deepseek.com/v1",
    val apiKey: String = "",
    val model: String = "deepseek-chat",
    val contextLimit: Int = 0,
) {
    val configured: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank()
}

interface LlmProvider {
    val config: ProviderConfig
    fun stream(messages: List<ChatMessage>, tools: List<ToolSpec>): Flow<LlmEvent>
}

data class ProviderPreset(val label: String, val name: String, val baseUrl: String, val model: String)

val providerPresets = listOf(
    ProviderPreset("DeepSeek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    ProviderPreset("OpenRouter", "OpenRouter", "https://openrouter.ai/api/v1", "anthropic/claude-sonnet-4"),
    ProviderPreset("OpenAI", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
)
