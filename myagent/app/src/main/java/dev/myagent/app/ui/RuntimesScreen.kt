package dev.myagent.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.myagent.app.MyAgentApp
import dev.myagent.app.runtime.RuntimeState
import kotlinx.coroutines.launch

/** Like Pi-Bolt's Runtimes page: Included (Node, Python), Packages and caches with Clear. */
@Composable
fun RuntimesScreen(onBack: () -> Unit) {
    val rt = (LocalContext.current.applicationContext as MyAgentApp).runtime
    val st by rt.state.collectAsState()
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf("") }
    suspend fun refresh() { info = rt.exec(rt.scratch, "node -v; npm -v; python3 -V; pip --version; du -sk /root/.npm /root/.cache/pip 2>&1").second }
    LaunchedEffect(st) { if (st == RuntimeState.Ready) refresh() }
    Column(Modifier.statusBarsPadding().padding(16.dp).verticalScroll(rememberScrollState())) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Text("Runtimes", style = MaterialTheme.typography.headlineLarge)
        when (val s = st) {
            RuntimeState.NotInstalled -> Button({ scope.launch { rt.install() } }) { Text("Install runtimes (~150 MB, Wi-Fi recommended)") }
            is RuntimeState.Installing -> { Text("${s.step} ${s.pct}%"); LinearProgressIndicator(progress = { s.pct / 100f }) }
            is RuntimeState.Failed -> { Text(s.msg); Button({ scope.launch { rt.install() } }) { Text("Retry") } }
            RuntimeState.Ready -> {}
        }
        Text("Included", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelLarge)
        Text(info.ifBlank { "Node.js, npm, Python, pip appear here once installed" }, fontFamily = FontFamily.Monospace) // TODO: parse into cards with sizes
        Text("Packages and caches", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ scope.launch { rt.exec(rt.scratch, "npm cache clean --force"); refresh() } }) { Text("Clear npm cache") }
            OutlinedButton({ scope.launch { rt.exec(rt.scratch, "pip cache purge"); refresh() } }) { Text("Clear pip cache") }
        }
        // TODO: rows for npm global packages (npm ls -g) and pip packages (pip list --user)
    }
}
