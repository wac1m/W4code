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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import dev.myagent.app.github.GitHubRepoSlug
import dev.myagent.app.github.currentBranch
import dev.myagent.app.github.parseGitHubRemote
import dev.myagent.app.github.remoteOrigin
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
    onOpenGitHub: () -> Unit = {},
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
                2 -> ChangesTab(dir, name, onOpenGitHub)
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
private fun ChangesTab(dir: File, projectName: String, onOpenGitHub: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as MyAgentApp
    val rt = app.runtime
    val st by rt.state.collectAsState()
    val gh by app.settings.github.collectAsState()
    val scope = rememberCoroutineScope()
    val repoRoot = remember(dir) { File(dir, "repo") }
    val saved = remember(projectName) { app.settings.gitHubTarget(projectName) }
    val defaultRepo = remember(projectName, gh.login) {
        gh.login?.let { login ->
            val slug = projectName.trim().replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-').ifEmpty { "project" }
            "$login/$slug"
        } ?: ""
    }
    var repo by remember(projectName, gh.login) {
        mutableStateOf(
            saved?.first
                ?: remoteOrigin(repoRoot)?.let { parseGitHubRemote(it)?.fullName }
                ?: defaultRepo
        )
    }
    var branch by remember(projectName, gh.login) {
        mutableStateOf(saved?.second ?: currentBranch(repoRoot) ?: "main")
    }
    var message by remember { mutableStateOf("Update from W4code") }
    var pushing by remember { mutableStateOf(false) }
    var pushStatus by remember { mutableStateOf<String?>(null) }
    var pushError by remember { mutableStateOf<String?>(null) }
    var out by remember { mutableStateOf("") }
    fun loadGit() = scope.launch {
        out = rt.exec(dir, "cd repo 2>/dev/null && git status --short && git diff --stat || echo 'No git repo in repo/ yet'").second
    }
    LaunchedEffect(st) { if (st == RuntimeState.Ready) loadGit() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("GitHub", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        if (!gh.signedIn) {
            Text(
                "Sign in to push changes from this project.",
                color = Tokens.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onOpenGitHub) { Text("Open GitHub settings") }
        } else {
            Text("Connected as @${gh.login}", color = Tokens.Success, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                repo,
                { repo = it; pushStatus = null; pushError = null },
                Modifier.fillMaxWidth(),
                label = { Text("Repository (owner/name)") },
                singleLine = true,
            )
            OutlinedTextField(
                branch,
                { branch = it; pushStatus = null; pushError = null },
                Modifier.fillMaxWidth(),
                label = { Text("Branch") },
                singleLine = true,
            )
            OutlinedTextField(
                message,
                { message = it; pushStatus = null; pushError = null },
                Modifier.fillMaxWidth(),
                label = { Text("Commit message") },
                singleLine = true,
            )
            Button(
                onClick = {
                    val slug = GitHubRepoSlug.parse(repo)
                    if (slug == null) {
                        pushError = "Repository must be owner/name."
                        pushStatus = null
                        return@Button
                    }
                    val br = branch.trim().ifEmpty { "main" }
                    val msg = message.trim().ifEmpty { "Update from W4code" }
                    pushing = true
                    pushStatus = null
                    pushError = null
                    scope.launch {
                        try {
                            val res = app.githubPusher.push(slug, br, repoRoot, msg)
                            app.settings.saveGitHubTarget(projectName, slug.fullName, br)
                            pushStatus = if (res.upToDate) {
                                if (res.createdBranch) "Created branch $br at ${res.commitSha?.take(7)}."
                                else "Already up to date on ${slug.fullName}@$br."
                            } else {
                                "Pushed ${res.changedCount} file change(s) to ${slug.fullName}@$br (${res.commitSha?.take(7)})."
                            }
                        } catch (e: Exception) {
                            pushError = e.message ?: e.toString()
                        } finally {
                            pushing = false
                        }
                    }
                },
                enabled = !pushing && repo.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (pushing) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Tokens.Background)
                    Spacer(Modifier.width(8.dp))
                    Text("Pushing…")
                } else {
                    Text("Push to GitHub")
                }
            }
            pushStatus?.let { Text(it, color = Tokens.Success, style = MaterialTheme.typography.bodySmall) }
            pushError?.let { Text(it, color = Tokens.Error, style = MaterialTheme.typography.bodySmall) }
        }

        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Tokens.Border)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Git status", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Button(onClick = { loadGit() }, enabled = st == RuntimeState.Ready) { Text("Refresh") }
        }
        val runtimeState = st
        Text(
            when (runtimeState) {
                RuntimeState.Ready -> out.ifBlank { "No changes" }
                is RuntimeState.Installing -> "Runtime installing: ${runtimeState.step}"
                is RuntimeState.Failed -> "Runtime failed: ${runtimeState.msg}"
                else -> "Install runtimes in Settings > Runtimes to run git status."
            },
            fontFamily = FontFamily.Monospace,
            color = Tokens.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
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
