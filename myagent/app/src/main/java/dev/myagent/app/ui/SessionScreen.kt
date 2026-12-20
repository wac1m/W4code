package dev.myagent.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.myagent.app.agent.*

/** Layout from the screen recording: header (back, title, context %), timeline, Todos card, model + input bar. */
@Composable
fun SessionScreen(onBack: () -> Unit, state: SessionState = SessionState("1", "Scratchpad", model = "model-name")) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(state.title, Modifier.weight(1f)); Text("${state.contextUsedPct}%")   // tap -> Session sheet (context, tokens, compact, rename, export)
            IconButton({ /* search */ }) { Icon(Icons.Default.Search, "Search") }
            IconButton({ /* more */ }) { Icon(Icons.Default.MoreHoriz, "More") }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            items(state.items) { item ->
                when (item) {   // TODO: render markdown + code blocks with copy; expandable Thought; tool rows with check/x and diff counts
                    is Item.User -> Text(item.text)
                    is Item.Assistant -> Text(item.text)
                    is Item.Thought -> Text("Thought for ${item.seconds}s")
                    is Item.ToolRun -> Text("${item.title}  ${item.detail}  ${item.diff ?: ""}")
                }
            }
            if (state.running) item { Text("Working · ${state.elapsedSec / 60}:${"%02d".format(state.elapsedSec % 60)}") }
        }
        if (state.todos.isNotEmpty()) Text("Todos ${state.todos.count { it.state == TodoState.DONE }}/${state.todos.size}") // collapsible card
        // TODO: queued follow-up chip with X, Preview/Background chips, "Changes +N -N" chip
        Row(Modifier.fillMaxWidth().padding(8.dp)) {
            Text("${state.mode.label} · ${state.model}")   // mode switcher (Code/Plan/Review) + model picker
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            IconButton({ /* attach */ }) { Icon(Icons.Default.Add, "Attach") }
            BasicTextField(text, { text = it }, Modifier.weight(1f))   // hint: "Steer…" while running, else "Message…"
            IconButton({ /* hold = dictation */ }) { Icon(Icons.Default.Mic, "Dictate") }
            IconButton({ /* send / stop */ }) { Icon(if (state.running) Icons.Default.Stop else Icons.Default.Send, "Send") }
        }
    }
}
