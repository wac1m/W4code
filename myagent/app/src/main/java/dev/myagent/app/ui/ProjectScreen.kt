package dev.myagent.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.myagent.app.MyAgentApp
import dev.myagent.app.data.IcmWorkspace
import dev.myagent.app.runtime.RuntimeState
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ProjectsScreen(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current; val app = ctx.applicationContext as MyAgentApp
    fun list() = app.workspace.root.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
    var names by remember { mutableStateOf(list()) }; var newName by remember { mutableStateOf("") }
    Column(Modifier.statusBarsPadding().padding(16.dp)) {
        Text("Projects", style = MaterialTheme.typography.headlineMedium)
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager())
            Button({ ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Allow access to Documents") }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            OutlinedTextField(newName, { newName = it }, Modifier.weight(1f), label = { Text("New project") }, singleLine = true)
            Button({ val n = newName.trim(); if (n.isNotEmpty()) { IcmWorkspace.scaffold(app.workspace.project(n), n); names = list(); newName = "" } }) { Text("Create") }
        }
        names.forEach { n -> Text(n, Modifier.fillMaxWidth().clickable { onOpen(n) }.padding(vertical = 14.dp)) }
    }
}

/** Same four tabs as Pi-Bolt's project page: Sessions, Files, Changes, Terminal. */
@Composable
fun ProjectScreen(name: String, onBack: () -> Unit, onNewSession: () -> Unit) {
    val app = LocalContext.current.applicationContext as MyAgentApp
    val dir = remember { app.workspace.project(name) }
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Sessions" to Icons.Default.Chat, "Files" to Icons.Default.Folder, "Changes" to Icons.Default.Description, "Terminal" to Icons.Default.Terminal)
    Scaffold(bottomBar = { NavigationBar { tabs.forEachIndexed { i, (l, ic) -> NavigationBarItem(tab == i, { tab = i }, { Icon(ic, l) }, label = { Text(l) }) } } }) { pad ->
        Column(Modifier.padding(pad).statusBarsPadding().padding(16.dp)) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(name, style = MaterialTheme.typography.headlineLarge); Text("projects/$name", fontFamily = FontFamily.Monospace)
            when (tab) {
                0 -> { Button(onNewSession, Modifier.fillMaxWidth().padding(vertical = 12.dp)) { Text("+  New session") }; Text("No sessions yet") /* TODO list sessions */ }
                1 -> FilesTab(dir)
                2 -> ChangesTab(dir)
                else -> TerminalTab(dir)
            }
        }
    }
}

@Composable private fun FilesTab(root: File) {
    var cur by remember { mutableStateOf(root) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (cur != root) Text(".. (up)", Modifier.clickable { cur = cur.parentFile ?: root }.padding(vertical = 10.dp))
        (cur.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name })) ?: emptyList()).forEach { f ->
            Text((if (f.isDirectory) "📁 " else "📄 ") + f.name, Modifier.fillMaxWidth().clickable { if (f.isDirectory) cur = f /* TODO open file viewer */ }.padding(vertical = 10.dp))
        }
    }
}

@Composable private fun ChangesTab(dir: File) {
    val rt = (LocalContext.current.applicationContext as MyAgentApp).runtime
    val st by rt.state.collectAsState(); var out by remember { mutableStateOf("") }; val scope = rememberCoroutineScope()
    fun load() = scope.launch { out = rt.exec(dir, "cd repo 2>/dev/null && git status --short && git diff --stat || echo 'No git repo in repo/ yet'").second }
    LaunchedEffect(st) { if (st == RuntimeState.Ready) load() }
    Button({ load() }) { Text("Refresh") }
    Text(if (st == RuntimeState.Ready) out.ifBlank { "No changes" } else "Install runtimes in Settings > Runtimes", fontFamily = FontFamily.Monospace) // TODO: per-file diff view + commit/push button
}

@Composable private fun TerminalTab(dir: File) {
    val rt = (LocalContext.current.applicationContext as MyAgentApp).runtime
    var cmd by remember { mutableStateOf("") }; var out by remember { mutableStateOf("") }; val scope = rememberCoroutineScope()
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        OutlinedTextField(cmd, { cmd = it }, Modifier.weight(1f), singleLine = true, label = { Text("$ command") })
        Button({ val c = cmd; out += "\n$ $c\n"; cmd = ""; scope.launch { rt.exec(dir, c) { line -> out += line + "\n" } } }) { Text("Run") }
    }
    Text(out, Modifier.verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace) // one-shot commands, no interactive programs yet
}
