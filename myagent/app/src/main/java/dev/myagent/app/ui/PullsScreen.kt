package dev.myagent.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.myagent.app.MyAgentApp
import dev.myagent.app.github.GitHubPullRequest

@Composable
fun PullsScreen(onOpenGitHub: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as MyAgentApp
    val account by app.settings.github.collectAsState()
    var pulls by remember { mutableStateOf<List<GitHubPullRequest>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(account.login, refreshKey) {
        val login = account.login
        if (login == null) {
            pulls = emptyList()
            error = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            pulls = app.github.listOpenPulls(login)
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        } finally {
            loading = false
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pulls", style = MaterialTheme.typography.headlineMedium)
                    val login = account.login
                    Text(
                        if (login != null) "Open pull requests involving @$login" else "GitHub sign-in required",
                        color = Tokens.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (account.signedIn) {
                    IconButton(onClick = { refreshKey++ }, enabled = !loading) {
                        Icon(Icons.Default.Refresh, "Refresh pull requests")
                    }
                }
            }
        }

        if (!account.signedIn) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(top = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "Sign in to GitHub to see open pull requests you authored, review, or are assigned to.",
                        color = Tokens.TextSecondary,
                    )
                    Button(onClick = onOpenGitHub) { Text("Open GitHub settings") }
                }
            }
        } else if (loading && pulls.isEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Tokens.Accent)
                    Spacer(Modifier.width(10.dp))
                    Text("Loading pull requests…", color = Tokens.TextSecondary)
                }
            }
        } else if (error != null && pulls.isEmpty()) {
            item {
                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Could not load pull requests", style = MaterialTheme.typography.titleMedium, color = Tokens.Error)
                    Text(error ?: "", color = Tokens.Error, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { refreshKey++ }) { Text("Retry") }
                }
            }
        } else if (pulls.isEmpty()) {
            item {
                Text(
                    "No open pull requests involving @${account.login}.",
                    color = Tokens.TextSecondary,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else {
            if (error != null) {
                item { Text(error ?: "", color = Tokens.Error, style = MaterialTheme.typography.bodySmall) }
            }
            items(pulls, key = { "${it.repo}#${it.number}" }) { pr ->
                PullRow(pr, onClick = { openExternalUrl(ctx, pr.htmlUrl) })
            }
        }
    }
}

@Composable
private fun PullRow(pr: GitHubPullRequest, onClick: () -> Unit) {
    Surface(
        color = Tokens.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Tokens.Border),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    pr.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (pr.draft) {
                    Spacer(Modifier.width(8.dp))
                    Text("Draft", color = Tokens.Warning, style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(
                "${pr.repo} #${pr.number}" + if (pr.author.isNotBlank()) " · @${pr.author}" else "",
                color = Tokens.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (pr.updatedAt.isNotBlank()) {
                Text(
                    "Updated ${pr.updatedAt.take(10)}",
                    color = Tokens.TextTertiary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
