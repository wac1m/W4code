package dev.myagent.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.myagent.app.MyAgentApp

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
    val app = LocalContext.current.applicationContext as MyAgentApp
    val cfg by app.settings.config.collectAsState()
    val gh by app.settings.github.collectAsState()
    LazyColumn(Modifier.padding(16.dp)) {
        item { Text("Settings", style = MaterialTheme.typography.headlineMedium) }
        item {
            Text(
                "Provider: ${cfg.name} · Model: ${cfg.model}" + if (cfg.configured) "" else " · API key missing",
                color = if (cfg.configured) Tokens.TextSecondary else Tokens.Warning,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        schema.forEach { (section, rows) ->
            item { Text(section, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.labelLarge) }
            items(rows) { row ->
                val implemented = row in setOf("GitHub (sign in)", "Providers", "Default model", "Projects", "Runtimes")
                val label = when {
                    row == "GitHub (sign in)" && gh.signedIn -> "GitHub · @${gh.login}"
                    implemented -> row
                    else -> "$row  · soon"
                }
                Text(
                    label,
                    modifier = Modifier.clickable { onOpen(row) }.padding(vertical = 12.dp),
                    color = if (implemented) Tokens.TextPrimary else Tokens.TextTertiary,
                )
            }
        }
    }
}
