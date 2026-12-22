package dev.myagent.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.myagent.app.MyAgentApp
import dev.myagent.app.agent.AgentLoop
import dev.myagent.app.agent.Item
import dev.myagent.app.agent.Mode
import dev.myagent.app.agent.QueuedMsg
import dev.myagent.app.agent.SessionState
import dev.myagent.app.agent.Todo
import dev.myagent.app.agent.TodoState
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(loop: AgentLoop, onBack: () -> Unit, onOpenProviders: () -> Unit = {}) {
    val state by loop.state.collectAsState()
    val app = LocalContext.current.applicationContext as MyAgentApp
    val cfg by app.settings.config.collectAsState()
    var draft by rememberSaveable { mutableStateOf("") }
    var showDetails by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val ctx = LocalContext.current

    // Follow new activity only while the user is at the bottom; never steal their scroll position.
    // `follow` is cleared when the user drags the transcript and re-armed once they scroll back to the end.
    val itemCount = state.items.size
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        launch {
            listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) follow = false }
        }
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (scrolling, forward) -> if (!scrolling && !forward) follow = true }
    }
    LaunchedEffect(itemCount, state.running) {
        if (itemCount > 0 && follow) listState.animateScrollToItem(itemCount - 1)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text(
                    state.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (state.project.isNotBlank()) {
                    Text(
                        state.project,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Tokens.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (state.contextLimit > 0) {
                ContextRing(state.contextUsedPct)
                Spacer(Modifier.width(4.dp))
                Text(
                    "${state.contextUsedPct}%",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = Tokens.TextSecondary,
                )
            }
            IconButton(onClick = { showDetails = true }) { Icon(Icons.Default.MoreHoriz, "Session details") }
        }
        HorizontalDivider(color = Tokens.Border)

        if (!cfg.configured) {
            Surface(
                color = Tokens.Elevated,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenProviders),
            ) {
                Text(
                    "No provider configured. Tap to add an API key in Providers.",
                    color = Tokens.Warning,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        if (state.items.isEmpty() && !state.running) {
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Send a task to start. Use Plan to explore read-only, Code to edit and run, Review to check changes.",
                    color = Tokens.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(state.items) { _, item -> ItemRow(item) }
                if (state.running) {
                    item(key = "working") { WorkingIndicator(state) }
                }
            }
        }

        if (state.todos.isNotEmpty()) {
            TodoCard(state.todos)
        }

        if (state.queue.isNotEmpty()) {
            QueueList(state.queue, onRemove = { loop.removeQueued(it) })
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            var modeMenu by remember { mutableStateOf(false) }
            Box {
                TextButton(
                    onClick = { modeMenu = true },
                    enabled = !state.running,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text("${state.mode.label} ▾", style = MaterialTheme.typography.labelLarge, color = Tokens.TextSecondary)
                }
                DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                    Mode.values().forEach { m ->
                        DropdownMenuItem(
                            text = { Text(m.label) },
                            onClick = {
                                loop.setMode(m)
                                modeMenu = false
                            },
                        )
                    }
                }
            }
            Text("·", color = Tokens.TextTertiary)
            Text(
                state.model.ifBlank { "no model" },
                modifier = Modifier.padding(horizontal = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = Tokens.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Composer(
            draft = draft,
            onDraftChange = { draft = it },
            running = state.running,
            cancelling = state.cancelling,
            onSend = {
                val text = draft
                if (text.isNotBlank()) {
                    loop.send(text)
                    draft = ""
                }
            },
            onStop = { loop.stop() },
        )
    }

    if (showDetails) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showDetails = false },
            sheetState = sheetState,
            containerColor = Tokens.Surface,
        ) {
            SessionDetails(
                state = state,
                onRename = { showRename = true },
                onExport = { shareText(ctx, transcriptText(state)) },
            )
        }
    }

    if (showRename) {
        RenameDialog(
            current = state.title,
            onDismiss = { showRename = false },
            onConfirm = { loop.rename(it); showRename = false },
        )
    }
}

@Composable
private fun ContextRing(pct: Int, size: Dp = 22.dp) {
    val color = when {
        pct >= 90 -> Tokens.Error
        pct >= 70 -> Tokens.Warning
        else -> Tokens.Success
    }
    Canvas(Modifier.size(size)) {
        val stroke = 2.5.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
        val topLeft = Offset(inset, inset)
        drawArc(color = Tokens.Border, startAngle = -90f, sweepAngle = 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        drawArc(color = color, startAngle = -90f, sweepAngle = 360f * (pct.coerceIn(0, 100) / 100f), useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable
private fun ItemRow(item: Item) {
    when (item) {
        is Item.User -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = Tokens.Elevated,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Tokens.Border),
                modifier = Modifier.widthIn(max = 300.dp),
            ) {
                Text(item.text, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        is Item.Assistant -> Text(
            item.text + if (item.streaming) " ▍" else "",
            style = MaterialTheme.typography.bodyMedium,
            color = Tokens.TextPrimary,
        )
        is Item.Thought -> ThoughtRow(item)
        is Item.ToolRun -> ToolRunRow(item)
        is Item.Error -> Surface(
            color = Tokens.Error.copy(alpha = 0.12f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Tokens.Error.copy(alpha = 0.4f)),
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.ErrorOutline, null, tint = Tokens.Error, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(item.message, color = Tokens.Error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ThoughtRow(item: Item.Thought) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable { expanded = !expanded }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (item.streaming) "Thinking…" else "Thought for ${item.seconds}s",
                color = Tokens.TextSecondary,
                style = MaterialTheme.typography.labelMedium,
            )
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                null,
                tint = Tokens.TextTertiary,
                modifier = Modifier.size(16.dp),
            )
        }
        if (expanded) {
            Text(
                item.text,
                color = Tokens.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp),
            )
        }
    }
}

@Composable
private fun ToolRunRow(item: Item.ToolRun) {
    var expanded by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = item.output != null) { expanded = !expanded }
            .padding(vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                when (item.ok) {
                    null -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp, color = Tokens.Accent)
                    true -> Icon(Icons.Default.Check, "Succeeded", tint = Tokens.Success, modifier = Modifier.size(16.dp))
                    false -> Icon(Icons.Default.Close, "Failed", tint = Tokens.Error, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(item.title, style = MaterialTheme.typography.labelLarge, color = Tokens.TextPrimary)
            Spacer(Modifier.width(8.dp))
            Text(
                item.detail,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = Tokens.TextSecondary,
            )
            item.diff?.let { diff ->
                Spacer(Modifier.width(8.dp))
                Text(
                    diff,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (diff.startsWith("+") && !diff.contains(" -")) Tokens.Success else Tokens.Warning,
                )
            }
        }
        if (expanded && item.output != null) {
            Surface(
                color = Tokens.Elevated,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                Column(Modifier.padding(10.dp)) {
                    val shown = item.output.take(6000)
                    Text(
                        shown + if (item.output.length > shown.length) "\n… (${item.output.length - shown.length} more characters)" else "",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = Tokens.TextSecondary,
                    )
                    TextButton(onClick = { copyToClipboard(ctx, item.output) }) { Text("Copy output") }
                }
            }
        }
    }
}

@Composable
private fun WorkingIndicator(state: SessionState) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Tokens.Accent)
        Spacer(Modifier.width(8.dp))
        Text(
            buildString {
                append(if (state.cancelling) "Stopping" else "Working")
                append(" · ")
                append("%d:%02d".format(state.elapsedSec / 60, state.elapsedSec % 60))
                state.activity?.let { append(" · $it") }
            },
            color = Tokens.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TodoCard(todos: List<Todo>) {
    var expanded by remember { mutableStateOf(true) }
    val done = todos.count { it.state == TodoState.DONE }
    Surface(
        color = Tokens.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Tokens.Border),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Todos", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(8.dp))
                Text(
                    "$done/${todos.size}",
                    color = Tokens.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    null,
                    tint = Tokens.TextSecondary,
                )
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                todos.forEach { TodoRow(it) }
            } else {
                val active = todos.firstOrNull { it.state == TodoState.ACTIVE }
                if (active != null) {
                    Spacer(Modifier.height(6.dp))
                    TodoRow(active)
                }
                val hidden = todos.size - done - (if (active != null) 1 else 0)
                if (hidden > 0) {
                    Text(
                        "$hidden more · $done done",
                        color = Tokens.TextTertiary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 26.dp, top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TodoRow(todo: Todo) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            when (todo.state) {
                TodoState.DONE -> Icon(Icons.Default.Check, "Completed", tint = Tokens.Success, modifier = Modifier.size(16.dp))
                TodoState.ACTIVE -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp, color = Tokens.Accent)
                TodoState.PENDING -> Icon(Icons.Default.RadioButtonUnchecked, "Pending", tint = Tokens.TextTertiary, modifier = Modifier.size(14.dp))
                TodoState.BLOCKED -> Icon(Icons.Default.Block, "Blocked", tint = Tokens.Warning, modifier = Modifier.size(15.dp))
                TodoState.FAILED -> Icon(Icons.Default.Close, "Failed", tint = Tokens.Error, modifier = Modifier.size(15.dp))
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            todo.text,
            color = if (todo.state == TodoState.DONE) Tokens.TextTertiary else Tokens.TextPrimary,
            textDecoration = if (todo.state == TodoState.DONE) TextDecoration.LineThrough else null,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun QueueList(queue: List<QueuedMsg>, onRemove: (Int) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        queue.forEachIndexed { i, q ->
            Surface(color = Tokens.Elevated, shape = RoundedCornerShape(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (q.steer) "Steer" else "Queued",
                        color = Tokens.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        q.text,
                        Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    IconButton(onClick = { onRemove(i) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Remove queued message", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    running: Boolean,
    cancelling: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(
        color = Tokens.Surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Tokens.Border),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Tokens.TextPrimary),
                maxLines = 6,
                cursorBrush = SolidColor(Tokens.Accent),
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) {
                            Text(
                                if (running) "Queue follow-up…" else "Message…",
                                color = Tokens.TextTertiary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        inner()
                    }
                },
            )
            if (running) {
                IconButton(onClick = onStop, enabled = !cancelling) {
                    if (cancelling) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Tokens.TextSecondary)
                    } else {
                        Icon(Icons.Default.Stop, "Stop", tint = Tokens.Error)
                    }
                }
            }
            if (!running || draft.isNotBlank()) {
                IconButton(onClick = onSend, enabled = draft.isNotBlank()) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        if (running) "Queue follow-up" else "Send",
                        tint = if (draft.isNotBlank()) Tokens.Accent else Tokens.TextTertiary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionDetails(state: SessionState, onRename: () -> Unit, onExport: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Session", style = MaterialTheme.typography.titleMedium)
        Text(state.title, color = Tokens.TextSecondary, style = MaterialTheme.typography.bodyMedium)

        Text("Context", style = MaterialTheme.typography.labelLarge)
        if (state.contextLimit > 0) {
            Text(
                "${state.contextUsed} / ${state.contextLimit} tokens · ${state.contextUsedPct}%",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = Tokens.TextSecondary,
            )
            LinearProgressIndicator(
                progress = { state.contextUsedPct / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = if (state.contextUsedPct >= 90) Tokens.Error else if (state.contextUsedPct >= 70) Tokens.Warning else Tokens.Success,
                trackColor = Tokens.Border,
            )
        } else {
            Text(
                "Context window not configured. Set it in Providers to see a percentage.",
                color = Tokens.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Text("Reported usage", style = MaterialTheme.typography.labelLarge)
        if (state.inputTokens > 0 || state.outputTokens > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Metric("Input", state.inputTokens)
                Metric("Output", state.outputTokens)
                Metric("Cache read", state.cacheRead)
            }
        } else {
            Text("Not reported by the provider yet.", color = Tokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }

        HorizontalDivider(color = Tokens.Border)
        InfoRow("Provider", state.providerName.ifBlank { "Not configured" })
        InfoRow("Model", state.model.ifBlank { "Not configured" })
        InfoRow("Mode", state.mode.label)
        InfoRow("Thinking", state.thinking)
        InfoRow("Folder", "Documents/MyAgent/${state.project.ifBlank { "Scratchpad" }}")
        HorizontalDivider(color = Tokens.Border)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRename, modifier = Modifier.weight(1f)) { Text("Rename") }
            Button(onClick = onExport, modifier = Modifier.weight(1f)) { Text("Export") }
        }
        Text(
            "Compact is not available until the provider adapter supports it.",
            color = Tokens.TextTertiary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Metric(label: String, value: Int) {
    Column {
        Text(label, color = Tokens.TextSecondary, style = MaterialTheme.typography.labelSmall)
        Text(value.toString(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Tokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember(current) { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename session") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Title") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("Rename") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        containerColor = Tokens.Surface,
    )
}

private fun copyToClipboard(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("MyAgent output", text))
}

private fun shareText(ctx: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(intent, "Export session").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Plain-text transcript for the Export action. */
fun transcriptText(state: SessionState): String = buildString {
    appendLine("# ${state.title}")
    appendLine("Project: ${state.project} · Mode: ${state.mode.label} · Model: ${state.model} · Provider: ${state.providerName}")
    if (state.inputTokens > 0 || state.outputTokens > 0) {
        appendLine("Reported usage: input ${state.inputTokens}, output ${state.outputTokens}, cache read ${state.cacheRead}")
    }
    appendLine()
    state.items.forEach { item ->
        when (item) {
            is Item.User -> appendLine("## User\n${item.text}\n")
            is Item.Assistant -> appendLine("## Assistant\n${item.text}\n")
            is Item.Thought -> appendLine("### Thought (${item.seconds}s)\n${item.text}\n")
            is Item.ToolRun -> {
                val status = when (item.ok) {
                    true -> "ok"
                    false -> "failed"
                    null -> "running"
                }
                appendLine("### Tool ${item.title}: ${item.detail} [$status]")
                item.output?.let { appendLine(it) }
                appendLine()
            }
            is Item.Error -> appendLine("### Error\n${item.message}\n")
        }
    }
}
