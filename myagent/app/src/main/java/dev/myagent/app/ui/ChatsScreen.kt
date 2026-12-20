package dev.myagent.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.myagent.app.MyAgentApp

@Composable
fun ChatsScreen(onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as MyAgentApp
    val sessions by app.sessions.loops.collectAsState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        ) {
            item {
                Text("Chats", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (sessions.isEmpty()) {
                item {
                    Text(
                        "No sessions yet. Start a thread to direct the agent in a project.",
                        color = Tokens.TextSecondary,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            }
            items(sessions, key = { it.state.value.id }) { loop ->
                val st by loop.state.collectAsState()
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(st.id) }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            st.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            listOf(st.project, st.mode.label, "${st.items.size} events")
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                            color = Tokens.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (st.running) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Tokens.Accent)
                    }
                    if (st.error != null) {
                        Icon(Icons.Default.ErrorOutline, "Error", tint = Tokens.Error)
                    }
                }
                HorizontalDivider(color = Tokens.Border)
            }
        }
        ExtendedFloatingActionButton(
            onClick = {
                val project = app.sessions.loops.value.firstOrNull()?.state?.value?.project ?: "Scratchpad"
                val loop = app.sessions.create(project)
                onOpen(loop.state.value.id)
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).navigationBarsPadding(),
            icon = { Icon(Icons.Default.Edit, null) },
            text = { Text("New thread") },
        )
    }
}
