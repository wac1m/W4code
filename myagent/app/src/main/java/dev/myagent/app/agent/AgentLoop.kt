package dev.myagent.app.agent

import dev.myagent.app.providers.LlmProvider
import dev.myagent.app.providers.LlmEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Runs one session: prompt -> model -> tool calls -> model ... until done. */
class AgentLoop(private val provider: LlmProvider, private val tools: ToolRegistry, initial: SessionState) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<SessionState> = _state

    suspend fun send(text: String) {
        // TODO: append User item; if running -> queue (steer or follow-up) instead
        // TODO: loop provider.stream(...) collecting LlmEvent:
        //   Text/Thinking -> update Assistant/Thought items; ToolCall -> tools.run(mode, call) -> ToolRun item
        //   Usage -> update contextUsedPct; stop when no more tool calls
        // TODO: auto-compact when contextUsedPct > 80; auto-retry on network errors (max 5)
    }
    fun stop() { /* TODO cancel job */ }
}
