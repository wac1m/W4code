package dev.myagent.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Settings from the screenshots, as data. Each entry becomes a toggle, a picker, or a sub-screen. */
private val schema: List<Pair<String, List<String>>> = listOf(
    "Account" to listOf("GitHub (sign in)", "Default model"),
    "Models & keys" to listOf("Providers", "Thinking level"),
    "Appearance" to listOf("Theme", "Accent", "Text size", "Density", "Thread rows", "Navigation tabs"),
    "Agent" to listOf("Web search", "Steering", "Follow-up", "Auto-compact", "Auto-retry", "Retries", "Skill commands",
        "Block images", "Expand thinking", "Tool output lines", "Speak replies", "Speech rate", "Voice", "Spending"),
    "Dictation" to listOf("English offline model (status/download)"),
    "Modes" to listOf("Code", "Plan", "Review"),
    "Projects & runtimes" to listOf("Projects", "Documents folder access", "Runtimes", "Packages", "MCP servers", "Worktrees", "Scheduled tasks"),
    "Remote control" to listOf("Pair with a code", "Paste a pairing link", "Device key"),
    "Advanced" to listOf("Retry and compaction", "Reduce motion", "Haptics", "Notifications", "Run in background"),
    "About" to listOf("Version", "This phone", "Check for updates", "Licences"),
)

@Composable
fun SettingsScreen(onOpen: (String) -> Unit = {}) {
    LazyColumn(Modifier.padding(16.dp)) {
        item { Text("Settings", style = MaterialTheme.typography.headlineMedium) }
        schema.forEach { (section, rows) ->
            item { Text(section, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.labelLarge) }
            items(rows) { Text(it, Modifier.clickable { onOpen(it) }.padding(vertical = 12.dp)) }   // TODO: real controls + DataStore persistence
        }
    }
}
