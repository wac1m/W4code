package dev.myagent.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private data class ThreadRow(val title: String, val project: String, val age: String, val pinned: Boolean)
private val sample = listOf(ThreadRow("Scratchpad", "PS", "2d", true), ThreadRow("Fix login bug", "WE", "1d", false))

@Composable
fun ChatsScreen(onOpen: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        // TODO: project filter, search, pinned first, "Settled" (archived) section at the bottom
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item { Text("Chats", style = MaterialTheme.typography.headlineMedium) }
            items(sample) { t ->
                Row(Modifier.fillMaxWidth().clickable { onOpen() }.padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${t.project}  ${t.title}"); Text(t.age)
                }
            }
        }
        ExtendedFloatingActionButton(onClick = onOpen, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(16.dp),
            icon = { androidx.compose.material3.Icon(Icons.Default.Edit, null) }, text = { Text("New thread") })
    }
}
