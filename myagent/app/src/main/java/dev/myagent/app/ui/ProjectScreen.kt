package dev.myagent.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.myagent.app.MyAgentApp
import dev.myagent.app.agent.SessionState
import dev.myagent.app.data.IcmWorkspace
import dev.myagent.app.data.Workspace
import dev.myagent.app.runtime.RuntimeState
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ProjectsScreen(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as MyAgentApp
    var names by remember { mutableStateOf(app.workspace.listProjects()) }
    var newName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Projects", style = MaterialTheme.typography.headlineMedium)
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            Button(
                onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
                modifier = Modifier.padding(vertical = 8.dp),
            ) { Text("Allow access to Documents") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(newName, { newName = it; error = null }, Modifier.weight(1f), label = { Text("New project") }, singleLine = true)
            Button(onClick = {
                val n = newName.trim()
                if (n.isNotEmpty()) {
                    try {
                        val safe = Workspace.safeName(n)
                        IcmWorkspace.scaffold(app.workspace.project(safe), safe)
                        names = app.workspace.listProjects()
                        newName = ""
                    } catch (e: Exception) {
                        error = e.message ?: "Invalid name"
                    }
                }
            }) { Text("Create") }
        }
        error?.let { Text(it, color = Tokens.Error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
        if (names.isEmpty()) {
            Text(
                "No projects yet. Create one above; it gets an ICM folder layout with CONTEXT.md, STATE.md and stages.",
                color = Tokens.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
        names.forEach { n ->
            Text(n, Modifier.fillMaxWidth().clickable { onOpen(n) }.padding(vertical = 14.dp))
        }
    }
}

/** Same four tabs as Pi-Bolt's project page: Sessions, Files, Changes, Terminal. */
@Composable
fun ProjectScreen(
    name: String,
    onBack: () -> Unit,
    onNewSession: (String) -> Unit,
    onOpenSession: (String) -> Unit,
) {
    val app = LocalContext.current.applicationContext as MyAgentApp
    val dir = remember(name) { app.workspace.project(name) }
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        "Sessions" to Icons.AutoMirrored.Filled.Chat,
        "Files" to Icons.Default.Folder,
        "Changes" to Icons.Default.Description,
        "Terminal" to Icons.Default.Terminal,
    )
    Scaffold(
        containerColor = Tokens.Background,
        bottomBar = {
            NavigationBar(containerColor = Tokens.Surface) {
                tabs.forEachIndexed { i, (l, ic) ->
                    NavigationBarItem(tab == i, { tab = i }, { Icon(ic, l) }, label = { Text(l) })
                }
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).statusBarsPadding().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text(name, style = MaterialTheme.typography.headlineMedium)
            }
            Text("Documents/MyAgent/$name", fontFamily = FontFamily.Monospace, color = Tokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
            when (tab) {
                0 -> SessionsTab(name, onNewSession = { onNewSession(name) }, onOpenSession = onOpenSession)
                1 -> FilesTab(dir)
                2 -> ChangesTab(dir)
                else -> TerminalTab(dir)
            }
        }
    }
}

@Composable
private fun SessionsTab(project: String, onNewSession: () -> Unit, onOpenSession: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as MyAgentApp
    val loops by app.sessions.loops.collectAsState()
    val sessions = loops.filter { it.state.value.project == project }
    Column {
        Button(onNewSession, Modifier.fillMaxWidth().padding(vertical = 12.dp)) { Text("+  New session") }
        if (sessions.isEmpty()) {
            Text("No sessions yet", color = Tokens.TextSecondary)
        }
        sessions.forEach { loop ->
            val st: SessionState by loop.state.collectAsState()
            Column(
                Modifier.fillMaxWidth().clickable { onOpenSession(st.id) }.padding(vertical = 10.dp)
            ) {
                Text(st.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${st.mode.label} · ${st.items.size} events" + if (st.running) " · running" else "",
                    color = Tokens.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun FilesTab(root: File) {
    var cur by remember { mutableStateOf(root) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (cur != root) Text(".. (up)", Modifier.clickable { cur = cur.parentFile ?: root }.padding(vertical = 10.dp))
        (cur.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name })) ?: emptyList()).forEach { f ->
            Text(
                (if (f.isDirectory) "📁 " else "📄 ") + f.name,
                Modifier.fillMaxWidth().clickable { if (f.isDirectory) cur = f /* TODO open file viewer */ }.padding(vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun ChangesTab(dir: File) {
    val rt = (LocalContext.current.applicationContext as MyAgentApp).runtime
    val st by rt.state.collectAsState()
    var out by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun load() = scope.launch {
        out = rt.exec(dir, "cd repo 2>/dev/null && git status --short && git diff --stat || echo 'No git repo in repo/ yet'").second
    }
    LaunchedEffect(st) { if (st == RuntimeState.Ready) load() }
    Column {
        Button({ load() }, Modifier.padding(vertical = 8.dp)) { Text("Refresh") }
        Text(
            if (st == RuntimeState.Ready) out.ifBlank { "No changes" } else "Install runtimes in Settings > Runtimes",
            fontFamily = FontFamily.Monospace,
        ) // TODO: per-file diff view + commit/push button
    }
}

@Composable
private fun TerminalTab(dir: File) {
    val rt = (LocalContext.current.applicationContext as MyAgentApp).runtime
    var cmd by remember { mutableStateOf("") }
    var out by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(cmd, { cmd = it }, Modifier.weight(1f), singleLine = true, label = { Text("$ command") })
            Button(onClick = {
                val c = cmd
                out += "\n$ $c\n"
                cmd = ""
                scope.launch { rt.exec(dir, c) { line -> out += line + "\n" } }
            }) { Text("Run") }
        }
        Text(
            out,
            Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
            fontFamily = FontFamily.Monospace,
        ) // one-shot commands, no interactive programs yet
    }
}
