package dev.myagent.app.agent

import dev.myagent.app.providers.ChatMessage
import dev.myagent.app.providers.LlmEvent
import dev.myagent.app.providers.LlmProvider
import dev.myagent.app.providers.ProviderConfig
import dev.myagent.app.providers.ProviderHttpException
import dev.myagent.app.providers.ToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Runs one session: prompt -> model -> tool calls -> model ... until the model answers without tools.
 *
 * All state changes go through [state]. Sending while a turn is running queues the message as a
 * follow-up; sending with `steer = true` cancels the current turn and runs the new message next.
 */
class AgentLoop(
    private val providerFactory: (ProviderConfig) -> LlmProvider,
    private val config: () -> ProviderConfig,
    private val tools: ToolRegistry,
    private val systemPrompt: (Mode) -> String,
    initial: SessionState,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val retryBaseMs: Long = 1_000L,
) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<SessionState> = _state

    private val history = mutableListOf<ChatMessage>()
    private val lock = Any()
    private var job: Job? = null
    private var drainOnCancel = false

    init {
        val cfg = config()
        _state.update {
            it.copy(model = cfg.model.ifBlank { it.model }, providerName = cfg.name, contextLimit = cfg.contextLimit)
        }
    }

    /** Queue [text] as a follow-up, or start a turn immediately when idle. With [steer], cancel the running turn first. */
    fun send(text: String, steer: Boolean = false) {
        val t = text.trim()
        if (t.isEmpty()) return
        var launchNow = false
        synchronized(lock) {
            if (job?.isActive == true) {
                _state.update { s ->
                    val q = if (steer) listOf(QueuedMsg(t, true)) + s.queue else s.queue + QueuedMsg(t, false)
                    s.copy(queue = q)
                }
                if (steer) {
                    drainOnCancel = true
                    _state.update { it.copy(cancelling = true) }
                    job?.cancel()
                }
            } else {
                launchNow = true
            }
        }
        if (launchNow) start(t)
    }

    /** Request cancellation of the running turn. Queued follow-ups stay queued and do not auto-start. */
    fun stop() {
        synchronized(lock) {
            val j = job ?: return
            if (!j.isActive) return
            drainOnCancel = false
            _state.update { it.copy(cancelling = true) }
            j.cancel()
        }
    }

    fun removeQueued(index: Int) {
        _state.update { s ->
            if (index in s.queue.indices) s.copy(queue = s.queue.filterIndexed { i, _ -> i != index }) else s
        }
    }

    fun setMode(mode: Mode) {
        synchronized(lock) {
            if (job?.isActive != true) _state.update { it.copy(mode = mode) }
        }
    }

    fun rename(title: String) {
        val t = title.trim()
        if (t.isNotEmpty()) _state.update { it.copy(title = t.take(120)) }
    }

    fun applyTodos(todos: List<Todo>) {
        _state.update { it.copy(todos = todos) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun start(text: String) {
        synchronized(lock) {
            if (job?.isActive == true) {
                _state.update { it.copy(queue = it.queue + QueuedMsg(text, false)) }
                return
            }
            drainOnCancel = false
            _state.update { s ->
                if (s.title.isBlank() || s.title == "New session") {
                    s.copy(title = text.lineSequence().first().trim().take(48).ifEmpty { "New session" })
                } else s
            }
            val j = scope.launch(start = CoroutineStart.LAZY) { runTurn(text) }
            job = j
            j.invokeOnCompletion { onTurnCompleted(j) }
            j.start()
        }
    }

    private fun onTurnCompleted(completed: Job) {
        var next: String? = null
        synchronized(lock) {
            if (job === completed) job = null
            val cancelled = completed.isCancelled
            val drain = !cancelled || drainOnCancel
            drainOnCancel = false
            if (drain) {
                val q = _state.value.queue
                if (q.isNotEmpty()) {
                    next = q.first().text
                    _state.update { it.copy(queue = q.drop(1)) }
                }
            }
            _state.update { it.copy(running = false, cancelling = false, activity = null) }
            val n = next
            if (n != null) {
                val j = scope.launch(start = CoroutineStart.LAZY) { runTurn(n) }
                job = j
                j.invokeOnCompletion { onTurnCompleted(j) }
                j.start()
            }
        }
    }

    private suspend fun runTurn(text: String) {
        val cfg = config()
        if (!cfg.configured) {
            val msg = "No provider configured. Open Settings > Providers and add an API key."
            _state.update {
                it.copy(
                    error = msg,
                    items = it.items + Item.User(text) + Item.Error(msg),
                )
            }
            return
        }
        val provider = providerFactory(cfg)
        val started = System.currentTimeMillis()
        _state.update {
            it.copy(
                running = true,
                cancelling = false,
                error = null,
                elapsedSec = 0,
                activity = "Thinking",
                model = cfg.model,
                providerName = cfg.name,
                contextLimit = cfg.contextLimit,
                items = it.items + Item.User(text),
            )
        }
        history += ChatMessage.User(text)
        val ticker = scope.launch {
            while (isActive) {
                delay(1_000)
                _state.update { s ->
                    if (s.running) s.copy(elapsedSec = ((System.currentTimeMillis() - started) / 1000).toInt()) else s
                }
            }
        }
        try {
            val system = systemPrompt(_state.value.mode)
            // Greetings and chit-chat are answered directly: no tools are offered to the model
            // and any tool call it still produces is ignored.
            val allowTools = !SmallTalk.isSmallTalk(text)
            var rounds = 0
            while (currentCoroutineContext().isActive) {
                if (rounds >= MAX_TOOL_ROUNDS) {
                    addError("Stopped after $MAX_TOOL_ROUNDS tool rounds without a final answer.")
                    break
                }
                rounds++
                _state.update { it.copy(activity = "Thinking") }
                val result = streamRound(provider, system, allowTools)
                if (result.toolCalls.isEmpty()) break
                for (call in result.toolCalls) {
                    currentCoroutineContext().ensureActive()
                    runTool(call)
                }
            }
        } catch (e: CancellationException) {
            finalizeStreaming()
            repairHistory()
            throw e
        } catch (e: Exception) {
            finalizeStreaming()
            repairHistory()
            addError(e.message ?: e.toString())
        } finally {
            ticker.cancel()
            _state.update {
                it.copy(
                    elapsedSec = ((System.currentTimeMillis() - started) / 1000).toInt(),
                    activity = null,
                )
            }
        }
    }

    private data class RoundResult(val text: String, val toolCalls: List<ToolCall>)

    private suspend fun streamRound(provider: LlmProvider, system: String, allowTools: Boolean): RoundResult {
        val messages = buildList {
            add(ChatMessage.System(system))
            addAll(history)
        }
        val specs = if (allowTools) tools.specs() else emptyList()
        val text = StringBuilder()
        val thinking = StringBuilder()
        val calls = mutableListOf<ToolCall>()
        val thoughtStart = System.currentTimeMillis()
        var attempt = 0
        while (true) {
            attempt++
            var emitted = false
            try {
                provider.stream(messages, specs).collect { ev ->
                    when (ev) {
                        is LlmEvent.Text -> {
                            emitted = true
                            text.append(ev.delta)
                            _state.update { s ->
                                val items = s.items.toMutableList()
                                val idx = items.indexOfLast { it is Item.Assistant && it.streaming }
                                val updated = Item.Assistant(text.toString(), streaming = true)
                                if (idx >= 0) items[idx] = updated else items.add(updated)
                                s.copy(items = items, activity = "Writing")
                            }
                        }
                        is LlmEvent.Thinking -> {
                            emitted = true
                            thinking.append(ev.delta)
                            val secs = ((System.currentTimeMillis() - thoughtStart) / 1000).toInt().coerceAtLeast(1)
                            _state.update { s ->
                                val items = s.items.toMutableList()
                                val idx = items.indexOfLast { it is Item.Thought && it.streaming }
                                val updated = Item.Thought(thinking.toString(), secs, streaming = true)
                                if (idx >= 0) items[idx] = updated else items.add(updated)
                                s.copy(items = items, activity = "Thinking")
                            }
                        }
                        is LlmEvent.ToolCallEvent -> {
                            emitted = true
                            if (allowTools) calls += ev.call
                        }
                        is LlmEvent.Usage -> _state.update { s ->
                            val used = ev.input + ev.output
                            val limit = s.contextLimit
                            s.copy(
                                inputTokens = s.inputTokens + ev.input,
                                outputTokens = s.outputTokens + ev.output,
                                cacheRead = s.cacheRead + ev.cacheRead,
                                contextUsed = used,
                                contextUsedPct = if (limit > 0) ((used.toLong() * 100) / limit).toInt().coerceIn(0, 100) else 0,
                            )
                        }
                    }
                }
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (emitted || attempt > MAX_RETRIES || !isRetryable(e)) throw e
                _state.update { it.copy(activity = "Retrying (${attempt}/${MAX_RETRIES})") }
                delay(retryBaseMs * (1L shl (attempt - 1)))
            }
        }
        finalizeStreaming()
        val finalText = text.toString()
        if (finalText.isNotBlank() || calls.isNotEmpty()) {
            history += ChatMessage.Assistant(
                content = finalText,
                toolCalls = calls.toList(),
                reasoning = thinking.toString().takeIf { it.isNotBlank() },
            )
        }
        return RoundResult(finalText, calls.toList())
    }

    private suspend fun runTool(call: ToolCall) {
        val title = toolTitle(call.name)
        val detail = toolDetail(call.name, call.args)
        _state.update {
            it.copy(
                activity = "$title ${detail.take(48)}",
                items = it.items + Item.ToolRun(title = title, detail = detail, ok = null, tool = call.name),
            )
        }
        val result = tools.run(_state.value.mode, call.name, call.args)
        _state.update { s ->
            val items = s.items.toMutableList()
            val idx = items.indexOfLast { it is Item.ToolRun && it.ok == null && it.tool == call.name && it.detail == detail }
            if (idx >= 0) {
                items[idx] = Item.ToolRun(
                    title = title,
                    detail = detail,
                    ok = result.ok,
                    diff = result.diff,
                    output = result.content,
                    tool = call.name,
                )
            }
            s.copy(items = items)
        }
        history += ChatMessage.ToolResult(call.id, call.name, result.content)
    }

    /**
     * Every assistant tool call must be followed by a tool result or providers reject the next request.
     * When a turn is interrupted mid-tool, fill in placeholder results for the unanswered calls.
     */
    private fun repairHistory() {
        var i = 0
        while (i < history.size) {
            val m = history[i]
            if (m is ChatMessage.Assistant && m.toolCalls.isNotEmpty()) {
                val answered = mutableSetOf<String>()
                var j = i + 1
                while (j < history.size && history[j] is ChatMessage.ToolResult) {
                    answered += (history[j] as ChatMessage.ToolResult).toolCallId
                    j++
                }
                val missing = m.toolCalls.filter { it.id !in answered }
                if (missing.isNotEmpty()) {
                    val inserts = missing.map {
                        ChatMessage.ToolResult(it.id, it.name, "[interrupted before this tool finished]")
                    }
                    history.addAll(j, inserts)
                    i = j + inserts.size
                    continue
                }
                i = j
                continue
            }
            i++
        }
    }

    private fun finalizeStreaming() {
        _state.update { s ->
            s.copy(items = s.items.map { item ->
                when (item) {
                    is Item.Assistant -> if (item.streaming) item.copy(streaming = false) else item
                    is Item.Thought -> if (item.streaming) item.copy(streaming = false) else item
                    else -> item
                }
            })
        }
    }

    private fun addError(message: String) {
        _state.update { it.copy(error = message, items = it.items + Item.Error(message)) }
    }

    private fun isRetryable(e: Exception): Boolean = when (e) {
        is ProviderHttpException -> e.code == 408 || e.code == 409 || e.code == 429 || e.code >= 500
        is IOException -> true
        else -> false
    }

    private fun toolTitle(name: String): String = when (name) {
        "run_shell" -> "Ran"
        "read_file" -> "Read"
        "list_dir" -> "Listed"
        "grep" -> "Searched"
        "write_file" -> "Wrote"
        "edit_file" -> "Edited"
        "update_todos" -> "Updated"
        "github_push" -> "Pushed"
        "github_create_repo" -> "Created repo"
        else -> name
    }

    private fun toolDetail(name: String, args: Map<String, String>): String = when (name) {
        "run_shell" -> args["command"].orEmpty()
        "read_file", "write_file", "edit_file", "list_dir" -> args["path"].orEmpty().ifEmpty { "." }
        "grep" -> args["pattern"].orEmpty() +
            (args["path"]?.takeIf { it.isNotBlank() && it != "." }?.let { " in $it" } ?: "")
        "update_todos" -> "todos"
        "github_push" -> args["message"].orEmpty().lineSequence().firstOrNull().orEmpty().ifBlank { "repo" }
        "github_create_repo" -> args["name"].orEmpty()
        else -> args.values.firstOrNull().orEmpty()
    }

    companion object {
        const val MAX_TOOL_ROUNDS = 24
        const val MAX_RETRIES = 5
    }
}
