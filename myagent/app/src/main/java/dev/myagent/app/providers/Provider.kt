package dev.myagent.app.providers

import kotlinx.coroutines.flow.Flow

sealed interface LlmEvent {
    data class Text(val delta: String) : LlmEvent
    data class Thinking(val delta: String) : LlmEvent
    data class ToolCall(val name: String, val args: Map<String, String>) : LlmEvent
    data class Usage(val input: Int, val output: Int, val cacheRead: Int) : LlmEvent
}
data class ProviderConfig(val name: String, val baseUrl: String, val apiKey: String, val model: String)

interface LlmProvider { fun stream(system: String, messages: List<String>, toolsJson: String): Flow<LlmEvent> }
// TODO: OpenAiCompatible (covers DeepSeek, OpenRouter, etc.), Anthropic. Keys stored in EncryptedSharedPreferences.
